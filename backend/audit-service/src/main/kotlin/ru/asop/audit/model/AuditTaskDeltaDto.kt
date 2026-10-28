package ru.asop.audit.model

import org.springframework.data.relational.core.mapping.Column
import java.time.Instant
import java.util.UUID

/**
 * DTO для delta-синхронизации заданий КРС.
 * Содержит path_ids как JSON-строку для прямого маппинга в proto.
 */
data class AuditTaskDeltaDto(
    val taskId: UUID,
    val taskNumber: String,
    val issuerType: String,
    val organizerId: UUID?,
    val carrierId: UUID?,
    val assignedAuditServiceId: UUID,
    val routeId: UUID?,
    @Column("path_ids")
    val pathIds: String?, // JSON-массив UUID
    val taskStartDate: Instant,
    val taskEndDate: Instant?,
    val status: String,
    val description: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
    val deletedAt: Instant?,
    val version: Long?
)
