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
package org.otacoo.chan.core.manager;

import android.text.TextUtils;

import androidx.annotation.AnyThread;

import org.otacoo.chan.core.database.DatabaseFilterManager;
import org.otacoo.chan.core.database.DatabaseManager;
import org.otacoo.chan.core.model.Post;
import org.otacoo.chan.core.model.PostHttpIcon;
import org.otacoo.chan.core.model.PostImage;
import org.otacoo.chan.core.model.orm.Board;
import org.otacoo.chan.core.model.orm.Filter;
import org.otacoo.chan.ui.helper.BoardHelper;
import org.otacoo.chan.utils.AndroidUtils;
import org.otacoo.chan.utils.Logger;
import org.jsoup.parser.Parser;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
public class FilterEngine {
    private static final String TAG = "FilterEngine";

    public enum FilterAction {
        HIDE(0),
        COLOR(1),
        REMOVE(2),
        WATCH(3),
        PIN(4);

        public final int id;

        FilterAction(int id) {
            this.id = id;
        }

        public static FilterAction forId(int id) {
            if (id < 0 || id >= enums.length || enums[id] == null) {
                return HIDE;
            }
            return enums[id];
        }

        private static FilterAction[] enums = new FilterAction[5];

        static {
            for (FilterAction type : values()) {
                enums[type.id] = type;
            }
        }
    }

    private final DatabaseManager databaseManager;
    private final BoardManager boardManager;

    private final DatabaseFilterManager databaseFilterManager;

    private final Map<String, Pattern> patternCache = new ConcurrentHashMap<>();

    @Inject
    public FilterEngine(DatabaseManager databaseManager, BoardManager boardManager) {
        this.databaseManager = databaseManager;
        this.boardManager = boardManager;
        databaseFilterManager = databaseManager.getDatabaseFilterManager();
    }

    public void deleteFilter(Filter filter) {
        databaseManager.runTask(databaseFilterManager.deleteFilter(filter));
    }

    public void createOrUpdateFilter(Filter filter) {
        if (filter.id == 0) {
            databaseManager.runTask(databaseFilterManager.createFilter(filter));
        } else {
            databaseManager.runTask(databaseFilterManager.updateFilter(filter));
        }
    }

    public List<Filter> getEnabledFilters() {
        List<Filter> filters = databaseManager.runTask(databaseFilterManager.getFilters());
        Collections.sort(filters, (a, b) -> Integer.compare(a.order, b.order));
        List<Filter> enabled = new ArrayList<>();
        for (Filter filter : filters) {
            if (filter.enabled) {
                enabled.add(filter);
            }
        }

        return enabled;
    }

    public List<Filter> getAllFilters() {
        try {
            // Route through the DB thread like every other access; the small
            // filter table makes the blocking wait negligible.
            List<Filter> filters = databaseManager.runTask(databaseManager.getDatabaseFilterManager().getFilters());
            Collections.sort(filters, (a, b) -> Integer.compare(a.order, b.order));
            return filters;
        } catch (Exception e) {
            Logger.wtf(TAG, "Couldn't get all filters for some reason.");
            return new ArrayList<>();
        }
    }

    public void getAllFiltersAsync(DatabaseManager.TaskResult<List<Filter>> callback) {
        databaseManager.runTaskAsync(() -> {
            List<Filter> filters = databaseManager.getDatabaseFilterManager().getFilters().call();
            Collections.sort(filters, (a, b) -> Integer.compare(a.order, b.order));
            return filters;
        }, callback);
    }

    @AnyThread
    public boolean matchesBoard(Filter filter, Board board) {
        if (filter.allBoards || TextUtils.isEmpty(filter.boards)) {
            return true;
        }
        // A null board (e.g. a restored bookmark whose board row doesn't exist
        // locally yet) can't be scoped: treat board-specific filters as not
        // matching instead of crashing the load.
        if (board == null) {
            Logger.w(TAG, "matchesBoard: board is null, skipping board-scoped filter "
                    + filter.pattern);
            return false;
        }
        for (String uniqueId : filter.boards.split(",")) {
            if (BoardHelper.matchesUniqueId(board, uniqueId)) {
                return true;
            }
        }
        return false;
    }

    public int getFilterBoardCount(Filter filter) {
        if (filter.allBoards) {
            return -1;
        } else {
            return filter.boards.split(",").length;
        }
    }

    public void saveBoardsToFilter(List<Board> appliedBoards, boolean all, Filter filter) {
        filter.allBoards = all;
        if (all) {
            filter.boards = "";
        } else {
            List<String> boardsString = new ArrayList<>(appliedBoards.size());
            for (int i = 0; i < appliedBoards.size(); i++) {
                boardsString.add(BoardHelper.boardUniqueId(appliedBoards.get(i)));
            }
            filter.boards = TextUtils.join(",", boardsString);
        }
    }

    @AnyThread
    public boolean matches(Filter filter, Post.Builder post) {
        if (TextUtils.isEmpty(filter.pattern)) {
            return false;
        }

        if ((filter.type & FilterType.TRIPCODE.flag) != 0 && matches(filter, filter.pattern.startsWith("/"), post.tripcode, false)) {
            return true;
        }

        if ((filter.type & FilterType.NAME.flag) != 0 && matches(filter, filter.pattern.startsWith("/"), filterText(post.name), false)) {
            return true;
        }

        if ((filter.type & FilterType.COMMENT.flag) != 0 && matches(filter, FilterType.COMMENT.isRegex, filterText(post.comment), false)) {
            return true;
        }

        if ((filter.type & FilterType.ID.flag) != 0 && matches(filter, FilterType.ID.isRegex, post.posterId, false)) {
            return true;
        }

        if ((filter.type & FilterType.SUBJECT.flag) != 0 && matches(filter, FilterType.SUBJECT.isRegex, filterText(post.subject), false)) {
            return true;
        }

        if ((filter.type & FilterType.COUNTRY.flag) != 0 && post.httpIcons != null) {
            for (PostHttpIcon postHttpIcon : post.httpIcons) {
                if (matches(filter, FilterType.COUNTRY.isRegex, postHttpIcon.name, false)) {
                    return true;
                }
            }
        }

        if (post.images != null && (filter.type & FilterType.FILENAME.flag) != 0) {
            StringBuilder filename = new StringBuilder();
            for (PostImage image : post.images) {
                if (filename.length() > 0) {
                    filename.append(", ");
                }
                if (image.filename != null) {
                    filename.append(image.filename);
                }
                if (image.extension != null && !image.extension.isEmpty()) {
                    filename.append('.').append(image.extension);
                }
            }
            if (filename.length() > 0 && matches(filter, FilterType.FILENAME.isRegex, filename.toString(), false)) {
                return true;
            }
        }

        if (post.images != null && (filter.type & FilterType.MD5.flag) != 0) {
            for (PostImage image : post.images) {
                if (image.fileHash != null && matches(filter, FilterType.MD5.isRegex, image.fileHash, false)) {
                    return true;
                }
            }
        }

        if (post.images != null && (filter.type & FilterType.DIMENSIONS.flag) != 0) {
            for (PostImage image : post.images) {
                if (image.imageWidth <= 0 || image.imageHeight <= 0) continue;
                // The dimensions as "widthxheight", e.g. "1920x1080".
                String dimensions = image.imageWidth + "x" + image.imageHeight;
                if (matches(filter, FilterType.DIMENSIONS.isRegex, dimensions, false)) {
                    return true;
                }
            }
        }

        if (post.images != null && (filter.type & FilterType.FILESIZE.flag) != 0) {
            for (PostImage image : post.images) {
                if (image.size <= 0) continue;
                // The raw byte count and the readable size are both matched, so
                // that patterns like "516657" and "504.5 KiB" both work.
                if (matches(filter, FilterType.FILESIZE.isRegex, String.valueOf(image.size), false)) {
                    return true;
                }
                if (matches(filter, FilterType.FILESIZE.isRegex, image.getReadableSize(), false)) {
                    return true;
                }
            }
        }

        return false;
    }

    // Filters run before the comment html is parsed, so turn it into plain
    // text first to match the text shown in the thread
    private static final Pattern htmlLineBreakPattern = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern htmlTagPattern = Pattern.compile("<[^>]*>");

    private static String filterText(CharSequence raw) {
        if (raw == null) {
            return "";
        }
        String text = htmlLineBreakPattern.matcher(raw.toString()).replaceAll("\n");
        text = htmlTagPattern.matcher(text).replaceAll("");
        return normalizeQuotes(Parser.unescapeEntities(text, false));
    }

    // Typographic quotes from phones and websites differ from typed ones
    private static String normalizeQuotes(String text) {
        return text.replace('\u2018', '\'').replace('\u2019', '\'')
                .replace('\u201C', '"').replace('\u201D', '"');
    }

    @AnyThread
    public boolean matches(Filter filter, boolean matchRegex, String text, boolean forceCompile) {
        if (matchRegex) {
            Pattern pattern = null;
            if (!forceCompile) {
                pattern = patternCache.get(filter.pattern);
            }

            if (pattern == null) {
                pattern = compile(filter.pattern);
                if (pattern != null) {
                    patternCache.put(filter.pattern, pattern);
                } else {
                    Logger.e(TAG, "Invalid pattern");
                    return false;
                }
            }

            if (pattern != null) {
                Matcher matcher = pattern.matcher(text);
                try {
                    return matcher.find();
                } catch (IllegalArgumentException e) {
                    Logger.w(TAG, "matcher.find() exception", e);
                    return false;
                }
            }
        } else {
            return text.equals(filter.pattern);
        }
        return false;
    }

    private static final Pattern isRegexPattern = Pattern.compile("^/(.*)/(i?)$");
    private static final Pattern filterFilthyPattern = Pattern.compile("(\\.|\\^|\\$|\\*|\\+|\\?|\\(|\\)|\\[|\\]|\\{|\\}|\\\\|\\||\\-)");
    private static final Pattern wildcardPattern = Pattern.compile("\\\\\\*"); // an escaped \ and an escaped *, to replace an escaped * from escapeRegex

    @AnyThread
    public Pattern compile(String rawPattern) {
        if (TextUtils.isEmpty(rawPattern)) {
            return null;
        }

        Pattern pattern;

        Matcher isRegex = isRegexPattern.matcher(rawPattern);
        if (isRegex.matches()) {
            // This is a /Pattern/
            String flagsGroup = isRegex.group(2);
            int flags = 0;
            if (flagsGroup.contains("i")) {
                flags |= Pattern.CASE_INSENSITIVE;
            }

            try {
                //Don't allow an empty regex string (would match everything)
                pattern = isRegex.group(1).length() > 0 ? Pattern.compile(isRegex.group(1), flags) : null;
            } catch (PatternSyntaxException e) {
                return null;
            }
        } else if (rawPattern.length() >= 2 && rawPattern.charAt(0) == '"' && rawPattern.charAt(rawPattern.length() - 1) == '"') {
            // "matches an exact sentence"
            String text = escapeRegex(normalizeQuotes(rawPattern.substring(1, rawPattern.length() - 1)));
            //Don't allow only double quotes (would match everything)
            pattern = rawPattern.length() != 2 ? Pattern.compile(text, Pattern.CASE_INSENSITIVE) : null;
        } else {
            String[] words = normalizeQuotes(rawPattern).trim().split("\\s+");
            StringBuilder text = new StringBuilder();
            for (String word : words) {
                if (word.isEmpty()) continue;
                if (text.length() > 0) {
                    text.append("|");
                }
                text.append("(\\b")
                        .append(wildcardPattern.matcher(escapeRegex(word)).replaceAll("\\\\S*"))
                        .append("\\b)");
            }
            pattern = text.length() > 0 ? Pattern.compile(text.toString(), Pattern.CASE_INSENSITIVE) : null;
        }

        return pattern;
    }

    private String escapeRegex(String filthy) {
        return filterFilthyPattern.matcher(filthy).replaceAll("\\\\$1"); // Escape regex special characters with a \
    }
}
