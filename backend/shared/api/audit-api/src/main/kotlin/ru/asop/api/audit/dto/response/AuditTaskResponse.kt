package ru.asop.api.audit.dto.response

import java.time.Instant
import java.util.UUID

data class AuditTaskResponse(
    val id: UUID,
    val taskNumber: String,
    val issuerType: String,
    val organizerId: UUID?,
    val carrierId: UUID?,
    val assignedAuditServiceId: UUID,
    val routeId: UUID?,
    val pathIds: List<UUID>?,
    val taskStartDate: Instant,
    val taskEndDate: Instant?,
    val status: String,
    val description: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
    val version: Long?
)
