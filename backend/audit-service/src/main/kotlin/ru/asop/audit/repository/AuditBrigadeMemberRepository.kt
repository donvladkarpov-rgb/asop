package ru.asop.audit.repository

import org.springframework.data.repository.reactive.ReactiveCrudRepository
import org.springframework.stereotype.Repository
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import ru.asop.audit.model.AuditBrigadeMemberEntity
import java.util.UUID

@Repository
interface AuditBrigadeMemberRepository : ReactiveCrudRepository<AuditBrigadeMemberEntity, UUID> {
    fun findByBrigadeId(brigadeId: UUID): Flux<AuditBrigadeMemberEntity>
    fun findByBrigadeIdAndDeletedAtIsNull(brigadeId: UUID): Flux<AuditBrigadeMemberEntity>
    fun findByBrigadeIdAndUserIdAndDeletedAtIsNull(brigadeId: UUID, userId: UUID): Mono<AuditBrigadeMemberEntity>
}
