package ru.asop.audit.repository

import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditInspectionDetailEntity
import java.util.UUID

@Repository
interface AuditInspectionDetailRepository : ReactiveCrudRepository<AuditInspectionDetailEntity, UUID> {
    fun findByInspectionId(inspectionId: UUID): Flux<AuditInspectionDetailEntity>
    fun deleteByInspectionId(inspectionId: UUID): Mono<Long>
}
