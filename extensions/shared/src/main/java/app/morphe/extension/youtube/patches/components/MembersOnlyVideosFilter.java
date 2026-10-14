package app.morphe.extension.youtube.patches.components;

import app.morphe.extension.shared.patches.components.Filter;
import app.morphe.extension.shared.patches.components.StringFilterGroup;
import app.morphe.extension.youtube.settings.Settings;
import app.morphe.extension.youtube.shared.RootView;

/**
 * Hides members-only videos in a channel's video grid.
 * <p>
 * Each video card is a {@code video_lockup} inside a {@code rich_grid_row}. Members-only cards
 * carry a star badge icon next to the "Members only" label; the icon name is language independent.
 */
@SuppressWarnings("unused")
public final class MembersOnlyVideosFilter extends Filter {

    private static final String[] MEMBERS_ONLY_MARKERS = {
            "yt_fill_experimental_star_circle",
            "yt_fill_star_circle",
    };

    public MembersOnlyVideosFilter() {
        addPathCallbacks(
                new StringFilterGroup(
                        Settings.HIDE_MEMBERS_ONLY_VIDEOS,
                        "rich_grid_row.eml"
                )
        );
    }

    @Override
    public boolean isFiltered(String path, String identifier, String allValue, byte[] buffer,
                              StringFilterGroup matchedGroup, FilterContentType contentType, int contentIndex) {
        // Channel pages only (browse ids of channels start with UC).
        if (!RootView.getBrowseId().startsWith("UC")) {
            return false;
        }

        // Thumbnail/metadata children of a card are never filtered on their own.
        if (path.contains("video_lockup_")) {
            return false;
        }

        final String content = new String(buffer);

        if (!path.contains("video_lockup.eml")) {
            // Row level: hide the whole row (no empty gap) when every video in it is members-only.
            // Mixed rows fall through to the per-card check below.
            boolean anyCard = false;
            String[] cards = content.split("video_lockup\\.eml");
            for (int i = 1; i < cards.length; i++) {
                if (!cards[i].contains("i.ytimg.com/vi/")) continue;
                anyCard = true;
                if (!isMembersOnly(cards[i])) {
                    return false;
                }
            }
            return anyCard;
        }

        // Card level (rows that mix normal and members-only videos).
        return isMembersOnly(content);
    }

    private static boolean isMembersOnly(String content) {
        for (String marker : MEMBERS_ONLY_MARKERS) {
            if (content.contains(marker)) {
                return true;
            }
        }
        return content.contains("Members only");
    }
}
