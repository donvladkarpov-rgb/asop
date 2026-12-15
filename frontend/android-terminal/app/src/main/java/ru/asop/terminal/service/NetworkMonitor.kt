package ru.asop.terminal.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.asop.terminal.db.SyncPreferences
import ru.asop.terminal.db.dao.PendingEventDao
import ru.asop.terminal.db.dao.SyncMetaDao
import ru.asop.terminal.worker.WorkScheduler
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Следит за появлением интернета и «догоняет» сервер после офлайна.
 *
 * Терминал работает без сети (смена, маршрут, оплаты), а когда Wi-Fi/интернет
 * появляется — NetworkMonitor запускает:
 *  1. SyncWorker (one-shot) — отправка накопленных PENDING-событий;
 *  2. инкрементальную дельту с текущего watermark (`sync_meta.lastVersion`) —
 *     свежие справочники и ключи.
 */
@Singleton
class NetworkMonitor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workScheduler: WorkScheduler,
    private val syncPreferences: SyncPreferences,
    private val syncMetaDao: SyncMetaDao,
    private val pendingEventDao: PendingEventDao
) {
    companion object {
        private const val TAG = "NetworkMonitor"
        private const val TRIGGER_THROTTLE_MS = 3_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lastTriggerAt = 0L

    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            Log.d(TAG, "Network available, triggering sync")
            triggerCatchUp()
        }

        override fun onLost(network: Network) {
            Log.d(TAG, "Network lost")
        }

        override fun onCapabilitiesChanged(
            network: Network,
            networkCapabilities: NetworkCapabilities
        ) {
            if (networkCapabilities.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET
                )
            ) {
                Log.d(TAG, "Internet capability restored, triggering sync")
                triggerCatchUp()
            }
        }
    }

    /**
     * Догоняем сервер при появлении интернета:
     *  1. реанимация FAILED → PENDING (retry_count = 0) — вся работа, накопленная
     *     за офлайн (в т.ч. «сгоревшая» по лимиту попыток), уходит на сервер;
     *  2. one-shot SyncWorker — отправка очереди;
     *  3. инкрементальная дельта с текущего watermark (`sync_meta.lastVersion`).
     */
    private fun triggerCatchUp() {
        val now = System.currentTimeMillis()
        if (now - lastTriggerAt < TRIGGER_THROTTLE_MS) return
        lastTriggerAt = now

        scope.launch {
            try {
                val revived = pendingEventDao.reviveFailed()
                if (revived > 0) {
                    Log.i(TAG, "Revived $revived FAILED events → PENDING (retry_count=0)")
                }
            } catch (e: Exception) {
                Log.w(TAG, "Revive FAILED failed: ${e.message}")
            }

            workScheduler.enqueueOneShotSync()

            try {
                val terminalId = syncPreferences.terminalId.first()
                if (terminalId.isNullOrBlank()) return@launch
                if (!syncPreferences.deltaJobsEnabled.first()) return@launch
                val lastVersion = syncMetaDao.get()?.lastVersion
                workScheduler.enqueueOneShotDelta(
                    terminalId = terminalId,
                    carrierId = syncPreferences.carrierId.first(),
                    regionId = syncPreferences.regionId.first(),
                    lastVersion = lastVersion
                )
                Log.d(TAG, "Delta catch-up enqueued, lastVersion=$lastVersion")
            } catch (e: Exception) {
                Log.w(TAG, "Catch-up enqueue failed: ${e.message}")
            }
        }
    }

    fun register() {
        try {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            connectivityManager.registerNetworkCallback(request, networkCallback)
            Log.d(TAG, "Network callback registered")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to register network callback", e)
        }
    }

    fun unregister() {
        try {
            connectivityManager.unregisterNetworkCallback(networkCallback)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to unregister network callback", e)
        }
    }
}
