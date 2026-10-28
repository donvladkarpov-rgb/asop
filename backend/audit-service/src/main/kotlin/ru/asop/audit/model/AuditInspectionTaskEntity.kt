package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.util.UUID

@Table("ASOP_AUDIT_INSPECTION_TASKS")
data class AuditInspectionTaskEntity(
    @Id
    val inspectionTaskId: UUID,
    val inspectionId: UUID,
    val taskId: UUID
)
