package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.time.Instant
import java.util.UUID

@Table("ASOP_AUDIT_TASK_PATHS")
data class AuditTaskPathEntity(
    @Id
    val taskPathId: UUID,
    val taskId: UUID,
    val pathId: UUID,
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now()
)
