package com.mcbane23.parentalcontrol.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.mcbane23.parentalcontrol.data.PairingCodes
import kotlin.math.ceil

/**
 * [text] as a QR code. Always black on white with a white edge around it, in the dark theme
 * too, because that is what scanners read best.
 */
@Composable
fun QrCode(text: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) {
        QRCodeWriter().encode(
            text,
            BarcodeFormat.QR_CODE,
            0,
            0,
            mapOf(EncodeHintType.MARGIN to 0, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M),
        )
    }
    Canvas(
        modifier
            .aspectRatio(1f)
            .clip(MaterialTheme.shapes.medium)
            .background(Color.White)
            .padding(16.dp)
            .semantics { contentDescription = "QR code for pairing" },
    ) {
        val cell = size.minDimension / matrix.width
        // Each square a hair larger than its cell, so no thin white lines show between them.
        val side = ceil(cell) + 0.5f
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) {
                    drawRect(Color.Black, topLeft = Offset(x * cell, y * cell), size = Size(side, side))
                }
            }
        }
    }
}

/**
 * Opens Google's QR scanner and hands back the pairing code in what it read. The scanner is
 * a screen of Google Play services: this app never touches the camera and needs no camera
 * permission. Closing the scanner calls neither callback.
 */
fun scanPairingCode(context: Context, onCode: (String) -> Unit, onError: (String) -> Unit) {
    val options = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
        .build()
    GmsBarcodeScanning.getClient(context, options).startScan()
        .addOnSuccessListener { barcode ->
            val code = PairingCodes.fromQr(barcode.rawValue.orEmpty())
            if (code != null) {
                onCode(code)
            } else {
                onError("That is not a pairing QR code. Scan the one on the child's phone.")
            }
        }
        .addOnFailureListener {
            // Mostly a phone that is still fetching the scanner from Google Play.
            onError("The scanner is not ready on this phone yet. Try again in a moment, or type the code.")
        }
}
