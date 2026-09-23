package app.morphe.extension.youtube.utils

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import app.morphe.extension.shared.utils.BaseThemeUtils
import app.morphe.extension.shared.utils.Utils

class PlaybackSpeedIconDrawable : Drawable() {
    private var speedText: String = "1.0"
    
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Utils.dipToPixels(1.5f).toFloat()
        color = Color.WHITE // Default, will be updated in draw
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = Utils.dipToPixels(10f).toFloat()
    }

    fun updateSpeed(speed: Float) {
        val newText = if (speed % 1.0f == 0.0f) {
            speed.toInt().toString()
        } else {
            // Show up to 2 decimal places (e.g., 1.75) and trim trailing zeros
            String.format(java.util.Locale.ENGLISH, "%.2f", speed).replace(Regex("0+$"), "").replace(Regex("\\.$"), "")
        }
        
        speedText = if (newText.length <= 2) "${newText}x" else newText
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        
        // Use theme foreground color, but usually player buttons are white.
        val color = Color.WHITE 
        borderPaint.color = color
        textPaint.color = color

        // Draw rounded rectangle border
        // Increased size by reducing margin and making it a rectangle that fits the text
        val margin = Utils.dipToPixels(4f).toFloat() 
        val rectHeight = height - margin * 2
        
        // Measure text to determine width
        val textWidth = textPaint.measureText(speedText)
        val padding = Utils.dipToPixels(6f).toFloat()
        val rectWidth = Math.min(width - margin, Math.max(rectHeight, textWidth + padding))
        
        val left = (width - rectWidth) / 2
        val top = (height - rectHeight) / 2
        val right = left + rectWidth
        val bottom = top + rectHeight
        
        borderPaint.strokeWidth = Utils.dipToPixels(1.5f).toFloat()
        val cornerRadius = Utils.dipToPixels(3f).toFloat()
        canvas.drawRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, borderPaint)

        // Draw text
        textPaint.textSize = Utils.dipToPixels(12f).toFloat()
        val textBounds = Rect()
        textPaint.getTextBounds(speedText, 0, speedText.length, textBounds)
        val textY = (height / 2) - textBounds.exactCenterY()
        canvas.drawText(speedText, width / 2, textY, textPaint)
    }

    override fun setAlpha(alpha: Int) {
        borderPaint.alpha = alpha
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        borderPaint.colorFilter = colorFilter
        textPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
