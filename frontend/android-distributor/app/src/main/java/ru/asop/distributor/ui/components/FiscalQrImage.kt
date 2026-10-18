package ru.asop.distributor.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import ru.asop.distributor.ui.OmegaColors

@Composable
fun FiscalQrImage(url: String, modifier: Modifier = Modifier) {
    val bitmap = remember(url) {
        runCatching {
            val matrix = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 512, 512)
            val bmp = android.graphics.Bitmap.createBitmap(
                matrix.width,
                matrix.height,
                android.graphics.Bitmap.Config.ARGB_8888
            )
            val black = android.graphics.Color.BLACK
            val white = android.graphics.Color.WHITE
            for (x in 0 until matrix.width) {
                for (y in 0 until matrix.height) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) black else white)
                }
            }
            bmp
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "QR фискального чека",
            modifier = modifier.size(220.dp)
        )
    } else {
        Text(
            text = url,
            style = MaterialTheme.typography.bodySmall,
            color = OmegaColors.Error,
            textAlign = TextAlign.Center,
            modifier = modifier
        )
    }
}
