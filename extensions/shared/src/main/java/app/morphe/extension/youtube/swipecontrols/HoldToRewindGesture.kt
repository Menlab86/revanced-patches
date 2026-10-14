package app.morphe.extension.youtube.swipecontrols

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.util.TypedValue
import android.widget.ImageView
import android.widget.LinearLayout
import app.morphe.extension.youtube.utils.VideoUtils
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.ResourceType
import app.morphe.extension.shared.utils.ResourceUtils
import app.morphe.extension.shared.utils.Utils
import app.morphe.extension.youtube.patches.FullscreenVideoScalePatch
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerType
import app.morphe.extension.youtube.shared.VideoInformation
import java.lang.ref.WeakReference
import kotlin.math.abs

/**
 * Press and hold the left third of the player to rewind, mirroring YouTube's
 * hold-to-speed-up gesture. Uses the hold speed setting as the rewind speed.
 */
object HoldToRewindGesture {
    private const val TICK_MS = 200L
    private const val DEFAULT_REWIND_SPEED = 4f

    private val handler = Handler(Looper.getMainLooper())

    private var pending = false
    private var rewinding = false

    /** Middle-third hold: swallowed so only the right side speeds up. */
    private var pendingBlock = false
    private var blocking = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var downTime = 0L
    private var targetTimeMs = 0L
    private var rewindSpeed = DEFAULT_REWIND_SPEED

    private var activityRef = WeakReference<Activity>(null)
    private var cancelDownstream: ((MotionEvent) -> Unit)? = null
    private var indicator: ViewGroup? = null

    private val startRunnable = Runnable { if (pendingBlock) startBlock() else startRewind() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            tick()
        }
    }

    /**
     * @param cancelDownstream receives a cancel event for everything that already saw the touch.
     * @return true if the event was consumed by the rewind gesture.
     */
    fun onTouchEvent(
        activity: Activity,
        ev: MotionEvent,
        cancelDownstream: (MotionEvent) -> Unit
    ): Boolean {
        try {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelPending()
                    if (rewinding) stopRewind()
                    blocking = false
                    val zone = holdZone(ev)
                    if (zone != Zone.NONE) {
                        pending = true
                        pendingBlock = zone == Zone.BLOCK
                        downRawX = ev.rawX
                        downRawY = ev.rawY
                        downTime = ev.downTime
                        activityRef = WeakReference(activity)
                        this.cancelDownstream = cancelDownstream
                        handler.postDelayed(startRunnable, holdDelayMs())
                    }
                    return false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (rewinding || blocking) return true
                    if (pending) {
                        val slop = ViewConfiguration.get(activity).scaledTouchSlop
                        if (abs(ev.rawX - downRawX) > slop || abs(ev.rawY - downRawY) > slop) {
                            cancelPending()
                        }
                    }
                    return false
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    cancelPending()
                    return rewinding || blocking
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    cancelPending()
                    if (blocking) {
                        blocking = false
                        return true
                    }
                    if (rewinding) {
                        stopRewind()
                        return true
                    }
                    return false
                }
            }
        } catch (ex: Exception) {
            Logger.printException({ "HoldToRewindGesture onTouchEvent failure" }, ex)
        }
        return rewinding || blocking
    }

    private enum class Zone { NONE, REWIND, BLOCK }

    /**
     * Left third rewinds, middle third does nothing (if enabled), right third is
     * left to YouTube's own hold-to-speed-up.
     */
    private fun holdZone(ev: MotionEvent): Zone {
        val rewindEnabled = Settings.HOLD_LEFT_TO_REWIND.get()
        val rightOnly = Settings.HOLD_SPEED_RIGHT_SIDE_ONLY.get()
        if (!rewindEnabled && !rightOnly) return Zone.NONE
        if (!PlayerType.current.isMaximizedOrFullscreen()) return Zone.NONE
        val rect = playerRect() ?: return Zone.NONE
        if (!rect.contains(ev.rawX.toInt(), ev.rawY.toInt())) return Zone.NONE
        val third = rect.width() / 3f
        return when {
            ev.rawX < rect.left + third -> when {
                rewindEnabled -> Zone.REWIND
                rightOnly -> Zone.BLOCK
                else -> Zone.NONE
            }
            ev.rawX < rect.left + 2 * third -> if (rightOnly) Zone.BLOCK else Zone.NONE
            else -> Zone.NONE
        }
    }

    private fun sendCancelDownstream() {
        val cancel = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, downRawX, downRawY, 0)
        try {
            cancelDownstream?.invoke(cancel)
        } finally {
            cancel.recycle()
        }
    }

    private fun startBlock() {
        if (!pending) return
        pending = false
        // Cancel before YouTube's long press fires, so holding here never speeds up.
        sendCancelDownstream()
        blocking = true
    }

    private fun playerRect(): Rect? {
        val view = FullscreenVideoScalePatch.getPlayerView() ?: return null
        if (!view.isShown || view.width == 0 || view.height == 0) return null
        val rect = Rect()
        return if (view.getGlobalVisibleRect(rect)) rect else null
    }

    /**
     * Start just before YouTube's own long press, so its speed-up never kicks in.
     */
    private fun holdDelayMs(): Long =
        (ViewConfiguration.getLongPressTimeout() * 0.7f).toLong().coerceAtLeast(250L)

    private fun cancelPending() {
        pending = false
        handler.removeCallbacks(startRunnable)
    }

    private fun startRewind() {
        if (!pending) return
        pending = false
        val activity = activityRef.get() ?: return

        // Cancel the press for YouTube and swipe controls, so neither acts on it.
        sendCancelDownstream()

        val hold = Settings.SPEED_OVERLAY_VALUE.get()
        rewindSpeed = if (hold > 1f) hold else DEFAULT_REWIND_SPEED
        targetTimeMs = VideoInformation.getVideoTime()
        rewinding = true
        showIndicator(activity)
        handler.postDelayed(tickRunnable, TICK_MS)
    }

    private fun tick() {
        if (!rewinding) return
        if (targetTimeMs > 0) {
            // Track our own target: the reported time lags behind seeks.
            targetTimeMs = (targetTimeMs - (rewindSpeed * TICK_MS).toLong()).coerceAtLeast(0L)
            VideoInformation.seekTo(targetTimeMs)
        }
        handler.postDelayed(this.tickRunnable, TICK_MS)
    }

    private fun stopRewind() {
        rewinding = false
        handler.removeCallbacks(tickRunnable)
        hideIndicator()
    }

    /**
     * Mirrors YouTube's hold-to-speed-up pill ("4.40x ▶▶"), measured from the stock overlay:
     * ~77x31dp, fully rounded, black at 60%, white 13.5sp text, 7dp gap, centered on the
     * player 16dp below its top edge. Arrows come first here since it rewinds.
     */
    private fun showIndicator(activity: Activity) {
        hideIndicator()
        val root = activity.window?.decorView as? ViewGroup ?: return
        val rect = playerRect() ?: return

        val pillHeight = Utils.dipToPixels(31f)
        val pill = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = pillHeight
            val padH = Utils.dipToPixels(12.5f)
            setPadding(padH, 0, padH, 0)
            background = GradientDrawable().apply {
                setColor(Color.argb(153, 0, 0, 0))
                cornerRadius = pillHeight / 2f
            }
            addView(
                ImageView(activity).apply { setImageDrawable(rewindIcon(activity)) },
                LinearLayout.LayoutParams(Utils.dipToPixels(18f), Utils.dipToPixels(18f))
            )
            addView(
                TextView(activity).apply {
                    text = VideoUtils.formatSpeedStringX(rewindSpeed, 2)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    includeFontPadding = false
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { leftMargin = Utils.dipToPixels(5.5f) }
            )
        }

        // Full player-width strip so the pill centers on the video, not the screen.
        val strip = FrameLayout(activity).apply {
            addView(
                pill,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    pillHeight,
                    Gravity.CENTER_HORIZONTAL
                )
            )
        }
        root.addView(
            strip,
            FrameLayout.LayoutParams(rect.width(), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = rect.left
                topMargin = rect.top + Utils.dipToPixels(16f)
            }
        )
        strip.alpha = 0f
        strip.animate().alpha(1f).setDuration(150).start()
        indicator = strip
    }

    /**
     * YouTube's own rewind glyph, the counterpart of the fast-forward icon in its speed pill.
     */
    private fun rewindIcon(activity: Activity): Drawable {
        for (name in arrayOf(
            "yt_fill_experimental_fast_rewind_vd_theme_24",
            "yt_fill_experimental_fast_rewind_black_24",
            "quantum_ic_fast_rewind_white_24",
        )) {
            val id = ResourceUtils.getIdentifier(name, ResourceType.DRAWABLE)
            if (id != 0) {
                val icon = activity.getDrawable(id)?.mutate() ?: continue
                icon.setTint(Color.WHITE)
                return icon
            }
        }
        return RewindArrowsDrawable()
    }

    /**
     * Fallback: two solid left-pointing triangles, if YouTube's icon is missing.
     */
    private class RewindArrowsDrawable : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        private val path = Path()

        override fun draw(canvas: Canvas) {
            val b = bounds
            val half = b.width() / 2f
            path.reset()
            for (i in 0..1) {
                val left = b.left + half * i
                path.moveTo(left, b.exactCenterY())
                path.lineTo(left + half, b.top.toFloat())
                path.lineTo(left + half, b.bottom.toFloat())
                path.close()
            }
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    private fun hideIndicator() {
        indicator?.let { (it.parent as? ViewGroup)?.removeView(it) }
        indicator = null
    }
}
