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
package org.otacoo.chan.ui.controller;

import static org.otacoo.chan.Chan.inject;
import static org.otacoo.chan.ui.theme.ThemeHelper.theme;
import static org.otacoo.chan.utils.AndroidUtils.dp;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.otacoo.chan.R;
import org.otacoo.chan.controller.Controller;
import org.otacoo.chan.core.database.DatabaseHistoryManager;
import org.otacoo.chan.core.database.DatabaseManager;
import org.otacoo.chan.core.database.DatabaseSavedReplyManager;
import org.otacoo.chan.core.exception.ChanLoaderException;
import org.otacoo.chan.core.manager.BoardManager;
import org.otacoo.chan.core.manager.WatchManager;
import org.otacoo.chan.core.model.ChanThread;
import org.otacoo.chan.core.model.PostImage;
import org.otacoo.chan.core.model.orm.Board;
import org.otacoo.chan.core.model.orm.History;
import org.otacoo.chan.core.model.orm.Loadable;
import org.otacoo.chan.core.model.orm.Pin;
import org.otacoo.chan.core.model.orm.SavedReply;
import org.otacoo.chan.core.pool.ChanLoaderFactory;
import org.otacoo.chan.core.repository.SiteRepository;
import org.otacoo.chan.core.settings.ChanSettings;
import org.otacoo.chan.core.site.Site;
import org.otacoo.chan.core.site.loader.ChanThreadLoader;
import org.otacoo.chan.ui.helper.HintPopup;
import org.otacoo.chan.ui.helper.PostHelper;
import org.otacoo.chan.ui.toolbar.ToolbarMenuItem;
import org.otacoo.chan.ui.toolbar.ToolbarMenuSubItem;
import org.otacoo.chan.ui.view.CrossfadeView;
import org.otacoo.chan.ui.view.ThumbnailView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.inject.Inject;

public class HistoryController extends Controller implements
        CompoundButton.OnCheckedChangeListener,
        ToolbarNavigationController.ToolbarSearchCallback {
    private static final int SEARCH_ID = 1;

    @Inject
    DatabaseManager databaseManager;

    @Inject
    BoardManager boardManager;

    @Inject
    WatchManager watchManager;

    @Inject
    ChanLoaderFactory chanLoaderFactory;

    private static final Map<ThreadKey, ThreadInfo> threadInfoCache = new HashMap<>();

    private DatabaseHistoryManager databaseHistoryManager;
    private DatabaseSavedReplyManager databaseSavedReplyManager;

    private CrossfadeView crossfade;
    private RecyclerView recyclerView;
    private TextView emptyText;
    private TextView historyTab;
    private TextView postsTab;
    private SwitchCompat historyEnabledSwitch;

    private HistoryAdapter historyAdapter;
    private PostsAdapter postsAdapter;
    private String searchQuery;
    private boolean showingPosts;

    private final Set<ThreadKey> failedThreadInfos = new HashSet<>();
    private final Map<ThreadKey, Integer> visibleThreadInfos = new HashMap<>();
    private final Set<ThreadKey> pendingThreadInfos = new LinkedHashSet<>();
    private ThreadKey activeThreadKey;
    private ChanThreadLoader activeThreadLoader;
    private ChanThreadLoader.ChanLoaderCallback activeThreadCallback;
    private boolean destroyed;

    public HistoryController(Context context) {
        super(context);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        inject(this);
        destroyed = false;

        databaseHistoryManager = databaseManager.getDatabaseHistoryManager();
        databaseSavedReplyManager = databaseManager.getDatabaseSavedReplyManager();

        for (Pin pin : watchManager.getAllPins()) {
            if (pin.loadable == null || !pin.loadable.isThreadMode()
                    || TextUtils.isEmpty(pin.thumbnailUrl)) {
                continue;
            }
            cacheThreadInfo(new ThreadKey(pin.loadable.siteId, pin.loadable.boardCode, pin.loadable.no),
                    pin.loadable.title, pin.thumbnailUrl);
        }

        // Navigation
        navigation.setTitle(R.string.history_screen);

        navigation.buildMenu()
                .withItem(R.drawable.ic_search_white_24dp, this::searchClicked)
                .withOverflow()
                .withSubItem(R.string.history_clear, this::clearHistoryClicked)
                .withSubItem(R.string.saved_reply_clear, this::clearSavedReplyClicked)
                .build().build();

        historyEnabledSwitch = new SwitchCompat(context);
        historyEnabledSwitch.setChecked(ChanSettings.historyEnabled.get());
        historyEnabledSwitch.setOnCheckedChangeListener(this);
        navigation.setRightView(historyEnabledSwitch);

        view = inflateRes(R.layout.controller_history);
        crossfade = view.findViewById(R.id.crossfade);
        emptyText = view.findViewById(R.id.empty_text);
        historyTab = view.findViewById(R.id.tab_history);
        postsTab = view.findViewById(R.id.tab_posts);
        historyTab.setOnClickListener(v -> showTab(false));
        postsTab.setOnClickListener(v -> showTab(true));

        recyclerView = view.findViewById(R.id.recycler_view);
        recyclerView.setHasFixedSize(true);
        recyclerView.setLayoutManager(new LinearLayoutManager(context));

        historyAdapter = new HistoryAdapter();
        postsAdapter = new PostsAdapter();
        recyclerView.setAdapter(historyAdapter);
        updateTabs();

        historyAdapter.load();
        postsAdapter.load();

        if (ChanSettings.historyOpenCounter.increase() == 1) {
            HintPopup.show(context, historyEnabledSwitch, R.string.history_toggle_hint);
        }
    }

    private void showTab(boolean posts) {
        if (showingPosts == posts) {
            return;
        }
        showingPosts = posts;
        updateTabs();
        historyEnabledSwitch.setVisibility(posts ? View.GONE : View.VISIBLE);
        recyclerView.setAdapter(posts ? postsAdapter : historyAdapter);
        if (posts) {
            postsAdapter.search(searchQuery);
        } else {
            historyAdapter.search(searchQuery);
        }
    }

    private void updateTabs() {
        historyTab.setTextColor(showingPosts ? theme().textSecondary : theme().textPrimary);
        postsTab.setTextColor(showingPosts ? theme().textPrimary : theme().textSecondary);
        historyTab.setTypeface(null, showingPosts ? Typeface.NORMAL : Typeface.BOLD);
        postsTab.setTypeface(null, showingPosts ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void updateEmptyState(boolean hasItems) {
        if (!TextUtils.isEmpty(searchQuery)) {
            emptyText.setText(R.string.history_empty_search);
        } else {
            emptyText.setText(showingPosts ? R.string.posts_empty_info : R.string.history_empty_info);
        }
        crossfade.toggle(hasItems, true);
    }

    private void searchClicked(ToolbarMenuItem item) {
        ((ToolbarNavigationController) navigationController).showSearch();
    }

    private void clearHistoryClicked(ToolbarMenuSubItem item) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.history_clear_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.history_clear_confirm_button, (dialog, which) ->
                        databaseManager.runTaskAsync(databaseHistoryManager.clearHistory(),
                                result -> historyAdapter.load()))
                .show();
    }

    private void clearSavedReplyClicked(ToolbarMenuSubItem item) {
        new AlertDialog.Builder(context)
                .setTitle(R.string.saved_reply_clear_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.saved_reply_clear_confirm_button, (dialog, which) ->
                        databaseManager.runTaskAsync(databaseSavedReplyManager.clearSavedReplies(),
                                result -> postsAdapter.load()))
                .show();
    }

    @Override
    public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
        ChanSettings.historyEnabled.set(isChecked);
    }

    private void openThread(History history) {
        ViewThreadController viewThreadController = new ViewThreadController(context);
        viewThreadController.setLoadable(history.loadable);
        navigationController.pushController(viewThreadController);
    }

    private void openPost(SavedReply reply) {
        Site site = reply.site != null ? reply.site : SiteRepository.forId(reply.siteId);
        if (site == null) {
            return;
        }
        Board board = boardManager.getBoard(site, reply.board);
        if (board == null) {
            board = Board.fromSiteNameCode(site, reply.board, reply.board);
        }
        Loadable loadable = databaseManager.getDatabaseLoadableManager()
                .get(Loadable.forThread(site, board, reply.threadNo));
        loadable.markedNo = reply.no;
        ViewThreadController viewThreadController = new ViewThreadController(context);
        viewThreadController.setLoadable(loadable);
        navigationController.pushController(viewThreadController);
    }

    private void deleteHistory(History history) {
        databaseManager.runTask(databaseHistoryManager.removeHistory(history));
        historyAdapter.load();
    }

    private void deleteSavedReply(SavedReply reply) {
        databaseManager.runTaskAsync(databaseSavedReplyManager.unsaveReply(reply),
                result -> postsAdapter.load());
    }

    private String getPostSubtext(SavedReply reply) {
        Site site = reply.site != null ? reply.site : SiteRepository.forId(reply.siteId);
        String siteName = site != null ? site.name() : null;
        if (TextUtils.isEmpty(siteName)) {
            siteName = reply.board;
        }
        return siteName + " \u00b7 " + context.getString(R.string.my_post_no_preview, reply.no);
    }

    private boolean matchesSearch(SavedReply reply, String query) {
        if (String.valueOf(reply.no).contains(query)
                || String.valueOf(reply.threadNo).contains(query)
                || containsIgnoreCase(reply.board, query)) {
            return true;
        }
        Site site = reply.site != null ? reply.site : SiteRepository.forId(reply.siteId);
        if (site != null && containsIgnoreCase(site.name(), query)) {
            return true;
        }
        Board board = site != null ? boardManager.getBoard(site, reply.board) : null;
        if (board != null && containsIgnoreCase(board.name, query)) {
            return true;
        }
        ThreadInfo info = threadInfoCache.get(ThreadKey.of(reply));
        return info != null && containsIgnoreCase(info.title, query);
    }

    private static boolean containsIgnoreCase(String value, String lowerQuery) {
        return value != null && value.toLowerCase(Locale.ENGLISH).contains(lowerQuery);
    }

    private static void cacheThreadInfo(ThreadKey key, String title, String thumbnailUrl) {
        if (TextUtils.isEmpty(title)) {
            return;
        }
        String thumbnail = thumbnailUrl != null ? thumbnailUrl : "";
        ThreadInfo existing = threadInfoCache.get(key);
        if (existing != null && (!TextUtils.isEmpty(existing.thumbnailUrl)
                || TextUtils.isEmpty(thumbnail))) {
            return;
        }
        threadInfoCache.put(key, new ThreadInfo(title, thumbnail));
    }

    private Loadable loadableForKey(ThreadKey key) {
        Site site = SiteRepository.forId(key.siteId);
        if (site == null) {
            return null;
        }
        Board board = boardManager.getBoard(site, key.board);
        if (board == null) {
            board = Board.fromSiteNameCode(site, key.board, key.board);
        }
        return Loadable.forThread(site, board, key.threadNo);
    }

    private static ThreadInfo threadInfoFrom(ChanThread thread, Loadable loadable) {
        if (thread == null || thread.op == null) {
            return null;
        }
        String title = PostHelper.getTitle(thread.op, loadable);
        String thumbnail = "";
        PostImage image = thread.op.image();
        if (image != null && image.getThumbnailUrl() != null) {
            thumbnail = image.getThumbnailUrl().toString();
        }
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(thumbnail)) {
            return null;
        }
        return new ThreadInfo(title, thumbnail);
    }

    private ThreadInfo getThreadInfoForBinding(ThreadKey key) {
        ThreadInfo info = threadInfoCache.get(key);
        if (info != null) {
            return info;
        }
        Loadable loadable = loadableForKey(key);
        if (loadable == null) {
            return null;
        }
        ChanThreadLoader loader = chanLoaderFactory.peek(loadable);
        if (loader != null) {
            ChanThread thread = loader.getThread();
            if (thread != null) {
                info = threadInfoFrom(thread, loadable);
                if (info != null) {
                    threadInfoCache.put(key, info);
                    return info;
                }
            }
        }
        return null;
    }

    private boolean isThreadVisible(ThreadKey key) {
        Integer count = visibleThreadInfos.get(key);
        return count != null && count > 0;
    }

    private void adjustVisibleThread(ThreadKey key, int delta) {
        if (key == null) {
            return;
        }
        Integer current = visibleThreadInfos.get(key);
        int count = (current != null ? current : 0) + delta;
        if (count <= 0) {
            visibleThreadInfos.remove(key);
        } else {
            visibleThreadInfos.put(key, count);
        }
        if (delta > 0) {
            maybeFetchThreadInfo(key);
        }
    }

    private void maybeFetchThreadInfo(ThreadKey key) {
        if (destroyed
                || threadInfoCache.containsKey(key)
                || failedThreadInfos.contains(key)
                || pendingThreadInfos.contains(key)
                || key.equals(activeThreadKey)) {
            return;
        }
        if (!isThreadVisible(key)) {
            return;
        }
        pendingThreadInfos.add(key);
        pumpThreadInfoQueue();
    }

    private void pumpThreadInfoQueue() {
        if (destroyed || activeThreadKey != null) {
            return;
        }
        Iterator<ThreadKey> iterator = pendingThreadInfos.iterator();
        while (iterator.hasNext()) {
            ThreadKey key = iterator.next();
            iterator.remove();
            if (!isThreadVisible(key)
                    || threadInfoCache.containsKey(key)
                    || failedThreadInfos.contains(key)) {
                continue;
            }
            startThreadInfoFetch(key);
            return;
        }
    }

    private void startThreadInfoFetch(ThreadKey key) {
        Loadable loadable = loadableForKey(key);
        if (loadable == null) {
            failedThreadInfos.add(key);
            pumpThreadInfoQueue();
            return;
        }
        final ThreadKey fetchKey = key;
        final ChanThreadLoader loader = new ChanThreadLoader(loadable);
        ChanThreadLoader.ChanLoaderCallback callback = new ChanThreadLoader.ChanLoaderCallback() {
            @Override
            public void onChanLoaderData(ChanThread result) {
                if (activeThreadKey != fetchKey || activeThreadLoader != loader) {
                    return;
                }
                finishThreadInfoFetch(threadInfoFrom(result, loadable));
            }

            @Override
            public void onChanLoaderError(ChanLoaderException error) {
                if (activeThreadKey != fetchKey || activeThreadLoader != loader) {
                    return;
                }
                finishThreadInfoFetch(null);
            }
        };
        activeThreadKey = key;
        activeThreadLoader = loader;
        activeThreadCallback = callback;
        loader.addListener(callback);
        if (!loader.requestMoreData()) {
            finishThreadInfoFetch(null);
        }
    }

    private void finishThreadInfoFetch(ThreadInfo info) {
        ThreadKey key = activeThreadKey;
        ChanThreadLoader loader = activeThreadLoader;
        ChanThreadLoader.ChanLoaderCallback callback = activeThreadCallback;
        activeThreadKey = null;
        activeThreadLoader = null;
        activeThreadCallback = null;
        if (loader != null && callback != null) {
            loader.removeListener(callback);
        }
        if (key == null) {
            return;
        }
        if (info != null) {
            threadInfoCache.put(key, info);
        } else {
            failedThreadInfos.add(key);
        }
        if (postsAdapter != null) {
            postsAdapter.onThreadInfoChanged(key);
        }
        pumpThreadInfoQueue();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        pendingThreadInfos.clear();
        visibleThreadInfos.clear();
        if (activeThreadLoader != null && activeThreadCallback != null) {
            activeThreadLoader.removeListener(activeThreadCallback);
        }
        activeThreadKey = null;
        activeThreadLoader = null;
        activeThreadCallback = null;
        super.onDestroy();
    }

    @Override
    public void onSearchVisibilityChanged(boolean visible) {
        if (!visible) {
            searchQuery = null;
            if (showingPosts) {
                postsAdapter.search(null);
            } else {
                historyAdapter.search(null);
            }
        }
    }

    @Override
    public void onSearchEntered(String entered) {
        searchQuery = entered;
        if (showingPosts) {
            postsAdapter.search(entered);
        } else {
            historyAdapter.search(entered);
        }
    }

    private class HistoryAdapter extends RecyclerView.Adapter<HistoryCell> implements DatabaseManager.TaskResult<List<History>> {
        private final List<History> sourceList = new ArrayList<>();
        private final List<History> displayList = new ArrayList<>();
        private String searchQuery;

        private boolean resultPending = false;

        public HistoryAdapter() {
            setHasStableIds(true);
        }

        @NonNull
        @Override
        public HistoryCell onCreateViewHolder(ViewGroup parent, int viewType) {
            return new HistoryCell(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_history, parent, false));
        }

        @Override
        public void onBindViewHolder(HistoryCell holder, int position) {
            History history = displayList.get(position);
            holder.thumbnail.setUrl(history.thumbnailUrl, dp(48), dp(48));

            holder.text.setText(history.loadable.title);
            Board board = history.loadable.board;
            Site site = history.loadable.getSite();
            if (site == null && board != null) {
                site = board.site;
            }
            String siteName = site != null ? site.name() : null;
            String boardText = board == null ? null : ("/" + board.code + "/ \u2013 " + board.name);
            if (!TextUtils.isEmpty(siteName) && boardText != null) {
                holder.subtext.setText(siteName + " \u00b7 " + boardText);
            } else {
                holder.subtext.setText(TextUtils.isEmpty(siteName) ? boardText : siteName);
            }
        }

        @Override
        public int getItemCount() {
            return displayList.size();
        }

        @Override
        public long getItemId(int position) {
            return displayList.get(position).id;
        }

        public void search(String query) {
            this.searchQuery = query;
            filter();
        }

        private void load() {
            if (!resultPending) {
                resultPending = true;
                databaseManager.runTaskAsync(databaseHistoryManager.getHistory(), this);
            }
        }

        @Override
        public void onComplete(List<History> result) {
            resultPending = false;
            sourceList.clear();
            sourceList.addAll(result);
            for (History history : result) {
                Loadable loadable = history.loadable;
                if (loadable != null && loadable.isThreadMode()) {
                    cacheThreadInfo(new ThreadKey(loadable.siteId, loadable.boardCode, loadable.no),
                            loadable.title, history.thumbnailUrl);
                }
            }
            filter();
            if (showingPosts && postsAdapter != null && postsAdapter.getItemCount() > 0) {
                postsAdapter.notifyDataSetChanged();
            }
        }

        private void filter() {
            displayList.clear();
            if (!TextUtils.isEmpty(searchQuery)) {
                String query = searchQuery.toLowerCase(Locale.ENGLISH);
                for (History history : sourceList) {
                    if (history.loadable.title.toLowerCase(Locale.ENGLISH).contains(query)) {
                        displayList.add(history);
                    }
                }
            } else {
                displayList.addAll(sourceList);
            }

            notifyDataSetChanged();
            if (!showingPosts) {
                updateEmptyState(!displayList.isEmpty());
            }
        }
    }

    private class PostsAdapter extends RecyclerView.Adapter<PostsCell> implements DatabaseManager.TaskResult<List<SavedReply>> {
        private final List<SavedReply> sourceList = new ArrayList<>();
        private final List<SavedReply> displayList = new ArrayList<>();
        private String searchQuery;

        private boolean resultPending = false;

        public PostsAdapter() {
            setHasStableIds(true);
        }

        @NonNull
        @Override
        public PostsCell onCreateViewHolder(ViewGroup parent, int viewType) {
            return new PostsCell(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_history, parent, false));
        }

        @Override
        public void onBindViewHolder(PostsCell holder, int position) {
            SavedReply reply = displayList.get(position);
            ThreadKey key = ThreadKey.of(reply);
            ThreadInfo info = getThreadInfoForBinding(key);
            bindKey(holder, key);
            String thumbnailUrl = info != null && !TextUtils.isEmpty(info.thumbnailUrl)
                    ? info.thumbnailUrl : "";
            if (TextUtils.isEmpty(thumbnailUrl)) {
                holder.thumbnail.setVisibility(View.GONE);
            } else {
                holder.thumbnail.setVisibility(View.VISIBLE);
                holder.thumbnail.setUrl(thumbnailUrl, dp(48), dp(48));
            }
            String title = info != null && !TextUtils.isEmpty(info.title)
                    ? info.title : "/" + reply.board + "/";
            holder.text.setText(title);
            holder.subtext.setText(getPostSubtext(reply));
            if (holder.attached) {
                maybeFetchThreadInfo(key);
            }
        }

        private void bindKey(PostsCell holder, ThreadKey key) {
            ThreadKey old = holder.boundKey;
            if (key.equals(old)) {
                return;
            }
            if (holder.attached && old != null) {
                adjustVisibleThread(old, -1);
            }
            holder.boundKey = key;
            if (holder.attached) {
                adjustVisibleThread(key, 1);
            }
        }

        @Override
        public void onViewAttachedToWindow(@NonNull PostsCell holder) {
            super.onViewAttachedToWindow(holder);
            holder.attached = true;
            if (holder.boundKey != null) {
                adjustVisibleThread(holder.boundKey, 1);
            }
        }

        @Override
        public void onViewDetachedFromWindow(@NonNull PostsCell holder) {
            super.onViewDetachedFromWindow(holder);
            holder.attached = false;
            if (holder.boundKey != null) {
                adjustVisibleThread(holder.boundKey, -1);
            }
        }

        @Override
        public void onViewRecycled(@NonNull PostsCell holder) {
            super.onViewRecycled(holder);
            if (holder.attached && holder.boundKey != null) {
                adjustVisibleThread(holder.boundKey, -1);
                holder.attached = false;
            }
            holder.boundKey = null;
        }

        public void onThreadInfoChanged(ThreadKey key) {
            for (int i = 0; i < displayList.size(); i++) {
                if (key.equals(ThreadKey.of(displayList.get(i)))) {
                    notifyItemChanged(i);
                }
            }
        }

        @Override
        public int getItemCount() {
            return displayList.size();
        }

        @Override
        public long getItemId(int position) {
            return displayList.get(position).getId();
        }

        public void search(String query) {
            this.searchQuery = query;
            filter();
        }

        private void load() {
            if (!resultPending) {
                resultPending = true;
                databaseManager.runTaskAsync(databaseSavedReplyManager.getSavedReplies(), this);
            }
        }

        @Override
        public void onComplete(List<SavedReply> result) {
            resultPending = false;
            sourceList.clear();
            sourceList.addAll(result);
            filter();
        }

        private void filter() {
            displayList.clear();
            if (!TextUtils.isEmpty(searchQuery)) {
                String query = searchQuery.toLowerCase(Locale.ENGLISH);
                for (SavedReply reply : sourceList) {
                    if (matchesSearch(reply, query)) {
                        displayList.add(reply);
                    }
                }
            } else {
                displayList.addAll(sourceList);
            }

            notifyDataSetChanged();
            if (showingPosts) {
                updateEmptyState(!displayList.isEmpty());
            }
        }
    }

    private static final class ThreadKey {
        final int siteId;
        final String board;
        final int threadNo;

        ThreadKey(int siteId, String board, int threadNo) {
            this.siteId = siteId;
            this.board = board;
            this.threadNo = threadNo;
        }

        static ThreadKey of(SavedReply reply) {
            return new ThreadKey(reply.siteId, reply.board, reply.threadNo);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            ThreadKey other = (ThreadKey) o;
            return siteId == other.siteId && threadNo == other.threadNo
                    && (board == null ? other.board == null : board.equals(other.board));
        }

        @Override
        public int hashCode() {
            int result = siteId;
            result = 31 * result + threadNo;
            result = 31 * result + (board != null ? board.hashCode() : 0);
            return result;
        }
    }

    private static final class ThreadInfo {
        final String title;
        final String thumbnailUrl;

        ThreadInfo(String title, String thumbnailUrl) {
            this.title = title;
            this.thumbnailUrl = thumbnailUrl;
        }
    }

    private class HistoryCell extends RecyclerView.ViewHolder implements View.OnClickListener {
        private final ThumbnailView thumbnail;
        private final TextView text;
        private final TextView subtext;
        private final ImageView delete;

        public HistoryCell(View itemView) {
            super(itemView);

            thumbnail = itemView.findViewById(R.id.thumbnail);
            thumbnail.setCircular(true);
            text = itemView.findViewById(R.id.text);
            subtext = itemView.findViewById(R.id.subtext);
            delete = itemView.findViewById(R.id.delete);

            theme().clearDrawable.apply(delete);

            delete.setOnClickListener(this);

            itemView.setOnClickListener(this);
        }

        @Override
        public void onClick(View v) {
            int position = getBindingAdapterPosition();
            if (position >= 0 && position < historyAdapter.getItemCount()) {
                History history = historyAdapter.displayList.get(position);
                if (v == itemView) {
                    openThread(history);
                } else if (v == delete) {
                    deleteHistory(history);
                }
            }

        }
    }

    private class PostsCell extends RecyclerView.ViewHolder implements View.OnClickListener {
        private final ThumbnailView thumbnail;
        private final TextView text;
        private final TextView subtext;
        private final ImageView delete;
        ThreadKey boundKey;
        boolean attached;

        public PostsCell(View itemView) {
            super(itemView);

            thumbnail = itemView.findViewById(R.id.thumbnail);
            thumbnail.setCircular(true);
            text = itemView.findViewById(R.id.text);
            subtext = itemView.findViewById(R.id.subtext);
            delete = itemView.findViewById(R.id.delete);

            theme().clearDrawable.apply(delete);

            delete.setOnClickListener(this);
            itemView.setOnClickListener(this);
        }

        @Override
        public void onClick(View v) {
            int position = getBindingAdapterPosition();
            if (position >= 0 && position < postsAdapter.getItemCount()) {
                SavedReply reply = postsAdapter.displayList.get(position);
                if (v == itemView) {
                    openPost(reply);
                } else if (v == delete) {
                    deleteSavedReply(reply);
                }
            }
        }
    }
}
