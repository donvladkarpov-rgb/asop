package ru.asop.api.audit.dto.request

import java.util.UUID

data class AuditServiceCreateRequest(
    val serviceCode: String,
    val serviceName: String,
    val issuerType: String,
    val organizerId: UUID? = null,
    val carrierId: UUID? = null,
    val isActive: Boolean = true
)
