package app.morphe.extension.youtube.patches.overlaybutton

import android.view.View
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.Utils
import app.morphe.extension.youtube.patches.video.VideoQualityPatch
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible
import app.morphe.extension.youtube.utils.VideoQualityIconDrawable
import app.morphe.extension.youtube.utils.VideoUtils

@Suppress("unused")
object VideoQualityDialogButton {
    private var instance: PlayerControlButton? = null
    private var qualityIcon: VideoQualityIconDrawable? = null

    /**
     * Injection point.
     */
    @JvmStatic
    fun initializeButton(controlsView: View) {
        try {
            instance = PlayerControlButton(
                controlsViewGroup = controlsView,
                imageViewButtonId = "revanced_video_quality_dialog_button",
                buttonVisibility = { isButtonEnabled() },
                onClickListener = { view: View -> onClick(view) },
                onLongClickListener = { view: View ->
                    onLongClick(view)
                    true
                }
            )

            // Initialize dynamic quality icon
            val imageView = instance?.imageView()
            if (imageView != null) {
                qualityIcon = VideoQualityIconDrawable()
                imageView.setImageDrawable(qualityIcon)
                
                // Add listener to update quality icon text
                VideoQualityPatch.addOnQualityChangeListener {
                    Utils.runOnMainThread {
                        val currentQuality = VideoQualityPatch.getCurrentQuality()
                        qualityIcon?.updateQuality(currentQuality?.patch_getQualityName())
                    }
                }
                
                // Initial update
                val currentQuality = VideoQualityPatch.getCurrentQuality()
                qualityIcon?.updateQuality(currentQuality?.patch_getQualityName())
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
    }

    /**
     * injection point
     */
    @JvmStatic
    fun setVisibility(visible: Boolean, animated: Boolean) {
        instance?.setVisibility(visible, animated)
    }

    private fun isButtonEnabled(): Boolean {
        return Settings.OVERLAY_BUTTON_QUALITY_DIALOG.get()
                && !isAdProgressTextVisible()
    }

    private fun onClick(view: View) {
        VideoUtils.showCustomVideoQualityFlyoutMenu(view.context)
    }

    private fun onLongClick(view: View) {
        // Show the menu for now, or could reset to Auto if we had an easier way to access the menu interface here
        onClick(view)
    }
}
