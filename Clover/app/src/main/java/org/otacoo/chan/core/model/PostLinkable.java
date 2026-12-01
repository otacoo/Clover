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
package org.otacoo.chan.core.model;

import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.view.View;

import androidx.annotation.NonNull;

import org.otacoo.chan.core.settings.ChanSettings;
import org.otacoo.chan.ui.cell.PostCell;
import org.otacoo.chan.ui.theme.Theme;

/**
 * A Clickable span that handles post clicks. These are created in PostParser for post quotes, spoilers etc.<br>
 * PostCell has a {@link PostCell.PostViewMovementMethod}, that searches spans at the location the TextView was tapped,
 * and handled if it was a PostLinkable.
 */
@SuppressWarnings("JavadocReference")
public class PostLinkable extends ClickableSpan {
    public enum Type {
        QUOTE, LINK, SPOILER, THREAD, DEAD, BOARD, CATALOG, SJIS
    }

    public final Theme theme;
    public final CharSequence key;
    public final Object value;
    public final Type type;

    private boolean spoilerVisible = ChanSettings.revealTextSpoilers.get();
    private boolean removed;
    private int markedNo = -1;

    public PostLinkable(Theme theme, CharSequence key, Object value, Type type) {
        this.theme = theme;
        this.key = key;
        this.value = value;
        this.type = type;
    }

    @Override
    public void onClick(View widget) {
        if (type == Type.SPOILER) {
            spoilerVisible = !spoilerVisible;
        }
    }

    public void setMarkedNo(int markedNo) {
        this.markedNo = markedNo;
    }

    public void setRemoved(boolean removed) {
        this.removed = removed;
    }

    public boolean isRemoved() {
        return removed;
    }

    @Override
    public void updateDrawState(@NonNull TextPaint ds) {
        Theme currentTheme = this.theme;
        if (type == Type.QUOTE || type == Type.LINK || type == Type.THREAD || type == Type.DEAD || type == Type.BOARD || type == Type.CATALOG) {
            if (type == Type.QUOTE) {
                if (value instanceof Integer && ((int) value) == markedNo) {
                    ds.setColor(currentTheme.highlightQuoteColor);
                } else {
                    ds.setColor(currentTheme.quoteColor);
                }
            } else if (type == Type.LINK) {
                ds.setColor(currentTheme.linkColor);
            } else {
                ds.setColor(currentTheme.quoteColor);
            }

            ds.setUnderlineText(switch (ChanSettings.underlineQuotesLinks.get()) {
                case ALL -> true;
                case QUOTES -> type == Type.QUOTE;
                case URLS -> type != Type.QUOTE;
                case NONE -> false;
            });

            if (type == Type.QUOTE) {
                ds.setStrikeThruText(removed);
            }
        } else if (type == Type.SPOILER) {
            ds.bgColor = currentTheme.spoilerColor;
            ds.setUnderlineText(false);
            if (!spoilerVisible) {
                ds.setColor(currentTheme.spoilerColor);
            } else {
                ds.setColor(currentTheme.textColorRevealSpoiler);
            }
        } else if (type == Type.SJIS) {
            ds.setUnderlineText(false);
            ds.setColor(currentTheme.textPrimary);
        }
    }

    public boolean isSpoilerVisible() {
        return spoilerVisible;
    }

    public static class ThreadLink {
        public String board;
        public int threadId;
        public int postId;

        public ThreadLink(String board, int threadId, int postId) {
            this.board = board;
            this.threadId = threadId;
            this.postId = postId;
        }
    }

    /**
     * Represents an intra-board quotelink (>>>/board/ or >>>/board/catalog#s=query).
     * {@code searchQuery} is null when no catalog search is specified.
     * {@code originalScheme} and {@code originalHost} are taken from the anchor href so the
     * browser fallback can reconstruct a clean URL without trusting the full raw href.
     */
    public static class BoardLink {
        public final String board;
        public final String searchQuery; // nullable
        public final String originalScheme; // e.g. "https"
        public final String originalHost;   // e.g. "boards.4chan.org"

        public BoardLink(String board, String searchQuery, String originalScheme, String originalHost) {
            this.board = board;
            this.searchQuery = searchQuery;
            this.originalScheme = originalScheme;
            this.originalHost = originalHost;
        }
    }
}
