package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Table("ASOP_AUDIT_INSPECTIONS")
data class AuditInspectionEntity(
    @Id
    val inspectionId: UUID,
    val taskId: UUID,
    val brigadeId: UUID,
    val controllerUserId: UUID,
    val controllerSessionId: UUID? = null,
    val pathId: UUID? = null,
    val inspectionStart: Instant = Instant.now(),
    val inspectionEnd: Instant? = null,
    val duration: java.time.Duration? = null,
    val pathName: String? = null,
    val passengersChecked: Int = 0,
    val passengersPaid: Int = 0,
    val passengersCompensated: Int = 0,
    val passengersUnpaid: Int = 0,
    val finesCount: Int = 0,
    val totalAmount: BigDecimal? = null,
    val status: String = "DRAFT",
    val createdAt: Instant = Instant.now(),
    val updatedAt: Instant = Instant.now()
)
