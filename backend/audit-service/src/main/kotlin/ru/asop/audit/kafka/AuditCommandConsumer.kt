package ru.asop.audit.kafka

import com.fasterxml.jackson.databind.ObjectMapper
import org.apache.kafka.clients.producer.ProducerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate
import org.springframework.messaging.handler.annotation.Header
import org.springframework.stereotype.Component
import reactor.core.publisher.Mono
import ru.asop.api.audit.dto.request.AuditTaskCreateRequest
import ru.asop.common.kafka.KafkaTopic
import ru.asop.common.watermark.WatermarkProcessor
import ru.asop.common.watermark.impl.WatermarkProcessorImpl
import ru.asop.audit.model.AuditTaskStatus
import ru.asop.audit.service.AuditService
import ru.asop.kafka.events.CommandResult
import ru.asop.kafka.events.audit.AuditTaskCreatedEvent
import java.time.Instant
import java.util.UUID

@Component
class AuditCommandConsumer(
    private val db: org.springframework.r2dbc.core.DatabaseClient,
    private val objectMapper: ObjectMapper,
    private val kafkaTemplate: ReactiveKafkaProducerTemplate<String, Any>,
    private val auditService: AuditService
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val watermark: WatermarkProcessor = WatermarkProcessorImpl(db, objectMapper)

    @KafkaListener(topics = ["\${asop.kafka.topics.audit-commands}"])
    fun handleCommand(
        json: String,
        @Header(name = "X-Event-Id", required = false) eventIdHeader: ByteArray?,
        @Header(name = "X-Terminal-Seq", required = false) terminalSeqHeader: ByteArray?
    ) {
        log.debug("Received audit command: {}", json.take(200))
        val eventId = parseEventId(eventIdHeader, json)
        val seq = parseSeq(terminalSeqHeader)
        val terminalId = parseTerminalId(json)

        try {
            val node = objectMapper.readTree(json)
            val eventType = node.get("eventType")?.asText()

            when (eventType) {
                "AuditTaskCreated" -> {
                    val event = objectMapper.treeToValue(node, AuditTaskCreatedEvent::class.java)
                    handleAuditTaskCreated(event, eventId, terminalId, seq, json)
                }
                else -> {
                    log.warn("Unknown audit event type: {}", eventType)
                    publishFailed(eventId, "Unknown event type: $eventType")
                }
            }
        } catch (e: Exception) {
            log.error("Failed to deserialize audit command: {}", e.message, e)
            publishFailed(eventId, e.message ?: "Deserialization error")
        }
    }

    private fun handleAuditTaskCreated(event: AuditTaskCreatedEvent, eventId: UUID, terminalId: UUID?, seq: Long, rawJson: String) {
        log.info("Processing AuditTaskCreatedEvent: taskId={} seq={}", event.taskId, seq)

        val request = AuditTaskCreateRequest(
            taskNumber = event.taskNumber,
            assignedAuditServiceId = event.assignedAuditServiceId
                ?: return publishFailed(eventId, "assignedAuditServiceId is required"),
            issuerType = if (event.organizerId != null) "ORGANIZER" else "CARRIER",
            organizerId = event.organizerId,
            carrierId = event.carrierId,
            routeId = event.routeId,
            pathIds = event.pathIds,
            taskStartDate = Instant.now(),
            taskEndDate = null,
            status = AuditTaskStatus.DRAFT.name,
            description = event.description,
            timezone = null
        )

        val applyMono: Mono<*> = auditService.createTask(request)

        if (terminalId == null) {
            applyMono
                .doOnSuccess { publishComplete(eventId, mapOf("taskId" to (event.taskId?.toString() ?: ""), "status" to AuditTaskStatus.DRAFT.name)) }
                .doOnError { e -> publishFailed(eventId, e.message ?: "Save error") }
                .subscribe()
        } else {
            watermark.applyInOrder(terminalId, seq, "AuditTaskCreated", rawJson, emptyMap(), applyMono.then())
                .doOnSuccess { result ->
                    when (result) {
                        WatermarkProcessor.ApplyResult.APPLIED, WatermarkProcessor.ApplyResult.ALREADY_APPLIED -> {
                            log.info("Audit task saved [seq={}]: {}", seq, event.taskId)
                            publishComplete(eventId, mapOf("taskId" to (event.taskId?.toString() ?: ""), "status" to AuditTaskStatus.DRAFT.name))
                        }
                        WatermarkProcessor.ApplyResult.DEFERRED -> {
                            log.info("Audit task deferred [seq={}]: {}", seq, event.taskId)
                            publishPending(eventId, mapOf("taskId" to (event.taskId?.toString() ?: ""), "seq" to seq.toString()))
                        }
                    }
                }
                .doOnError { e -> publishFailed(eventId, e.message ?: "Save error") }
                .subscribe()
        }
    }

    private fun publishComplete(eventId: UUID, data: Map<String, String>) {
        val json = objectMapper.writeValueAsString(data)
        val result = CommandResult(eventId = eventId, status = "COMPLETED", resultData = json)
        kafkaTemplate.send(buildResultRecord(eventId, result)).subscribe()
    }

    private fun publishPending(eventId: UUID, data: Map<String, String>) {
        val json = objectMapper.writeValueAsString(data)
        val result = CommandResult(eventId = eventId, status = "PENDING_WATERMARK", resultData = json)
        kafkaTemplate.send(buildResultRecord(eventId, result)).subscribe()
    }

    private fun publishFailed(eventId: UUID, errorMessage: String) {
        val result = CommandResult(eventId = eventId, status = "FAILED", errorMessage = errorMessage)
        kafkaTemplate.send(buildResultRecord(eventId, result)).subscribe()
    }

    private fun buildResultRecord(eventId: UUID, result: CommandResult): ProducerRecord<String, Any> {
        val record = ProducerRecord(KafkaTopic.AUDIT_EVENTS, eventId.toString(), result as Any)
        record.headers().add("X-Event-Id", eventId.toString().encodeToByteArray())
        return record
    }

    private fun parseEventId(header: ByteArray?, json: String): UUID {
        if (header != null) {
            try { return UUID.fromString(String(header)) } catch (_: IllegalArgumentException) { }
        }
        val fromPayload = objectMapper.readTree(json).get("eventId")?.asText()
        if (fromPayload != null) {
            try { return UUID.fromString(fromPayload) } catch (_: IllegalArgumentException) { }
        }
        log.error("No valid eventId in header or payload, generating random")
        return UUID.randomUUID()
    }

    private fun parseSeq(header: ByteArray?): Long {
        if (header == null) return 0L
        return try { String(header).toLong() } catch (_: NumberFormatException) { 0L }
    }

    private fun parseTerminalId(json: String): UUID? = try {
        val node = objectMapper.readTree(json)
        val s = node.get("terminalId")?.asText() ?: return null
        UUID.fromString(s)
    } catch (_: Exception) { null }
}
