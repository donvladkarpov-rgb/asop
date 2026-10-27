package ru.asop.gateway.controller

import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.reactive.function.client.WebClient
import org.springframework.web.reactive.function.client.bodyToFlux
import org.springframework.web.reactive.function.client.bodyToMono
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.audit.dto.request.AuditInspectionCreateRequest
import ru.asop.api.audit.dto.response.AuditInspectionResponse
import ru.asop.api.audit.dto.response.AuditTaskResponse
import ru.asop.gateway.config.ServiceRegistry
import java.util.UUID

/**
 * Синхронные KRS-endpoints для Android-приложения контролёра (промпт 020).
 * Проксируются в audit-service через mTLS WebClient.
 */
@RestController
class AuditSyncController(
    private val proxyWebClient: WebClient,
    private val serviceRegistry: ServiceRegistry
) {

    private fun auditUrl(path: String): String {
        val base = serviceRegistry.getBaseUrl("audit") ?: error("audit service not configured")
        return "$base$path"
    }

    @GetMapping("/api/v1/sync/audit/tasks/my")
    fun listMyTasks(
        @RequestParam userId: UUID,
        @RequestParam(required = false) status: String?
    ): Flux<AuditTaskResponse> {
        return proxyWebClient.get()
            .uri(auditUrl("/api/v1/audit/tasks")) {
                it.queryParam("assignedAuditServiceId", userId.toString()) // MVP: упрощённо
                    .apply { status?.let { s -> it.queryParam("status", s) } }
                    .build()
            }
            .retrieve()
            .bodyToFlux<AuditTaskResponse>()
    }

    @GetMapping("/api/v1/sync/audit/tasks/{id}")
    fun getTask(@PathVariable id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return proxyWebClient.get()
            .uri(auditUrl("/api/v1/audit/tasks/{id}"), id)
            .retrieve()
            .bodyToMono<AuditTaskResponse>()
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    @PutMapping("/api/v1/sync/audit/tasks/{id}/close")
    fun closeTask(@PathVariable id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return proxyWebClient.put()
            .uri(auditUrl("/api/v1/audit/tasks/{id}/close"), id)
            .retrieve()
            .bodyToMono<AuditTaskResponse>()
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    @PostMapping("/api/v1/sync/audit/inspections")
    fun createInspection(
        @Valid @RequestBody request: AuditInspectionCreateRequest
    ): Mono<ResponseEntity<AuditInspectionResponse>> {
        return proxyWebClient.post()
            .uri(auditUrl("/api/v1/audit/inspections"))
            .bodyValue(request)
            .retrieve()
            .bodyToMono<AuditInspectionResponse>()
            .map { ResponseEntity.ok(it) }
    }
}
