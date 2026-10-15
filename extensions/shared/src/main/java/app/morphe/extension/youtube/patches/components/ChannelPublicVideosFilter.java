package app.morphe.extension.youtube.patches.components;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;

import android.util.Base64;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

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

    /** The full Public chip token, exactly as the chip sends it. */
    private static final String PUBLIC_FILTER = "EhsKGQoFkhkCCAIKBxoFCgOCAQAKBxoFCgPqAQA%3D";
    /** formData oneof field holding the list of filtered browse params. */
    private static final int FILTERED_BROWSE_PARAMS_FIELD = 0x14bce62a;
    /** Channel tab params field 2 = "videos". */
    private static final byte[] VIDEOS_TAB_MARKER = {0x12, 0x06, 'v', 'i', 'd', 'e', 'o', 's'};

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

    /**
     * Injection point. Called while a browse request is built, only when it has no filter yet.
     *
     * @return serialized formData selecting the Public filter, or null to leave the request as is.
     */
    @Nullable
    public static byte[] getChannelVideosFormData(@Nullable String browseId, @Nullable String params,
                                                  @Nullable String continuation, @Nullable Object formData) {
        try {
            final int formDataSize = serializedSize(formData);
            Logger.printDebug(() -> "Browse request: browseId=" + browseId + " params=" + params
                    + " continuation=" + (continuation == null ? "null" : continuation.length() + " chars")
                    + " formData=" + (formData == null ? "null" : formDataSize + " bytes"));
            if (formDataSize != 0) return null; // A filter is already set (or unreadable).
            if (!Settings.CHANNEL_VIDEOS_DEFAULT_PUBLIC.get()) return null;
            if (browseId == null || !browseId.startsWith("UC")) return null;
            if (continuation != null && !continuation.isEmpty()) return null; // Next pages keep their filter.
            if (params == null || params.isEmpty() || !isVideosTab(params)) return null;

            byte[] token = PUBLIC_FILTER.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream filterList = new ByteArrayOutputStream();
            writeTag(filterList, 1, 2);
            writeVarint(filterList, token.length);
            filterList.write(token, 0, token.length);

            ByteArrayOutputStream publicFormData = new ByteArrayOutputStream();
            writeTag(publicFormData, FILTERED_BROWSE_PARAMS_FIELD, 2);
            writeVarint(publicFormData, filterList.size());
            filterList.writeTo(publicFormData);

            Logger.printDebug(() -> "Requesting public videos for " + browseId);
            return publicFormData.toByteArray();
        } catch (Exception ex) {
            Logger.printException(() -> "getChannelVideosFormData failure", ex);
            return null;
        }
    }

    /**
     * Serialized size of a protobuf message, 0 if null or empty, -1 if unknown.
     */
    private static int serializedSize(@Nullable Object message) {
        if (message == null) return 0;
        try {
            Object bytes = message.getClass().getMethod("toByteArray").invoke(message);
            return bytes instanceof byte[] array ? array.length : -1;
        } catch (Exception ex) {
            return -1;
        }
    }

    private static boolean isVideosTab(String params) {
        try {
            byte[] decoded = Base64.decode(params.replace("%3D", "="), Base64.URL_SAFE);
            outer:
            for (int i = 0; i <= decoded.length - VIDEOS_TAB_MARKER.length; i++) {
                for (int j = 0; j < VIDEOS_TAB_MARKER.length; j++) {
                    if (decoded[i + j] != VIDEOS_TAB_MARKER[j]) continue outer;
                }
                return true;
            }
        } catch (IllegalArgumentException ignored) {
        }
        return false;
    }

    private static void writeTag(ByteArrayOutputStream out, int field, int wireType) {
        writeVarint(out, ((long) field << 3) | wireType);
    }

    private static void writeVarint(ByteArrayOutputStream out, long value) {
        while ((value & ~0x7FL) != 0) {
            out.write((int) ((value & 0x7F) | 0x80));
            value >>>= 7;
        }
        out.write((int) value);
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
