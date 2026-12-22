package com.vpnautoinstall.app.ui.qr

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.vpnautoinstall.core.profile.ProfileGenerator

internal fun qrCodeBitmap(uri: String): ImageBitmap {
    require(ProfileGenerator.fitsQr(uri))
    // Native matrix size, default four-module quiet zone and level L (2953 ASCII bytes).
    val matrix = QRCodeWriter().encode(uri, BarcodeFormat.QR_CODE, 0, 0)
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
