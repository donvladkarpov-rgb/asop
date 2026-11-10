package ru.asop.api.audit.controller

import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.api.audit.dto.request.AuditBrigadeCreateRequest
import ru.asop.api.audit.dto.request.AuditInspectionCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskCreateRequest
import ru.asop.api.audit.dto.request.AuditTaskUpdateRequest
import ru.asop.api.audit.dto.response.AuditBrigadeResponse
import ru.asop.api.audit.dto.response.AuditInspectionResponse
import ru.asop.api.audit.dto.response.AuditTaskResponse
import java.security.Principal
import java.util.UUID

@RequestMapping("/api/v1/audit")
interface AuditApi {

    @PostMapping("/tasks")
    fun createTask(
        @Valid @RequestBody request: AuditTaskCreateRequest,
        principal: Mono<Principal>
    ): Mono<ResponseEntity<AuditTaskResponse>>

    @GetMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}")
    fun getTask(
        @PathVariable id: UUID
    ): Mono<ResponseEntity<AuditTaskResponse>>

    @GetMapping("/tasks")
    fun listTasks(
        @RequestParam(required = false) assignedAuditServiceId: UUID?,
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) regionId: UUID?,
        @RequestParam(required = false) carrierId: UUID?
    ): Flux<AuditTaskResponse>

    @PutMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}")
    fun updateTask(
        @PathVariable id: UUID,
        @Valid @RequestBody request: AuditTaskUpdateRequest
    ): Mono<ResponseEntity<AuditTaskResponse>>

    @PutMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}/assign")
    fun assignTask(@PathVariable id: UUID): Mono<ResponseEntity<AuditTaskResponse>>

    @PutMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}/open")
    fun openTask(@PathVariable id: UUID): Mono<ResponseEntity<AuditTaskResponse>>

    @PutMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}/close")
    fun closeTask(@PathVariable id: UUID): Mono<ResponseEntity<AuditTaskResponse>>

    @DeleteMapping("/tasks/{id:^[0-9a-fA-F-]{36}$}")
    fun deleteTask(@PathVariable id: UUID): Mono<ResponseEntity<Void>>

    @PostMapping("/brigades")
    fun createBrigade(
        @Valid @RequestBody request: AuditBrigadeCreateRequest
    ): Mono<ResponseEntity<AuditBrigadeResponse>>

    @GetMapping("/brigades")
    fun listBrigades(
        @RequestParam(required = false) taskId: UUID?
    ): Flux<AuditBrigadeResponse>

    @GetMapping("/brigades/{id:^[0-9a-fA-F-]{36}$}")
    fun getBrigade(@PathVariable id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>>

    @GetMapping("/tasks/{taskId:^[0-9a-fA-F-]{36}$}/brigade")
    fun getBrigadeByTask(@PathVariable taskId: UUID): Mono<ResponseEntity<AuditBrigadeResponse>>

    @PutMapping("/brigades/{id:^[0-9a-fA-F-]{36}$}/activate")
    fun activateBrigade(@PathVariable id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>>

    @PutMapping("/brigades/{id:^[0-9a-fA-F-]{36}$}/close")
    fun closeBrigade(@PathVariable id: UUID): Mono<ResponseEntity<AuditBrigadeResponse>>

    @PostMapping("/inspections")
    fun createInspection(
        @Valid @RequestBody request: AuditInspectionCreateRequest
    ): Mono<ResponseEntity<AuditInspectionResponse>>

    @GetMapping("/inspections/{id:^[0-9a-fA-F-]{36}$}")
    fun getInspection(@PathVariable id: UUID): Mono<ResponseEntity<AuditInspectionResponse>>

    @GetMapping("/inspections")
    fun listInspections(
        @RequestParam(required = false) taskId: UUID?,
        @RequestParam(required = false) controllerUserId: UUID?
    ): Flux<AuditInspectionResponse>
}
