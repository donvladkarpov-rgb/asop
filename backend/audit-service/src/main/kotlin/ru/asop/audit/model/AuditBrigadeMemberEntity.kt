package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.util.UUID

@Table("ASOP_AUDIT_BRIGADE_MEMBERS")
data class AuditBrigadeMemberEntity(
    @Id
    val memberId: UUID,
    val brigadeId: UUID,
    val userId: UUID,
    val role: String = "CONTROLLER",    // FOREMAN | CONTROLLER
    val deviceSerial: String? = null,   // ANDROID_ID
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now(),
    val deletedAt: Instant? = null,
    val version: Long? = null
)
