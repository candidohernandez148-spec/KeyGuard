// SPDX-License-Identifier: GPL-3.0-only
package app.morphe.extension.tiktok.feedfilter;

import app.morphe.extension.tiktok.blockauthor.Reflect;
import app.morphe.extension.tiktok.settings.Settings;
import com.ss.android.ugc.aweme.feed.model.Aweme;

/** Only attached to FollowFeedList. Leave missing and future status codes alone. */
public final class KeyGuardFollowing implements IFilter {
    static final KeyGuardFollowing INSTANCE = new KeyGuardFollowing();

    public boolean getEnabled() {
        return "following".equals(Settings.START_PAGE.get());
    }

    public boolean getFiltered(Aweme video) {
        if (video == null) return false;
        Object author = Reflect.property(video, "getAuthor", "author");
        if (author == null) return false;
        Object status = Reflect.property(author, "getFollowStatus", "followStatus");
        return status instanceof Number && ((Number) status).doubleValue() == 0.0;
    }
}
