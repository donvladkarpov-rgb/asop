package ru.asop.api.audit.dto.request

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import java.util.UUID

data class AuditTaskCreateRequest(
    @field:NotBlank
    val taskNumber: String,

    @field:NotNull
    val assignedAuditServiceId: UUID,

    val issuerType: String = "CARRIER",

    val organizerId: UUID? = null,

    val carrierId: UUID? = null,

    val routeId: UUID? = null,

    val pathIds: List<UUID>? = null,

    val taskStartDate: java.time.Instant? = null,

    val taskEndDate: java.time.Instant? = null,

    val status: String? = null,           // DRAFT | ASSIGNED | OPEN | IN_PROGRESS | CLOSED | CANCELLED

    val description: String? = null,

    val timezone: String? = null
)
