package app.morphe.extension.youtube.patches.components;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.view.PixelCopy;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import android.util.Base64;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.nio.charset.StandardCharsets;

import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.shared.utils.Logger;
import app.morphe.extension.shared.utils.Utils;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.RootView;

/**
 * Makes a channel's Videos tab open on YouTube's "Public" filter; tapping Public again shows everything.
 * <p>
 * The server only applies the filter when the filtered section is reloaded, never on the first
 * load, so the Public chip is selected once the tab shows. Tab refreshes that would drop the filter
 * get it added back. Once the user taps Public or Members only themselves, their choice is kept
 * for that channel visit.
 * <p>
 * The chips don't expose a selected state, so selection is read from the screen: a selected chip
 * is filled in the opposite color.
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

    /**
     * Form data YouTube sends when the Public chip is selected, captured from the app:
     * filteredBrowseParams { 1: (Public token payload), 2: 4 }.
     */
    private static final String PUBLIC_FORM_DATA_HEX =
            "b28ccd91091f0a1b0a190a0592190208020a071a050a038201000a071a050a03ea01001004";
    /** Form data YouTube sends with no filter chip selected (filteredBrowseParams { 2: 4 }). */
    private static final String NO_FILTER_FORM_DATA_HEX = "b28ccd9109021004";
    /** Channel tab params field 2 = "videos". */
    private static final byte[] VIDEOS_TAB_MARKER = {0x12, 0x06, 'v', 'i', 'd', 'e', 'o', 's'};
    /** Base64 of the start of the Videos tab params, as embedded inside a tab continuation. */
    private static final String VIDEOS_TAB_PARAMS_BASE64 = "EgZ2aWRlb3";
    /** Tab-switch continuations are short; "load more" ones are much longer. */
    private static final int MAX_TAB_CONTINUATION_LENGTH = 400;

    private static String lastBrowseId = "";
    private static long lastSeenMs;
    private static long lastTapMs;

    /** Channel where the user touched a filter chip themselves; their choice wins for that visit. */
    private static volatile String userChoiceBrowseId = "";

    private static final Map<Window, Boolean> watchedWindows =
            Collections.synchronizedMap(new WeakHashMap<>());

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
            final String formDataHex = formDataSize > 0 ? toHex(serialized(formData)) : "";
            Logger.printDebug(() -> "Browse request: browseId=" + browseId + " params=" + params
                    + " continuation=" + (continuation == null ? "null"
                    : continuation.length() < 700 ? continuation : continuation.length() + " chars")
                    + " formData=" + (formData == null ? "null" : formDataSize + " bytes " + formDataHex));
            if (!Settings.CHANNEL_VIDEOS_DEFAULT_PUBLIC.get()) return null;
            final boolean hasContinuation = continuation != null && !continuation.isEmpty();

            if (formDataSize != 0) {
                // YouTube refreshes the tab (e.g. coming back to it) with "no filter selected".
                // Turn that into Public, unless the user turned the filter off themselves.
                if (hasContinuation && NO_FILTER_FORM_DATA_HEX.equals(formDataHex)) {
                    final String channel = RootView.getBrowseId();
                    if (channel.startsWith("UC") && !channel.equals(userChoiceBrowseId)) {
                        Logger.printDebug(() -> "Requesting public videos (tab refresh)");
                        return fromHex(PUBLIC_FORM_DATA_HEX);
                    }
                }
                return null; // A filter is set, or the user turned it off.
            }


            final boolean videosTab = hasContinuation
                    // Switching to the Videos tab: a short continuation carrying the channel and tab params.
                    ? isVideosTabContinuation(continuation)
                    // Opening the Videos tab directly (e.g. a /videos link).
                    : browseId != null && browseId.startsWith("UC") && params != null && isVideosTab(params);
            if (!videosTab) return null;

            Logger.printDebug(() -> "Requesting public videos");
            return fromHex(PUBLIC_FORM_DATA_HEX);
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

    @Nullable
    private static byte[] serialized(@Nullable Object message) {
        if (message == null) return null;
        try {
            Object bytes = message.getClass().getMethod("toByteArray").invoke(message);
            return bytes instanceof byte[] array ? array : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static String toHex(@Nullable byte[] bytes) {
        if (bytes == null) return "";
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static boolean isVideosTabContinuation(String continuation) {
        if (continuation.length() > MAX_TAB_CONTINUATION_LENGTH) return false;
        try {
            String decoded = new String(
                    Base64.decode(continuation.replace("%3D", "="), Base64.URL_SAFE),
                    StandardCharsets.ISO_8859_1);
            // Decoded, the continuation holds the channel id (UC...) and the tab params as text.
            return decoded.contains("UC") && decoded.contains(VIDEOS_TAB_PARAMS_BASE64);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static byte[] fromHex(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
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
            userChoiceBrowseId = "";
        }
        Utils.runOnMainThreadDelayed(() -> {
            watchChipTouches();
            trySelectPublic(browseId, 1);
        }, ATTEMPT_DELAY_MS);
    }

    /**
     * Notes when the user touches the Public or Members only chip, so their choice is kept.
     * Taps made here use performClick() and never pass through this.
     */
    private static void watchChipTouches() {
        Activity activity = Utils.getActivity();
        if (activity == null) return;
        Window window = activity.getWindow();
        if (window == null || watchedWindows.containsKey(window)) return;
        Window.Callback original = window.getCallback();
        if (original == null) return;
        window.setCallback((Window.Callback) Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(), new Class<?>[]{Window.Callback.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("dispatchTouchEvent")) {
                        onTouch(window, (MotionEvent) args[0]);
                    }
                    try {
                        return method.invoke(original, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                }));
        watchedWindows.put(window, Boolean.TRUE);
    }

    private static void onTouch(Window window, MotionEvent event) {
        try {
            if (event.getActionMasked() != MotionEvent.ACTION_UP) return;
            final String browseId = RootView.getBrowseId();
            if (!browseId.startsWith("UC")) return;
            View root = window.getDecorView();
            final int x = (int) event.getRawX();
            final int y = (int) event.getRawY();
            if (touches(findChip(root, PUBLIC_LABEL), x, y) || touches(findChip(root, MEMBERS_LABEL), x, y)) {
                Logger.printDebug(() -> "User picked a filter chip on " + browseId);
                userChoiceBrowseId = browseId;
            }
        } catch (Exception ex) {
            Logger.printException(() -> "ChannelPublicVideosFilter onTouch failure", ex);
        }
    }

    private static boolean touches(@Nullable View view, int x, int y) {
        if (view == null) return false;
        Rect rect = new Rect();
        return view.getGlobalVisibleRect(rect) && rect.contains(x, y);
    }

    private static void trySelectPublic(String browseId, int attempt) {
        try {
            if (!browseId.equals(RootView.getBrowseId())) {
                return; // Left the channel.
            }
            if (browseId.equals(userChoiceBrowseId)) {
                return; // The user picked a filter (or none) themselves.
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
            readChipFills(activity.getWindow(), publicChip, membersChip, (pubLum, memLum) -> {
                Logger.printDebug(() -> "Chip luminance: public=" + pubLum + " members=" + memLum);
                if (pubLum < 0 || Math.abs(pubLum - memLum) > 60) {
                    return; // Unknown, or Public / Members only already selected.
                }
                if (!browseId.equals(RootView.getBrowseId()) || browseId.equals(userChoiceBrowseId)) {
                    return;
                }
                final long now = System.currentTimeMillis();
                if (now - lastTapMs < 2000) {
                    return; // Give the last tap time to take effect.
                }
                lastTapMs = now;
                Logger.printDebug(() -> "Selecting Public chip for " + browseId);
                publicChip.performClick();
            });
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

    private interface ChipFills {
        void onRead(int publicLuminance, int membersLuminance);
    }

    /**
     * Reads each chip's fill from the screen, near its left edge (away from the label).
     * Chips are drawn by their parent, so drawing the chip view itself gives nothing.
     */
    private static void readChipFills(Window window, View publicChip, View membersChip, ChipFills callback) {
        Rect pub = new Rect();
        Rect mem = new Rect();
        if (!publicChip.getGlobalVisibleRect(pub) || !membersChip.getGlobalVisibleRect(mem)) {
            callback.onRead(-1, -1);
            return;
        }
        final int[] windowPos = new int[2];
        window.getDecorView().getLocationOnScreen(windowPos);
        final int inset = Utils.dipToPixels(4);
        Rect area = new Rect(pub);
        area.union(mem);
        area.offset(-windowPos[0], -windowPos[1]);
        Bitmap bitmap = Bitmap.createBitmap(area.width(), area.height(), Bitmap.Config.ARGB_8888);
        PixelCopy.request(window, area, bitmap, result -> {
            int pubLum = -1, memLum = -1;
            if (result == PixelCopy.SUCCESS) {
                pubLum = luminance(sample(bitmap, pub.left + inset - windowPos[0] - area.left, pub.centerY() - windowPos[1] - area.top));
                memLum = luminance(sample(bitmap, mem.left + inset - windowPos[0] - area.left, mem.centerY() - windowPos[1] - area.top));
            }
            bitmap.recycle();
            callback.onRead(pubLum, memLum);
        }, new Handler(Looper.getMainLooper()));
    }

    private static int sample(Bitmap bitmap, int x, int y) {
        x = Math.max(0, Math.min(x, bitmap.getWidth() - 1));
        y = Math.max(0, Math.min(y, bitmap.getHeight() - 1));
        return bitmap.getPixel(x, y);
    }

    private static int luminance(int color) {
        // Treat transparent as the page background (light or dark gives the same comparison).
        int alpha = Color.alpha(color);
        return (Color.red(color) * 299 + Color.green(color) * 587 + Color.blue(color) * 114) / 1000 * alpha / 255;
    }
}
