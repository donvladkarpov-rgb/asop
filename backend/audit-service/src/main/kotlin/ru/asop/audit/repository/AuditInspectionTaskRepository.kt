package ru.asop.audit.repository

import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditInspectionTaskEntity
import java.util.UUID

@Repository
interface AuditInspectionTaskRepository : ReactiveCrudRepository<AuditInspectionTaskEntity, UUID> {
    fun findByInspectionId(inspectionId: UUID): Flux<AuditInspectionTaskEntity>
    fun findByTaskId(taskId: UUID): Flux<AuditInspectionTaskEntity>
    fun deleteByInspectionId(inspectionId: UUID): Mono<Long>
}
