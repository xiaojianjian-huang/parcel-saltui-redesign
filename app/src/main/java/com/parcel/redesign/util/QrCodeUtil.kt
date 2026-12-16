package com.parcel.redesign.util

import android.graphics.Bitmap
import android.graphics.Color
import io.nayuki.qrcodegen.QrCode

/** 二维码生成（移植自原项目 QrCodeUtil） */
object QrCodeUtil {
    fun generateQrBitmap(content: String, size: Int): Bitmap? = try {
        val qr = QrCode.encodeText(content, QrCode.Ecc.MEDIUM)
        val border = 3
        val modules = qr.size + border * 2
        val scale = size / modules
        val bmp = Bitmap.createBitmap(modules * scale, modules * scale, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                if (qr.getModule(x, y)) {
                    for (dy in 0 until scale) {
                        for (dx in 0 until scale) {
                            bmp.setPixel((x + border) * scale + dx, (y + border) * scale + dy, Color.BLACK)
                        }
                    }
                }
            }
        }
        bmp
    } catch (_: Exception) { null }
}
