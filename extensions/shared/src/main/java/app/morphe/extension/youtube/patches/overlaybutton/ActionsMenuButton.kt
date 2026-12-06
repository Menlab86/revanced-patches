package app.morphe.extension.youtube.patches.overlaybutton

import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.morphe.extension.shared.settings.BooleanSetting
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.ResourceType
import app.morphe.extension.shared.utils.ResourceUtils
import app.morphe.extension.shared.utils.Utils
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

    /** Prefix for quick setting switches in the saved menu list. */
    private const val SWITCH_PREFIX = "setting:"

    private class QuickSwitch(val setting: BooleanSetting, val label: String, vararg val icons: String) {
        val id get() = SWITCH_PREFIX + setting.key
    }

    private val SWITCHES = listOf(
        QuickSwitch(Settings.ALWAYS_VISIBLE_TIMESTAMP_ENABLED, "Always visible timestamp", "yt_outline_stopwatch_black_24"),
        QuickSwitch(Settings.ALWAYS_REPEAT, "Always repeat", "yt_outline_arrow_repeat_1_black_24"),
        QuickSwitch(Settings.HOLD_LEFT_TO_REWIND, "Hold left side to rewind", "yt_fill_experimental_fast_rewind_vd_theme_24", "quantum_ic_fast_rewind_white_24"),
        QuickSwitch(Settings.HOLD_SPEED_RIGHT_SIDE_ONLY, "Hold to speed up: right side only", "yt_outline_play_arrow_half_circle_black_24", "yt_outline_experimental_play_circle_half_dashed_black_24"),
        QuickSwitch(Settings.SB_ENABLED, "SponsorBlock", "revanced_sb_logo"),
        QuickSwitch(Settings.HIDE_MEMBERS_ONLY_VIDEOS, "Hide members-only videos", "yt_outline_memberships_black_24"),
        QuickSwitch(Settings.CHANNEL_VIDEOS_DEFAULT_PUBLIC, "Channel videos open on Public", "yt_outline_memberships_black_24"),
    )

    private const val EDIT_ICON = "yt_outline_pencil_black_24"
    private const val FALLBACK_ICON = "yt_outline_gear_black_24"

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
                setIcon(item, snapshot(imageView.drawable))
                actionsMap[item] = Runnable { imageView.performClick() }
                mainLayout.addView(item)
            }

            for (switch in SWITCHES) {
                if (switch.id !in chosen) continue
                val state = if (switch.setting.get()) "On" else "Off"
                val item = ExtendedUtils.createItemLayout(context, "${switch.label}: $state", iconId(*switch.icons))
                actionsMap[item] = Runnable {
                    val enabled = !switch.setting.get()
                    switch.setting.save(enabled)
                    Utils.showToastShort("${switch.label}: ${if (enabled) "On" else "Off"}")
                }
                mainLayout.addView(item)
            }

            val edit = ExtendedUtils.createItemLayout(context, str("revanced_actions_menu_edit"), iconId(EDIT_ICON))
            actionsMap[edit] = Runnable { showEditDialog(context) }
            mainLayout.addView(edit)

            ExtendedUtils.showBottomSheetDialog(context, mainLayout, actionsMap)
        } catch (ex: Exception) {
            Logger.printException({ "ActionsMenuButton showMenu failure" }, ex)
        }
    }

    private fun iconId(vararg names: String): Int {
        for (name in listOf(*names, FALLBACK_ICON)) {
            val id = ResourceUtils.getIdentifier(name, ResourceType.DRAWABLE)
            if (id != 0) return id
        }
        return 0
    }

    private fun setIcon(item: LinearLayout, icon: Drawable?) {
        val iconView = item.getChildAt(0) as? ImageView ?: return
        if (icon != null) {
            iconView.setImageDrawable(icon)
        } else {
            iconView.setImageResource(iconId())
        }
        iconView.visibility = View.VISIBLE
    }

    /**
     * Copy of a button's current icon. Drawn icons (speed, quality) can't be cloned,
     * so they are drawn into a bitmap.
     */
    private fun snapshot(shown: Drawable?): Drawable? {
        // Player icons are wrapped in a blurred shadow for contrast over video; the menu
        // needs the plain icon, or the tinted shadow makes it look smudged.
        var drawable = shown ?: return null
        while (drawable is android.graphics.drawable.DrawableWrapper) {
            drawable = drawable.drawable ?: break
        }
        drawable.constantState?.newDrawable()?.mutate()?.let { return it }
        return try {
            val size = Utils.dipToPixels(48f)
            val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val oldBounds = Rect(drawable.bounds)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(Canvas(bitmap))
            drawable.bounds = oldBounds
            BitmapDrawable(Utils.getContext().resources, bitmap)
        } catch (ex: Exception) {
            null
        }
    }

    private fun showEditDialog(context: Context) {
        try {
            val buttons = candidates(true).filter { it.imageView() != null }
            val chosen = chosenIds().toMutableSet()
            val ids = buttons.map { it.buttonId } + SWITCHES.map { it.id }
            val labels = (buttons.map { labelFor(it) } + SWITCHES.map { "${it.label} (switch)" }).toTypedArray()
            val checked = BooleanArray(ids.size) { ids[it] in chosen }

            AlertDialog.Builder(context)
                .setTitle(str("revanced_actions_menu_edit_title"))
                .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                    if (isChecked) chosen.add(ids[which])
                    else chosen.remove(ids[which])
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
