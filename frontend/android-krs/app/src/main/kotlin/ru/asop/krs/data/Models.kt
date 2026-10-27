package ru.asop.krs.data

import java.util.UUID

data class TripPayload(
    val terminalId: String,
    val terminalSerial: String,
    val trip: TripInfo,
    val shift: ShiftInfo,
    val payments: List<PaymentInfo>,
    val blacklistsSnapshot: List<KrsBlacklistEntry> = emptyList(),
    val benefitsSnapshot: List<KrsBenefitEntry> = emptyList(),
    val asopKeyMaterial: List<String> = emptyList(), // base64 ASOP-ключей от терминала
    val generatedAt: Long
)

data class TripInfo(
    val tripId: String,
    val shiftId: String,
    val routeId: String,
    val routeName: String,
    val pathId: String,
    val pathName: String,
    val vehicleId: String,
    val vehicleNumber: String,
    val driverUserId: String,
    val driverName: String,
    val startedAt: Long
)

data class ShiftInfo(
    val shiftId: String,
    val carrierId: String,
    val regionId: String,
    val openedByUserId: String,
    val openedAt: Long
)

data class PaymentInfo(
    val transactionId: String,
    val timestamp: Long,
    val paymentType: String,
    val amount: Double,
    val result: String,
    val cardId: String?,
    val uid: String?,
    val maskedPan: String?,
    val benefitId: String?,
    val tripsLeftAfter: Int?,
    val passengerName: String?
)

data class KrsBlacklistEntry(
    val cardId: String?,
    val uid: String?
)

data class KrsBenefitEntry(
    val userId: String,
    val benefitId: String,
    val benefitName: String?
)

data class Vcm1CardData(
    val cardId: String,
    val entityUuid: String?, // null для PASSENGER_ANONYMOUS
    val tripsLeft: Int,
    val bitmask: Int
)

data class ControllerIdentity(
    val userId: String,
    val cardId: String,
    // TODO(prod): заменить на подпись российской карты Микрон
    val devHmacKey: ByteArray = "krs-dev-sign-key".toByteArray()
)

data class AuditTask(
    val id: UUID,
    val taskNumber: String,
    val status: String,
    val routeId: UUID?,
    val pathIds: List<UUID>?,
    val description: String?
)

data class PassengerCheck(
    val id: String = UUID.randomUUID().toString(),
    val taskId: String,
    val tripId: String,
    val cardId: String?,
    val uid: String?,
    val maskedPan: String?,
    val paymentType: String,
    val result: String, // OK | NO_PAYMENT | BLACKLIST | BENEFIT_EXPIRED | UNKNOWN
    val amount: Double?,
    val benefitId: String?,
    val checkedAt: Long = System.currentTimeMillis(),
    val latitude: Double?,
    val longitude: Double?,
    val synced: Boolean = false
)
