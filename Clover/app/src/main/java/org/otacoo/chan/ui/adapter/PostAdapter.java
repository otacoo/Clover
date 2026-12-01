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
package org.otacoo.chan.ui.adapter;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.otacoo.chan.R;
import org.otacoo.chan.core.model.ChanThread;
import org.otacoo.chan.core.model.Post;
import org.otacoo.chan.core.model.PostImage;
import org.otacoo.chan.core.model.orm.Loadable;
import org.otacoo.chan.core.settings.ChanSettings;
import org.otacoo.chan.ui.cell.PostCellInterface;
import org.otacoo.chan.ui.cell.ThreadStatusCell;
import org.otacoo.chan.ui.view.PostImageThumbnailView;
import org.otacoo.chan.ui.view.ThumbnailView;
import org.otacoo.chan.utils.AndroidUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PostAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_POST = 0;
    private static final int TYPE_STATUS = 1;
    private static final int TYPE_POST_STUB = 2;
    private static final int TYPE_LAST_SEEN = 3;

    private final PostAdapterCallback postAdapterCallback;
    private final PostCellInterface.PostCellCallback postCellCallback;
    private final RecyclerView recyclerView;

    private final ThreadStatusCell.Callback statusCellCallback;
    private final List<Post> sourceList = new ArrayList<>();
    private final List<Post> displayList = new ArrayList<>();
    private String error = null;
    private Post highlightedPost;
    private String highlightedPostId;
    private int highlightedPostNo = -1;
    private String highlightedPostTripcode;
    private int selectedPost = -1;
    private int lastSeenIndicatorPosition = -1;
    private boolean bound;

    private ChanSettings.PostViewMode postViewMode;
    private boolean compact = false;

    // How far beyond each visible edge thumbnails were already prefetched
    private int prefetchDownPosition = -1;
    private int prefetchUpPosition = Integer.MAX_VALUE;

    @SuppressWarnings("this-escape")
    public PostAdapter(RecyclerView recyclerView, PostAdapterCallback postAdapterCallback, PostCellInterface.PostCellCallback postCellCallback, ThreadStatusCell.Callback statusCellCallback) {
        this.recyclerView = recyclerView;
        this.postAdapterCallback = postAdapterCallback;
        this.postCellCallback = postCellCallback;
        this.statusCellCallback = statusCellCallback;

        setHasStableIds(true);
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        switch (viewType) {
            case TYPE_POST:
                int layout = switch (postViewMode) {
                    case LIST -> R.layout.cell_post;
                    case CARD -> R.layout.cell_post_card;
                };

                PostCellInterface postCell = (PostCellInterface) LayoutInflater.from(parent.getContext()).inflate(layout, parent, false);
                return new PostViewHolder(postCell);
            case TYPE_POST_STUB:
                return new PostViewHolder((PostCellInterface) LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_post_stub, parent, false));
            case TYPE_LAST_SEEN:
                return new LastSeenViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_post_last_seen, parent, false));
            case TYPE_STATUS:
                StatusViewHolder statusViewHolder = new StatusViewHolder((ThreadStatusCell) LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_thread_status, parent, false));
                statusViewHolder.threadStatusCell.setCallback(statusCellCallback);
                statusViewHolder.threadStatusCell.setError(error);
                return statusViewHolder;
            default:
                throw new IllegalStateException();
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        int itemViewType = getItemViewType(position);
        switch (itemViewType) {
            case TYPE_POST:
            case TYPE_POST_STUB:
                PostViewHolder postViewHolder = (PostViewHolder) holder;
                Post post = displayList.get(getPostPosition(position));
                boolean highlight = post == highlightedPost
                        || TextUtils.equals(post.id, highlightedPostId)
                        || post.no == highlightedPostNo
                        || TextUtils.equals(post.tripcode, highlightedPostTripcode);
                postViewHolder.postView.setPost(null,
                        post,
                        postCellCallback,
                        true,
                        highlight,
                        post.no == selectedPost,
                        -1,
                        true,
                        postViewMode,
                        compact);
                updateBoundState(post);

                break;
            case TYPE_STATUS:
                ((StatusViewHolder) holder).threadStatusCell.update();
                break;
            case TYPE_LAST_SEEN:
                holder.itemView.setBackgroundColor(AndroidUtils.getAttrColor(holder.itemView.getContext(), R.attr.post_last_seen_color));
                break;
        }
    }

    // Last rendered state per post (replies, saved, deleted, filter color,
    // stub, removed quote links): posts mutate in place, so DiffUtil can't
    // compare a post to itself.
    private Loadable boundLoadable;
    private final Map<Integer, int[]> boundPostState = new HashMap<>();
    private ChanSettings.ReplyAnchorMode boundReplyAnchorMode;
    // Changing reveal-image-spoilers swaps thumbnails without changing any
    // post counter, so it needs a full rebind.
    private Boolean boundRevealImageSpoilers;

    private void updateBoundState(Post post) {
        int[] state = new int[6];
        synchronized (post.repliesFrom) {
            state[0] = post.repliesFrom.size();
        }
        state[1] = post.isSavedReply ? 1 : 0;
        state[2] = post.deleted.get() ? 1 : 0;
        state[3] = post.filterHighlightedColor;
        state[4] = post.filterStub ? 1 : 0;
        state[5] = post.removedQuoteSignature();
        boundPostState.put(post.no, state);
    }

    private boolean boundStateMatches(Post post) {
        int[] state = boundPostState.get(post.no);
        if (state == null) {
            // Never rendered: nothing stale to fix here.
            return true;
        }
        int repliesSize;
        synchronized (post.repliesFrom) {
            repliesSize = post.repliesFrom.size();
        }
        return state[0] == repliesSize
                && state[1] == (post.isSavedReply ? 1 : 0)
                && state[2] == (post.deleted.get() ? 1 : 0)
                && state[3] == post.filterHighlightedColor
                && state[4] == (post.filterStub ? 1 : 0)
                && state[5] == post.removedQuoteSignature();
    }

    @Override
    public int getItemCount() {
        int size = displayList.size();

        if (showStatusView()) {
            size++;
        }

        if (lastSeenIndicatorPosition >= 0) {
            size++;
        }

        return size;
    }

    @Override
    public int getItemViewType(int position) {
        if (position == lastSeenIndicatorPosition) {
            return TYPE_LAST_SEEN;
        } else if (showStatusView() && position == getItemCount() - 1) {
            return TYPE_STATUS;
        } else {
            Post post = displayList.get(getPostPosition(position));
            if (post.filterStub) {
                return TYPE_POST_STUB;
            } else {
                return TYPE_POST;
            }
        }
    }

    @Override
    public long getItemId(int position) {
        int itemViewType = getItemViewType(position);
        if (itemViewType == TYPE_STATUS) {
            return -1;
        } else if (itemViewType == TYPE_LAST_SEEN) {
            return -2;
        } else {
            // Stable per post: reply counts, saved/deleted flags and compact mode
            // are content, handled by areContentsTheSame() and notifyDataSetChanged().
            return displayList.get(getPostPosition(position)).no;
        }
    }

    public void setThread(ChanThread thread, PostsFilter filter, int lastViewed) {
        bound = true;
        showError(null);

        // Thumbs beyond the viewport are prefetched; new data starts over
        prefetchDownPosition = -1;
        prefetchUpPosition = Integer.MAX_VALUE;

        // Snapshots are only meaningful for the currently bound thread.
        if (boundLoadable != thread.loadable) {
            boundPostState.clear();
            boundLoadable = thread.loadable;
        }

        // The reply anchor style is global; a change needs a full rebind.
        ChanSettings.ReplyAnchorMode replyAnchorMode = ChanSettings.replyAnchor.get();
        boolean replyAnchorModeChanged = boundReplyAnchorMode != null
                && boundReplyAnchorMode != replyAnchorMode;
        boundReplyAnchorMode = replyAnchorMode;

        boolean revealImageSpoilersChanged = boundRevealImageSpoilers != null
                && boundRevealImageSpoilers != ChanSettings.revealImageSpoilers.get();
        boundRevealImageSpoilers = ChanSettings.revealImageSpoilers.get();
        final boolean forceRebind = revealImageSpoilersChanged;

        sourceList.clear();
        sourceList.addAll(thread.posts);

        // Number the posts in their thread order (#1 is the OP) for ChanSettings.showPostNumber
        for (int i = 0, size = sourceList.size(); i < size; i++) {
            sourceList.get(i).threadPostNumber = i + 1;
        }

        // The line goes above the first post past the last one seen, so it
        // survives that post being deleted or hidden by a filter.
        List<Post> newList = filter.apply(sourceList);
        int newLastSeen = -1;
        if (lastViewed >= 0 && thread.loadable.isThreadMode()) {
            for (int i = 0; i < newList.size(); i++) {
                if (newList.get(i).no > lastViewed) {
                    newLastSeen = i;
                    break;
                }
            }
        }

        final List<Post> finalNewList = newList;
        final int finalNewLastSeen = newLastSeen;

        final List<Post> oldList = new java.util.ArrayList<>(displayList);
        final int oldLastSeen = lastSeenIndicatorPosition;

        displayList.clear();
        displayList.addAll(newList);
        lastSeenIndicatorPosition = newLastSeen;

        if (replyAnchorModeChanged) {
            notifyDataSetChanged();
            return;
        }

        // Fast path: nothing changed, skip DiffUtil and dispatch entirely.
        boolean allSnapshotsMatch = true;
        for (int i = 0; i < newList.size(); i++) {
            if (!boundStateMatches(newList.get(i))) {
                allSnapshotsMatch = false;
                break;
            }
        }
        if (allSnapshotsMatch && oldLastSeen == newLastSeen && oldList.size() == newList.size()) {
            boolean identical = true;
            for (int i = 0; i < newList.size(); i++) {
                if (oldList.get(i) != newList.get(i)) {
                    identical = false;
                    break;
                }
            }
            if (identical) {
                return;
            }
        }

        androidx.recyclerview.widget.DiffUtil.DiffResult diffResult = androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldList.size() + (oldLastSeen >= 0 ? 1 : 0) + (showStatusView() ? 1 : 0);
            }

            @Override
            public int getNewListSize() {
                return finalNewList.size() + (finalNewLastSeen >= 0 ? 1 : 0) + (showStatusView() ? 1 : 0);
            }

            @Override
            public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                boolean oldIsLastSeen = (oldLastSeen >= 0 && oldItemPosition == oldLastSeen);
                boolean newIsLastSeen = (finalNewLastSeen >= 0 && newItemPosition == finalNewLastSeen);
                
                if (oldIsLastSeen && newIsLastSeen) return true;
                if (oldIsLastSeen || newIsLastSeen) return false;
                
                boolean oldIsStatus = (showStatusView() && oldItemPosition == getOldListSize() - 1);
                boolean newIsStatus = (showStatusView() && newItemPosition == getNewListSize() - 1);
                
                if (oldIsStatus && newIsStatus) return true;
                if (oldIsStatus || newIsStatus) return false;
                
                int oldPostIndex = oldItemPosition > oldLastSeen && oldLastSeen >= 0 ? oldItemPosition - 1 : oldItemPosition;
                int newPostIndex = newItemPosition > finalNewLastSeen && finalNewLastSeen >= 0 ? newItemPosition - 1 : newItemPosition;
                
                if (oldPostIndex >= oldList.size() || newPostIndex >= finalNewList.size()) return false;
                return oldList.get(oldPostIndex).no == finalNewList.get(newPostIndex).no;
            }

            @Override
            public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                if (forceRebind) return false;

                boolean oldIsLastSeen = (oldLastSeen >= 0 && oldItemPosition == oldLastSeen);
                boolean newIsLastSeen = (finalNewLastSeen >= 0 && newItemPosition == finalNewLastSeen);
                if (oldIsLastSeen || newIsLastSeen) return true;
                
                boolean oldIsStatus = (showStatusView() && oldItemPosition == getOldListSize() - 1);
                boolean newIsStatus = (showStatusView() && newItemPosition == getNewListSize() - 1);
                if (oldIsStatus || newIsStatus) return true;
                
                int oldPostIndex = oldItemPosition > oldLastSeen && oldLastSeen >= 0 ? oldItemPosition - 1 : oldItemPosition;
                int newPostIndex = newItemPosition > finalNewLastSeen && finalNewLastSeen >= 0 ? newItemPosition - 1 : newItemPosition;
                
                Post oldPost = oldList.get(oldPostIndex);
                Post newPost = finalNewList.get(newPostIndex);
                
                if (oldPost != newPost) {
                    // Different post instances: compare the visible fields that
                    // the cells render.
                    if (oldPost.getReplies() != newPost.getReplies()) return false;
                    if (oldPost.getImagesCount() != newPost.getImagesCount()) return false;
                    int oldReplies = 0;
                    synchronized(oldPost.repliesFrom) { oldReplies = oldPost.repliesFrom.size(); }
                    int newReplies = 0;
                    synchronized(newPost.repliesFrom) { newReplies = newPost.repliesFrom.size(); }
                    if (oldReplies != newReplies) return false;
                    if (oldPost.isSavedReply != newPost.isSavedReply) return false;
                    if (oldPost.deleted.get() != newPost.deleted.get()) return false;
                    if (oldPost.filterHighlightedColor != newPost.filterHighlightedColor) return false;
                    if (oldPost.filterStub != newPost.filterStub) return false;
                    if (oldPost.removedQuoteSignature() != newPost.removedQuoteSignature()) return false;
                    return true;
                }

                // Same post instance (cached posts are reused across refreshes
                // and mutate in place): compare against the rendered snapshot.
                return boundStateMatches(newPost);
            }
        });

        androidx.recyclerview.widget.RecyclerView.ItemAnimator animator = recyclerView.getItemAnimator();
        if (animator != null) {
            recyclerView.setItemAnimator(null);
            diffResult.dispatchUpdatesTo(this);
            recyclerView.post(() -> recyclerView.setItemAnimator(animator));
        } else {
            diffResult.dispatchUpdatesTo(this);
        }
    }

    public List<Post> getDisplayList() {
        return displayList;
    }

    public void clearLastSeenIndicator() {
        if (lastSeenIndicatorPosition >= 0) {
            int oldPos = lastSeenIndicatorPosition;
            lastSeenIndicatorPosition = -1;

            RecyclerView.ItemAnimator animator = recyclerView.getItemAnimator();
            if (animator != null) {
                recyclerView.setItemAnimator(null);
                notifyItemRemoved(oldPos);
                recyclerView.post(() -> recyclerView.setItemAnimator(animator));
            } else {
                notifyItemRemoved(oldPos);
            }
        }
    }

    public void cleanup() {
        highlightedPost = null;
        highlightedPostId = null;
        highlightedPostNo = -1;
        highlightedPostTripcode = null;
        selectedPost = -1;
        lastSeenIndicatorPosition = -1;
        error = null;
        bound = false;
        boundLoadable = null;
        boundRevealImageSpoilers = null;
        boundPostState.clear();
    }

    public void showError(String error) {
        this.error = error;
        if (showStatusView()) {
            final int childCount = recyclerView.getChildCount();
            for (int i = 0; i < childCount; i++) {
                View child = recyclerView.getChildAt(i);
                if (child instanceof ThreadStatusCell threadStatusCell) {
                    threadStatusCell.setError(error);
                    threadStatusCell.update();
                }
            }
        }
    }

    public void highlightPost(Post post) {
        highlightedPost = post;
        highlightedPostId = null;
        highlightedPostNo = -1;
        highlightedPostTripcode = null;
        notifyDataSetChanged();
    }

    public void highlightPostId(String id) {
        highlightedPost = null;
        highlightedPostId = id;
        highlightedPostNo = -1;
        highlightedPostTripcode = null;
        notifyDataSetChanged();
    }

    public void highlightPostTripcode(String tripcode) {
        highlightedPost = null;
        highlightedPostId = null;
        highlightedPostNo = -1;
        highlightedPostTripcode = tripcode;
        notifyDataSetChanged();
    }

    public void highlightPostNo(int no) {
        highlightedPost = null;
        highlightedPostId = null;
        highlightedPostNo = no;
        highlightedPostTripcode = null;
        notifyDataSetChanged();
    }

    public void selectPost(int no) {
        selectedPost = no;
        notifyDataSetChanged();
    }

    public void setPostViewMode(ChanSettings.PostViewMode postViewMode) {
        if (this.postViewMode != postViewMode) {
            this.postViewMode = postViewMode;
            notifyDataSetChanged();
        }
    }

    public void setCompact(boolean compact) {
        if (this.compact != compact) {
            this.compact = compact;
            notifyDataSetChanged();
        }
    }

    public int getPostPosition(int position) {
        if (showStatusView() && position == getItemCount() - 1) {
            return -1; // status cell has no post
        }
        int postPosition = position;
        if (lastSeenIndicatorPosition >= 0 && position > lastSeenIndicatorPosition) {
            postPosition--;
        }
        return postPosition;
    }

    public int getScrollPosition(int displayPosition) {
        int postPosition = displayPosition;
        if (lastSeenIndicatorPosition >= 0 && displayPosition >= lastSeenIndicatorPosition) {
            postPosition++;
        }
        return postPosition;
    }

    // Adapter position of the unread line, or -1 when there is none.
    public int getLastSeenIndicatorPosition() {
        return lastSeenIndicatorPosition;
    }

    // Starts downloads for the thumbnails just beyond the visible edges into
    // the shared memory cache, so cells popping up while scrolling already
    // have their image instead of flashing a gray placeholder
    public void prefetchThumbnails() {
        if (displayList.isEmpty()) return;

        if (!(recyclerView.getLayoutManager() instanceof LinearLayoutManager layoutManager)) {
            return;
        }

        int first = layoutManager.findFirstVisibleItemPosition();
        int last = layoutManager.findLastVisibleItemPosition();
        if (first < 0 || last < 0) return;

        int spanCount;
        int thumbnailWidth;
        if (layoutManager instanceof GridLayoutManager gridLayoutManager) {
            spanCount = gridLayoutManager.getSpanCount();
            // Card thumbnails roughly span one column
            thumbnailWidth = Math.max(1, recyclerView.getWidth() / spanCount);
        } else {
            spanCount = 1;
            thumbnailWidth = AndroidUtils.dp(120);
        }
        // Two rows ahead for the catalog, three items for the tall list cells
        int ahead = layoutManager instanceof GridLayoutManager ? spanCount * 2 : 3;

        int downTo = Math.min(getItemCount() - 1, last + ahead);
        if (downTo > prefetchDownPosition) {
            for (int position = Math.max(last + 1, prefetchDownPosition + 1); position <= downTo; position++) {
                prefetchAt(position, thumbnailWidth);
            }
            prefetchDownPosition = downTo;
        }

        int upTo = Math.max(0, first - ahead);
        if (upTo < prefetchUpPosition) {
            for (int position = upTo; position <= Math.min(first - 1, prefetchUpPosition - 1); position++) {
                prefetchAt(position, thumbnailWidth);
            }
            prefetchUpPosition = upTo;
        }
    }

    private void prefetchAt(int position, int thumbnailWidth) {
        if (position < 0 || position >= getItemCount()
                || getItemViewType(position) != TYPE_POST) {
            return;
        }

        Post post = displayList.get(getPostPosition(position));
        PostImage image = post.image();
        if (image == null || ChanSettings.textOnly.get()) {
            return;
        }

        String url = PostImageThumbnailView.getDisplayUrl(image);
        if (url != null) {
            ThumbnailView.prefetch(url, thumbnailWidth, thumbnailWidth);
        }
    }

    private boolean showStatusView() {
        Loadable loadable = postAdapterCallback.getLoadable();
        // the loadable can be null while this adapter is used between cleanup and the removal
        // of the recyclerview from the view hierarchy, although it's rare.
        return loadable != null && loadable.isThreadMode();
    }

    public static class PostViewHolder extends RecyclerView.ViewHolder {
        private final PostCellInterface postView;

        public PostViewHolder(PostCellInterface postView) {
            super((View) postView);
            this.postView = postView;
        }
    }

    public static class StatusViewHolder extends RecyclerView.ViewHolder {
        private final ThreadStatusCell threadStatusCell;

        public StatusViewHolder(ThreadStatusCell threadStatusCell) {
            super(threadStatusCell);
            this.threadStatusCell = threadStatusCell;
        }
    }

    public static class LastSeenViewHolder extends RecyclerView.ViewHolder {
        public LastSeenViewHolder(View itemView) {
            super(itemView);
        }
    }

    public interface PostAdapterCallback {
        Loadable getLoadable();
    }
}
