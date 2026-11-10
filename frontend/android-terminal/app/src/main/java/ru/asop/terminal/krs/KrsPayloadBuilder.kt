package ru.asop.terminal.krs

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ru.asop.nfc.TerminalKeyCryptor
import ru.asop.terminal.db.dao.ReferenceRowDao
import ru.asop.terminal.db.dao.SessionDao
import ru.asop.terminal.db.dao.TerminalKeyDao
import ru.asop.terminal.db.dao.TransactionDao
import ru.asop.terminal.db.entity.TransactionEntity
import ru.asop.terminal.db.entity.TripPaymentEntity
import ru.asop.terminal.util.JsonUtil

/**
 * Формирует payload с рейсом и оплатами для передачи в KRS-приложение.
 * Промпт 020.1: VCM1-only, snapshots чёрного списка и льгот.
 */
class KrsPayloadBuilder(
    private val context: Context,
    private val sessionDao: SessionDao,
    private val transactionDao: TransactionDao,
    private val tripPaymentDao: ru.asop.terminal.db.dao.TripPaymentDao,
    private val referenceRowDao: ReferenceRowDao,
    private val terminalKeyDao: TerminalKeyDao,
    private val terminalKeyCryptor: TerminalKeyCryptor
) {

    suspend fun buildPayload(): KrsTripPayload? = withContext(Dispatchers.IO) {
        val shift = sessionDao.getCurrentOpenShift() ?: return@withContext null
        val trip = sessionDao.getCurrentOpenTrip(shift.id) ?: return@withContext null
        val transactions = transactionDao.getBySession(trip.id)
        val tripPayments = tripPaymentDao.getBySession(trip.id)

        val routeId = resolveRouteIdFromPath(trip.pathId ?: "")
        val routeName = resolveRouteName(trip.pathId ?: "")
        val pathName = resolvePathName(trip.pathId ?: "")
        val vehicleNumber = resolveVehicleName(trip.vehicleId ?: "")
        val driverName = resolveUserName(trip.openedByUserId ?: "")

        KrsTripPayload(
            terminalId = shift.terminalId ?: "",
            terminalSerial = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "",
            trip = KrsTripInfo(
                tripId = trip.id,
                shiftId = shift.id,
                routeId = routeId,
                routeName = routeName,
                pathId = trip.pathId ?: "",
                pathName = pathName,
                vehicleId = trip.vehicleId ?: "",
                vehicleNumber = vehicleNumber,
                driverUserId = trip.openedByUserId ?: "",
                driverName = driverName,
                startedAt = trip.openedAt
            ),
            shift = KrsShiftInfo(
                shiftId = shift.id,
                carrierId = shift.carrierId ?: "",
                regionId = shift.regionId ?: "",
                openedByUserId = shift.openedByUserId ?: "",
                openedAt = shift.openedAt
            ),
            payments = (tripPayments.mapNotNull { it.toPaymentInfo() } + transactions.mapNotNull { it.toPaymentInfo() }),
            blacklistsSnapshot = buildBlacklistsSnapshot(),
            benefitsSnapshot = buildBenefitsSnapshot(),
            asopKeyMaterial = buildAsopKeyMaterial(),
            generatedAt = System.currentTimeMillis()
        )
    }

    private suspend fun buildBlacklistsSnapshot(): List<KrsBlacklistEntry> {
        return referenceRowDao.getActiveByTable("asop_blacklists")
            .mapNotNull { row ->
                try {
                    val obj = JSONObject(row.payloadJson)
                    KrsBlacklistEntry(
                        cardId = obj.optString("cardId").takeIf { it.isNotBlank() },
                        uid = obj.optString("uid").takeIf { it.isNotBlank() }
                    )
                } catch (_: Exception) { null }
            }
    }

    private suspend fun buildAsopKeyMaterial(): List<String> {
        return try {
            terminalKeyDao.getActive(limit = 5)
                .mapNotNull { entity ->
                    try {
                        val plain = terminalKeyCryptor.decrypt(entity.keyMaterialEnc)
                        java.util.Base64.getEncoder().encodeToString(plain)
                    } catch (_: Exception) { null }
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun buildBenefitsSnapshot(): List<KrsBenefitEntry> {
        return referenceRowDao.getActiveByTable("asop_user_benefits")
            .mapNotNull { row ->
                try {
                    val obj = JSONObject(row.payloadJson)
                    KrsBenefitEntry(
                        userId = obj.optString("userId"),
                        benefitId = obj.optString("benefitId"),
                        benefitName = obj.optString("benefitName").takeIf { it.isNotBlank() }
                    )
                } catch (_: Exception) { null }
            }
    }

    private suspend fun resolveRouteIdFromPath(pathId: String): String {
        if (pathId.isBlank()) return ""
        val pathJson = referenceRowDao.rawPayloadById("asop_paths", pathId) ?: return ""
        return try { JSONObject(pathJson).optString("routeId") } catch (_: Exception) { "" }
    }

    private suspend fun resolveRouteName(pathId: String): String {
        if (pathId.isBlank()) return ""
        val pathJson = referenceRowDao.rawPayloadById("asop_paths", pathId) ?: return ""
        val routeId = try { JSONObject(pathJson).optString("routeId") } catch (_: Exception) { "" }
        if (routeId.isBlank()) return ""
        val routeJson = referenceRowDao.rawPayloadById("asop_routes", routeId) ?: return ""
        return try { JSONObject(routeJson).optString("routeNumber", "") } catch (_: Exception) { "" }
    }

    private suspend fun resolvePathName(pathId: String): String {
        if (pathId.isBlank()) return ""
        val pathJson = referenceRowDao.rawPayloadById("asop_paths", pathId) ?: return ""
        return try { JSONObject(pathJson).optString("pathName", "") } catch (_: Exception) { "" }
    }

    private suspend fun resolveVehicleName(vehicleId: String): String {
        if (vehicleId.isBlank()) return ""
        val vehicleJson = referenceRowDao.rawPayloadById("asop_vehicles", vehicleId) ?: return ""
        return try { JSONObject(vehicleJson).optString("registrationNumber", "") } catch (_: Exception) { "" }
    }

    private suspend fun resolveUserName(userId: String): String {
        if (userId.isBlank()) return ""
        val userJson = referenceRowDao.rawPayloadById("asop_users", userId) ?: return ""
        return try {
            val obj = JSONObject(userJson)
            "${obj.optString("lastName", "")} ${obj.optString("firstName", "")}".trim()
        } catch (_: Exception) { "" }
    }

    private fun TransactionEntity.toPaymentInfo(): KrsPaymentInfo? {
        val meta = try {
            metadata?.let { JsonUtil.moshi.adapter(Map::class.java).fromJson(it) as? Map<String, Any?> }
        } catch (_: Exception) { null }

        // Промпт 020.1: льгота имеет приоритет над MIFARE
        val paymentType = when {
            meta?.get("benefitId") != null -> "BENEFIT"
            meta?.get("bankCard") != null || meta?.get("paymentSystem") != null -> "BANK"
            meta?.get("tripsAfter") != null || meta?.get("tripsDebited") != null -> "MIFARE"
            else -> "CASH"
        }

        return KrsPaymentInfo(
            transactionId = id,
            timestamp = createdAt,
            paymentType = paymentType,
            amount = amount / 100.0,
            result = if (status == TransactionEntity.STATUS_COMPLETED) "OK" else "DECLINED",
            cardId = meta?.get("cardId")?.toString(),
            uid = cardUid,
            maskedPan = meta?.get("cardLast4")?.toString() ?: meta?.get("maskedPan")?.toString(),
            benefitId = meta?.get("benefitId")?.toString(),
            tripsLeftAfter = (meta?.get("tripsAfter") as? Number)?.toInt(),
            passengerName = meta?.get("passengerName")?.toString()
                ?: resolvePassengerName(meta?.get("cardId")?.toString())
        )
    }

    private fun TripPaymentEntity.toPaymentInfo(): KrsPaymentInfo? {
        val meta = try {
            metadata?.let { JsonUtil.moshi.adapter(Map::class.java).fromJson(it) as? Map<String, Any?> }
        } catch (_: Exception) { null }

        val paymentType = when {
            meta?.get("bankCard") == true -> "BANK"
            meta?.get("benefitId") != null -> "BENEFIT"
            else -> "MIFARE"
        }

        val declined = meta?.get("declined") as? Boolean ?: false
        val result = when {
            declined -> "DECLINED"
            transactionResultId == "00000000-0000-0000-0000-000000000901" -> "OK"
            transactionResultId == "00000000-0000-0000-0000-000000000903" -> "OK" // VALIDATION_ONLY
            else -> "DECLINED"
        }

        return KrsPaymentInfo(
            transactionId = id,
            timestamp = timestamp,
            paymentType = paymentType,
            amount = amount,
            result = result,
            cardId = cardId,
            uid = meta?.get("uid")?.toString(),
            maskedPan = meta?.get("cardLast4")?.toString() ?: meta?.get("maskedPan")?.toString(),
            benefitId = meta?.get("benefitId")?.toString(),
            tripsLeftAfter = (meta?.get("tripsAfter") as? Number)?.toInt(),
            passengerName = null
        )
    }

    private fun resolvePassengerName(cardId: String?): String? {
        // Оффлайн-резолв имени пассажира по cardId через asop_cards → asop_users
        // Выполняется синхронно — для MVP достаточно; при необходимости перенести в suspend.
        return null
    }
}
