package app.morphe.extension.youtube.patches.overlaybutton

import android.content.Context
import android.view.View
import android.widget.LinearLayout
import app.morphe.extension.shared.settings.BooleanSetting
import app.morphe.extension.shared.utils.Logger
import app.morphe.extension.shared.utils.ResourceUtils
import app.morphe.extension.shared.utils.StringRef.str
import app.morphe.extension.youtube.patches.utils.PlaylistPatch
import app.morphe.extension.youtube.settings.Settings
import app.morphe.extension.youtube.settings.preference.WhitelistedChannelsPreference
import app.morphe.extension.youtube.shared.PlayerControlButton
import app.morphe.extension.youtube.shared.RootView.isAdProgressTextVisible
import app.morphe.extension.youtube.shared.VideoInformation
import app.morphe.extension.youtube.utils.ExtendedUtils
import app.morphe.extension.youtube.utils.VideoUtils
import app.morphe.extension.youtube.whitelist.Whitelist

/**
 * One player button that opens a menu with the enabled action buttons
 * (whitelist, copy link, ...), instead of showing each of them on the player.
 */
@Suppress("unused")
object ActionsMenuButton {
    private var instance: PlayerControlButton? = null

    private class Action(
        val setting: BooleanSetting,
        val label: String,
        val icon: String,
        val onClick: (Context) -> Unit,
    )

    private val actions = listOf(
        Action(Settings.OVERLAY_BUTTON_WHITELIST, "revanced_actions_menu_whitelist", "revanced_whitelist_button") {
            Whitelist.showWhitelistDialog(it)
        },
        Action(Settings.OVERLAY_BUTTON_WHITELIST, "revanced_actions_menu_whitelisted_channels", "revanced_whitelist_button") {
            WhitelistedChannelsPreference.showWhitelistedChannelDialog(it)
        },
        Action(Settings.OVERLAY_BUTTON_COPY_VIDEO_URL, "revanced_actions_menu_copy_url", "revanced_copy_button") {
            VideoUtils.copyUrl(false)
        },
        Action(Settings.OVERLAY_BUTTON_COPY_VIDEO_URL_TIMESTAMP, "revanced_actions_menu_copy_url_timestamp", "revanced_copy_timestamp_button") {
            VideoUtils.copyUrl(true)
        },
        Action(Settings.OVERLAY_BUTTON_EXTERNAL_DOWNLOADER, "revanced_actions_menu_external_download", "revanced_external_download_button") {
            if (Settings.OVERLAY_BUTTON_EXTERNAL_DOWNLOADER_QUEUE_MANAGER.get()) {
                PlaylistPatch.prepareDialogBuilder(VideoInformation.getVideoId())
            } else {
                VideoUtils.launchVideoExternalDownloader()
            }
        },
        Action(Settings.OVERLAY_BUTTON_PLAY_ALL, "revanced_actions_menu_play_all", "revanced_play_all_button") {
            VideoUtils.openVideo(Settings.OVERLAY_BUTTON_PLAY_ALL_TYPE.get())
        },
    )

    /** Used by the action buttons: hidden from the player while the menu holds them. */
    @JvmStatic
    fun isInMenu(): Boolean = Settings.OVERLAY_BUTTON_ACTIONS_MENU.get()

    /**
     * Injection point.
     */
    @JvmStatic
    fun initializeButton(controlsView: View) {
        try {
            instance = PlayerControlButton(
                controlsViewGroup = controlsView,
                imageViewButtonId = "revanced_actions_menu_button",
                buttonVisibility = { isButtonEnabled() },
                onClickListener = { view: View -> showMenu(view.context) },
                onLongClickListener = null,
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
        return isInMenu()
                && actions.any { it.setting.get() }
                && !isAdProgressTextVisible()
    }

    private fun showMenu(context: Context) {
        try {
            val mainLayout = ExtendedUtils.prepareMainLayout(context, false)
            val actionsMap = LinkedHashMap<LinearLayout, Runnable>()
            for (action in actions) {
                if (!action.setting.get()) continue
                val item = ExtendedUtils.createItemLayout(
                    context,
                    str(action.label),
                    ResourceUtils.getDrawableIdentifier(action.icon)
                )
                actionsMap[item] = Runnable { action.onClick(context) }
                mainLayout.addView(item)
            }
            ExtendedUtils.showBottomSheetDialog(context, mainLayout, actionsMap)
        } catch (ex: Exception) {
            Logger.printException({ "ActionsMenuButton showMenu failure" }, ex)
        }
    }
}
