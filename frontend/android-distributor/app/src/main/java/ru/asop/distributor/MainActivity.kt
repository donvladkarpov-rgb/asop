package ru.asop.distributor

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import ru.asop.distributor.core.TopUpViewModel
import ru.asop.distributor.network.DistributorSyncApi
import ru.asop.distributor.network.models.DistributorOption
import ru.asop.distributor.network.models.RegionOption
import ru.asop.distributor.sync.ProvisionSyncManager
import ru.asop.distributor.ui.DistributorOmegaTheme
import ru.asop.distributor.ui.OmegaColors
import ru.asop.distributor.ui.components.BannerKind
import ru.asop.distributor.ui.components.OmegaButton
import ru.asop.distributor.ui.components.OmegaCard
import ru.asop.distributor.ui.components.StatusBanner
import ru.asop.distributor.ui.screen.TopUpScreen

data class SyncUi(
    val busy: Boolean = false,
    val certReady: Boolean = false,
    val distributorId: String? = null,
    val keysCount: Int = 0,
    val tariffsCount: Int = 0,
    val lastSyncAtMs: Long = 0L,
    val message: String = ""
)

class MainActivity : ComponentActivity(), NfcAdapter.ReaderCallback {

    private val graph get() = (application as DistributorApp).graph
    private lateinit var vm: TopUpViewModel
    private var nfc: NfcAdapter? = null

    var syncUi by mutableStateOf(SyncUi())
    var needsSetup by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm = TopUpViewModel(
            graph.keyProvider,
            graph.tariffProvider,
            graph.paymentClient,
            graph.fiscalizerProvider,
            graph.distributorSyncApi,
            graph.syncStore
        )
        nfc = NfcAdapter.getDefaultAdapter(this)

        setContent {
            DistributorOmegaTheme {
                if (needsSetup) {
                    DistributorSetup(
                        syncApi = graph.distributorSyncApi,
                        onConfirm = { regionId, distributorId ->
                            lifecycleScope.launch {
                                graph.syncStore.setSelectedRegionId(regionId)
                                graph.syncStore.setSelectedCardsDistributorId(distributorId)
                                needsSetup = false
                                runBootstrap()
                            }
                        }
                    )
                } else {
                    TopUpScreen(
                        vm = vm,
                        syncUi = syncUi,
                        defaultFare = graph.tariffProvider.defaultFare,
                        onSync = { runBootstrap() }
                    )
                }
            }
        }

        lifecycleScope.launch {
            needsSetup = graph.syncStore.selectedCardsDistributorId().isNullOrBlank()
            if (!needsSetup) runBootstrap()
        }
    }

    private fun runBootstrap() {
        if (syncUi.busy) return
        lifecycleScope.launch {
            syncUi = syncUi.copy(busy = true, message = "Синхронизация с сервером...")
            try {
                val res = graph.syncManager.registerAndSync()
                graph.keyProvider.refresh()
                graph.tariffProvider.refresh()
                syncUi = when (res) {
                    is ProvisionSyncManager.Result.Ok -> SyncUi(
                        busy = false,
                        certReady = graph.certManager.hasCertificate(),
                        distributorId = res.distributorTerminalId?.take(8),
                        keysCount = res.keysCount,
                        tariffsCount = res.tariffsCount,
                        lastSyncAtMs = System.currentTimeMillis(),
                        message = "OK"
                    )
                    is ProvisionSyncManager.Result.Fail -> SyncUi(
                        busy = false,
                        certReady = graph.certManager.hasCertificate(),
                        message = res.message
                    )
                }
            } catch (e: Exception) {
                syncUi = syncUi.copy(busy = false, message = "Ошибка: ${e.message ?: "неизвестная"}")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        enableReader()
    }

    override fun onPause() {
        disableReader()
        super.onPause()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
    }

    private fun enableReader() {
        val adapter = nfc ?: return
        if (!adapter.isEnabled) {
            Toast.makeText(this, "NFC выключен", Toast.LENGTH_SHORT).show()
            return
        }
        adapter.enableReaderMode(
            this,
            this,
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
            null
        )
    }

    private fun disableReader() {
        nfc?.disableReaderMode(this)
    }

    override fun onTagDiscovered(tag: Tag) {
        if (!::vm.isInitialized) return
        if (vm.state.step == TopUpViewModel.Step.PAYING || vm.state.fiscalQr != null) return
        vm.onTag(tag)
    }
}

@Composable
private fun DistributorSetup(
    syncApi: DistributorSyncApi,
    onConfirm: (regionId: String, distributorId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var regions by remember { mutableStateOf<List<RegionOption>>(emptyList()) }
    var selectedRegionId by remember { mutableStateOf<String?>(null) }
    var distributors by remember { mutableStateOf<List<DistributorOption>>(emptyList()) }
    var selectedDistributorId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        busy = true
        try {
            val r = syncApi.regions()
            if (r.isSuccessful) regions = r.body() ?: emptyList()
            else error = "Регионы: HTTP ${r.code()}"
        } catch (e: Exception) {
            error = e.message ?: "Ошибка загрузки регионов"
        }
        busy = false
    }

    LaunchedEffect(selectedRegionId) {
        distributors = emptyList()
        selectedDistributorId = null
        val region = selectedRegionId ?: return@LaunchedEffect
        busy = true
        try {
            val d = syncApi.cardsDistributors(region)
            if (d.isSuccessful) distributors = d.body() ?: emptyList()
            else error = "Дистрибьюторы: HTTP ${d.code()}"
        } catch (e: Exception) {
            error = e.message ?: "Ошибка загрузки дистрибьюторов"
        }
        busy = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(OmegaColors.Background)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Регистрация дистрибьютора", style = MaterialTheme.typography.headlineSmall, color = OmegaColors.Ink)
        Text("Выберите регион и дистрибьютора", style = MaterialTheme.typography.bodyLarge, color = OmegaColors.InkSecondary)

        if (busy) CircularProgressIndicator(modifier = Modifier.padding(4.dp), color = OmegaColors.Primary)
        if (error.isNotEmpty()) StatusBanner(text = error, kind = BannerKind.Error)

        Text("Регион", style = MaterialTheme.typography.titleMedium, color = OmegaColors.Ink)
        regions.forEach { r ->
            Row(
                Modifier.fillMaxWidth().clickable { selectedRegionId = r.id }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RadioButton(
                    selected = selectedRegionId == r.id,
                    onClick = { selectedRegionId = r.id },
                    colors = RadioButtonDefaults.colors(selectedColor = OmegaColors.Primary)
                )
                Text(r.municipalDivision, style = MaterialTheme.typography.bodyLarge, color = OmegaColors.Ink)
            }
        }

        if (selectedRegionId != null) {
            Text("Дистрибьютор", style = MaterialTheme.typography.titleMedium, color = OmegaColors.Ink)
            if (distributors.isEmpty() && !busy) {
                Text("Нет дистрибьюторов в этом регионе", color = OmegaColors.InkSecondary)
            }
            distributors.forEach { d ->
                Row(
                    Modifier.fillMaxWidth().clickable { selectedDistributorId = d.id }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedDistributorId == d.id,
                        onClick = { selectedDistributorId = d.id },
                        colors = RadioButtonDefaults.colors(selectedColor = OmegaColors.Primary)
                    )
                    Text("${d.distributorName} (ИНН ${d.inn})", style = MaterialTheme.typography.bodyLarge, color = OmegaColors.Ink)
                }
            }
        }

        OmegaButton(
            text = "Подтвердить",
            onClick = { selectedRegionId?.let { r -> selectedDistributorId?.let { d -> onConfirm(r, d) } } },
            enabled = selectedDistributorId != null && !busy
        )
    }
}
