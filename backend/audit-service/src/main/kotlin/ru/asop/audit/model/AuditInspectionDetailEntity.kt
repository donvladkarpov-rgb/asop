package ru.asop.audit.model

import org.springframework.data.annotation.Id
import org.springframework.data.relational.core.mapping.Table
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Table("ASOP_AUDIT_INSPECTION_DETAILS")
data class AuditInspectionDetailEntity(
    @Id
    val detailId: UUID,
    val inspectionId: UUID,
    val cardId: UUID? = null,
    val uid: String? = null,
    val maskedPan: String? = null,
    val paymentType: String,
    val result: String,
    val amount: BigDecimal? = null,
    val benefitId: UUID? = null,
    val checkedAt: Instant = Instant.now(),
    val latitude: Double? = null,
    val longitude: Double? = null
)
