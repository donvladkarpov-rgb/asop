package ru.asop.api.audit.dto.response

import java.time.Instant
import java.util.UUID

data class AuditBrigadeMemberResponse(
    val id: UUID,
    val brigadeId: UUID,
    val userId: UUID,
    val role: String,
    val deviceSerial: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
    val version: Long?
)
