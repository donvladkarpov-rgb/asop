package ru.asop.audit.controller

import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.audit.controller.AuditApi
import ru.asop.api.audit.dto.request.AuditBrigadeCreateRequest
import ru.asop.api.audit.dto.request.AuditInspectionCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskUpdateRequest
import ru.asop.api.audit.dto.response.AuditBrigadeResponse
import ru.asop.api.audit.dto.response.AuditInspectionResponse
import ru.asop.api.audit.dto.response.AuditTaskResponse
import ru.asop.audit.model.AuditBrigadeEntity
import ru.asop.audit.model.AuditBrigadeMemberEntity
import ru.asop.audit.model.AuditTaskDeltaDto
import ru.asop.audit.service.AuditService
import java.security.Principal
import java.util.UUID

@RestController
class AuditController(
    private val auditService: AuditService,
    private val template: org.springframework.data.r2dbc.core.R2dbcEntityTemplate
) : AuditApi {

    // ---------- Delta endpoints (prompt 020 / 020.1) ----------

    @GetMapping("/tasks/delta")
    fun listTasksDelta(
        @RequestParam(required = false) versionSince: Long?,
        @RequestParam(required = false, defaultValue = "false") includeDeleted: Boolean,
        @RequestParam(required = false, defaultValue = "10000") limit: Int
    ): Flux<AuditTaskDeltaDto> {
        return auditService.listTasksDelta(versionSince, includeDeleted, limit)
    }

    @GetMapping("/brigades/delta")
    fun listBrigadesDelta(
        @RequestParam(required = false) versionSince: Long?,
        @RequestParam(required = false, defaultValue = "false") includeDeleted: Boolean,
        @RequestParam(required = false, defaultValue = "10000") limit: Int
    ): Flux<AuditBrigadeEntity> {
        return template.select(AuditBrigadeEntity::class.java)
            .matching(ru.asop.audit.config.DeltaSupport.query(versionSince, includeDeleted, limit))
            .all()
    }

    @GetMapping("/brigade-members/delta")
    fun listBrigadeMembersDelta(
        @RequestParam(required = false) versionSince: Long?,
        @RequestParam(required = false, defaultValue = "false") includeDeleted: Boolean,
        @RequestParam(required = false, defaultValue = "10000") limit: Int
    ): Flux<AuditBrigadeMemberEntity> {
        return template.select(AuditBrigadeMemberEntity::class.java)
            .matching(ru.asop.audit.config.DeltaSupport.query(versionSince, includeDeleted, limit))
            .all()
    }

    // ---------- Tasks ----------

    override fun createTask(
        request: AuditTaskCreateRequest,
        principal: Mono<Principal>
    ): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.createTask(request)
            .map { ResponseEntity.ok(it) }
    }

    override fun getTask(id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.getTaskById(id)
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun listTasks(
        assignedAuditServiceId: UUID?,
        status: String?,
        regionId: UUID?,
        carrierId: UUID?
    ): Flux<AuditTaskResponse> {
        return auditService.listTasks(assignedAuditServiceId, status, regionId, carrierId)
    }

    override fun updateTask(
        id: UUID,
        request: AuditTaskUpdateRequest
    ): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.updateTask(id, request)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun assignTask(id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.assignTask(id)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun openTask(id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.openTask(id)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun closeTask(id: UUID): Mono<ResponseEntity<AuditTaskResponse>> {
        return auditService.closeTask(id)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun deleteTask(id: UUID): Mono<ResponseEntity<Void>> {
        return auditService.deleteTask(id)
            .then(Mono.just(ResponseEntity.noContent().build<Void>()))
    }

    // ---------- Brigades ----------

    override fun createBrigade(
        request: AuditBrigadeCreateRequest
    ): Mono<ResponseEntity<AuditBrigadeResponse>> {
        return auditService.createBrigade(request)
            .map { ResponseEntity.ok(it) }
    }

    override fun listBrigades(taskId: UUID?): Flux<AuditBrigadeResponse> {
        return auditService.listBrigades(taskId)
    }

    override fun getBrigade(id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>> {
        return auditService.getBrigade(id)
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun getBrigadeByTask(taskId: UUID): Mono<ResponseEntity<AuditBrigadeResponse>> {
        return auditService.getBrigadeByTask(taskId)
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun activateBrigade(id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>> {
        return auditService.activateBrigade(id)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun closeBrigade(id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>> {
        return auditService.closeBrigade(id)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    // ---------- Inspections ----------

    override fun createInspection(
        request: AuditInspectionCreateRequest
    ): Mono<ResponseEntity<AuditInspectionResponse>> {
        return auditService.createInspection(request)
            .map { ResponseEntity.ok(it) }
            .onErrorResume(IllegalStateException::class.java) {
                Mono.just(ResponseEntity.badRequest().build())
            }
    }

    override fun getInspection(id: UUID): Mono<ResponseEntity<AuditInspectionResponse>> {
        return auditService.getInspection(id)
            .map { ResponseEntity.ok(it) }
            .defaultIfEmpty(ResponseEntity.notFound().build())
    }

    override fun listInspections(
        taskId: UUID?,
        controllerUserId: UUID?
    ): Flux<AuditInspectionResponse> {
        return auditService.listInspections(taskId, controllerUserId)
    }
}
