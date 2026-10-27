package ru.asop.krs

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import ru.asop.krs.ui.KrsNavHost
import ru.asop.krs.ui.theme.AsopKrsTheme

class MainActivity : ComponentActivity() {

    private var nfcAdapter: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        setContent {
            AsopKrsTheme {
                KrsNavHost(activity = this)
            }
        }
    }

    fun enableNfcReaderMode(callback: (Tag) -> Unit) {
        val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        nfcAdapter?.enableReaderMode(this, NfcAdapter.ReaderCallback { tag ->
            callback(tag)
        }, flags, null)
    }

    fun disableNfcReaderMode() {
        nfcAdapter?.disableReaderMode(this)
    }
}
