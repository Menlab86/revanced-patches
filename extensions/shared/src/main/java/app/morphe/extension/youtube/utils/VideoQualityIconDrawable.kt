package app.morphe.extension.youtube.utils

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import app.morphe.extension.shared.utils.Utils

class VideoQualityIconDrawable : Drawable() {
    private var qualityText: String = "Auto"
    
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Utils.dipToPixels(2f).toFloat()
        color = Color.WHITE
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = Utils.dipToPixels(10f).toFloat() // Quality text can be longer, so slightly smaller
    }

    fun updateQuality(quality: String?) {
        if (quality == null || quality.isEmpty()) {
            qualityText = "Auto"
        } else {
            // Abbreviate: "1080p" -> "1080", "2160p (4K)" -> "2160"
            // We'll just take the numeric part if it starts with a number, else keep it.
            val match = Regex("^(\\d+)").find(quality)
            qualityText = match?.value ?: if (quality.contains("Auto", ignoreCase = true)) "Auto" else quality
            // Premium (higher bitrate) streams: "1080p Premium" -> "108P".
            if (match != null && quality.contains("Premium", ignoreCase = true)) {
                qualityText = qualityText.take(3) + "P"
            }
        }
        
        // Adjust text size based on length
        textPaint.textSize = if (qualityText.length > 4) {
             Utils.dipToPixels(8f).toFloat()
        } else if (qualityText.length > 3) {
             Utils.dipToPixels(10f).toFloat()
        } else {
             Utils.dipToPixels(12f).toFloat()
        }

        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val width = bounds.width().toFloat()
        val height = bounds.height().toFloat()
        
        val color = Color.WHITE 
        borderPaint.color = color
        textPaint.color = color

        // Draw rounded rectangle border
        // Increased size by reducing margin and making it a rectangle that fits the text
        val margin = Utils.dipToPixels(4f).toFloat() 
        val rectHeight = height - margin * 2
        
        // Measure text to determine width
        val textWidth = textPaint.measureText(qualityText)
        val padding = Utils.dipToPixels(6f).toFloat()
        val rectWidth = Math.min(width - margin, Math.max(rectHeight, textWidth + padding))
        
        val left = (width - rectWidth) / 2
        val top = (height - rectHeight) / 2
        val right = left + rectWidth
        val bottom = top + rectHeight
        
        val cornerRadius = Utils.dipToPixels(3f).toFloat()
        canvas.drawRoundRect(left, top, right, bottom, cornerRadius, cornerRadius, borderPaint)

        // Draw text
        val textBounds = Rect()
        textPaint.getTextBounds(qualityText, 0, qualityText.length, textBounds)
        val textY = (height / 2) - textBounds.exactCenterY()
        canvas.drawText(qualityText, width / 2, textY, textPaint)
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
