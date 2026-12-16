package com.example.pngtuber

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.PI
import kotlin.math.sin

/**
 * Desenha o PNG com fundo 100% transparente e faz o "pulinho".
 * A view tem uma folga no topo (jumpPx) para o pulo não ser cortado pela janela.
 */
class AvatarView(context: Context, private val sizePx: Int, val jumpPx: Int) : View(context) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sizePx * 0.11f
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f, 0f, 0f, Color.BLACK)
    }
    private var bitmap: Bitmap? = null
    private var label: String? = null
    private var offset = 0f // 0..1 do pulo

    private var anim: ValueAnimator? = null

    fun setBitmap(b: Bitmap?) {
        bitmap = b
        invalidate()
    }

    fun setLabel(text: String?) {
        label = text
        invalidate()
    }

    /** Dá um pulinho. Se já estiver pulando, reinicia. */
    fun bounce() {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 260
            interpolator = DecelerateInterpolator(0.6f)
            addUpdateListener {
                offset = sin(PI * (it.animatedValue as Float)).toFloat()
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(sizePx, sizePx + jumpPx)
    }

    override fun onDraw(canvas: Canvas) {
        val b = bitmap ?: return
        // Cabe o PNG dentro do quadrado sizePx mantendo a proporção.
        val scale = minOf(sizePx.toFloat() / b.width, sizePx.toFloat() / b.height)
        val w = b.width * scale
        val h = b.height * scale
        val left = (sizePx - w) / 2f
        val bottom = (jumpPx + sizePx).toFloat() - offset * jumpPx
        val dst = RectF(left, bottom - h, left + w, bottom)
        canvas.drawBitmap(b, null, dst, paint)

        label?.let { canvas.drawText(it, sizePx / 2f, height - 2f, labelPaint) }
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        super.onDetachedFromWindow()
    }
}
