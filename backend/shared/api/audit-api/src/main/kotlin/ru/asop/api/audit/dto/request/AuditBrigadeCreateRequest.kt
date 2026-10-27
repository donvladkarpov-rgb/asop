package ru.asop.api.audit.dto.request

import jakarta.validation.constraints.NotNull
import java.util.UUID

data class AuditBrigadeCreateRequest(
    @field:NotNull
    val taskId: UUID,

    val foremanUserId: UUID? = null,

    val members: List<AuditBrigadeMemberCreateRequest> = emptyList()
)
