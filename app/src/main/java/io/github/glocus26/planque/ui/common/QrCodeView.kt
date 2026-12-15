package io.github.glocus26.planque.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import io.github.glocus26.planque.R

class QrCodeView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val paint = Paint().apply { color = context.getColor(R.color.night) }
    private var matrix: BitMatrix? = null

    var content: String? = null
        set(value) {
            if (field == value) return
            field = value
            matrix = value?.let { QRCodeWriter().encode(it, BarcodeFormat.QR_CODE, 0, 0) }
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val modules = matrix ?: return
        // Taille entière par case : pas de liseré entre deux cases voisines.
        val cell = minOf(width, height) / modules.width
        val left = (width - cell * modules.width) / 2
        val top = (height - cell * modules.height) / 2
        for (y in 0 until modules.height) {
            for (x in 0 until modules.width) {
                if (!modules[x, y]) continue
                val cellLeft = (left + x * cell).toFloat()
                val cellTop = (top + y * cell).toFloat()
                canvas.drawRect(cellLeft, cellTop, cellLeft + cell, cellTop + cell, paint)
            }
        }
    }
}
