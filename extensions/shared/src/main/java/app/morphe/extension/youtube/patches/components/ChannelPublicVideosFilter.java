package app.morphe.extension.youtube.patches.components;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.RootView;

/**
 * Selects YouTube's own "Public" chip on a channel's Videos tab once per visit,
 * so the tab opens on public videos. Members only can still be picked, and tapping
 * Public again shows everything.
 * <p>
 * The chips don't expose a selected state, so selection is read from how they are drawn:
 * a selected chip is filled in the opposite color. Public is only tapped while it looks
 * the same as "Members only", i.e. neither is selected.
 */
@SuppressWarnings("unused")
public final class ChannelPublicVideosFilter extends Filter {

    /** Start of the Public chip's filter token (visibility = public). */
    private static final String PUBLIC_CHIP_TOKEN = "EhsKGQoFkhkCCAIK";
    private static final String PUBLIC_LABEL = "Public";
    private static final String MEMBERS_LABEL = "Members only";

    /** Chip bar rebuilds within this time (scrolling, after a filter change) count as the same visit. */
    private static final long SAME_VISIT_MS = 5 * 60 * 1000;
    private static final int MAX_ATTEMPTS = 6;
    private static final long ATTEMPT_DELAY_MS = 300;

    private static String lastBrowseId = "";
    private static long lastSeenMs;
    private static boolean appliedThisVisit;

    public ChannelPublicVideosFilter() {
        addPathCallbacks(
                new StringFilterGroup(
                        Settings.CHANNEL_VIDEOS_DEFAULT_PUBLIC,
                        "channels_chip_bar.eml"
                )
        );
    }

    @Override
    public boolean isFiltered(String path, String identifier, String allValue, byte[] buffer,
                              StringFilterGroup matchedGroup, FilterContentType contentType, int contentIndex) {
        try {
            final String browseId = RootView.getBrowseId();
            if (browseId.startsWith("UC") && new String(buffer).contains(PUBLIC_CHIP_TOKEN)) {
                onChipBarShown(browseId);
            }
        } catch (Exception ex) {
            Logger.printException(() -> "ChannelPublicVideosFilter failure", ex);
        }
        return false; // Never hides anything.
    }

    private static synchronized void onChipBarShown(String browseId) {
        final long now = System.currentTimeMillis();
        final boolean newVisit = !browseId.equals(lastBrowseId) || now - lastSeenMs > SAME_VISIT_MS;
        lastBrowseId = browseId;
        lastSeenMs = now;
        if (newVisit) {
            appliedThisVisit = false;
        }
        if (appliedThisVisit) {
            return;
        }
        appliedThisVisit = true;
        Utils.runOnMainThreadDelayed(() -> trySelectPublic(browseId, 1), ATTEMPT_DELAY_MS);
    }

    private static void trySelectPublic(String browseId, int attempt) {
        try {
            if (!browseId.equals(RootView.getBrowseId())) {
                return; // Left the channel.
            }
            Activity activity = Utils.getActivity();
            View root = activity == null ? null : activity.getWindow().getDecorView();
            View publicChip = findChip(root, PUBLIC_LABEL);
            View membersChip = findChip(root, MEMBERS_LABEL);
            if (publicChip == null || membersChip == null) {
                if (attempt < MAX_ATTEMPTS) {
                    Utils.runOnMainThreadDelayed(() -> trySelectPublic(browseId, attempt + 1), ATTEMPT_DELAY_MS);
                }
                return;
            }
            if (looksDifferent(publicChip, membersChip)) {
                Logger.printDebug(() -> "Public or Members only already selected");
                return;
            }
            Logger.printDebug(() -> "Selecting Public chip for " + browseId);
            publicChip.performClick();
        } catch (Exception ex) {
            Logger.printException(() -> "trySelectPublic failure", ex);
        }
    }

    @Nullable
    private static View findChip(@Nullable View view, String label) {
        if (view == null || !view.isShown()) {
            return null;
        }
        CharSequence description = view.getContentDescription();
        if (view.isClickable() && description != null && label.contentEquals(description)) {
            return view;
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0, count = group.getChildCount(); i < count; i++) {
                View found = findChip(group.getChildAt(i), label);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Compares the fill color near each chip's left edge (away from the label).
     */
    private static boolean looksDifferent(View a, View b) {
        int colorA = chipFillColor(a);
        int colorB = chipFillColor(b);
        return Math.abs(luminance(colorA) - luminance(colorB)) > 60;
    }

    private static int chipFillColor(View chip) {
        int w = chip.getWidth();
        int h = chip.getHeight();
        if (w <= 0 || h <= 0) {
            return Color.TRANSPARENT;
        }
        Bitmap bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        chip.draw(new Canvas(bitmap));
        int color = bitmap.getPixel(Math.min(Utils.dipToPixels(4), w - 1), h / 2);
        bitmap.recycle();
        return color;
    }

    private static int luminance(int color) {
        // Treat transparent as the page background (light or dark gives the same comparison).
        int alpha = Color.alpha(color);
        return (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000 * alpha / 255;
    }
}
