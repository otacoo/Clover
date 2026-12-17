/*
 * Clover - 4chan browser https://github.com/Floens/Clover/
 * Copyright (C) 2014  Floens
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.otacoo.chan.core.presenter;

import static org.otacoo.chan.utils.AndroidUtils.getString;

import android.text.TextUtils;

import com.google.android.material.snackbar.Snackbar;

import org.otacoo.chan.Chan;
import org.otacoo.chan.R;
import org.otacoo.chan.core.database.DatabaseManager;
import org.otacoo.chan.core.database.DatabaseSavedReplyManager;
import org.otacoo.chan.core.exception.ChanLoaderException;
import org.otacoo.chan.core.manager.WatchManager;
import org.otacoo.chan.core.manager.FilterType;
import org.otacoo.chan.core.model.orm.Filter;
import org.otacoo.chan.core.model.ChanThread;
import org.otacoo.chan.core.model.Post;
import org.otacoo.chan.core.model.PostHttpIcon;
import org.otacoo.chan.core.model.PostImage;
import org.otacoo.chan.core.model.PostLinkable;
import org.otacoo.chan.core.model.orm.Board;
import org.otacoo.chan.core.model.orm.History;
import org.otacoo.chan.core.model.orm.Loadable;
import org.otacoo.chan.core.model.orm.Pin;
import org.otacoo.chan.core.model.orm.SavedReply;
import org.otacoo.chan.core.pool.ChanLoaderFactory;
import org.otacoo.chan.core.settings.ChanSettings;
import org.otacoo.chan.core.site.Site;
import org.otacoo.chan.core.site.SiteActions;
import org.otacoo.chan.core.site.http.DeleteRequest;
import org.otacoo.chan.core.site.http.DeleteResponse;
import org.otacoo.chan.core.site.http.HttpCall;
import org.otacoo.chan.core.site.loader.ChanThreadLoader;
import org.otacoo.chan.core.site.parser.CommentParser;
import org.otacoo.chan.core.site.sites.chan4.Chan4;
import org.otacoo.chan.core.site.sites.chan4.Chan4ArchiveFetcher;
import org.otacoo.chan.ui.adapter.PostAdapter;
import org.otacoo.chan.ui.adapter.PostsFilter;
import org.otacoo.chan.ui.cell.PostCellInterface;
import org.otacoo.chan.ui.cell.ThreadStatusCell;
import org.otacoo.chan.ui.helper.PostHelper;
import org.otacoo.chan.ui.layout.ThreadListLayout;
import org.otacoo.chan.ui.view.FloatingMenuItem;
import org.otacoo.chan.ui.view.ThumbnailView;
import org.otacoo.chan.utils.AndroidUtils;
import org.otacoo.chan.utils.Time;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

public class ThreadPresenter implements
        ChanThreadLoader.ChanLoaderCallback,
        PostAdapter.PostAdapterCallback,
        PostCellInterface.PostCellCallback,
        ThreadStatusCell.Callback,
        ThreadListLayout.ThreadListLayoutPresenterCallback {
    private static final int POST_OPTION_QUOTE = 0;
    private static final int POST_OPTION_QUOTE_TEXT = 1;
    private static final int POST_OPTION_INFO = 2;
    private static final int POST_OPTION_LINKS = 3;
    private static final int POST_OPTION_COPY_TEXT = 4;
    private static final int POST_OPTION_REPORT = 5;
    private static final int POST_OPTION_HIGHLIGHT_ID = 6;
    private static final int POST_OPTION_DELETE = 7;
    private static final int POST_OPTION_SAVE = 8;
    private static final int POST_OPTION_PIN = 9;
    private static final int POST_OPTION_SHARE = 10;
    private static final int POST_OPTION_HIGHLIGHT_TRIPCODE = 11;
    private static final int POST_OPTION_HIDE = 12;
    private static final int POST_OPTION_OPEN_BROWSER = 13;
    private static final int POST_OPTION_EXTRA = 15;
    private static final int POST_OPTION_UNSAVE = 16;
    private static final int POST_OPTION_MARK_ID = 17;
    private static final int POST_OPTION_FILTER_MENU = 19;
    private static final int POST_OPTION_FILTER_ID = 21;
    private static final int POST_OPTION_FILTER_NAME = 22;
    private static final int POST_OPTION_FILTER_IMAGE_MD5 = 23;
    private static final int POST_OPTION_HIDE_MENU = 24;
    private static final int POST_OPTION_HIDE_POST = 25;
    private static final int POST_OPTION_HIDE_ID = 26;
    private static final int POST_OPTION_FILTER_IMAGE_DIMENSIONS = 27;
    private static final int POST_OPTION_FILTER_IMAGE_FILESIZE = 28;
    private static final int POST_OPTION_FILTER_COMMENT = 29;

    private ThreadPresenterCallback threadPresenterCallback;
    private WatchManager watchManager;
    private DatabaseManager databaseManager;
    private ChanLoaderFactory chanLoaderFactory;

    private Loadable loadable;
    private ChanThreadLoader chanLoader;
    private boolean searchOpen;
    private String searchQuery;
    private PostsFilter.Order order = PostsFilter.Order.BUMP;
    private boolean historyAdded;
    private boolean ignoreLastViewedUpdates = false;
    private boolean inForeground = true;
    private boolean suppressNextNewPostsNotification = false;
    private boolean pendingBackgroundData = false;

    // Post no of the first post of the batch the new posts bar is showing;
    // the VIEW button jumps to this post instead of guessing from lastViewed
    private int firstNewPostNo = -1;

    private int preSearchIndex = -1;
    private int preSearchTop = 0;

    private boolean archiveLoading = false;
    private static final long ARCHIVE_FETCH_INTERVAL_MS = 10 * 60 * 1000L;
    private static final Map<String, Long> lastArchiveFetch = new HashMap<>();

    private final Chan4ArchiveFetcher.UnlockPresenter unlockPresenter = (domain, onUnlocked, onCancelled) ->
            threadPresenterCallback.presentArchiveUnlock(domain, onUnlocked, onCancelled);

    @Inject
    public ThreadPresenter(WatchManager watchManager,
                           DatabaseManager databaseManager,
                           ChanLoaderFactory chanLoaderFactory) {
        this.watchManager = watchManager;
        this.databaseManager = databaseManager;
        this.chanLoaderFactory = chanLoaderFactory;
    }

    public void create(ThreadPresenterCallback threadPresenterCallback) {
        this.threadPresenterCallback = threadPresenterCallback;
    }

    public void showNoContent() {
        threadPresenterCallback.showEmpty();
    }

    public void bindLoadable(Loadable loadable) {
        if (chanLoader != null) {
            unbindLoadable();
        }

        threadPresenterCallback.hidePostsPopup();

        // Reset search state so a catalog search filter doesn't bleed into threads
        searchOpen = !TextUtils.isEmpty(loadable.searchQuery);
        searchQuery = loadable.searchQuery;
        threadPresenterCallback.showSearch(searchOpen);

        int markedNo = loadable.markedNo;
        Pin pin = watchManager.findPinByLoadable(loadable);
        // TODO this isn't true anymore, because all loadables come from one location.
        if (pin != null) {
            // Use the loadable from the pin.
            // This way we can store the list position in the pin loadable,
            // and not in a separate loadable instance.
            loadable = pin.loadable;
            if (markedNo >= 0) {
                loadable.markedNo = markedNo;
            }
        }
        this.loadable = loadable;

        chanLoader = chanLoaderFactory.obtain(loadable, this);

        // Avoid showing the loading screen if we already have the thread in memory (Quick Load)
        if (chanLoader.getThread() == null) {
            threadPresenterCallback.showLoading();
        }
    }

    public void unbindLoadable() {
        if (chanLoader != null) {
            // Flush to guarantee persistence before loading a new thread
            databaseManager.runTask(databaseManager.getDatabaseLoadableManager().flush());

            chanLoader.clearTimer();
            chanLoaderFactory.release(chanLoader, this);
            chanLoader = null;
            loadable = null;
            historyAdded = false;
            // An in-flight archive fetch for the previous thread no longer applies.
            archiveLoading = false;

            firstNewPostNo = -1;
            threadPresenterCallback.showNewPostsNotification(false, -1);
        }
    }

    public boolean isBound() {
        return chanLoader != null;
    }

    public void requestInitialData() {
        if (chanLoader.getThread() == null) {
            requestData();
        } else {
            chanLoader.quickLoad();
        }
    }

    public void requestData() {
        if (chanLoader == null) return;
        threadPresenterCallback.showLoading();
        chanLoader.requestData();
    }

    public void onForegroundChanged(boolean foreground) {
        inForeground = foreground;
        if (chanLoader != null) {
            if (foreground && isWatching()) {
                chanLoader.requestMoreDataAndResetTimer();
                if (chanLoader.getThread() != null) {
                    // Show loading indicator in the status cell
                    showPosts();
                }
                pendingBackgroundData = false;
            } else if (foreground && pendingBackgroundData && chanLoader.getThread() != null) {
                // Data (e.g. an archived-thread restore) arrived while backgrounded
                // and would otherwise never display since watching is off.
                pendingBackgroundData = false;
                showPosts();
            } else {
                chanLoader.clearTimer();
            }
        }
    }

    public boolean pin() {
        Pin pin = watchManager.findPinByLoadable(loadable);
        if (pin == null) {
            if (chanLoader.getThread() != null) {
                Post op = chanLoader.getThread().op;
                watchManager.createPin(loadable, op);
            }
        } else {
            watchManager.deletePin(pin);
        }
        return isPinned();
    }

    public boolean isPinned() {
        return watchManager.findPinByLoadable(loadable) != null;
    }

    public void onSearchVisibilityChanged(boolean visible) {
        if (visible && !searchOpen) {
            int[] pos = threadPresenterCallback.getCurrentPosition();
            preSearchIndex = pos[0];
            preSearchTop = pos[1];
        }

        searchOpen = visible;
        threadPresenterCallback.showSearch(visible);
        if (!visible) {
            searchQuery = null;
        }

        if (chanLoader != null && chanLoader.getThread() != null) {
            showPosts();
            if (!visible && preSearchIndex >= 0) {
                threadPresenterCallback.restoreScrollPosition(preSearchIndex, preSearchTop);
                preSearchIndex = -1;
            }
        }
    }

    public void onSearchEntered(String entered) {
        if (chanLoader.getThread() != null) {
            searchQuery = entered;
            showPosts();
            if (TextUtils.isEmpty(entered)) {
                threadPresenterCallback.setSearchStatus(null, true, false);
                if (preSearchIndex >= 0) {
                    threadPresenterCallback.restoreScrollPosition(preSearchIndex, preSearchTop);
                }
            } else {
                threadPresenterCallback.setSearchStatus(entered, false, false);
            }
        }
    }

    public void setOrder(PostsFilter.Order order) {
        if (this.order != order) {
            this.order = order;
            if (chanLoader != null) {
                ChanThread thread = chanLoader.getThread();
                if (thread != null) {
                    scrollTo(0, false);
                    showPosts();
                }
            }
        }
    }

    public void refreshUI() {
        if (chanLoader.getThread() != null) {
            showPosts();
        }
    }

    public void showAlbum() {
        List<Post> posts = threadPresenterCallback.getDisplayingPosts();
        int[] pos = threadPresenterCallback.getCurrentPosition();
        int displayPosition = pos[0];

        List<PostImage> images = new ArrayList<>();
        int index = 0;
        for (int i = 0; i < posts.size(); i++) {
            Post item = posts.get(i);
            if (!item.images.isEmpty()) {
                int replyCount;
                synchronized (item.repliesFrom) {
                    replyCount = item.repliesFrom.size();
                }
                for (PostImage image : item.images) {
                    image.replyCount = replyCount;
                    images.add(image);
                }
            }
            if (i == displayPosition) {
                index = images.size();
            }
        }

        threadPresenterCallback.showAlbum(images, index);
    }

    @Override
    public Loadable getLoadable() {
        return loadable;
    }

    /*
     * ChanThreadLoader callbacks
     */
    @Override
    public void onChanLoaderData(ChanThread result) {
        if (!inForeground) {
            // Screen is off: PinWatcher (separate listener) still updates pin counts.
            // Remember the data so it can be shown when coming back to foreground.
            pendingBackgroundData = true;
            return;
        }
        pendingBackgroundData = false;

        if (isWatching()) {
            chanLoader.setTimer();
        }

        // Apply auto-search carried by cross-board catalog links (e.g. >>>/aco/sdg).
        // Must be done here, not in loadThread(), because onSearchEntered() requires
        // chanLoader.getThread() to be non-null to have any effect.
        if (loadable.searchQuery != null && searchQuery == null) {
            searchOpen = true;
            searchQuery = loadable.searchQuery;
            threadPresenterCallback.showSearch(true);
            threadPresenterCallback.setSearchStatus(loadable.searchQuery, false, false);
            loadable.searchQuery = null; // consume so a later refresh doesn't re-apply it
        }

        if (loadable.isCatalogMode()) {
            for (Post post : result.posts) {
                if (post.filterWatch) {
                    Loadable pinLoadable = databaseManager.getDatabaseLoadableManager().get(Loadable.forThread(loadable.site, post.board, post.no));
                    if (watchManager.findPinByLoadable(pinLoadable) == null) {
                        watchManager.createPin(pinLoadable, post);
                    }
                }
            }
        }

        if (loadable.isThreadMode() && (loadable.title == null || loadable.title.isEmpty())
                && !result.posts.isEmpty()) {
            loadable.title = PostHelper.getTitle(result.posts.get(0), loadable);
        }

        showPosts();

        maybeFetchDeletedPostsAutomatically(result);

        if (loadable.isThreadMode()) {
            int lastLoaded = loadable.lastLoaded;
            List<Post> posts = result.posts;
            int more = 0;
            if (lastLoaded > 0) {
                for (int i = 0; i < posts.size(); i++) {
                    Post post = posts.get(i);
                    if (post.no == lastLoaded) {
                        more = posts.size() - i - 1;
                        break;
                    }
                }
            }
            loadable.setLastLoaded(posts.get(posts.size() - 1).no);

            if (more > 0) {
                if (suppressNextNewPostsNotification) {
                    suppressNextNewPostsNotification = false;
                } else {
                    // Remember the top of the new batch for the VIEW button;
                    // keep the earliest when several batches accumulate
                    int batchFirst = posts.get(posts.size() - more).no;
                    if (firstNewPostNo < 0 || batchFirst < firstNewPostNo) {
                        firstNewPostNo = batchFirst;
                    }
                    threadPresenterCallback.showNewPostsNotification(true, more);
                }
            }
        }

        if (loadable.markedNo >= 0) {
            Post markedPost = findPostById(loadable.markedNo);
            if (markedPost != null) {
                highlightPost(markedPost);
                scrollToPost(markedPost, false);
            }
            loadable.markedNo = -1;
        }

        addHistory();
    }

    @Override
    public void onChanLoaderError(ChanLoaderException error) {
        threadPresenterCallback.showError(error);
    }

    public boolean isArchiveLoading() {
        return archiveLoading;
    }

    /**
     * Whether archive fetching is available for the current thread: the site
     * must declare per-board ARCHIVE support (not just be a Chan4 instance).
     */
    private boolean archiveFetchSupported() {
        return loadable != null && loadable.isThreadMode() && loadable.board != null
                && loadable.site != null
                && loadable.site.boardFeature(Site.BoardFeature.ARCHIVE, loadable.board);
    }

    /**
     * Fetches the thread from the archives and replaces the live
     * thread with the archived copy. No further polling happens afterwards.
     */
    public void loadFromArchive() {
        if (chanLoader == null || loadable == null || archiveLoading) return;
        if (!archiveFetchSupported()) return;
        final ChanThreadLoader fetchLoader = chanLoader;
        final Loadable fetchLoadable = loadable;
        archiveLoading = true;
        threadPresenterCallback.showLoading();
        Chan4ArchiveFetcher.fetchThreadPosts(fetchLoadable, new Chan4ArchiveFetcher.Callback() {
            @Override
            public void onSuccess(List<Post> posts) {
                // Ignore a result that arrives after switching to another thread.
                if (chanLoader != fetchLoader) return;
                archiveLoading = false;
                if (fetchLoadable.title == null || fetchLoadable.title.isEmpty()) {
                    fetchLoadable.title = PostHelper.getTitle(posts.get(0), fetchLoadable);
                }
                ChanThread archivedThread = new ChanThread(fetchLoadable, new ArrayList<>(posts));
                // The loader normally sets op in processResponse; do it here
                // or addHistory() NPEs on a null op.
                Post op = posts.get(0);
                archivedThread.op = op;
                archivedThread.closed = op.isClosed();
                archivedThread.archived = op.isArchived();
                fetchLoader.setArchivedThread(archivedThread);
                AndroidUtils.showThemedSnackbar(
                        getString(R.string.thread_archive_restored), Snackbar.LENGTH_LONG);
            }

            @Override
            public void onFailure(String message) {
                if (chanLoader != fetchLoader) return;
                archiveLoading = false;
                threadPresenterCallback.showArchiveError(message);
            }
        }, unlockPresenter);
    }

    // Recomputes repliesFrom across the given posts (same logic as
    // ChanReaderRequest): inserted/restored archive posts must take part
    // in the reply graph, otherwise replies to/from them are invisible.
    private void rebuildRepliesFrom(List<Post> posts) {
        Map<Integer, Post> postsByNo = new HashMap<>();
        for (int i = 0; i < posts.size(); i++) {
            postsByNo.put(posts.get(i).no, posts.get(i));
        }

        Map<Integer, List<Integer>> replies = new HashMap<>();
        for (int i = 0; i < posts.size(); i++) {
            Post sourcePost = posts.get(i);
            for (int replyTo : sourcePost.repliesTo) {
                List<Integer> value = replies.get(replyTo);
                if (value == null) {
                    value = new ArrayList<>(3);
                    replies.put(replyTo, value);
                }
                value.add(sourcePost.no);
            }
        }

        for (Map.Entry<Integer, List<Integer>> entry : replies.entrySet()) {
            Post subject = postsByNo.get(entry.getKey());
            // Sometimes a post replies to a ghost, a post that doesn't exist.
            if (subject != null) {
                synchronized (subject.repliesFrom) {
                    subject.repliesFrom.clear();
                    subject.repliesFrom.addAll(entry.getValue());
                }
            }
        }
    }

    /**
     * Fetches the thread from the archives and merges the result into the
     * current thread: posts missing from the live thread are inserted at their
     * original positions (marked deleted, rendered greyed), and posts whose
     * file was removed on 4chan get their image restored from the archive.
     */
    public void fetchDeletedPostsFromArchive() {
        if (chanLoader == null || loadable == null || archiveLoading) return;
        ChanThread thread = chanLoader.getThread();
        if (thread == null || loadable.isCatalogMode()) return;
        if (!archiveFetchSupported()) return;
        final ChanThreadLoader fetchLoader = chanLoader;
        archiveLoading = true;
        Chan4ArchiveFetcher.fetchThreadPosts(loadable, new Chan4ArchiveFetcher.Callback() {
            @Override
            public void onSuccess(List<Post> posts) {
                // Ignore a result that arrives after switching to another thread.
                if (chanLoader != fetchLoader) return;
                archiveLoading = false;
                ChanThread current = fetchLoader.getThread();
                if (current == null) return;

                Map<Integer, Post> currentByNo = new HashMap<>();
                for (Post post : current.posts) {
                    currentByNo.put(post.no, post);
                }

                List<Post> merged = new ArrayList<>(current.posts);
                int added = 0;
                int restored = 0;
                for (Post archived : posts) {
                    Post existing = currentByNo.get(archived.no);
                    if (existing == null) {
                        // Deleted on 4chan entirely: insert greyed at its place.
                        archived.deleted.set(true);
                        merged.add(archived);
                        added++;
                    } else if (!existing.deleted.get()
                            && (existing.fileDeleted || existing.images.isEmpty())
                            && !archived.images.isEmpty()) {
                        // Post still lives, but 4chan removed its file:
                        // swap in the archived copy with the image intact.
                        int index = merged.indexOf(existing);
                        if (index >= 0) {
                            merged.set(index, archived);
                        }
                        restored++;
                    }
                }

                if (added > 0 || restored > 0) {
                    Collections.sort(merged, (a, b) -> Integer.compare(a.no, b.no));
                    current.posts.clear();
                    current.posts.addAll(merged);
                    rebuildRepliesFrom(merged);
                    if (!merged.isEmpty()) {
                        Post newOp = null;
                        if (current.op != null) {
                            for (Post p : merged) {
                                if (p.no == current.op.no) {
                                    newOp = p;
                                    break;
                                }
                            }
                        }
                        if (newOp == null) {
                            for (Post p : merged) {
                                if (p.isOP) {
                                    newOp = p;
                                    break;
                                }
                            }
                        }
                        current.op = newOp != null ? newOp : merged.get(0);
                    }
                    showPosts();

                    if (added > 0 && restored > 0) {
                        AndroidUtils.showThemedSnackbar(
                                AndroidUtils.getAppContext().getString(
                                        R.string.thread_archive_deleted_restored, added)
                                        + " " + AndroidUtils.getAppContext().getString(
                                        R.string.thread_archive_images_restored, restored),
                                Snackbar.LENGTH_LONG);
                    } else if (added > 0) {
                        AndroidUtils.showThemedSnackbar(
                                AndroidUtils.getAppContext().getString(
                                        R.string.thread_archive_deleted_restored, added),
                                Snackbar.LENGTH_LONG);
                    } else {
                        AndroidUtils.showThemedSnackbar(
                                AndroidUtils.getAppContext().getString(
                                        R.string.thread_archive_images_restored, restored),
                                Snackbar.LENGTH_LONG);
                    }
                } else {
                    AndroidUtils.showThemedSnackbar(
                            getString(R.string.thread_archive_deleted_none), Snackbar.LENGTH_LONG);
                }
            }

            @Override
            public void onFailure(String message) {
                if (chanLoader != fetchLoader) return;
                archiveLoading = false;
                AndroidUtils.showThemedSnackbar(message, Snackbar.LENGTH_LONG);
            }
        }, unlockPresenter);
    }

    // Only when the app already knows posts were deleted, to minimize archive
    // connections. Rate limited per thread.
    private void maybeFetchDeletedPostsAutomatically(ChanThread result) {
        if (!ChanSettings.fetchDeletedPostsAutomatically.get()) return;
        if (loadable == null || chanLoader == null || archiveLoading) return;
        if (chanLoader.isArchiveLoaded() || result == null || result.posts.isEmpty()) return;
        if (!loadable.isThreadMode() || !archiveFetchSupported()) return;

        boolean deletionsKnown = false;
        for (Post post : result.posts) {
            if (post.deleted.get()) {
                deletionsKnown = true;
                break;
            }
        }
        if (!deletionsKnown) {
            Post op = result.op;
            if (op != null && op.getReplies() > result.posts.size()) {
                deletionsKnown = true;
            }
        }
        if (!deletionsKnown) return;

        String key = loadable.boardCode + ":" + loadable.no;
        long now = System.currentTimeMillis();
        Long last = lastArchiveFetch.get(key);
        if (last != null && now - last < ARCHIVE_FETCH_INTERVAL_MS) return;
        lastArchiveFetch.put(key, now);

        fetchDeletedPostsFromArchive();
    }

    /*
     * PostAdapter callbacks
     */
    @Override
    public void onListScrolledToBottom() {
        if (loadable.isThreadMode() && !ignoreLastViewedUpdates) {
            if (chanLoader == null || chanLoader.getThread() == null) return;
            List<Post> posts = chanLoader.getThread().posts;
            loadable.setLastViewed(posts.get(posts.size() - 1).no);
        }

        Pin pin = watchManager.findPinByLoadable(loadable);
        if (pin != null) {
            watchManager.onBottomPostViewed(pin);
        }

        firstNewPostNo = -1;
        threadPresenterCallback.showNewPostsNotification(false, -1);
    }

    public void onPostSeen(int postNo) {
        if (loadable == null) return;
        if (loadable.isThreadMode() && !ignoreLastViewedUpdates) {
            loadable.setLastViewed(Math.max(loadable.lastViewed, postNo));
            
            Pin pin = watchManager.findPinByLoadable(loadable);
            if (pin != null) {
                watchManager.onPostSeen(pin, postNo);
            }
        }
    }

    public void onNewPostsViewClicked() {
        // Jump to the start of the new posts; fall back to lastViewed if that
        // post is gone (deleted, filtered out).
        int anchorNo = firstNewPostNo;
        firstNewPostNo = -1;
        Post post = findPostById(anchorNo >= 0 ? anchorNo : loadable.lastViewed);
        int position = post != null ? threadPresenterCallback.getThreadListPosition(post) : -1;
        if (position >= 0) {
            threadPresenterCallback.scrollToUnread(position);
        } else {
            scrollTo(-1, true);
        }
    }

    public void scrollTo(int displayPosition, boolean smooth) {
        threadPresenterCallback.scrollTo(displayPosition, smooth);
    }

    public void scrollToImage(PostImage postImage, boolean smooth) {
        if (!searchOpen) {
            int position = -1;
            List<Post> posts = threadPresenterCallback.getDisplayingPosts();

            out:
            for (int i = 0; i < posts.size(); i++) {
                Post post = posts.get(i);
                if (!post.images.isEmpty()) {
                    for (int j = 0; j < post.images.size(); j++) {
                        if (post.images.get(j) == postImage) {
                            position = i;
                            break out;
                        }
                    }
                }
            }
            if (position >= 0) {
                scrollTo(position, smooth);
            }
        }
    }

    public void scrollToPost(Post needle, boolean smooth) {
        int position = -1;
        List<Post> posts = threadPresenterCallback.getDisplayingPosts();
        for (int i = 0; i < posts.size(); i++) {
            Post post = posts.get(i);
            if (post.no == needle.no) {
                position = i;
                break;
            }
        }
        if (position >= 0) {
            scrollTo(position, smooth);
        }
    }

    public void highlightPost(Post post) {
        threadPresenterCallback.highlightPost(post);
    }

    public void selectPost(int post) {
        threadPresenterCallback.selectPost(post);
    }

    public void selectPostImage(PostImage postImage) {
        List<Post> posts = threadPresenterCallback.getDisplayingPosts();
        for (int i = 0; i < posts.size(); i++) {
            Post post = posts.get(i);

            if (!post.images.isEmpty()) {
                for (int j = 0; j < post.images.size(); j++) {
                    if (post.images.get(j).equalUrl(postImage)) {
                        scrollToPost(post, false);
                        highlightPost(post);
                        return;
                    }
                }
            }
        }
    }

    /*
     * PostView callbacks
     */
    @Override
    public void onPostClicked(Post post) {
        if (loadable.isCatalogMode()) {
            Loadable threadLoadable = databaseManager.getDatabaseLoadableManager().get(Loadable.forThread(loadable.site, post.board, post.no));
            threadLoadable.title = PostHelper.getTitle(post, loadable);
            threadPresenterCallback.showThread(threadLoadable);
        } else {
            if (searchOpen) {
                searchQuery = null;
                showPosts();
                threadPresenterCallback.setSearchStatus(null, false, true);
                threadPresenterCallback.showSearch(false);
                highlightPost(post);
                scrollToPost(post, false);
            } else {
                threadPresenterCallback.postClicked(post);
            }
        }
    }

    @Override
    public void onThumbnailClicked(Post post, PostImage postImage, ThumbnailView thumbnail) {
        List<PostImage> images = new ArrayList<>();
        int index = -1;
        List<Post> posts = threadPresenterCallback.getDisplayingPosts();
        for (int i = 0; i < posts.size(); i++) {
            Post item = posts.get(i);

            if (!item.images.isEmpty()) {
                int replyCount;
                synchronized (item.repliesFrom) {
                    replyCount = item.repliesFrom.size();
                }
                for (int j = 0; j < item.images.size(); j++) {
                    PostImage image = item.images.get(j);
                    image.replyCount = replyCount;
                    images.add(image);
                    if (image.equalUrl(postImage)) {
                        index = images.size() - 1;
                    }
                }
            }
        }

        if (images.isEmpty()) {
            images.add(postImage);
            index = 0;
        }
        threadPresenterCallback.showImages(images, index, chanLoader.getLoadable(), thumbnail);
    }

    @Override
    public Object onPopulatePostOptions(Post post, List<FloatingMenuItem> menu,
                                        List<FloatingMenuItem> extraMenu) {
        if (!loadable.isThreadMode()) {
            menu.add(new FloatingMenuItem(POST_OPTION_PIN, R.string.action_pin));
        } else {
            menu.add(new FloatingMenuItem(POST_OPTION_QUOTE, R.string.post_quote));
            menu.add(new FloatingMenuItem(POST_OPTION_QUOTE_TEXT, R.string.post_quote_text));
        }

        if (!loadable.isThreadMode() || !post.isOP) {
            if (TextUtils.isEmpty(post.id)) {
                menu.add(new FloatingMenuItem(POST_OPTION_HIDE, R.string.post_hide));
            } else {
                menu.add(new FloatingMenuItem(POST_OPTION_HIDE_MENU, R.string.post_hide));
            }
        }

        if (loadable.getSite().feature(Site.Feature.POST_REPORT)) {
            menu.add(new FloatingMenuItem(POST_OPTION_REPORT, R.string.post_report));
        }

        if (loadable.isThreadMode()) {
            if (!TextUtils.isEmpty(post.id)) {
                menu.add(new FloatingMenuItem(POST_OPTION_HIGHLIGHT_ID, R.string.post_highlight_id));
                menu.add(new FloatingMenuItem(POST_OPTION_MARK_ID, R.string.post_mark_my_id));
            }

            if (!TextUtils.isEmpty(post.tripcode)) {
                menu.add(new FloatingMenuItem(POST_OPTION_HIGHLIGHT_TRIPCODE, R.string.post_highlight_tripcode));
            }
        }

        List<FloatingMenuItem> filterMenu = new ArrayList<>();
        if (!TextUtils.isEmpty(post.id)) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_ID, R.string.post_filter_id));
        }
        if (!TextUtils.isEmpty(post.name)) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_NAME, R.string.post_filter_name));
        }
        if (!TextUtils.isEmpty(post.comment) && !post.comment.toString().trim().isEmpty()) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_COMMENT, R.string.post_filter_comment));
        }
        if (firstImageMd5(post) != null) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_IMAGE_MD5, R.string.post_filter_image_md5));
        }
        if (firstImageDimensions(post) != null) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_IMAGE_DIMENSIONS, R.string.post_filter_dimensions));
        }
        if (firstImageSize(post) != null) {
            filterMenu.add(new FloatingMenuItem(POST_OPTION_FILTER_IMAGE_FILESIZE, R.string.post_filter_filesize));
        }
        menu.add(new FloatingMenuItem(POST_OPTION_FILTER_MENU, R.string.post_filter));

        boolean isSaved = databaseManager.getDatabaseSavedReplyManager().isSaved(post.board, post.no);
        if (loadable.site.feature(Site.Feature.POST_DELETE) && isSaved) {
            menu.add(new FloatingMenuItem(POST_OPTION_DELETE, R.string.post_delete));
        }

        if (ChanSettings.accessiblePostInfo.get()) {
            //Accessible info enabled
            menu.add(new FloatingMenuItem(POST_OPTION_INFO, R.string.post_info));
        } else {
            extraMenu.add(new FloatingMenuItem(POST_OPTION_INFO, R.string.post_info));
        }

        menu.add(new FloatingMenuItem(POST_OPTION_EXTRA, R.string.post_more));


        extraMenu.add(new FloatingMenuItem(POST_OPTION_LINKS, R.string.post_show_links));
        extraMenu.add(new FloatingMenuItem(POST_OPTION_OPEN_BROWSER, R.string.action_open_browser));
        extraMenu.add(new FloatingMenuItem(POST_OPTION_SHARE, R.string.post_share));
        extraMenu.add(new FloatingMenuItem(POST_OPTION_COPY_TEXT, R.string.post_copy_text));

        extraMenu.add(new FloatingMenuItem(isSaved ? POST_OPTION_UNSAVE : POST_OPTION_SAVE,
                isSaved ? R.string.unmark_as_my_post : R.string.mark_as_my_post));

        Map<Object, List<FloatingMenuItem>> subMenus = new HashMap<>();
        subMenus.put(POST_OPTION_EXTRA, extraMenu);
        subMenus.put(POST_OPTION_FILTER_MENU, filterMenu);
        if (!TextUtils.isEmpty(post.id) && (!loadable.isThreadMode() || !post.isOP)) {
            List<FloatingMenuItem> hideMenu = new ArrayList<>();
            hideMenu.add(new FloatingMenuItem(POST_OPTION_HIDE_POST, R.string.post_hide_post));
            hideMenu.add(new FloatingMenuItem(POST_OPTION_HIDE_ID, R.string.post_hide_id));
            subMenus.put(POST_OPTION_HIDE_MENU, hideMenu);
        }
        return subMenus;
    }

    private static String firstImageMd5(Post post) {
        if (post.images != null) {
            for (PostImage image : post.images) {
                if (image.fileHash != null && !image.fileHash.isEmpty()) {
                    return image.fileHash;
                }
            }
        }
        return null;
    }

    private static String firstImageDimensions(Post post) {
        if (post.images != null) {
            for (PostImage image : post.images) {
                if (image.imageWidth > 0 && image.imageHeight > 0) {
                    return image.imageWidth + "x" + image.imageHeight;
                }
            }
        }
        return null;
    }

    private static String firstImageSize(Post post) {
        if (post.images != null) {
            for (PostImage image : post.images) {
                if (image.size > 0) {
                    return AndroidUtils.getReadableFileSize(image.size);
                }
            }
        }
        return null;
    }

    public void onPostOptionClicked(Post post, Object id) {
        switch ((Integer) id) {
            case POST_OPTION_QUOTE:
                threadPresenterCallback.hidePostsPopup();
                threadPresenterCallback.quote(post, false);
                break;
            case POST_OPTION_QUOTE_TEXT:
                threadPresenterCallback.hidePostsPopup();
                threadPresenterCallback.quote(post, true);
                break;
            case POST_OPTION_INFO:
                showPostInfo(post);
                break;
            case POST_OPTION_LINKS:
                if (post.linkables.size() > 0) {
                    threadPresenterCallback.showPostLinkables(post);
                }
                break;
            case POST_OPTION_COPY_TEXT:
                threadPresenterCallback.clipboardPost(post);
                break;
            case POST_OPTION_REPORT:
                threadPresenterCallback.openReportView(post);
                break;
            case POST_OPTION_HIGHLIGHT_ID:
                threadPresenterCallback.highlightPostId(post.id);
                break;
            case POST_OPTION_MARK_ID:
                markPostIdAsMine(post.id);
                break;
            case POST_OPTION_HIGHLIGHT_TRIPCODE:
                threadPresenterCallback.highlightPostTripcode(post.tripcode);
                break;
            case POST_OPTION_FILTER_MENU:
                break;
            case POST_OPTION_FILTER_ID: {
                Filter filter = new Filter();
                filter.type = FilterType.ID.flag;
                filter.pattern = post.id;
                threadPresenterCallback.filterPostWithFilter(filter);
                break;
            }
            case POST_OPTION_FILTER_NAME: {
                Filter filter = new Filter();
                filter.type = FilterType.NAME.flag;
                filter.pattern = post.name;
                threadPresenterCallback.filterPostWithFilter(filter);
                break;
            }
            case POST_OPTION_FILTER_COMMENT: {
                // The shown text has reply suffixes like " (OP)" that are not
                // in the post html, drop them so the pattern can match
                String comment = post.comment.toString().trim()
                        .replace(CommentParser.OP_REPLY_SUFFIX, "")
                        .replace(CommentParser.SAVED_REPLY_SUFFIX, "")
                        .replace(CommentParser.EXTERN_THREAD_LINK_SUFFIX, "");
                if (!comment.isEmpty()) {
                    Filter filter = new Filter();
                    filter.type = FilterType.COMMENT.flag;
                    // Quoted so the whole comment is matched as one exact phrase
                    filter.pattern = "\"" + comment + "\"";
                    threadPresenterCallback.filterPostWithFilter(filter);
                }
                break;
            }
            case POST_OPTION_FILTER_IMAGE_MD5: {
                String md5 = firstImageMd5(post);
                if (md5 != null) {
                    Filter filter = new Filter();
                    filter.type = FilterType.MD5.flag;
                    filter.pattern = md5;
                    threadPresenterCallback.filterPostWithFilter(filter);
                }
                break;
            }
            case POST_OPTION_FILTER_IMAGE_DIMENSIONS: {
                String dimensions = firstImageDimensions(post);
                if (dimensions != null) {
                    Filter filter = new Filter();
                    filter.type = FilterType.DIMENSIONS.flag;
                    // Wrapped in slashes so that the pattern is a regex and can be edited.
                    filter.pattern = '/' + dimensions + '/';
                    threadPresenterCallback.filterPostWithFilter(filter);
                }
                break;
            }
            case POST_OPTION_FILTER_IMAGE_FILESIZE: {
                String size = firstImageSize(post);
                if (size != null) {
                    Filter filter = new Filter();
                    filter.type = FilterType.FILESIZE.flag;
                    filter.pattern = '/' + size + '/';
                    threadPresenterCallback.filterPostWithFilter(filter);
                }
                break;
            }
            case POST_OPTION_DELETE:
                requestDeletePost(post);
                break;
            case POST_OPTION_SAVE:
                SavedReply savedReply = savedReplyForPost(post);
                databaseManager.runTask(databaseManager.getDatabaseSavedReplyManager().saveReply(savedReply));
                requestData();
                break;
            case POST_OPTION_UNSAVE:
                SavedReply result = databaseManager.runTask(databaseManager.getDatabaseSavedReplyManager().findSavedReply(post.board, post.no));
                if (result != null) {
                    databaseManager.runTask(databaseManager.getDatabaseSavedReplyManager().unsaveReply(result));
                    requestData();
                }
                break;
            case POST_OPTION_PIN:
                Loadable pinLoadable = databaseManager.getDatabaseLoadableManager().get(Loadable.forThread(loadable.site, post.board, post.no));
                watchManager.createPin(pinLoadable, post);
                break;
            case POST_OPTION_OPEN_BROWSER: {
                String url = loadable.site.resolvable().desktopUrl(loadable, post);
                AndroidUtils.openLink(url);
                break;
            }
            case POST_OPTION_SHARE: {
                String url = loadable.site.resolvable().desktopUrl(loadable, post);
                AndroidUtils.shareLink(url);
                break;
            }
            case POST_OPTION_HIDE:
                threadPresenterCallback.hidePost(post);
                break;
            case POST_OPTION_HIDE_MENU:
                break;
            case POST_OPTION_HIDE_POST:
                threadPresenterCallback.hidePost(post);
                break;
            case POST_OPTION_HIDE_ID:
                threadPresenterCallback.hidePostsById(post);
                break;
        }
    }

    @Override
    public void onPostLinkableClicked(Post post, PostLinkable linkable) {
        if (linkable.type == PostLinkable.Type.QUOTE) {
            Post linked = findPostById((int) linkable.value);
            if (linked != null && !isHidden(linked)) {
                threadPresenterCallback.showPostsPopup(post, Collections.singletonList(linked));
            }
        } else if (linkable.type == PostLinkable.Type.LINK) {
            threadPresenterCallback.openLink((String) linkable.value);
        } else if (linkable.type == PostLinkable.Type.THREAD) {
            PostLinkable.ThreadLink link = (PostLinkable.ThreadLink) linkable.value;

            Board board = loadable.site.board(link.board);
            if (board != null) {
                Loadable thread = databaseManager.getDatabaseLoadableManager().get(Loadable.forThread(board.site, board, link.threadId));
                thread.markedNo = link.postId;

                threadPresenterCallback.hidePostsPopup();

                threadPresenterCallback.showThread(thread);
            }
        } else if (linkable.type == PostLinkable.Type.DEAD) {
            threadPresenterCallback.openArchiveForThreadLink((PostLinkable.ThreadLink) linkable.value);
        } else if (linkable.type == PostLinkable.Type.BOARD) {
            PostLinkable.BoardLink boardLink = (PostLinkable.BoardLink) linkable.value;
            Board board = loadable.site.board(boardLink.board);
            if (board == null) {
                board = Board.fromSiteNameCode(loadable.site, boardLink.board, boardLink.board);
            }

            String scheme = boardLink.originalScheme;
            String host = boardLink.originalHost;
            if (TextUtils.isEmpty(scheme)) scheme = "https";
            if (TextUtils.isEmpty(host)) host = "8chan.moe";

            if (board != null) {
                // Navigate to the board catalog within the app
                Loadable catalogLoadable = databaseManager.getDatabaseLoadableManager()
                        .get(Loadable.forCatalog(board));
                // Carry the catalog search term (e.g. "sdg" from >>>/aco/sdg) so the
                // destination board automatically applies the search on arrival.
                // Decoded to match ChanSettings.PinnedSearch logic in DrawerController.
                String query = boardLink.searchQuery;
                if (query != null && query.contains("%")) {
                    try {
                        query = android.net.Uri.decode(query);
                    } catch (Exception ignored) {}
                }
                catalogLoadable.searchQuery = query;

                threadPresenterCallback.showThread(catalogLoadable);
            } else {
                String fallbackUrl = scheme + "://" + host + "/" + boardLink.board + "/";
                threadPresenterCallback.openLink(fallbackUrl);
            }
        }
    }

    @Override
    public void onPostNoClicked(Post post) {
        threadPresenterCallback.hidePostsPopup();
        threadPresenterCallback.quote(post, false);
        // Scroll the quoted post to the top of the visible area (right below
        // the reply form). The position must come from the thread list, never
        // from the posts popup.
        int index = threadPresenterCallback.getThreadListPosition(post);
        if (index >= 0) {
            threadPresenterCallback.scrollToTopOf(index);
        }
    }

    @Override
    public void onPostSelectionQuoted(Post post, CharSequence quoted) {
        threadPresenterCallback.quote(post, quoted);
    }

    @Override
    public void onShowPostReplies(Post post) {
        List<Post> posts = new ArrayList<>();
        synchronized (post.repliesFrom) {
            for (int no : post.repliesFrom) {
                Post replyPost = findPostById(no);
                if (replyPost != null && !isHidden(replyPost)) {
                    posts.add(replyPost);
                }
            }
        }
        if (posts.size() > 0) {
            threadPresenterCallback.showPostsPopup(post, posts);
        }
    }

    public boolean onShowMyPosts() {
        ChanThread thread = chanLoader.getThread();
        if (thread == null)
            return false;
        DatabaseSavedReplyManager databaseSavedReplyManager = databaseManager.getDatabaseSavedReplyManager();
        List<Post> posts = new ArrayList<>();
        for (Post post : thread.posts) {
            if (databaseSavedReplyManager.isSaved(post.board, post.no)) {
                posts.add(post);
            }
        }
        if (posts.size() > 0) {
            threadPresenterCallback.showPostsPopup(thread.op, posts);
            return true;
        } else {
            return false;
        }
    }

    // Marks every post in the thread with the given poster ID as "ours"
    private void markPostIdAsMine(String id) {
        ChanThread thread = chanLoader.getThread();
        if (thread == null || TextUtils.isEmpty(id)) return;

        DatabaseSavedReplyManager databaseSavedReplyManager = databaseManager.getDatabaseSavedReplyManager();
        List<Post> posts = new ArrayList<>(thread.posts);
        boolean changed = false;
        for (Post post : posts) {
            if (id.equals(post.id) && !databaseSavedReplyManager.isSaved(post.board, post.no)) {
                databaseManager.runTask(databaseSavedReplyManager.saveReply(savedReplyForPost(post)));
                changed = true;
            }
        }
        if (changed) {
            requestData();
        }
    }

    /*
     * ThreadStatusCell callbacks
     */
    @Override
    public long getTimeUntilLoadMore() {
        return chanLoader.getTimeUntilLoadMore();
    }

    @Override
    public boolean isWatching() {
        return loadable.isThreadMode() && ChanSettings.autoRefreshThread.get() &&
                Chan.getInstance().getApplicationInForeground() && chanLoader.getThread() != null &&
                !chanLoader.getThread().closed && !chanLoader.getThread().archived;
    }

    @Override
    public ChanThread getChanThread() {
        return chanLoader == null ? null : chanLoader.getThread();
    }

    @Override
    public void onListStatusClicked() {
        chanLoader.requestMoreDataAndResetTimer();
    }

    @Override
    public void showThread(Loadable loadable) {
        threadPresenterCallback.showThread(loadable);
    }

    @Override
    public void requestNewPostLoad() {
        if (loadable != null && loadable.isThreadMode()) {
            suppressNextNewPostsNotification = true;
            firstNewPostNo = -1;
            threadPresenterCallback.showNewPostsNotification(false, -1);
            chanLoader.requestMoreDataAndResetTimer();
        }
    }

    public void deletePostConfirmed(Post post, boolean onlyImageDelete) {
        threadPresenterCallback.showDeleting();

        SavedReply reply = databaseManager.runTask(
                databaseManager.getDatabaseSavedReplyManager().findSavedReply(post.board, post.no)
        );
        if (reply != null) {
            Site site = loadable.getSite();
            site.actions().delete(new DeleteRequest(post, reply, onlyImageDelete), new SiteActions.DeleteListener() {
                @Override
                public void onDeleteComplete(HttpCall httpPost, DeleteResponse deleteResponse) {
                    String message;
                    if (deleteResponse.deleted) {
                        message = getString(R.string.delete_success);
                    } else if (!TextUtils.isEmpty(deleteResponse.errorMessage)) {
                        message = deleteResponse.errorMessage;
                    } else {
                        message = getString(R.string.delete_error);
                    }
                    threadPresenterCallback.hideDeleting(message);
                }

                @Override
                public void onDeleteError(HttpCall httpCall) {
                    threadPresenterCallback.hideDeleting(getString(R.string.delete_error));
                }
            });
        }
    }

    private void requestDeletePost(Post post) {
        SavedReply reply = databaseManager.runTask(
                databaseManager.getDatabaseSavedReplyManager().findSavedReply(post.board, post.no)
        );
        if (reply != null) {
            threadPresenterCallback.confirmPostDelete(post);
        }
    }

    private void showPostInfo(Post post) {
        StringBuilder text = new StringBuilder();

        for (PostImage image : post.images) {
            text.append("Filename: ")
                    .append(image.filename).append(".").append(image.extension)
                    .append(" \nDimensions: ")
                    .append(image.imageWidth).append("x").append(image.imageHeight)
                    .append("\nSize: ")
                    .append(AndroidUtils.getReadableFileSize(image.size));

            if (image.spoiler) {
                text.append("\nSpoilered");
            }

            text.append("\n");
        }

        text.append("Posted: ").append(PostHelper.getLocalDate(post));

        if (!TextUtils.isEmpty(post.id)) {
            text.append("\nId: ").append(post.id);
        }

        if (!TextUtils.isEmpty(post.tripcode)) {
            text.append("\nTripcode: ").append(post.tripcode);
        }

        if (post.httpIcons != null && !post.httpIcons.isEmpty()) {
            for (PostHttpIcon icon : post.httpIcons) {
                if (icon.url.toString().contains("troll")) {
                    text.append("\nTroll Country: ").append(icon.name);
                } else if (icon.url.toString().contains("country")) {
                    text.append("\nCountry: ").append(icon.name);
                } else if (icon.url.toString().contains("flags")) {
                    text.append("\nFlag: ").append(icon.name);
                } else if (icon.url.toString().contains("minileaf")) {
                    text.append("\n4chan Pass Year: ").append(icon.name);
                }
            }
        }

        if (!TextUtils.isEmpty(post.capcode)) {
            text.append("\nCapcode: ").append(post.capcode);
        }

        threadPresenterCallback.showPostInfo(text.toString());
    }

    private SavedReply savedReplyForPost(Post post) {
        SavedReply savedReply = SavedReply.fromSiteBoardNoPassword(
                post.board.site, post.board, post.no, "");
        savedReply.threadNo = loadable.isThreadMode() ? loadable.no : post.no;
        savedReply.date = post.time > 0 ? post.time * 1000L : Time.get();
        return savedReply;
    }

    private Post findPostById(int id) {
        ChanThread thread = chanLoader.getThread();
        if (thread != null) {
            for (Post post : thread.posts) {
                if (post.no == id) {
                    return post;
                }
            }
        }
        return null;
    }

    private boolean isHidden(Post post) {
        return post.filterRemove || databaseManager.getDatabaseHideManager().isThreadHidden(post);
    }

    private void showPosts() {
        markRemovedQuotes(chanLoader.getThread());
        threadPresenterCallback.showPosts(chanLoader.getThread(), new PostsFilter(order, searchQuery));
    }

    private void markRemovedQuotes(ChanThread thread) {
        if (thread == null || !loadable.isThreadMode()) {
            return;
        }

        Set<Integer> present = new HashSet<>();
        Set<Integer> removed = new HashSet<>();
        for (Post post : thread.posts) {
            present.add(post.no);
            if (post.deleted.get() || isHidden(post)) {
                removed.add(post.no);
            }
        }

        for (Post post : thread.posts) {
            for (PostLinkable linkable : post.linkables) {
                if (linkable.type == PostLinkable.Type.QUOTE) {
                    int no = (int) linkable.value;
                    linkable.setRemoved(removed.contains(no) || !present.contains(no));
                }
            }
        }
    }

    private void addHistory() {
        if (!historyAdded && ChanSettings.historyEnabled.get() && loadable.isThreadMode()) {
            historyAdded = true;
            History history = new History();
            history.loadable = loadable;
            ChanThread thread = chanLoader.getThread();
            PostImage image = thread != null && thread.op != null ? thread.op.image() : null;
            history.thumbnailUrl = image == null ? "" : image.getThumbnailUrl().toString();
            databaseManager.runTaskAsync(databaseManager.getDatabaseHistoryManager().addHistory(history));
        }
    }

    public void setIgnoreLastViewedUpdates(boolean ignore) {
        this.ignoreLastViewedUpdates = ignore;
    }

    public void showImageReencodingWindow() {
        threadPresenterCallback.showImageReencodingWindow(loadable);
    }

    public interface ThreadPresenterCallback {
        void showPosts(ChanThread thread, PostsFilter filter);

        void postClicked(Post post);

        void showError(ChanLoaderException error);

        void showArchiveError(String message);

        void presentArchiveUnlock(String domain, Runnable onUnlocked, Runnable onCancelled);

        void showLoading();

        void showEmpty();

        void showPostInfo(String info);

        void showPostLinkables(Post post);

        void clipboardPost(Post post);

        void showThread(Loadable threadLoadable);

        void openLink(String link);

        void openReportView(Post post);

        void showPostsPopup(Post forPost, List<Post> posts);

        void hidePostsPopup();

        List<Post> getDisplayingPosts();

        int[] getCurrentPosition();

        void showImages(List<PostImage> images, int index, Loadable loadable, ThumbnailView thumbnail);

        void showAlbum(List<PostImage> images, int index);

        void scrollTo(int displayPosition, boolean smooth);

        void scrollToTopOf(int displayPosition);

        void scrollToUnread(int displayPosition);

        int getThreadListPosition(Post post);

        void restoreScrollPosition(int index, int topOffset);

        void highlightPost(Post post);

        void highlightPostId(String id);

        void highlightPostTripcode(String tripcode);

        void filterPostWithFilter(Filter filter);

        void selectPost(int post);

        void showSearch(boolean show);

        void setSearchStatus(String query, boolean setEmptyText, boolean hideKeyboard);

        void quote(Post post, boolean withText);

        void quote(Post post, CharSequence text);

        void confirmPostDelete(Post post);

        void showDeleting();

        void hideDeleting(String message);

        void hidePost(Post post);

        void hidePostsById(Post post);

        void showNewPostsNotification(boolean show, int more);

        void showImageReencodingWindow(Loadable loadable);

        void openArchiveForThreadLink(PostLinkable.ThreadLink threadLink);
    }
}
