package ru.asop.terminal.krs

data class KrsAuthRequest(
    val taskId: String,
    val controllerUserId: String,
    val controllerCardId: String,
    val controllerRole: String,
    val signature: String, // HMAC-SHA256 (dev) для VCM1-карт; TODO(prod): заменить на подпись карты Микрон
    val timestamp: Long
)

data class KrsTripPayload(
    val terminalId: String,
    val terminalSerial: String,
    val trip: KrsTripInfo,
    val shift: KrsShiftInfo,
    val payments: List<KrsPaymentInfo>,
    val blacklistsSnapshot: List<KrsBlacklistEntry>,
    val benefitsSnapshot: List<KrsBenefitEntry>,
    val asopKeyMaterial: List<String> = emptyList(), // base64 24-байтных 3K3DES-ключей (KeyA = [0..5])
    val generatedAt: Long
)

data class KrsTripInfo(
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

data class KrsShiftInfo(
    val shiftId: String,
    val carrierId: String,
    val regionId: String,
    val openedByUserId: String,
    val openedAt: Long
)

data class KrsPaymentInfo(
    val transactionId: String,
    val timestamp: Long,
    val paymentType: String,    // MIFARE | BANK | CASH | BENEFIT
    val amount: Double,
    val result: String,         // OK | DECLINED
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
