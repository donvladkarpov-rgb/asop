package ru.asop.api.audit.dto.response

import java.time.Instant
import java.util.UUID

data class AuditBrigadeResponse(
    val id: UUID,
    val taskId: UUID,
    val foremanUserId: UUID?,
    val brigadeStatus: String,
    val startedAt: Instant?,
    val closedAt: Instant?,
    val members: List<AuditBrigadeMemberResponse> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
    val version: Long?
)
