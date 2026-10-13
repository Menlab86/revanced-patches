package app.morphe.extension.youtube.patches.overlaybutton

import android.view.View
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.ResourceType
import app.morphe.extension.shared.utils.ResourceUtils
import app.morphe.extension.shared.utils.StringRef.str
import app.morphe.extension.shared.utils.Utils
import app.morphe.extension.youtube.patches.FullscreenVideoScalePatch
import app.morphe.extension.youtube.patches.FullscreenVideoScalePatch.VideoPosition
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.PlayerType
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible

/**
 * Moves the fullscreen video to the top, center or bottom of the screen.
 * Tap cycles Center -> Top -> Bottom, long press resets to Center.
 */
@Suppress("unused")
object VideoPositionButton {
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
                onClickListener = { cyclePosition() },
                onLongClickListener = {
                    setPosition(VideoPosition.CENTER)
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

    private fun cyclePosition() {
        val next = when (Settings.FULLSCREEN_VIDEO_POSITION.get()) {
            VideoPosition.CENTER -> VideoPosition.TOP
            VideoPosition.TOP -> VideoPosition.BOTTOM
            VideoPosition.BOTTOM -> VideoPosition.CENTER
        }
        setPosition(next)
    }

    private fun setPosition(position: VideoPosition) {
        try {
            Settings.FULLSCREEN_VIDEO_POSITION.save(position)
            updateIcon(position)
            FullscreenVideoScalePatch.applyScale()
            Utils.showToastShort(str(position.iconBaseName + "_toast"))
        } catch (ex: Exception) {
            Logger.printException({ "VideoPositionButton setPosition failure" }, ex)
        }
    }

    private fun updateIcon(position: VideoPosition) {
        val imageView = instance?.imageView() ?: return
        imageView.setImageResource(
            ResourceUtils.getIdentifierOrThrow(position.iconBaseName, ResourceType.DRAWABLE)
        )
    }
}
