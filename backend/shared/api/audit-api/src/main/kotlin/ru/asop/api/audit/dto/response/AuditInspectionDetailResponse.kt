package ru.asop.api.audit.dto.response

import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

data class AuditInspectionDetailResponse(
    val id: UUID,
    val inspectionId: UUID,
    val cardId: UUID?,
    val uid: String?,
    val maskedPan: String?,
    val paymentType: String,
    val result: String,
    val amount: BigDecimal?,
    val benefitId: UUID?,
    val checkedAt: Instant,
    val latitude: Double?,
    val longitude: Double?
)
