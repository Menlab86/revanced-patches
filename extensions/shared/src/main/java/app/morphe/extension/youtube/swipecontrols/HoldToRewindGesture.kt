package app.morphe.extension.youtube.swipecontrols

import android.app.Activity
import android.graphics.Color
import android.graphics.Rect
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
    private var downRawX = 0f
    private var downRawY = 0f
    private var downTime = 0L
    private var targetTimeMs = 0L
    private var rewindSpeed = DEFAULT_REWIND_SPEED

    private var activityRef = WeakReference<Activity>(null)
    private var cancelDownstream: ((MotionEvent) -> Unit)? = null
    private var indicator: TextView? = null

    private val startRunnable = Runnable { startRewind() }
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
                    if (isInRewindZone(ev)) {
                        pending = true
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
                    if (rewinding) return true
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
                    return rewinding
                }

                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL -> {
                    cancelPending()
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
        return rewinding
    }

    private fun isInRewindZone(ev: MotionEvent): Boolean {
        if (!Settings.HOLD_LEFT_TO_REWIND.get()) return false
        if (!PlayerType.current.isMaximizedOrFullscreen()) return false
        val rect = playerRect() ?: return false
        if (!rect.contains(ev.rawX.toInt(), ev.rawY.toInt())) return false
        return ev.rawX < rect.left + rect.width() / 3f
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
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, downRawX, downRawY, 0)
        try {
            cancelDownstream?.invoke(cancel)
        } finally {
            cancel.recycle()
        }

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

    private fun showIndicator(activity: Activity) {
        hideIndicator()
        val root = activity.window?.decorView as? ViewGroup ?: return
        val rect = playerRect() ?: return
        val padH = Utils.dipToPixels(14f)
        val padV = Utils.dipToPixels(6f)
        val speedText = if (rewindSpeed % 1f == 0f) rewindSpeed.toInt().toString() else rewindSpeed.toString()
        val label = TextView(activity).apply {
            text = "⏪ ${speedText}x"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(padH, padV, padH, padV)
            background = GradientDrawable().apply {
                setColor(Color.argb(160, 0, 0, 0))
                cornerRadius = Utils.dipToPixels(16f).toFloat()
            }
        }
        val params = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL
        ).apply { topMargin = rect.top + Utils.dipToPixels(24f) }
        root.addView(label, params)
        indicator = label
    }

    private fun hideIndicator() {
        indicator?.let { (it.parent as? ViewGroup)?.removeView(it) }
        indicator = null
    }
}
