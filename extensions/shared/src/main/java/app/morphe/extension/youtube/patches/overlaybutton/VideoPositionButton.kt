package app.morphe.extension.youtube.patches.overlaybutton

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.ResourceType
import app.morphe.extension.shared.utils.ResourceUtils
import app.morphe.extension.shared.utils.StringRef.str
import app.morphe.extension.shared.utils.Utils
import app.morphe.extension.youtube.patches.FullscreenVideoScalePatch
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.PlayerType
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible

/**
 * Moves the fullscreen video vertically: 0% = top, 50% = center, 100% = bottom.
 * Tap opens a slider that moves the video live, long press resets to center.
 */
@Suppress("unused")
object VideoPositionButton {
    private const val CENTER = 50

    private var instance: PlayerControlButton? = null

    /**
     * Injection point.
     */
    @JvmStatic
    fun initializeButton(controlsView: View) {
        try {
            instance = PlayerControlButton(
                controlsViewGroup = controlsView,
                imageViewButtonId = "revanced_video_position_button",
                buttonVisibility = { isButtonEnabled() },
                onClickListener = { view: View -> showSliderDialog(view.context) },
                onLongClickListener = {
                    setPosition(CENTER)
                    Utils.showToastShort(str("revanced_fullscreen_video_position_reset_toast"))
                    true
                },
            )
            updateIcon(Settings.FULLSCREEN_VIDEO_POSITION.get())
        } catch (ex: Exception) {
            Logger.printException({ "VideoPositionButton initializeButton failure" }, ex)
        }
    }

    /**
     * injection point
     */
    @JvmStatic
    fun setVisibilityNegatedImmediate() {
        instance?.setVisibilityNegatedImmediate()
    }

    /**
     * injection point
     */
    @JvmStatic
    fun setVisibilityImmediate(visible: Boolean) {
        instance?.setVisibilityImmediate(visible)
    }

    /**
     * injection point
     */
    @JvmStatic
    fun setVisibility(visible: Boolean, animated: Boolean) {
        instance?.setVisibility(visible, animated)
    }

    private fun isButtonEnabled(): Boolean {
        return Settings.OVERLAY_BUTTON_VIDEO_POSITION.get()
                && PlayerType.current == PlayerType.WATCH_WHILE_FULLSCREEN
                && !isAdProgressTextVisible()
    }

    private fun setPosition(percent: Int) {
        try {
            val clamped = percent.coerceIn(0, 100)
            Settings.FULLSCREEN_VIDEO_POSITION.save(clamped)
            updateIcon(clamped)
            FullscreenVideoScalePatch.applyScale()
        } catch (ex: Exception) {
            Logger.printException({ "VideoPositionButton setPosition failure" }, ex)
        }
    }

    private fun labelFor(percent: Int) =
        str("revanced_fullscreen_video_position_dialog_title") + ": " + percent + "%"

    private fun showSliderDialog(context: Context) {
        try {
            val padding = Utils.dipToPixels(16f)

            val label = TextView(context).apply {
                setTextColor(Color.WHITE)
                textSize = 16f
                text = labelFor(Settings.FULLSCREEN_VIDEO_POSITION.get())
            }

            val seekBar = SeekBar(context).apply {
                max = 100
                progress = Settings.FULLSCREEN_VIDEO_POSITION.get()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        label.text = labelFor(progress)
                        if (fromUser) setPosition(progress)
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }

            val dialog = Dialog(context)

            val centerButton = Button(context).apply {
                text = str("revanced_fullscreen_video_position_center")
                setOnClickListener {
                    seekBar.progress = CENTER
                    setPosition(CENTER)
                }
            }

            val doneButton = Button(context).apply {
                text = str("revanced_fullscreen_video_position_done")
                setOnClickListener { dialog.dismiss() }
            }

            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, padding / 2)
                background = GradientDrawable().apply {
                    setColor(Color.argb(200, 20, 20, 20))
                    cornerRadius = Utils.dipToPixels(16f).toFloat()
                }
                addView(label)
                addView(
                    seekBar,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = padding / 2 }
                )
                addView(
                    LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.END
                        addView(centerButton)
                        addView(doneButton)
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                )
            }

            dialog.apply {
                requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
                setContentView(content)
                setCanceledOnTouchOutside(true)
                window?.apply {
                    setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                    // Don't darken the video, so the new position can be seen while dragging.
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    // Don't take focus, so fullscreen stays immersive (no system bars popping up).
                    addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                    // Not focusable also lets outside taps pass through; watch them so a tap
                    // outside the slider still closes it.
                    addFlags(WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH)
                    setGravity(Gravity.BOTTOM)
                    setLayout(
                        minOf(Utils.dipToPixels(420f), context.resources.displayMetrics.widthPixels),
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                show()
            }
        } catch (ex: Exception) {
            Logger.printException({ "VideoPositionButton showSliderDialog failure" }, ex)
        }
    }

    private fun updateIcon(percent: Int) {
        val imageView = instance?.imageView() ?: return
        val iconName = when {
            percent < 34 -> "revanced_fullscreen_video_position_top"
            percent > 66 -> "revanced_fullscreen_video_position_bottom"
            else -> "revanced_fullscreen_video_position_center"
        }
        imageView.setImageResource(ResourceUtils.getIdentifierOrThrow(iconName, ResourceType.DRAWABLE))
    }
}
