package ru.asop.krs

import android.Manifest
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import ru.asop.krs.ui.KrsNavHost
import ru.asop.krs.ui.theme.AsopKrsTheme

class MainActivity : ComponentActivity() {

    private var nfcAdapter: NfcAdapter? = null
    private lateinit var btPermissionLauncher: ActivityResultLauncher<Array<String>>
    private var btPermissionCallback: ((Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)

        btPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { results ->
            val granted = results.values.all { it }
            btPermissionCallback?.invoke(granted)
            btPermissionCallback = null
        }

        setContent {
            AsopKrsTheme {
                KrsNavHost(activity = this)
            }
        }
    }

    fun requestBluetoothPermission(onResult: (Boolean) -> Unit) {
        val permissions = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            else ->
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        btPermissionCallback = onResult
        btPermissionLauncher.launch(permissions)
    }

    fun enableNfcReaderMode(callback: (Tag) -> Unit) {
        val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        if (nfcAdapter == null) {
            Log.w("MainActivity", "NFC adapter not available")
            return
        }
        Log.d("MainActivity", "enableNfcReaderMode flags=$flags")
        nfcAdapter?.enableReaderMode(this, NfcAdapter.ReaderCallback { tag ->
            Log.d("MainActivity", "NFC tag discovered: ${tag.id.joinToString("") { "%02X".format(it) }}")
            callback(tag)
        }, flags, null)
    }

    fun disableNfcReaderMode() {
        Log.d("MainActivity", "disableNfcReaderMode")
        nfcAdapter?.disableReaderMode(this)
    }
}
