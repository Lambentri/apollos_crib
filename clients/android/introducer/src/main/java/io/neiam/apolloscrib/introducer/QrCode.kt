package io.neiam.apolloscrib.introducer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlin.math.floor

/** [text] as a QR, one cell per module, quiet zone included. */
fun qrMatrix(text: String): BitMatrix = QRCodeWriter().encode(
    text, BarcodeFormat.QR_CODE, 0, 0,
    mapOf(
        EncodeHintType.CHARACTER_SET to "UTF-8",
        // Low, for bigger modules: this is a clean screen, not a sticker.
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
        EncodeHintType.MARGIN to 4
    )
)

/** Black on white whatever the theme: a camera reads contrast, not a palette. */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    Canvas(
        modifier.aspectRatio(1f).background(Color.White)
            .semantics { contentDescription = description }
    ) {
        // Whole pixels, so no hairlines show between the modules.
        val cell = floor(size.minDimension / matrix.width).coerceAtLeast(1f)
        val origin = floor((size.minDimension - cell * matrix.width) / 2)
        for (y in 0 until matrix.height) for (x in 0 until matrix.width) {
            if (matrix[x, y]) {
                drawRect(
                    Color.Black,
                    Offset(origin + x * cell, origin + y * cell),
                    Size(cell, cell)
                )
            }
        }
    }
}
