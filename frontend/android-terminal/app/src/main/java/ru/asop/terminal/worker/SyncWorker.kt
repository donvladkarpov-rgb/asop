package ru.asop.terminal.worker

import android.content.Context
import android.util.Log
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.squareup.moshi.Moshi
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.flow.first
import retrofit2.Response
import ru.asop.terminal.db.SyncPreferences
import ru.asop.terminal.db.dao.PendingEventDao
import ru.asop.terminal.db.dao.SessionDao
import ru.asop.terminal.db.entity.PendingEventEntity
import ru.asop.terminal.network.SeqHeaderHolder
import ru.asop.terminal.network.SyncApi
import ru.asop.terminal.network.models.*

@HiltWorker
class SyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val pendingEventDao: PendingEventDao,
    private val sessionDao: SessionDao,
    private val syncApi: SyncApi,
    private val moshi: Moshi,
    private val syncPreferences: SyncPreferences,
    private val workScheduler: WorkScheduler,
    private val terminalProfileProvider: TerminalProfileProvider
) : CoroutineWorker(appContext, workerParams) {

    companion object {
        private const val TAG = "SyncWorker"

        /** Claim без ответа сервера старше этого срока считается упавшим (crash mid-send). */
        private const val STALE_CLAIM_MS = 10 * 60 * 1000L
    }

    /** Сервер осознанно отклонил событие (4xx) — повторять бессмысленно. */
    private class ServerRejectedException(message: String) : Exception(message)

    /**
     * Промпт 019: self-rescheduling one-shot цепочка. Интервал из профиля терминала.
     * Каждый цикл ставит следующий OneTimeWorkRequest (REPLACE) и возвращает success —
     * без Result.retry(), иначе дублируются цепочки. Работает только если есть PENDING.
     * Мгновенную отправку при появлении PENDING обеспечивает PendingEventPoller (500мс).
     */
    override suspend fun doWork(): Result {
        val params = terminalProfileProvider.params()
        return try {
            // Crash-recovery: claim без gateway_event_id старше 10 мин (процесс убит mid-send).
            pendingEventDao.reclaimStale(System.currentTimeMillis() - STALE_CLAIM_MS)
            val pending = pendingEventDao.getPending()
            if (pending.isNotEmpty()) {
                for (event in pending) {
                    // Атомарный claim: параллельный SyncWorker (poller шлёт one-shot каждые 500мс)
                    // не может отправить то же событие второй раз — иначе дубли на сервере.
                    if (pendingEventDao.claimForSend(event.id) == 0) {
                        Log.d(TAG, "Event ${event.id} already claimed by another worker, skipping")
                        continue
                    }
                    try {
                        val gatewayEventId = sendEvent(event)
                        pendingEventDao.markSending(event.id, gatewayEventId)
                        Log.d(TAG, "Sent ${event.eventType} -> eventId=$gatewayEventId")
                    } catch (e: ServerRejectedException) {
                        // 4xx (кроме 408/429): сервер отклонил событие — в FAILED, идём дальше,
                        // чтобы не блокировать очередь.
                        pendingEventDao.markFailed(event.id, e.message ?: "Server rejected")
                        Log.w(TAG, "Rejected by server ${event.eventType}: ${e.message}")
                        continue
                    } catch (e: IllegalArgumentException) {
                        // Битый payload / неизвестный тип — повтор не поможет.
                        pendingEventDao.markFailed(event.id, "Bad payload: ${e.message}")
                        Log.w(TAG, "Bad payload for ${event.eventType}: ${e.message}")
                        continue
                    } catch (e: Exception) {
                        // Сеть/таймаут/5xx/408/429 — транзиентная ошибка. НЕ увеличиваем
                        // retry_count: событие вернётся в PENDING и уйдёт на следующей попытке
                        // (в т.ч. сразу, когда появится сеть). Иначе при «Wi-Fi есть, а сервер
                        // недоступен» попытки сгорают за секунды и событие навсегда FAILED.
                        pendingEventDao.releaseClaimNoRetry(event.id)
                        Log.w(TAG, "Transient error sending ${event.eventType}: ${e.message}, will retry next cycle")
                        break
                    }
                }
            }
            Result.success()
        } catch (e: Exception) {
            Log.w(TAG, "SyncWorker error: ${e.message}")
            Result.success()
        } finally {
            workScheduler.rescheduleSync(params.syncIntervalMs)
        }
    }

    private suspend fun sendEvent(event: PendingEventEntity): String {
        SeqHeaderHolder.setSeq(event.seq)

        val payload = event.payload
        val pathId = event.pathParam
        val carrierId = syncPreferences.carrierId.first()
        val regionId = syncPreferences.regionId.first()
        val timezone = syncPreferences.timezone.first()
        return when (event.eventType) {
            EventTypes.SESSION_OPEN -> {
                syncApi.openSession(
                    deserialize<SessionOpenRequest>(payload).copy(
                        regionId = regionId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.SESSION_CLOSE -> {
                val req = if (payload.isNotEmpty()) deserialize<SessionCloseRequest>(payload)
                    else SessionCloseRequest()
                syncApi.closeSession(
                    pathId ?: "",
                    req.copy(regionId = regionId, timezone = timezone)
                ).toEventId()
            }
            EventTypes.TRANSACTION_COMPLETE -> {
                syncApi.completeTransaction(
                    deserialize<TransactionCompleteRequest>(payload).copy(
                        regionId = regionId,
                        carrierId = carrierId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.CARD_REGISTER -> {
                syncApi.registerCard(
                    deserialize<CardRegisterRequest>(payload).copy(
                        regionId = regionId,
                        carrierId = carrierId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.CARD_BLOCK -> {
                val req = if (payload.isNotEmpty()) deserialize<CardBlockRequest>(payload)
                    else CardBlockRequest(blockType = "TERMINAL")
                syncApi.blockCard(
                    pathId ?: "",
                    req.copy(regionId = regionId, carrierId = carrierId, timezone = timezone)
                ).toEventId()
            }
            EventTypes.DEBT_CREATE -> {
                syncApi.createDebt(
                    deserialize<DebtCreateRequest>(payload).copy(
                        regionId = regionId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.DEBT_RECOVER -> {
                syncApi.recoverDebt(
                    pathId ?: "",
                    DebtRecoverRequest(
                        carrierId = carrierId,
                        regionId = regionId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.FISCAL_RECEIPT -> {
                syncApi.requestFiscalReceipt(
                    deserialize<FiscalReceiptRequest>(payload).copy(
                        regionId = regionId,
                        carrierId = carrierId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.AUDIT_TASK -> {
                syncApi.createAuditTask(
                    deserialize<AuditTaskCreateRequest>(payload).copy(
                        regionId = regionId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            EventTypes.GPS_POSITION -> {
                syncApi.reportGpsPosition(
                    deserialize<GpsPositionReport>(payload).copy(
                        regionId = regionId,
                        carrierId = carrierId,
                        timezone = timezone
                    )
                ).toEventId()
            }
            else -> throw IllegalArgumentException("Unknown event type: ${event.eventType}")
        }
    }

    private inline fun <reified T> deserialize(json: String): T {
        val adapter = moshi.adapter(T::class.java)
        return adapter.fromJson(json) ?: throw IllegalArgumentException("Failed to deserialize $json")
    }

    private fun Response<AcceptedResponse>.toEventId(): String {
        if (!isSuccessful) {
            val code = code()
            val msg = "HTTP $code: ${message()}"
            // 4xx кроме 408 (timeout) и 429 (rate limit) — осознанный отказ сервера.
            if (code in 400..499 && code != 408 && code != 429) {
                throw ServerRejectedException(msg)
            }
            // 5xx / 408 / 429 — временная проблема сервера, повторяем без сжигания попыток.
            throw Exception(msg)
        }
        return body()?.eventId ?: throw Exception("Empty body")
    }
}
