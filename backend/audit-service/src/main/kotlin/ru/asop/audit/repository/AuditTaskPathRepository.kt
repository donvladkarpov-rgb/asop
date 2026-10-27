package ru.asop.audit.repository

import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditTaskPathEntity
import java.util.UUID

@Repository
interface AuditTaskPathRepository : ReactiveCrudRepository<AuditTaskPathEntity, UUID> {
    fun findByTaskId(taskId: UUID): Flux<AuditTaskPathEntity>
    fun deleteByTaskId(taskId: UUID): Mono<Long>
}
