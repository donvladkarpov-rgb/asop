package ru.asop.audit.service

import com.fasterxml.jackson.databind.ObjectMapper
import org.springframework.data.domain.Pageable
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate
import org.springframework.r2dbc.core.DatabaseClient
import org.springframework.stereotype.Service
import org.springframework.transaction.reactive.TransactionalOperator
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.audit.dto.request.AuditBrigadeCreateRequest
import ru.asop.api.audit.dto.request.AuditInspectionCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskUpdateRequest
import ru.asop.api.audit.dto.response.AuditBrigadeMemberResponse
import ru.asop.api.audit.dto.response.AuditBrigadeResponse
import ru.asop.api.audit.dto.response.AuditInspectionDetailResponse
import ru.asop.api.audit.dto.response.AuditInspectionResponse
import ru.asop.api.audit.dto.response.AuditTaskResponse
import ru.asop.audit.model.AuditBrigadeEntity
import ru.asop.audit.model.AuditBrigadeMemberEntity
import ru.asop.audit.model.AuditBrigadeStatus
import ru.asop.audit.model.AuditInspectionDetailEntity
import ru.asop.audit.model.AuditInspectionEntity
import ru.asop.audit.model.AuditInspectionTaskEntity
import ru.asop.audit.model.AuditTaskDeltaDto
import ru.asop.audit.model.AuditTaskEntity
import ru.asop.audit.model.AuditTaskPathEntity
import ru.asop.audit.model.AuditTaskStatus
import ru.asop.audit.repository.AuditBrigadeMemberRepository
import ru.asop.audit.repository.AuditBrigadeRepository
import ru.asop.audit.repository.AuditInspectionDetailRepository
import ru.asop.audit.repository.AuditInspectionRepository
import ru.asop.audit.repository.AuditInspectionTaskRepository
import ru.asop.audit.repository.AuditTaskPathRepository
import ru.asop.audit.repository.AuditTaskRepository
import ru.asop.common.util.UuidUtils
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Service
class AuditService(
    private val auditTaskRepository: AuditTaskRepository,
    private val auditTaskPathRepository: AuditTaskPathRepository,
    private val auditBrigadeRepository: AuditBrigadeRepository,
    private val auditBrigadeMemberRepository: AuditBrigadeMemberRepository,
    private val auditInspectionRepository: AuditInspectionRepository,
    private val auditInspectionDetailRepository: AuditInspectionDetailRepository,
    private val auditInspectionTaskRepository: AuditInspectionTaskRepository,
    private val transactionalOperator: TransactionalOperator,
    private val objectMapper: ObjectMapper,
    private val db: DatabaseClient,
    private val template: R2dbcEntityTemplate
) {

    // ---------- Tasks ----------

    fun createTask(request: AuditTaskCreateRequest): Mono<AuditTaskResponse> {
        val now = Instant.now()
        val taskId = UuidUtils.newId()
        val entity = AuditTaskEntity(
            taskId = taskId,
            taskNumber = request.taskNumber,
            issuerType = request.issuerType,
            organizerId = request.organizerId,
            carrierId = request.carrierId,
            assignedAuditServiceId = request.assignedAuditServiceId,
            routeId = request.routeId,
            taskStartDate = request.taskStartDate ?: now,
            taskEndDate = request.taskEndDate,
            status = AuditTaskStatus.DRAFT.name,
            description = request.description,
            createdAt = now,
            updatedAt = now
        )

        val requestedPathIds = request.pathIds
        val paths = if (requestedPathIds != null) {
            requestedPathIds.map { pathId ->
                AuditTaskPathEntity(
                    taskPathId = UuidUtils.newId(),
                    taskId = taskId,
                    pathId = pathId
                )
            }
        } else {
            emptyList()
        }

        return transactionalOperator.transactional(
            template.insert(entity)
                .thenMany(Flux.fromIterable(paths).flatMap { template.insert(it) })
                .then(getTaskWithPaths(taskId))
        )
    }

    fun getTaskById(id: UUID): Mono<AuditTaskResponse> {
        return getTaskWithPaths(id)
    }

    fun listTasks(
        assignedAuditServiceId: UUID?,
        status: String?,
        regionId: UUID?,
        carrierId: UUID?
    ): Flux<AuditTaskResponse> {
        return when {
            assignedAuditServiceId != null -> {
                if (status != null) {
                    auditTaskRepository.findByAssignedAuditServiceIdAndStatusAndDeletedAtIsNull(
                        assignedAuditServiceId,
                        status
                    )
                } else {
                    auditTaskRepository.findByAssignedAuditServiceIdAndDeletedAtIsNull(assignedAuditServiceId)
                }
            }
            carrierId != null -> auditTaskRepository.findByCarrierIdAndDeletedAtIsNull(carrierId)
            regionId != null -> findByRegionId(regionId)
            else -> auditTaskRepository.findByDeletedAtIsNull()
        }
            .flatMap { task ->
                getTaskWithPaths(task.taskId)
                    .switchIfEmpty(Mono.just(task.toResponse(emptyList())))
            }
    }

    private fun findByRegionId(regionId: UUID): Flux<AuditTaskEntity> {
        val sql = """
            SELECT t.*
            FROM asop_audit_tasks t
            JOIN asop_carriers c ON c.carrier_id = t.carrier_id
            WHERE c.region_id = :regionId AND t.deleted_at IS NULL
        """.trimIndent()
        return db.sql(sql)
            .bind("regionId", regionId)
            .map { row, _ ->
                AuditTaskEntity(
                    taskId = row.get("task_id", UUID::class.java)!!,
                    taskNumber = row.get("task_number", String::class.java)!!,
                    issuerType = row.get("issuer_type", String::class.java)!!,
                    organizerId = row.get("organizer_id", UUID::class.java),
                    carrierId = row.get("carrier_id", UUID::class.java),
                    assignedAuditServiceId = row.get("assigned_audit_service_id", UUID::class.java)!!,
                    routeId = row.get("route_id", UUID::class.java),
                    taskStartDate = row.get("task_start_date", Instant::class.java)!!,
                    taskEndDate = row.get("task_end_date", Instant::class.java),
                    status = row.get("status", String::class.java)!!,
                    description = row.get("description", String::class.java),
                    createdAt = row.get("created_at", Instant::class.java)!!,
                    updatedAt = row.get("updated_at", Instant::class.java)!!,
                    deletedAt = row.get("deleted_at", Instant::class.java),
                    version = row.get("version", Long::class.javaObjectType)
                )
            }
            .all()
    }

    fun updateTask(id: UUID, request: AuditTaskUpdateRequest): Mono<AuditTaskResponse> {
        return auditTaskRepository.findById(id)
            .flatMap { existing ->
                // Статус меняем только через валидатор жизненного цикла
                val requestedStatus = request.status
                val statusMono = if (requestedStatus != null && requestedStatus != existing.status) {
                    setTaskStatus(id, AuditTaskStatus.valueOf(requestedStatus)).then(Mono.just(Unit))
                } else {
                    Mono.just(Unit)
                }

                statusMono.then(auditTaskRepository.findById(id))
                    .flatMap { current ->
                        val updated = current.copy(
                            taskNumber = request.taskNumber ?: current.taskNumber,
                            assignedAuditServiceId = request.assignedAuditServiceId ?: current.assignedAuditServiceId,
                            issuerType = request.issuerType ?: current.issuerType,
                            organizerId = request.organizerId ?: current.organizerId,
                            carrierId = request.carrierId ?: current.carrierId,
                            routeId = request.routeId ?: current.routeId,
                            taskStartDate = request.taskStartDate ?: current.taskStartDate,
                            taskEndDate = request.taskEndDate ?: current.taskEndDate,
                            description = request.description ?: current.description,
                            updatedAt = Instant.now()
                        )

                        val updatedPathIds = request.pathIds
                        val pathsMono = if (updatedPathIds != null) {
                            auditTaskPathRepository.deleteByTaskId(id)
                                .thenMany(
                                    Flux.fromIterable(
                                        updatedPathIds.map { pathId ->
                                            AuditTaskPathEntity(
                                                taskPathId = UuidUtils.newId(),
                                                taskId = id,
                                                pathId = pathId
                                            )
                                        }
                                    ).flatMap { template.insert(it) }
                                )
                                .then()
                        } else {
                            Mono.empty()
                        }

                        transactionalOperator.transactional(
                            auditTaskRepository.save(updated)
                                .then(pathsMono)
                                .then(getTaskWithPaths(id))
                        )
                    }
            }
    }

    fun assignTask(id: UUID): Mono<AuditTaskResponse> {
        return setTaskStatus(id, AuditTaskStatus.ASSIGNED)
    }

    fun openTask(id: UUID): Mono<AuditTaskResponse> {
        return setTaskStatus(id, AuditTaskStatus.OPEN)
    }

    fun closeTask(id: UUID): Mono<AuditTaskResponse> {
        return setTaskStatus(id, AuditTaskStatus.CLOSED)
            .flatMap { task ->
                auditBrigadeRepository.findByTaskIdAndDeletedAtIsNull(task.id)
                    .filter { it.brigadeStatus == AuditBrigadeStatus.ACTIVE.name }
                    .flatMap { brigade ->
                        auditBrigadeRepository.save(
                            brigade.copy(
                                brigadeStatus = AuditBrigadeStatus.COMPLETED.name,
                                closedAt = Instant.now(),
                                updatedAt = Instant.now()
                            )
                        )
                    }
                    .thenReturn(task)
            }
    }

    fun deleteTask(id: UUID): Mono<Void> {
        return auditTaskRepository.findById(id)
            .flatMap {
                auditTaskRepository.save(it.copy(deletedAt = Instant.now(), updatedAt = Instant.now()))
            }
            .then()
    }

    private fun setTaskStatus(id: UUID, newStatus: AuditTaskStatus): Mono<AuditTaskResponse> {
        return auditTaskRepository.findById(id)
            .flatMap { task ->
                val current = try {
                    AuditTaskStatus.valueOf(task.status)
                } catch (e: IllegalArgumentException) {
                    return@flatMap Mono.error<AuditTaskEntity>(IllegalStateException("Unknown status: ${task.status}"))
                }
                if (!isTaskTransitionAllowed(current, newStatus)) {
                    return@flatMap Mono.error<AuditTaskEntity>(
                        IllegalStateException("Cannot transition ${task.status} -> ${newStatus.name}")
                    )
                }
                auditTaskRepository.save(task.copy(status = newStatus.name, updatedAt = Instant.now()))
            }
            .flatMap { getTaskWithPaths(it.taskId) }
    }

    private fun getTaskWithPaths(taskId: UUID): Mono<AuditTaskResponse> {
        return auditTaskRepository.findByIdWithPaths(taskId)
            .map { dto ->
                val pathList = parsePathIds(dto.pathIds)
                dto.toResponse(pathList)
            }
    }

    private fun parsePathIds(pathIdsJson: String?): List<UUID> {
        if (pathIdsJson.isNullOrBlank() || pathIdsJson == "[]") return emptyList()
        return try {
            objectMapper.readValue(pathIdsJson, Array<UUID>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    // ---------- Brigades ----------

    fun createBrigade(request: AuditBrigadeCreateRequest): Mono<AuditBrigadeResponse> {
        val brigadeId = UuidUtils.newId()
        val now = Instant.now()
        val brigade = AuditBrigadeEntity(
            brigadeId = brigadeId,
            taskId = request.taskId,
            foremanUserId = request.foremanUserId,
            brigadeStatus = AuditBrigadeStatus.FORMING.name,
            createdAt = now,
            updatedAt = now
        )
        val members = request.members.map { memberReq ->
            AuditBrigadeMemberEntity(
                memberId = UuidUtils.newId(),
                brigadeId = brigadeId,
                userId = memberReq.userId,
                role = memberReq.role,
                deviceSerial = memberReq.deviceSerial,
                createdAt = now,
                updatedAt = now
            )
        }.toMutableList()

        // Бригадир автоматически становится членом бригады с ролью FOREMAN,
        // чтобы он мог проходить handover авторизацию на терминале.
        request.foremanUserId?.let { foremanId ->
            if (members.none { it.userId == foremanId }) {
                members.add(
                    AuditBrigadeMemberEntity(
                        memberId = UuidUtils.newId(),
                        brigadeId = brigadeId,
                        userId = foremanId,
                        role = "FOREMAN",
                        deviceSerial = null,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
        }

        return transactionalOperator.transactional(
            template.insert(brigade)
                .thenMany(Flux.fromIterable(members).flatMap { template.insert(it) })
                .then(getBrigadeWithMembers(brigadeId))
        )
    }

    fun getBrigade(id: UUID): Mono<AuditBrigadeResponse> {
        return getBrigadeWithMembers(id)
    }

    fun getBrigadeByTask(taskId: UUID): Mono<AuditBrigadeResponse> {
        return auditBrigadeRepository.findByTaskIdAndDeletedAtIsNull(taskId)
            .flatMap { getBrigadeWithMembers(it.brigadeId) }
    }

    fun listBrigades(taskId: UUID?): Flux<AuditBrigadeResponse> {
        val flux = if (taskId != null) {
            auditBrigadeRepository.findByTaskId(taskId)
        } else {
            auditBrigadeRepository.findByDeletedAtIsNull()
        }
        return flux.filter { it.deletedAt == null }
            .flatMap { getBrigadeWithMembers(it.brigadeId) }
    }

    private fun getBrigadeWithMembers(brigadeId: UUID): Mono<AuditBrigadeResponse> {
        return auditBrigadeRepository.findById(brigadeId)
            .flatMap { brigade ->
                auditBrigadeMemberRepository.findByBrigadeIdAndDeletedAtIsNull(brigadeId)
                    .collectList()
                    .map { members -> brigade.toResponse(members) }
            }
    }

    fun activateBrigade(id: UUID): Mono<AuditBrigadeResponse> {
        return setBrigadeStatus(id, AuditBrigadeStatus.ACTIVE)
    }

    fun closeBrigade(id: UUID): Mono<AuditBrigadeResponse> {
        return setBrigadeStatus(id, AuditBrigadeStatus.COMPLETED)
    }

    private fun setBrigadeStatus(id: UUID, newStatus: AuditBrigadeStatus): Mono<AuditBrigadeResponse> {
        return auditBrigadeRepository.findById(id)
            .flatMap { brigade ->
                val current = try {
                    AuditBrigadeStatus.valueOf(brigade.brigadeStatus)
                } catch (e: IllegalArgumentException) {
                    return@flatMap Mono.error<AuditBrigadeEntity>(IllegalStateException("Unknown status: ${brigade.brigadeStatus}"))
                }
                if (!isBrigadeTransitionAllowed(current, newStatus)) {
                    return@flatMap Mono.error<AuditBrigadeEntity>(
                        IllegalStateException("Cannot transition ${brigade.brigadeStatus} -> ${newStatus.name}")
                    )
                }
                val updated = when (newStatus) {
                    AuditBrigadeStatus.ACTIVE -> brigade.copy(
                        brigadeStatus = newStatus.name,
                        startedAt = Instant.now(),
                        updatedAt = Instant.now()
                    )
                    AuditBrigadeStatus.COMPLETED -> brigade.copy(
                        brigadeStatus = newStatus.name,
                        closedAt = Instant.now(),
                        updatedAt = Instant.now()
                    )
                    else -> brigade.copy(brigadeStatus = newStatus.name, updatedAt = Instant.now())
                }
                auditBrigadeRepository.save(updated)
            }
            .flatMap { getBrigadeWithMembers(it.brigadeId) }
    }

    // ---------- Inspections ----------

    fun createInspection(request: AuditInspectionCreateRequest): Mono<AuditInspectionResponse> {
        if (request.taskIds.isEmpty()) {
            return Mono.error(IllegalArgumentException("taskIds must not be empty"))
        }
        val taskIds = request.taskIds.toSet().toList()

        return Flux.fromIterable(taskIds)
            .flatMap { auditTaskRepository.findById(it) }
            .collectList()
            .flatMap { tasks: List<AuditTaskEntity> ->
                if (tasks.size != taskIds.size) {
                    val found = tasks.map { it.taskId }.toSet()
                    val missing = taskIds.filter { it !in found }
                    return@flatMap Mono.error<List<AuditTaskEntity>>(IllegalStateException("Tasks not found: $missing"))
                }
                val invalid = tasks.filter { task ->
                    val status = try {
                        AuditTaskStatus.valueOf(task.status)
                    } catch (e: IllegalArgumentException) {
                        return@flatMap Mono.error<List<AuditTaskEntity>>(IllegalStateException("Unknown task status: ${task.status}"))
                    }
                    status !in listOf(AuditTaskStatus.OPEN, AuditTaskStatus.IN_PROGRESS)
                }
                if (invalid.isNotEmpty()) {
                    return@flatMap Mono.error<List<AuditTaskEntity>>(
                        IllegalStateException("All tasks must be OPEN or IN_PROGRESS to create inspection")
                    )
                }
                Mono.just(tasks)
            }
            .flatMap { tasks: List<AuditTaskEntity> ->
                // Бригада должна существовать хотя бы для одного из заданий
                val firstTaskId = tasks.first().taskId
                auditBrigadeRepository.findByTaskIdAndDeletedAtIsNull(firstTaskId)
                    .switchIfEmpty(Mono.error(IllegalStateException("Brigade not found for task $firstTaskId")))
            }
            .flatMap { brigade ->
                Mono.zip(
                    auditBrigadeMemberRepository.findByBrigadeIdAndUserIdAndDeletedAtIsNull(
                        brigade.brigadeId,
                        request.controllerUserId
                    ).hasElement(),
                    isKrsAdmin(request.controllerUserId)
                ) { isMember, isAdmin -> isMember || isAdmin }
                    .flatMap { allowed ->
                        if (allowed) Mono.just(brigade)
                        else Mono.error(
                            IllegalStateException(
                                "Controller ${request.controllerUserId} is not a member of brigade ${brigade.brigadeId} and is not KRS_ADMIN"
                            )
                        )
                    }
            }
            .flatMap { brigade ->
                val now = Instant.now()
                val totalAmount = request.details
                    .mapNotNull { it.amount }
                    .fold(BigDecimal.ZERO) { acc, v -> acc.add(v) }
                    .takeIf { it > BigDecimal.ZERO } ?: request.totalAmount

                val entity = AuditInspectionEntity(
                    inspectionId = UuidUtils.newId(),
                    brigadeId = brigade.brigadeId,
                    controllerUserId = request.controllerUserId,
                    pathId = request.pathId,
                    pathName = request.pathName,
                    inspectionStart = now,
                    passengersChecked = request.passengersChecked,
                    passengersPaid = request.passengersPaid,
                    passengersCompensated = request.passengersCompensated,
                    passengersUnpaid = request.passengersUnpaid,
                    finesCount = request.finesCount,
                    totalAmount = totalAmount,
                    status = "DRAFT",
                    createdAt = now,
                    updatedAt = now
                )

                transactionalOperator.transactional(
                    template.insert(entity)
                        .flatMap { saved ->
                            val links = taskIds.map { taskId ->
                                AuditInspectionTaskEntity(
                                    inspectionTaskId = UuidUtils.newId(),
                                    inspectionId = saved.inspectionId,
                                    taskId = taskId
                                )
                            }
                            val details = request.details.map { detail ->
                                AuditInspectionDetailEntity(
                                    detailId = UuidUtils.newId(),
                                    inspectionId = saved.inspectionId,
                                    cardId = detail.cardId,
                                    uid = detail.uid,
                                    maskedPan = detail.maskedPan,
                                    paymentType = detail.paymentType ?: "UNKNOWN",
                                    result = detail.result,
                                    amount = detail.amount,
                                    benefitId = detail.benefitId,
                                    checkedAt = detail.checkedAt?.let { Instant.ofEpochMilli(it) } ?: now,
                                    latitude = detail.latitude,
                                    longitude = detail.longitude
                                )
                            }
                            Flux.fromIterable(links).flatMap { template.insert(it) }.then()
                                .thenMany(Flux.fromIterable(details).flatMap { template.insert(it) }).then()
                                .then(getInspectionWithDetails(saved.inspectionId))
                        }
                )
            }
    }

    private fun isKrsAdmin(userId: UUID): Mono<Boolean> =
        db.sql("SELECT 1 FROM ASOP_USER_ROLES ur JOIN ASOP_ROLES r ON ur.role_id = r.role_id WHERE ur.user_id = :userId AND r.role_name = 'KRS_ADMIN' AND ur.deleted_at IS NULL LIMIT 1")
            .bind("userId", userId)
            .map { true }
            .first()
            .defaultIfEmpty(false)

    fun getInspection(id: UUID): Mono<AuditInspectionResponse> {
        return getInspectionWithDetails(id)
    }

    fun listInspections(taskId: UUID?, controllerUserId: UUID?): Flux<AuditInspectionResponse> {
        val flux = when {
            taskId != null -> auditInspectionTaskRepository.findByTaskId(taskId)
                .flatMap { auditInspectionRepository.findById(it.inspectionId) }
            controllerUserId != null -> auditInspectionRepository.findByControllerUserId(controllerUserId)
            else -> auditInspectionRepository.findAll()
        }
        return flux.flatMap { getInspectionWithDetails(it.inspectionId) }
    }

    private fun getInspectionWithDetails(inspectionId: UUID): Mono<AuditInspectionResponse> {
        return auditInspectionRepository.findById(inspectionId)
            .flatMap { inspection ->
                val detailsMono = auditInspectionDetailRepository.findByInspectionId(inspectionId).collectList()
                val taskIdsMono = auditInspectionTaskRepository.findByInspectionId(inspectionId)
                    .map { entity -> entity.taskId }
                    .collectList()
                detailsMono.zipWith(taskIdsMono) { details, taskIds ->
                    inspection.toResponse(taskIds, details)
                }
            }
    }

    // ---------- Delta ----------

    fun listTasksDelta(versionSince: Long?, includeDeleted: Boolean, limit: Int): Flux<AuditTaskDeltaDto> {
        return auditTaskRepository.findDelta(versionSince, includeDeleted, limit)
    }

    // ---------- Status helpers ----------

    private fun isTaskTransitionAllowed(current: AuditTaskStatus, next: AuditTaskStatus): Boolean {
        if (next == AuditTaskStatus.CANCELLED) return current != AuditTaskStatus.CLOSED && current != AuditTaskStatus.CANCELLED
        return when (current) {
            AuditTaskStatus.DRAFT -> next == AuditTaskStatus.ASSIGNED || next == AuditTaskStatus.CANCELLED
            AuditTaskStatus.ASSIGNED -> next == AuditTaskStatus.OPEN || next == AuditTaskStatus.CANCELLED
            AuditTaskStatus.OPEN -> next == AuditTaskStatus.IN_PROGRESS || next == AuditTaskStatus.CLOSED || next == AuditTaskStatus.CANCELLED
            AuditTaskStatus.IN_PROGRESS -> next == AuditTaskStatus.CLOSED || next == AuditTaskStatus.CANCELLED
            AuditTaskStatus.CLOSED -> false
            AuditTaskStatus.CANCELLED -> false
        }
    }

    private fun isBrigadeTransitionAllowed(current: AuditBrigadeStatus, next: AuditBrigadeStatus): Boolean {
        if (next == AuditBrigadeStatus.CANCELLED) return current != AuditBrigadeStatus.COMPLETED && current != AuditBrigadeStatus.CANCELLED
        return when (current) {
            AuditBrigadeStatus.FORMING -> next == AuditBrigadeStatus.ACTIVE || next == AuditBrigadeStatus.CANCELLED
            AuditBrigadeStatus.ACTIVE -> next == AuditBrigadeStatus.COMPLETED || next == AuditBrigadeStatus.CANCELLED
            AuditBrigadeStatus.COMPLETED -> false
            AuditBrigadeStatus.CANCELLED -> false
        }
    }
}

// ---------- Mappers ----------

private fun AuditTaskDeltaDto.toResponse(pathList: List<UUID>): AuditTaskResponse {
    return AuditTaskResponse(
        id = taskId,
        taskNumber = taskNumber,
        issuerType = issuerType,
        organizerId = organizerId,
        carrierId = carrierId,
        assignedAuditServiceId = assignedAuditServiceId,
        routeId = routeId,
        pathIds = pathList,
        taskStartDate = taskStartDate,
        taskEndDate = taskEndDate,
        status = status,
        description = description,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        version = version
    )
}

private fun AuditTaskEntity.toResponse(pathList: List<UUID>): AuditTaskResponse {
    return AuditTaskResponse(
        id = taskId,
        taskNumber = taskNumber,
        issuerType = issuerType,
        organizerId = organizerId,
        carrierId = carrierId,
        assignedAuditServiceId = assignedAuditServiceId,
        routeId = routeId,
        pathIds = pathList,
        taskStartDate = taskStartDate,
        taskEndDate = taskEndDate,
        status = status,
        description = description,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        version = version
    )
}

private fun AuditBrigadeEntity.toResponse(members: List<AuditBrigadeMemberEntity>): AuditBrigadeResponse {
    return AuditBrigadeResponse(
        id = brigadeId,
        taskId = taskId,
        foremanUserId = foremanUserId,
        brigadeStatus = brigadeStatus,
        startedAt = startedAt,
        closedAt = closedAt,
        members = members.map { it.toResponse() },
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        version = version
    )
}

private fun AuditBrigadeMemberEntity.toResponse(): AuditBrigadeMemberResponse {
    return AuditBrigadeMemberResponse(
        id = memberId,
        brigadeId = brigadeId,
        userId = userId,
        role = role,
        deviceSerial = deviceSerial,
        createdAt = createdAt,
        updatedAt = updatedAt,
        deletedAt = deletedAt,
        version = version
    )
}

private fun AuditInspectionEntity.toResponse(taskIds: List<UUID>, details: List<AuditInspectionDetailEntity>): AuditInspectionResponse {
    return AuditInspectionResponse(
        id = inspectionId,
        brigadeId = brigadeId,
        taskIds = taskIds,
        controllerUserId = controllerUserId,
        pathId = pathId,
        pathName = pathName,
        inspectionStart = inspectionStart,
        inspectionEnd = inspectionEnd,
        passengersChecked = passengersChecked,
        passengersPaid = passengersPaid,
        passengersCompensated = passengersCompensated,
        passengersUnpaid = passengersUnpaid,
        finesCount = finesCount,
        totalAmount = totalAmount,
        status = status,
        details = details.map { it.toResponse() },
        createdAt = createdAt,
        updatedAt = updatedAt
    )
}

private fun AuditInspectionDetailEntity.toResponse(): AuditInspectionDetailResponse {
    return AuditInspectionDetailResponse(
        id = detailId,
        inspectionId = inspectionId,
        cardId = cardId,
        uid = uid,
        maskedPan = maskedPan,
        paymentType = paymentType,
        result = result,
        amount = amount,
        benefitId = benefitId,
        checkedAt = checkedAt,
        latitude = latitude,
        longitude = longitude
    )
}
