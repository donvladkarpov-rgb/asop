package ru.asop.krs.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.asop.krs.db.AppDatabase
import ru.asop.krs.db.CheckEntity
import ru.asop.krs.db.TripSnapshotEntity
import ru.asop.krs.network.InspectionRequest
import ru.asop.krs.network.NetworkProvider
import ru.asop.krs.network.PassengerCheckDetail
import java.util.UUID

class Repository(context: Context) {

    private val db = AppDatabase.get(context)
    private val api = NetworkProvider.api(context)
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val tripAdapter = moshi.adapter(TripPayload::class.java)
    private val prefs = getEncryptedPrefs(context)

    companion object {
        private const val PREFS_FILE = "krs_identity"
        private const val KEY_CONTROLLER_USER_ID = "controller_user_id"
        private const val KEY_CONTROLLER_CARD_ID = "controller_card_id"
        private const val CHUNK_SIZE = 50
    }

    fun saveControllerIdentity(identity: ControllerIdentity) {
        prefs.edit()
            .putString(KEY_CONTROLLER_USER_ID, identity.userId)
            .putString(KEY_CONTROLLER_CARD_ID, identity.cardId)
            .apply()
    }

    fun clearControllerIdentity() {
        prefs.edit()
            .remove(KEY_CONTROLLER_USER_ID)
            .remove(KEY_CONTROLLER_CARD_ID)
            .apply()
    }

    fun getControllerIdentity(): ControllerIdentity? {
        val userId = prefs.getString(KEY_CONTROLLER_USER_ID, null) ?: return null
        val cardId = prefs.getString(KEY_CONTROLLER_CARD_ID, null) ?: return null
        return ControllerIdentity(userId = userId, cardId = cardId)
    }

    suspend fun saveTripSnapshot(payload: TripPayload) {
        val json = tripAdapter.toJson(payload)
        db.tripSnapshotDao().insert(TripSnapshotEntity(payload.trip.tripId, json, System.currentTimeMillis()))
    }

    suspend fun getTripSnapshot(tripId: String): TripPayload? {
        val entity = db.tripSnapshotDao().get(tripId) ?: return null
        return tripAdapter.fromJson(entity.payloadJson)
    }

    suspend fun saveCheck(check: PassengerCheck) {
        db.checkDao().insert(
            CheckEntity(
                id = check.id,
                taskId = check.taskId,
                tripId = check.tripId,
                cardId = check.cardId,
                uid = check.uid,
                maskedPan = check.maskedPan,
                paymentType = check.paymentType,
                result = check.result,
                amount = check.amount,
                benefitId = check.benefitId,
                checkedAt = check.checkedAt,
                latitude = check.latitude,
                longitude = check.longitude,
                synced = check.synced
            )
        )
    }

    suspend fun syncChecks(controllerUserId: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val pending = db.checkDao().getPending()
            var uploaded = 0
            pending.groupBy { it.taskId }
                .flatMap { (_, checks) -> checks.chunked(CHUNK_SIZE) }
                .forEach { chunk ->
                    val request = buildInspectionRequest(chunk, controllerUserId)
                    val response = api.uploadInspection(request)
                    if (response.isSuccessful) {
                        chunk.forEach { db.checkDao().markSynced(it.id) }
                        uploaded += chunk.size
                    } else {
                        throw IllegalStateException("Upload failed: ${response.code()}")
                    }
                }
            uploaded
        }
    }

    private fun buildInspectionRequest(chunk: List<CheckEntity>, controllerUserId: String): InspectionRequest {
        val taskId = chunk.firstOrNull()?.taskId
            ?: throw IllegalStateException("Empty chunk")
        val details = chunk.map { entity ->
            PassengerCheckDetail(
                cardId = entity.cardId?.let { UUID.fromString(it) },
                uid = entity.uid,
                maskedPan = entity.maskedPan,
                paymentType = entity.paymentType,
                result = entity.result,
                amount = entity.amount,
                benefitId = entity.benefitId?.let { UUID.fromString(it) },
                checkedAt = entity.checkedAt,
                latitude = entity.latitude,
                longitude = entity.longitude
            )
        }
        return InspectionRequest(
            taskIds = listOf(UUID.fromString(taskId)),
            controllerUserId = UUID.fromString(controllerUserId),
            pathId = null,
            pathName = null,
            passengersChecked = details.size,
            passengersPaid = details.count { it.result == "OK" },
            passengersCompensated = 0,
            passengersUnpaid = details.count { it.result == "NO_PAYMENT" },
            finesCount = 0,
            totalAmount = details.mapNotNull { it.amount }.sum(),
            details = details
        )
    }

    suspend fun loadTasks(): Result<List<AuditTask>> = withContext(Dispatchers.IO) {
        runCatching {
            val response = api.listMyTasks(status = "OPEN")
            if (response.isSuccessful) {
                response.body() ?: emptyList()
            } else {
                emptyList()
            }
        }
    }

    private fun getEncryptedPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                PREFS_FILE,
                masterKeyAlias,
                context.applicationContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            // Fallback для эмуляторов/устройств без KeyStore
            context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
    }
}
