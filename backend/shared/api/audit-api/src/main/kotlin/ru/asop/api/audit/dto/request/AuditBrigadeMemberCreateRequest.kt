package ru.asop.api.audit.dto.request

import jakarta.validation.constraints.NotNull
import java.util.UUID

data class AuditBrigadeMemberCreateRequest(
    @field:NotNull
    val userId: UUID,

    val role: String = "CONTROLLER",     // FOREMAN | CONTROLLER

    val deviceSerial: String? = null     // ANDROID_ID
)
