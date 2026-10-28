package ru.asop.api.audit.dto.response

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class AuditInspectionResponse(
    val id: UUID,
    val brigadeId: UUID,
    val taskIds: List<UUID>,
    val controllerUserId: UUID,
    val pathId: UUID?,
    val pathName: String?,
    val inspectionStart: Instant,
    val inspectionEnd: Instant?,
    val passengersChecked: Int,
    val passengersPaid: Int,
    val passengersCompensated: Int,
    val passengersUnpaid: Int,
    val finesCount: Int,
    val totalAmount: BigDecimal?,
    val status: String,
    val details: List<AuditInspectionDetailResponse> = emptyList(),
    val createdAt: Instant,
    val updatedAt: Instant
)
