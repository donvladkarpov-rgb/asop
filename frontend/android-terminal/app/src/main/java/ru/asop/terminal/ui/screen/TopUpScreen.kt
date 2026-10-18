package ru.asop.terminal.ui.screen

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import ru.asop.terminal.R
import ru.asop.terminal.nfc.NfcReaderRefCount
import ru.asop.terminal.ui.components.NfcWavesIcon
import ru.asop.terminal.ui.components.PhoneNfcIcon
import ru.asop.terminal.ui.components.SuccessIcon
import ru.asop.terminal.ui.components.OmegaButton
import ru.asop.terminal.ui.components.OmegaCard
import ru.asop.terminal.ui.components.OmegaOutlinedButton
import ru.asop.terminal.ui.components.OmegaTextField
import ru.asop.terminal.ui.components.OmegaTopAppBar
import ru.asop.terminal.ui.components.StatusBanner
import ru.asop.terminal.ui.components.BannerKind
import ru.asop.terminal.ui.theme.OmegaColors

@Composable
fun TopUpScreen(
    onBack: () -> Unit,
    viewModel: TopUpViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val activity = remember { findTopUpActivity(context) }
    val nfcAdapter = remember { viewModel.nfcAdapter }

    DisposableEffect(nfcAdapter, activity) {
        viewModel.onScreenEnter()
        val needsNfc = state.step == TopUpViewModel.Step.AUTH ||
            state.step == TopUpViewModel.Step.TARGET_CARD ||
            state.step == TopUpViewModel.Step.AMOUNT ||
            state.step == TopUpViewModel.Step.WRITE_CARD
        var acquired = false
        if (nfcAdapter != null && activity != null && nfcAdapter.isEnabled && needsNfc) {
            nfcAdapter.enableReaderMode(
                activity,
                { tag -> viewModel.onTagDiscovered(tag) },
                NfcAdapter.FLAG_READER_NFC_A or
                    NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                    NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
                null
            )
            try {
                val intent = android.content.Intent(activity, activity.javaClass).apply {
                    addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                val pendingIntent = android.app.PendingIntent.getActivity(
                    activity, 0, intent,
                    android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                        android.app.PendingIntent.FLAG_MUTABLE
                )
                val filters = arrayOf(
                    android.content.IntentFilter(android.nfc.NfcAdapter.ACTION_TAG_DISCOVERED),
                    android.content.IntentFilter(android.nfc.NfcAdapter.ACTION_TECH_DISCOVERED)
                )
                val techLists = arrayOf(
                    arrayOf("android.nfc.tech.MifareClassic"),
                    arrayOf("android.nfc.tech.IsoDep")
                )
                nfcAdapter.enableForegroundDispatch(activity, pendingIntent, filters, techLists)
            } catch (e: Exception) {
                Log.w("TopUpScreen", "enableForegroundDispatch failed: ${e.message}")
            }
            NfcReaderRefCount.acquire()
            acquired = true
        }
        onDispose {
            viewModel.onScreenExit()
            if (acquired && nfcAdapter != null && activity != null && NfcReaderRefCount.releaseAndShouldDisable()) {
                nfcAdapter.disableReaderMode(activity)
                try { nfcAdapter.disableForegroundDispatch(activity) } catch (_: Exception) {}
            }
        }
    }

    Scaffold(
        topBar = { OmegaTopAppBar(title = "Пополнить карту", onBackClick = onBack) },
        containerColor = OmegaColors.Background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(OmegaColors.Background)
                .padding(padding)
                .padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(4.dp))

            if (state.step == TopUpViewModel.Step.AUTH || state.step == TopUpViewModel.Step.TARGET_CARD) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (state.step == TopUpViewModel.Step.AUTH) {
                        PhoneNfcIcon(size = 160)
                    } else {
                        NfcWavesIcon(size = 160)
                    }
                    Spacer(Modifier.height(20.dp))
                    Text(
                        if (state.step == TopUpViewModel.Step.AUTH)
                            "Поднесите карту дистрибьютора или администратора"
                        else
                            "Поднесите карту для пополнения",
                        style = MaterialTheme.typography.headlineSmall,
                        color = OmegaColors.Ink,
                        textAlign = TextAlign.Center
                    )
                    state.error?.let { err ->
                        Spacer(Modifier.height(12.dp))
                        StatusBanner(text = err, kind = BannerKind.Error)
                    }
                }
            } else if (state.step == TopUpViewModel.Step.AMOUNT) {
                OmegaCard {
                    Column {
                        Text(
                            "Текущий остаток: ${state.targetTripsLeft} поездок",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = OmegaColors.Ink
                        )
                        Spacer(Modifier.height(12.dp))
                        OmegaTextField(
                            value = state.entered,
                            onValueChange = viewModel::onAmountChanged,
                            label = "Количество поездок",
                            singleLine = true
                        )
                        Spacer(Modifier.height(12.dp))
                        OmegaButton(
                            text = "Продолжить",
                            onClick = viewModel::onTopUp,
                            enabled = state.entered.isNotEmpty()
                        )
                        state.error?.let { err ->
                            Spacer(Modifier.height(10.dp))
                            StatusBanner(text = err, kind = BannerKind.Error)
                        }
                    }
                }
            } else if (state.step == TopUpViewModel.Step.WRITE_CARD) {
                OmegaCard {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(100.dp)
                                .background(OmegaColors.WarningBg, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(color = OmegaColors.Warning, modifier = Modifier.size(48.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            "Приложите ту же карту для записи",
                            style = MaterialTheme.typography.headlineSmall,
                            color = OmegaColors.Ink,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Будет добавлено: ${state.topUpAmount} поездок (остаток ${state.targetTripsLeft} → ${state.targetTripsLeft + state.topUpAmount})",
                            style = MaterialTheme.typography.bodyLarge,
                            color = OmegaColors.InkSecondary,
                            textAlign = TextAlign.Center
                        )
                        state.error?.let { err ->
                            Spacer(Modifier.height(10.dp))
                            StatusBanner(text = err, kind = BannerKind.Error)
                        }
                    }
                }
            } else if (state.step == TopUpViewModel.Step.DONE) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    SuccessIcon(size = 140)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        state.message,
                        style = MaterialTheme.typography.headlineSmall,
                        color = OmegaColors.Ink,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    OmegaButton(text = "Пополнить ещё одну карту", onClick = viewModel::reset)
                }
            } else if (state.step == TopUpViewModel.Step.ERROR) {
                state.error?.let { err ->
                    StatusBanner(text = err, kind = BannerKind.Error)
                }
                OmegaOutlinedButton(text = "Сбросить", onClick = viewModel::reset)
            }

            Spacer(Modifier.height(16.dp))
        }
    }
}

private fun findTopUpActivity(ctx: Context): Activity? {
    var c: Context? = ctx
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
