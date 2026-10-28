package ru.asop.audit.repository

import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditBrigadeEntity
import java.util.UUID

@Repository
interface AuditBrigadeRepository : ReactiveCrudRepository<AuditBrigadeEntity, UUID> {
    fun findByTaskId(taskId: UUID): Flux<AuditBrigadeEntity>
    fun findByTaskIdAndDeletedAtIsNull(taskId: UUID): Mono<AuditBrigadeEntity>
    fun findByDeletedAtIsNull(): Flux<AuditBrigadeEntity>
}
