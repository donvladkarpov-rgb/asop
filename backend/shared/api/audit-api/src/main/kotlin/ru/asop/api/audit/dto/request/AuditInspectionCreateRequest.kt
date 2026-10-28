package ru.asop.api.audit.dto.request

import jakarta.validation.constraints.NotNull
import java.math.BigDecimal
import java.util.UUID

data class AuditInspectionCreateRequest(
    @field:NotNull
    val taskIds: List<UUID>,

    @field:NotNull
    val controllerUserId: UUID,

    val pathId: UUID? = null,
    val pathName: String? = null,

    val passengersChecked: Int = 0,
    val passengersPaid: Int = 0,
    val passengersCompensated: Int = 0,
    val passengersUnpaid: Int = 0,
    val finesCount: Int = 0,

    val totalAmount: BigDecimal? = null,

    val details: List<AuditPassengerCheckDetail> = emptyList()
)

data class AuditPassengerCheckDetail(
    val cardId: UUID? = null,
    val uid: String? = null,
    val maskedPan: String? = null,
    val paymentType: String? = null,    // MIFARE | BANK | CASH | BENEFIT
    val result: String,                 // OK | NO_PAYMENT | BLACKLIST | BENEFIT_EXPIRED | UNKNOWN
    val amount: BigDecimal? = null,
    val benefitId: UUID? = null,
    val checkedAt: Long? = null,        // epoch millis
    val latitude: Double? = null,
    val longitude: Double? = null
)
