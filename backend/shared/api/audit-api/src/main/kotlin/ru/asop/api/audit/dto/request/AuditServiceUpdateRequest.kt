package ru.asop.api.audit.dto.request

import java.util.UUID

data class AuditServiceUpdateRequest(
    val serviceCode: String? = null,
    val serviceName: String? = null,
    val issuerType: String? = null,
    val organizerId: UUID? = null,
    val carrierId: UUID? = null,
    val isActive: Boolean? = null
)
