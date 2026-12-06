package app.morphe.extension.youtube.patches.overlaybutton

import android.view.View
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.StringRef
import app.morphe.extension.shared.utils.Utils
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible
import app.morphe.extension.youtube.shared.VideoInformation
import app.morphe.extension.youtube.utils.PlaybackSpeedIconDrawable
import app.morphe.extension.youtube.utils.VideoUtils

@Suppress("unused")
object PlaybackSpeedDialogButton {
    private var instance: PlayerControlButton? = null
    private var speedIcon: PlaybackSpeedIconDrawable? = null

    /**
     * Injection point.
     */
    @JvmStatic
    fun initializeButton(controlsView: View) {
        try {
            instance = PlayerControlButton(
                controlsViewGroup = controlsView,
                imageViewButtonId = "revanced_playback_speed_dialog_button",
                buttonVisibility = { isButtonEnabled() },
                onClickListener = { view: View -> onClick(view) },
                onLongClickListener = { view: View ->
                    onLongClick(view)
                    true
                }
            )

            // Initialize dynamic speed icon
            val imageView = instance?.imageView()
            if (imageView != null) {
                speedIcon = PlaybackSpeedIconDrawable()
                imageView.setImageDrawable(speedIcon)
                
                // Add listener to update speed icon text
                VideoInformation.addOnPlaybackSpeedChangeListener {
                    Utils.runOnMainThread {
                        speedIcon?.updateSpeed(VideoInformation.getPlaybackSpeed())
                    }
                }
                
                // Initial update
                speedIcon?.updateSpeed(VideoInformation.getPlaybackSpeed())
            }
        } catch (ex: Exception) {
            Logger.printException({ "initializeButton failure" }, ex)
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
        if (visible) refreshSpeedLabel()
    }

    /**
     * injection point
     */
    @JvmStatic
    fun setVisibility(visible: Boolean, animated: Boolean) {
        instance?.setVisibility(visible, animated)
        if (visible) refreshSpeedLabel()
    }

    /**
     * Reads the speed from the player itself when possible: some speed changes
     * (e.g. YouTube resetting it on a new video) never pass through the tracked value.
     */
    private fun refreshSpeedLabel() {
        try {
            val fromPlayer = VideoInformation.getPlaybackSpeedFromPlayer()
            speedIcon?.updateSpeed(if (fromPlayer > 0f) fromPlayer else VideoInformation.getPlaybackSpeed())
        } catch (ex: Exception) {
            Logger.printException({ "refreshSpeedLabel failure" }, ex)
        }
    }

    private fun isButtonEnabled(): Boolean {
        return Settings.OVERLAY_BUTTON_SPEED_DIALOG.get()
                && !isAdProgressTextVisible()
    }

    private fun onClick(view: View) {
        VideoUtils.showPlaybackSpeedDialog(view.context, Settings.OVERLAY_BUTTON_SPEED_DIALOG_TYPE)
    }

    private fun onLongClick(view: View) {
        if (!Settings.REMEMBER_PLAYBACK_SPEED_LAST_SELECTED.get() ||
            VideoInformation.getPlaybackSpeed() == Settings.DEFAULT_PLAYBACK_SPEED.get()
        ) {
            VideoInformation.overridePlaybackSpeed(1.0f)
            Utils.showToastShort(
                StringRef.str(
                    "revanced_overlay_button_speed_dialog_reset",
                    "1.0"
                )
            )
        } else {
            val defaultSpeed = Settings.DEFAULT_PLAYBACK_SPEED.get()
            VideoInformation.overridePlaybackSpeed(defaultSpeed)
            Utils.showToastShort(
                StringRef.str(
                    "revanced_overlay_button_speed_dialog_reset",
                    defaultSpeed
                )
            )
        }
    }
}
