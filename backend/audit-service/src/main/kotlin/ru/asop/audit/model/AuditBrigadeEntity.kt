package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.util.UUID

@Table("ASOP_AUDIT_BRIGADES")
data class AuditBrigadeEntity(
    @Id
    val brigadeId: UUID,
    val taskId: UUID,
    val foremanUserId: UUID? = null,
    val brigadeStatus: String = "FORMING",
    val startedAt: Instant? = null,
    val closedAt: Instant? = null,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    val deletedAt: Instant? = null,
    val version: Long? = null
)
