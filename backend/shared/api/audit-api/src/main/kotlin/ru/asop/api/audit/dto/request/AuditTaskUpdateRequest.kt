package ru.asop.api.audit.dto.request

import java.time.Instant
import java.util.UUID

data class AuditTaskUpdateRequest(
    val taskNumber: String? = null,
    val assignedAuditServiceId: UUID? = null,
    val issuerType: String? = null,
    val organizerId: UUID? = null,
    val carrierId: UUID? = null,
    val routeId: UUID? = null,
    val pathIds: List<UUID>? = null,
    val taskStartDate: Instant? = null,
    val taskEndDate: Instant? = null,
    val status: String? = null,
    val description: String? = null
)
