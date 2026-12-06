package app.morphe.extension.youtube.patches.overlaybutton

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.StringRef.str
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible
import app.morphe.extension.youtube.utils.ExtendedUtils

/**
 * One player button that opens a menu holding the player buttons the user picked.
 * Picked buttons are hidden from the player; a menu item simply taps the hidden button,
 * so it does exactly what the button does.
 */
@Suppress("unused")
object ActionsMenuButton {
    private const val MENU_BUTTON_ID = "revanced_actions_menu_button"

    private val LABELS = mapOf(
        "revanced_whitelist_button" to "Whitelist",
        "revanced_copy_video_url_button" to "Copy link",
        "revanced_copy_video_url_timestamp_button" to "Copy link at current time",
        "revanced_external_download_button" to "Download",
        "revanced_play_all_button" to "Play all",
        "revanced_playback_speed_dialog_button" to "Playback speed",
        "revanced_video_quality_dialog_button" to "Quality",
        "revanced_mute_volume_button" to "Mute",
        "revanced_always_repeat_button" to "Repeat",
        "revanced_loop_segment_button" to "Loop segment",
        "revanced_rotate_button" to "Rotate",
        "revanced_rotate_fullscreen_button" to "Rotate + fullscreen",
        "revanced_video_position_button" to "Video position",
        "revanced_always_visible_timestamp_button" to "Always visible timestamp",
        "revanced_gemini_button" to "Gemini",
        "revanced_vot_button" to "Voice over translation",
        "revanced_google_vot_button" to "Google voice over translation",
        "fullscreen_video_scale_button" to "Video scale",
    )

    private var instance: PlayerControlButton? = null

    private fun chosenIds(): Set<String> =
        Settings.OVERLAY_BUTTON_ACTIONS_MENU_ITEMS.get()
            .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

    /** Whether this player button is hidden because it lives in the menu. */
    @JvmStatic
    fun isInMenu(buttonId: String): Boolean =
        buttonId != MENU_BUTTON_ID
                && Settings.OVERLAY_BUTTON_ACTIONS_MENU.get()
                && buttonId in chosenIds()

    /**
     * Injection point.
     */
    @JvmStatic
    fun initializeButton(controlsView: View) {
        try {
            instance = PlayerControlButton(
                controlsViewGroup = controlsView,
                imageViewButtonId = MENU_BUTTON_ID,
                buttonVisibility = { isButtonEnabled() },
                onClickListener = { view: View -> showMenu(view.context) },
                onLongClickListener = { view: View ->
                    showEditDialog(view.context)
                    true
                },
            )
        } catch (ex: Exception) {
            Logger.printException({ "ActionsMenuButton initializeButton failure" }, ex)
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
        return Settings.OVERLAY_BUTTON_ACTIONS_MENU.get()
                && !isAdProgressTextVisible()
    }

    /** Buttons that could appear in the menu right now (turned on, and usable here). */
    private fun candidates(onlyAvailable: Boolean): List<PlayerControlButton> =
        PlayerControlButton.registeredButtons().values.filter {
            it.buttonId != MENU_BUTTON_ID && (!onlyAvailable || it.isAvailable())
        }

    private fun labelFor(button: PlayerControlButton): String {
        LABELS[button.buttonId]?.let { return it }
        val description = button.imageView()?.contentDescription?.toString() ?: button.buttonId
        return description.removePrefix("Show ").removeSuffix(" button")
            .replaceFirstChar { it.uppercase() }
    }

    private fun showMenu(context: Context) {
        try {
            val chosen = chosenIds()
            val mainLayout = ExtendedUtils.prepareMainLayout(context, false)
            val actionsMap = LinkedHashMap<LinearLayout, Runnable>()

            for (button in candidates(true)) {
                if (button.buttonId !in chosen) continue
                val imageView = button.imageView() ?: continue
                val item = ExtendedUtils.createItemLayout(context, labelFor(button), 0)
                // Use the button's own current icon (e.g. muted / unmuted).
                (item.getChildAt(0) as? ImageView)?.apply {
                    setImageDrawable(imageView.drawable?.constantState?.newDrawable()?.mutate())
                    visibility = View.VISIBLE
                }
                actionsMap[item] = Runnable { imageView.performClick() }
                mainLayout.addView(item)
            }

            val edit = ExtendedUtils.createItemLayout(context, str("revanced_actions_menu_edit"), 0)
            actionsMap[edit] = Runnable { showEditDialog(context) }
            mainLayout.addView(edit)

            ExtendedUtils.showBottomSheetDialog(context, mainLayout, actionsMap)
        } catch (ex: Exception) {
            Logger.printException({ "ActionsMenuButton showMenu failure" }, ex)
        }
    }

    private fun showEditDialog(context: Context) {
        try {
            val buttons = candidates(true).filter { it.imageView() != null }
            val chosen = chosenIds().toMutableSet()
            val labels = buttons.map { labelFor(it) }.toTypedArray()
            val checked = BooleanArray(buttons.size) { buttons[it].buttonId in chosen }

            AlertDialog.Builder(context)
                .setTitle(str("revanced_actions_menu_edit_title"))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    if (isChecked) chosen.add(buttons[which].buttonId)
                    else chosen.remove(buttons[which].buttonId)
                }
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    // Keep ids of buttons not created in this player too.
                    Settings.OVERLAY_BUTTON_ACTIONS_MENU_ITEMS.save(chosen.joinToString(","))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } catch (ex: Exception) {
            Logger.printException({ "ActionsMenuButton showEditDialog failure" }, ex)
        }
    }
}
