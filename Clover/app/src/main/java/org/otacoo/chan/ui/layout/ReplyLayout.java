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
package org.otacoo.chan.ui.layout;

import static org.otacoo.chan.Chan.inject;
import static org.otacoo.chan.ui.theme.ThemeHelper.theme;
import static org.otacoo.chan.utils.AndroidUtils.dp;
import static org.otacoo.chan.utils.AndroidUtils.getAttrColor;
import static org.otacoo.chan.utils.AndroidUtils.getString;
import static org.otacoo.chan.utils.AndroidUtils.setRoundItemBackground;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.otacoo.chan.R;
import org.otacoo.chan.core.manager.ReplyManager;
import org.otacoo.chan.core.model.ChanThread;
import org.otacoo.chan.core.model.orm.Loadable;
import org.otacoo.chan.core.presenter.ReplyPresenter;
import org.otacoo.chan.core.settings.ChanSettings;
import org.otacoo.chan.core.site.SiteAuthentication;
import org.otacoo.chan.core.site.http.Reply;
import org.otacoo.chan.ui.activity.ImagePickDelegate;
import org.otacoo.chan.ui.activity.StartActivity;
import org.otacoo.chan.ui.captcha.AuthenticationLayoutCallback;
import org.otacoo.chan.ui.captcha.AuthenticationLayoutInterface;
import org.otacoo.chan.ui.captcha.CaptchaLayout;
import org.otacoo.chan.ui.captcha.GenericWebViewAuthenticationLayout;
import org.otacoo.chan.ui.captcha.LynxchanBypassLayout;
import org.otacoo.chan.ui.captcha.LynxchanCaptchaLayout;
import org.otacoo.chan.ui.captcha.CaptchaSession;
import org.otacoo.chan.ui.captcha.NewCaptchaLayout;
import org.otacoo.chan.ui.drawable.DropdownArrowDrawable;
import org.otacoo.chan.ui.helper.HintPopup;
import org.otacoo.chan.utils.Logger;
import org.otacoo.chan.ui.view.FloatingMenu;
import org.otacoo.chan.ui.view.FloatingMenuItem;
import org.otacoo.chan.ui.view.LoadView;
import org.otacoo.chan.ui.view.SelectionListeningEditText;
import org.otacoo.chan.utils.AndroidUtils;
import org.otacoo.chan.utils.ImageDecoder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.inject.Inject;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public class ReplyLayout extends LoadView implements
        View.OnClickListener,
        View.OnLongClickListener,
        ReplyPresenter.ReplyPresenterCallback,
        TextWatcher,
        ImageDecoder.ImageDecoderCallback,
        SelectionListeningEditText.SelectionChangedListener {
    @Inject
    ReplyPresenter presenter;
    
    @Inject
    OkHttpClient okHttpClient;

    @Inject
    ReplyManager replyManager;

    private ReplyLayoutCallback callback;
    private boolean newCaptcha;
    private boolean authenticationPageVisible;

    private AuthenticationLayoutInterface authenticationLayout;
    private boolean openingName;
    private boolean expanded = false;
    private ValueAnimator expandAnimator;
    private final Map<String, Bitmap> attachmentBitmaps = new java.util.HashMap<>();

    private boolean blockSelectionChange = false;

    // Progress view (when sending request to the server)
    private View progressLayout;
    private TextView currentProgress;

    // Reply views:
    private View replyInputLayout;
    private TextView message;
    private EditText name;
    private EditText subject;
    private Button flag;
    private EditText options;
    private EditText fileName;
    private LinearLayout nameOptions;
    private ViewGroup commentButtons;
    private Button commentQuoteButton;
    private Button commentSpoilerButton;
    private Button commentCodeButton;
    private Button commentMathButton;
    private Button commentEqnButton;
    private Button commentRedtextButton;
    private Button commentItalicButton;
    private Button commentBoldButton;
    private SelectionListeningEditText comment;
    private TextView commentCounter;
    private CheckBox spoiler;
    private HorizontalScrollView previewScroll;
    private LinearLayout previewHolder;
    private View previewSpacerLeft;
    private View previewSpacerRight;
    private ImageView preview;
    private TextView previewMessage;
    private ImageView attach;
    private ImageView more;
    private ImageView submit;
    private final Handler submitHandler = new Handler(Looper.getMainLooper());
    private Runnable submitSkipPassRunnable;
    private DropdownArrowDrawable moreDropdown;

    // Captcha views:
    private FrameLayout captchaContainer;
    private ImageView captchaHardReset;
    
    // Multi-file attachment support
    private List<Reply.FileAttachment> currentAttachments = new ArrayList<>();
    private int currentAttachmentMaxCount = 1;

    private final Runnable closeMessageRunnable = new Runnable() {
        @Override
        public void run() {
            message.setVisibility(View.GONE);
        }
    };

    private final Handler cooldownUpdateHandler = new Handler(Looper.getMainLooper());
    private boolean showingCooldownMessage = false;
    private boolean showingExpiry = false;
    private String currentCaptchaKey = null;
    private final Runnable cooldownUpdateRunnable = new Runnable() {
        @Override
        public void run() {
            int cooldown = currentCaptchaKey == null ? 0 : CaptchaSession.cooldownRemaining(currentCaptchaKey);
            int expiry = currentCaptchaKey == null ? 0 : CaptchaSession.expiryRemaining(currentCaptchaKey);
            boolean live = currentCaptchaKey != null && CaptchaSession.hasLiveChallenge(currentCaptchaKey);
            if (authenticationLayout instanceof NewCaptchaLayout ncl) {
                cooldown = Math.max(cooldown, Math.max(ncl.getCooldownRemainingSeconds(), ncl.getRequestCooldownRemainingSeconds()));
                expiry = Math.max(expiry, ncl.getExpiryRemainingSeconds());
                live |= ncl.hasLiveChallenge();
            }
            if (live && expiry > 0) {
                showingCooldownMessage = true;
                showingExpiry = true;
                openMessage(true, true, "Expires: " + expiry + "s — tap to view", false);
                message.setTextColor(expiry < 30 ? 0xFFF44336 : getAttrColor(getContext(), R.attr.text_color_primary));
                message.setClickable(true);
                message.setFocusable(true);
                message.setOnClickListener(v -> presenter.switchPage(ReplyPresenter.Page.AUTHENTICATION, true));
                cooldownUpdateHandler.postDelayed(this, 1000);
                return;
            }
            if (cooldown > 0) {
                showingCooldownMessage = true;
                showingExpiry = false;
                openMessage(true, true, "Cooldown: " + cooldown + "s — tap to view", false);
                message.setTextColor(getAttrColor(getContext(), R.attr.text_color_primary));
                message.setClickable(true);
                message.setFocusable(true);
                message.setOnClickListener(v -> presenter.switchPage(ReplyPresenter.Page.AUTHENTICATION, true));
                cooldownUpdateHandler.postDelayed(this, 1000);
                return;
            }
            if (showingCooldownMessage) {
                boolean wasExpiry = showingExpiry;
                showingCooldownMessage = false;
                showingExpiry = false;
                message.setOnClickListener(null);
                message.setClickable(false);
                message.setFocusable(false);
                openMessage(false, true, "", false);
                if (AndroidUtils.getPreferences().getBoolean("preference_4chan_cooldown_toast", false)) {
                    AndroidUtils.showThemedSnackbar(wasExpiry ? "Captcha expired, request a new one" : "Cooldown finished, you can request a captcha", Snackbar.LENGTH_LONG);
                }
            }
        }
    };

    public ReplyLayout(Context context) {
        this(context, null);
    }

    public ReplyLayout(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public ReplyLayout(Context context, AttributeSet attrs, int defStyle) {
        super(context, attrs, defStyle);
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        inject(this);

        final LayoutInflater inflater = LayoutInflater.from(getContext());

        // Inflate reply input
        replyInputLayout = inflater.inflate(R.layout.layout_reply_input, this, false);
        message = replyInputLayout.findViewById(R.id.message);
        name = replyInputLayout.findViewById(R.id.name);
        subject = replyInputLayout.findViewById(R.id.subject);
        flag = replyInputLayout.findViewById(R.id.flag_button);
        options = replyInputLayout.findViewById(R.id.options);
        fileName = replyInputLayout.findViewById(R.id.file_name);
        nameOptions = replyInputLayout.findViewById(R.id.name_options);
        commentButtons = replyInputLayout.findViewById(R.id.comment_buttons);
        commentQuoteButton = replyInputLayout.findViewById(R.id.comment_quote);
        commentSpoilerButton = replyInputLayout.findViewById(R.id.comment_spoiler);
        commentCodeButton = replyInputLayout.findViewById(R.id.comment_code);
        commentMathButton = replyInputLayout.findViewById(R.id.comment_math);
        commentEqnButton = replyInputLayout.findViewById(R.id.comment_eqn);
        commentRedtextButton = replyInputLayout.findViewById(R.id.comment_redtext);
        commentItalicButton = replyInputLayout.findViewById(R.id.comment_italic);
        commentBoldButton = replyInputLayout.findViewById(R.id.comment_bold);
        comment = replyInputLayout.findViewById(R.id.comment);
        commentCounter = replyInputLayout.findViewById(R.id.comment_counter);
        spoiler = replyInputLayout.findViewById(R.id.spoiler);
        previewScroll = replyInputLayout.findViewById(R.id.preview_scroll);
        previewHolder = replyInputLayout.findViewById(R.id.preview_holder);
        previewSpacerLeft = replyInputLayout.findViewById(R.id.preview_spacer_left);
        previewSpacerRight = replyInputLayout.findViewById(R.id.preview_spacer_right);
        preview = replyInputLayout.findViewById(R.id.preview);
        previewMessage = replyInputLayout.findViewById(R.id.preview_message);
        attach = replyInputLayout.findViewById(R.id.attach);
        more = replyInputLayout.findViewById(R.id.more);
        submit = replyInputLayout.findViewById(R.id.submit);

        progressLayout = inflater.inflate(R.layout.layout_reply_progress, this, false);
        currentProgress = progressLayout.findViewById(R.id.current_progress);

        // Setup reply layout views
        flag.setOnClickListener(v -> {
            Map<String, String> boardFlags = presenter.getBoardFlags();
            if (boardFlags.isEmpty()) return;
            List<String> sorted;
            if (boardFlags.containsKey("TWI")) {
                String[] sortedMLP = {"AJ","FL","PI","RD","RAR","TWI",
                        "4CC","AN","ANF","APB","AU","BS","BP","BM","BB","CL","CHE","CB","CO","CG",
                        "DD","DAY","DER","DT","DIS","FAU","FLE","GI","LI","LT","LY","MA","MAU",
                        "MIN","NI","NUR","OCT","PAR","PM","PC","PCE","PLU","QC","RLU","S1L","SCO",
                        "SHI","SIL","SP","SPI","STA","STL","SUN","SWB","TS","TX","VS","ZE",
                        "HT","IZ","PP","SPT","SS","ZS",
                        "TFA","TFO","TFP","TP","TFS","TFT","TFV","ADA","AB","SON","SUS",
                        "EQA","EQF","EQP","EQR","ERA","EQS","EQT","EQI"};
                //if (boardFlags.containsKey("HT")) {
                    boardFlags.put("HT", "G5 Hitch Trailblazer");
                    boardFlags.put("IZ", "G5 Izzy Moonbow");
                    boardFlags.put("PP", "G5 Pipp Petals");
                    boardFlags.put("SPT", "G5 Sprout");
                    boardFlags.put("SS", "G5 Sunny Starscout");
                    boardFlags.put("ZS", "G5 Zipp Storm");
                //}
                sorted = new ArrayList<>(Arrays.asList(sortedMLP));
                sorted.retainAll(boardFlags.keySet());
                if (sorted.size() < boardFlags.size()) {
                    List<String> temp = new ArrayList<>(boardFlags.keySet());
                    temp.removeAll(sorted);
                    sorted.addAll(temp);
                }
            } else {
                String[] keys = boardFlags.keySet().toArray(new String[0]);
                Arrays.sort(keys);
                sorted = Arrays.asList(keys);
            }

            List<FloatingMenuItem> items = new ArrayList<>(boardFlags.size()+1);
            items.add(new FloatingMenuItem(null, "No flag"));
            FloatingMenuItem selected = null;
            for (String key : sorted) {
                FloatingMenuItem flagItem = new FloatingMenuItem(key, boardFlags.get(key));
                if (key.contentEquals((CharSequence) flag.getTag())) {
                    selected = flagItem;
                }
                items.add(flagItem);
            }
            FloatingMenu menu = new FloatingMenu(getContext(), flag, items);
            menu.setAnchor(flag, Gravity.CENTER, 0, 0);
            menu.setAdapter(new BaseAdapter() {
                @Override
                public int getCount() {
                    return items.size();
                }

                @Override
                public String getItem(int position) {
                    return items.get(position).getText();
                }

                @Override
                public long getItemId(int position) {
                    return position;
                }

                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    TextView textView = (TextView) (convertView != null
                            ? convertView
                            : LayoutInflater.from(parent.getContext())
                            .inflate(R.layout.toolbar_menu_item, parent, false));
                    textView.setText(getItem(position));
                    return textView;
                }
            });
            menu.setSelectedItem(selected);
            menu.setCallback(new FloatingMenu.FloatingMenuCallback() {
                @Override
                public void onFloatingMenuItemClicked(FloatingMenu menu, FloatingMenuItem item) {
                    String selectedKey = (String) item.getId(); // null for "No flag"
                    flag.setTag(selectedKey != null ? selectedKey : "");
                    if (selectedKey != null) {
                        String flagName = boardFlags.get(selectedKey);
                        String display = flagName != null ? flagName : selectedKey;
                        flag.setText(display.substring(0, Math.min(3, display.length())).toUpperCase());
                    } else {
                        flag.setText("");
                    }
                }

                @Override
                public void onFloatingMenuDismissed(FloatingMenu menu) { }
            });
            menu.setPopupHeight(dp(300));
            menu.show();
        });
        commentQuoteButton.setOnClickListener(this);
        commentSpoilerButton.setOnClickListener(this);
        commentCodeButton.setOnClickListener(this);
        commentMathButton.setOnClickListener(this);
        commentEqnButton.setOnClickListener(this);
        commentRedtextButton.setOnClickListener(this);
        commentItalicButton.setOnClickListener(this);
        commentBoldButton.setOnClickListener(this);

        comment.addTextChangedListener(this);
        comment.setSelectionChangedListener(this);

        previewHolder.setOnClickListener(this);

        moreDropdown = new DropdownArrowDrawable(dp(16), dp(16), !ChanSettings.bottomReply.get(),
                getAttrColor(getContext(), R.attr.dropdown_dark_color),
                getAttrColor(getContext(), R.attr.dropdown_dark_pressed_color));
        more.setImageDrawable(moreDropdown);
        setRoundItemBackground(more);
        more.setOnClickListener(this);

        theme().imageDrawable.apply(attach);
        setRoundItemBackground(attach);
        attach.setOnClickListener(this);
        attach.setOnLongClickListener(this);

        theme().sendDrawable.apply(submit);
        setRoundItemBackground(submit);
        submit.setOnClickListener(this);
        submit.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    submitSkipPassRunnable = () -> {
                        presenter.onSubmitLongClicked();
                        submitSkipPassRunnable = null;
                    };
                    submitHandler.postDelayed(submitSkipPassRunnable, 2000);
                    break;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (submitSkipPassRunnable != null) {
                        submitHandler.removeCallbacks(submitSkipPassRunnable);
                        submitSkipPassRunnable = null;
                    }
                    break;
            }
            return false;
        });

        // Inflate captcha layout
        captchaContainer = (FrameLayout) inflater.inflate(R.layout.layout_reply_captcha, this, false);
        captchaHardReset = captchaContainer.findViewById(R.id.reset);

        // Setup captcha layout views
        captchaContainer.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        theme().refreshDrawable.apply(captchaHardReset);
        setRoundItemBackground(captchaHardReset);
        captchaHardReset.setOnClickListener(this);

        setView(replyInputLayout);

        // Presenter
        presenter.create(this);
    }

    public void setCallback(ReplyLayoutCallback callback) {
        this.callback = callback;
    }

    public ReplyPresenter getPresenter() {
        return presenter;
    }

    public void onOpen(boolean open) {
        presenter.onOpen(open);
    }

    public void bindLoadable(Loadable loadable) {
        currentCaptchaKey = CaptchaSession.key(loadable.site.name(), loadable.boardCode, loadable.no);
        presenter.bindLoadable(loadable);
    }

    public void cleanup() {
        currentCaptchaKey = null;
        presenter.unbindLoadable();
        cancelPendingRunnables();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        cancelPendingRunnables();
    }

    private void cancelPendingRunnables() {
        removeCallbacks(closeMessageRunnable);
        cooldownUpdateHandler.removeCallbacks(cooldownUpdateRunnable);
        showingCooldownMessage = false;
        showingExpiry = false;
        if (message != null) {
            message.setOnClickListener(null);
            message.setClickable(false);
            message.setFocusable(false);
        }
        if (submitSkipPassRunnable != null) {
            submitHandler.removeCallbacks(submitSkipPassRunnable);
            submitSkipPassRunnable = null;
        }
    }

    public boolean onBack() {
        return presenter.onBack();
    }

    private void setWrap(boolean wrap) {
        int targetHeight = wrap ? LayoutParams.WRAP_CONTENT : LayoutParams.MATCH_PARENT;
        ViewGroup.LayoutParams currentParams = getLayoutParams();
        LayoutParams layoutParams;

        if (currentParams instanceof LayoutParams) {
            layoutParams = new LayoutParams((LayoutParams) currentParams);
        } else if (currentParams instanceof MarginLayoutParams) {
            layoutParams = new LayoutParams((MarginLayoutParams) currentParams);
        } else if (currentParams != null) {
            layoutParams = new LayoutParams(currentParams);
        } else {
            layoutParams = new LayoutParams(LayoutParams.MATCH_PARENT, targetHeight);
        }

        layoutParams.width = LayoutParams.MATCH_PARENT;
        layoutParams.height = targetHeight;
        setLayoutParams(layoutParams);
    }

    @Override
    public void onClick(View v) {
        if (v == more) {
            presenter.onMoreClicked();
        } else if (v == attach) {
            presenter.onAttachClicked();
        } else if (v == submit) {
            presenter.onSubmitClicked();
        } else if (v == previewHolder) {
            AndroidUtils.hideKeyboard(this);
            if (!currentAttachments.isEmpty()) {
                // The re-encoder works on the file of the draft, with more
                // than one attachment it has to be picked first.
                presenter.onImageAttachmentClicked(0);
            }
            callback.showImageReencodingWindow();
        } else if (v == captchaHardReset) {
            if (authenticationLayout != null) {
                authenticationLayout.hardReset();
            }
        } else if (v == commentQuoteButton) {
            presenter.commentQuoteClicked();
        } else if (v == commentSpoilerButton) {
            presenter.commentSpoilerClicked();
        } else if (v == commentCodeButton) {
            presenter.commentCodeClicked();
        } else if (v == commentMathButton) {
            presenter.commentMathClicked();
        } else if (v == commentEqnButton) {
            presenter.commentEqnClicked();
        } else if (v == commentRedtextButton) {
            presenter.commentRedtextClicked();
        } else if (v == commentItalicButton) {
            presenter.commentItalicClicked();
        } else if (v == commentBoldButton) {
            presenter.commentBoldClicked();
        }
    }

    @Override
    public boolean onLongClick(View v) {
        try {
            Context context = getContext();
            ClipboardManager clipboardManager = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData primary = clipboardManager.getPrimaryClip();
            if (primary == null) return false;
            ClipData.Item item = primary.getItemAt(0);

            // If clipboard has an image URI, copy it directly to cache
            Uri clipUri = item.getUri();
            if (clipUri != null) {
                File cacheFile = replyManager.getPickFile();
                String filename = guessClipFilename(context, clipUri);
                new Thread(() -> {
                    try {
                        ParcelFileDescriptor fd = context.getContentResolver().openFileDescriptor(clipUri, "r");
                        if (fd != null) {
                            FileInputStream is = new FileInputStream(fd.getFileDescriptor());
                            FileOutputStream os = new FileOutputStream(cacheFile);
                            byte[] buf = new byte[8192];
                            int read, total = 0;
                            while ((read = is.read(buf)) != -1) {
                                if (total > 26214400) {
                                    is.close(); os.close();
                                    AndroidUtils.runOnUiThread(() ->
                                            AndroidUtils.showThemedSnackbar(ReplyLayout.this, "File too large", Snackbar.LENGTH_SHORT));
                                    return;
                                }
                                os.write(buf, 0, read);
                                total += read;
                            }
                            is.close();
                            os.close();
                            AndroidUtils.runOnUiThread(() -> presenter.onFilePicked(filename, cacheFile));
                        }
                    } catch (Exception e) {
                        AndroidUtils.runOnUiThread(() ->
                                AndroidUtils.showThemedSnackbar(ReplyLayout.this, "Copy failed", Snackbar.LENGTH_SHORT));
                    }
                }).start();
                return true;
            }

            // Fall back: treat clipboard text as a URL to download
            String clipboardContent = item.coerceToText(context).toString();
            final URL clipboardURL = new URL(clipboardContent);
            final File cacheFile = replyManager.getPickFile();

            Request request = new Request.Builder().url(clipboardURL).build();
            final Handler handler = new Handler(Looper.getMainLooper());
            okHttpClient.newCall(request).enqueue(new Callback() {

                @Override
                public void onFailure(Call call, IOException e) {
                    handler.post(() -> AndroidUtils.showThemedSnackbar(ReplyLayout.this, "URL download failed", Snackbar.LENGTH_SHORT));
                }

                @Override
                public void onResponse(Call call, Response response) throws IOException {
                    int total = 0;
                    if (response.isSuccessful()) {
                        InputStream is = response.body().byteStream();
                        OutputStream os = new FileOutputStream(cacheFile);
                        int read;
                        byte[] buffer = new byte[8192];
                        while ((read = is.read(buffer)) != -1) {
                            total += read;
                            if (total > 26214400) { // 25 MB
                                total = -1;
                                break;
                            } else {
                                os.write(buffer, 0, read);
                            }
                        }
                        os.close();
                    }
                    response.close();

                    if (total > 0) {
                        handler.post(() -> {
                            String[] filenameParts = clipboardURL.getFile().split("\\?")[0].split("/");
                            String filename = filenameParts[filenameParts.length - 1].trim();
                            if (filename.length() == 0) {
                                filename = "file";
                            }
                            presenter.onFilePicked(filename, cacheFile);
                        });
                    } else {
                        handler.post(() -> AndroidUtils.showThemedSnackbar(ReplyLayout.this, "URL download failed", Snackbar.LENGTH_SHORT));
                    }
                }

            });
            AndroidUtils.showThemedSnackbar(this, "Downloading URL...", Snackbar.LENGTH_SHORT);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        return true;
    }

    @Override
    public void initializeAuthentication(Loadable loadable,
                                         SiteAuthentication authentication,
                                         AuthenticationLayoutCallback callback) {
        // If authentication type changed, destroy old layout first
        if (authenticationLayout != null) {
            // Check if the current layout matches the requested type
            boolean typeMatches = switch (authentication.type) {
                case CAPTCHA2 -> authenticationLayout instanceof CaptchaLayout;
                case GENERIC_WEBVIEW ->
                        authenticationLayout instanceof GenericWebViewAuthenticationLayout;
                case NEW_CAPTCHA -> authenticationLayout instanceof NewCaptchaLayout;
                case LYNXCHAN_CAPTCHA -> authenticationLayout instanceof LynxchanCaptchaLayout;
                case LYNXCHAN_BYPASS -> authenticationLayout instanceof LynxchanBypassLayout;
                default -> false;
            };

            if (!typeMatches) {
                authenticationLayout.onDestroy();
                captchaContainer.removeView((View) authenticationLayout);
                authenticationLayout = null;
            }
        }
        
        if (authenticationLayout == null) {
            switch (authentication.type) {
                case CAPTCHA2: {
                    authenticationLayout = new CaptchaLayout(getContext());
                    break;
                }
                case GENERIC_WEBVIEW: {
                    GenericWebViewAuthenticationLayout view = new GenericWebViewAuthenticationLayout(getContext());

                    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                            LayoutParams.MATCH_PARENT,
                            LayoutParams.MATCH_PARENT
                    );
                    view.setLayoutParams(params);

                    authenticationLayout = view;
                    Logger.i("ReplyLayout", "Created GenericWebViewAuthenticationLayout");
                    break;
                }
                case NEW_CAPTCHA: {
                    NewCaptchaLayout view = new NewCaptchaLayout(getContext());

                    FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                            LayoutParams.MATCH_PARENT,
                            LayoutParams.MATCH_PARENT
                    );
                    view.setLayoutParams(params);

                    authenticationLayout = view;
                    Logger.i("ReplyLayout", "Created NewCaptchaLayout (NEW_CAPTCHA)");
                    break;
                }
                case LYNXCHAN_CAPTCHA: {
                    authenticationLayout = new LynxchanCaptchaLayout(getContext());
                    Logger.i("ReplyLayout", "Created LynxchanCaptchaLayout");
                    break;
                }
                case LYNXCHAN_BYPASS: {
                    authenticationLayout = new LynxchanBypassLayout(getContext());
                    Logger.i("ReplyLayout", "Created LynxchanBypassLayout");
                    break;
                }
                case NONE:
                default: {
                    throw new IllegalArgumentException();
                }
            }

            captchaContainer.addView((View) authenticationLayout, 0);
        }

        AndroidUtils.hideKeyboard(this);

        currentCaptchaKey = CaptchaSession.key(loadable.site.name(), loadable.boardCode, loadable.no);
        authenticationLayout.initialize(loadable, callback);
        authenticationLayout.reset();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void setPage(ReplyPresenter.Page page, boolean animate) {
        if (page != ReplyPresenter.Page.AUTHENTICATION && getContext() instanceof Activity) {
            ((Activity) getContext()).getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        switch (page) {
            case LOADING:
                setWrap(true);
                View progressBar = setView(progressLayout);
                progressBar.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, dp(100)));

                //reset progress to 0 upon uploading start
                currentProgress.setVisibility(View.INVISIBLE);

                callback.onReplyPageChanged();
                break;
            case INPUT:
                setView(replyInputLayout);
                setWrap(!presenter.isExpanded());
                cooldownUpdateHandler.removeCallbacks(cooldownUpdateRunnable);
                boolean cooling = currentCaptchaKey != null
                        && (CaptchaSession.cooldownRemaining(currentCaptchaKey) > 0
                        || CaptchaSession.expiryRemaining(currentCaptchaKey) > 0);
                if (authenticationLayout instanceof NewCaptchaLayout ncl)
                    cooling |= ncl.onCooldownNow() || ncl.getExpiryRemainingSeconds() > 0;
                if (cooling) {
                    cooldownUpdateHandler.post(cooldownUpdateRunnable);
                } else {
                    if (showingCooldownMessage) {
                        showingCooldownMessage = false;
                        showingExpiry = false;
                        message.setOnClickListener(null);
                        message.setClickable(false);
                        message.setFocusable(false);
                        openMessage(false, true, "", false);
                    } else {
                        message.setOnClickListener(null);
                        message.setClickable(false);
                        message.setFocusable(false);
                    }
                }
                break;
            case AUTHENTICATION:
                boolean lynxchan = authenticationLayout instanceof LynxchanCaptchaLayout
                        || authenticationLayout instanceof LynxchanBypassLayout;
                setWrap(lynxchan);
                cooldownUpdateHandler.removeCallbacks(cooldownUpdateRunnable);
                if (showingCooldownMessage) {
                    showingCooldownMessage = false;
                    showingExpiry = false;
                    message.setOnClickListener(null);
                    message.setClickable(false);
                    message.setFocusable(false);
                }
                openMessage(false, true, "", false);
                if (ChanSettings.toolbarBottom.get() && !lynxchan
                        && !ChanSettings.bottomReply.get()) {
                    captchaContainer.setPadding(0, 0, 0, dp(56));
                } else {
                    captchaContainer.setPadding(0, 0, 0, 0);
                }
                setView(captchaContainer);
                if (!lynxchan) {
                    // Full-screen captchas (4chan, webview) hide the keyboard.
                    // Lynxchan captcha/bypass need keyboard input, so leave it alone.
                    View focus = getRootView() != null ? getRootView().findFocus() : null;
                    if (focus != null) focus.clearFocus();
                    AndroidUtils.hideKeyboard(this);
                    if (getContext() instanceof Activity) {
                        ((Activity) getContext()).getWindow().setSoftInputMode(
                                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                    }
                }
                break;
        }

        if (page != ReplyPresenter.Page.AUTHENTICATION && authenticationLayout != null) {
            if (!(authenticationLayout instanceof NewCaptchaLayout)) {
                AndroidUtils.removeFromParentView((View) authenticationLayout);
                authenticationLayout = null;
            }
        }
    }

    @Override
    public void resetAuthentication() {
        authenticationLayout.reset();
    }

    @Override
    public void destroyCurrentAuthentication() {
        if (authenticationLayout == null) {
            return;
        }

        authenticationLayout.onDestroy();
        captchaContainer.removeView((View) authenticationLayout);
        authenticationLayout = null;
    }

    @Override
    public void showAuthenticationError(String errorMessage) {
        if (authenticationLayout instanceof NewCaptchaLayout) {
            ((NewCaptchaLayout) authenticationLayout).showAuthenticationError(errorMessage);
        }
    }

    @Override
    public void openSiteSetup() {
        callback.openSiteSetup();
    }

    @Override
    public void loadDraftIntoViews(Reply draft) {
        name.setText(draft.name);
        subject.setText(draft.subject);
        flag.setTag(draft.flag);
        // Show an abbreviated name for display; fall back gracefully for saved keys.
        if (!draft.flag.isEmpty()) {
            Map<String, String> boardFlags = presenter.getBoardFlags();
            String flagName = boardFlags.get(draft.flag);
            String display = flagName != null ? flagName : draft.flag;
            flag.setText(display.substring(0, Math.min(3, display.length())).toUpperCase());
        } else {
            flag.setText("");
        }
        options.setText(draft.options);
        blockSelectionChange = true;
        comment.setText(draft.comment);
        comment.setSelection(draft.selectionStart, draft.selectionEnd);
        blockSelectionChange = false;
        fileName.setText(draft.fileName);
        spoiler.setChecked(draft.spoilerImage);
    }

    @Override
    public void loadViewsIntoDraft(Reply draft) {
        draft.name = name.getText().toString();
        draft.subject = subject.getText().toString();
        draft.flag = flag.getTag() instanceof String ? (String) flag.getTag() : flag.getText().toString();
        draft.options = options.getText().toString();
        draft.comment = comment.getText().toString();
        draft.selectionStart = comment.getSelectionStart();
        draft.selectionEnd = comment.getSelectionEnd();
        draft.fileName = fileName.getText().toString();
        draft.spoilerImage = spoiler.isChecked();
    }

    @Override
    public void openMessage(boolean open, boolean animate, String text, boolean autoHide) {
        if (open && text != null && !text.startsWith("Cooldown:") && !text.startsWith("Expires:")) {
            if (showingCooldownMessage) {
                showingCooldownMessage = false;
                showingExpiry = false;
                cooldownUpdateHandler.removeCallbacks(cooldownUpdateRunnable);
                message.setOnClickListener(null);
                message.setClickable(false);
                message.setFocusable(false);
            }
            message.setTextColor(0xFFF44336);
        }
        removeCallbacks(closeMessageRunnable);
        message.setText(text);
        message.setVisibility(open ? View.VISIBLE : View.GONE);

        if (autoHide) {
            postDelayed(closeMessageRunnable, 5000);
        }
    }

    @Override
    public void onPosted() {
        if (authenticationLayout != null) {
            authenticationLayout.onDestroy();
            captchaContainer.removeView((View) authenticationLayout);
            authenticationLayout = null;
        }

        AndroidUtils.showThemedSnackbar(R.string.reply_success, Snackbar.LENGTH_LONG);

        callback.openReply(false);
        callback.requestNewPostLoad();
    }

    @Override
    public void setCommentHint(String hint) {
        comment.setHint(hint);
    }

    @Override
    public void showCommentCounter(boolean show) {
        commentCounter.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    @Override
    public void showFlag(boolean show) {
        flag.setVisibility(show ? View.VISIBLE : View.GONE);
        // If the board has flags, always keep the name/options row visible so the
        // flag selector is accessible without pressing "More".
        if (show) {
            nameOptions.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void setExpanded(boolean expanded) {
        boolean wasExpanded = this.expanded;
        this.expanded = expanded;

        setWrap(!expanded);

        comment.setMaxLines(expanded ? 500 : 6);

        // The attachment views are built for the current state, so they have to
        // be rebuilt. The images are not decoded again.
        if (!currentAttachments.isEmpty()) {
            openFileAttachments(currentAttachments, currentAttachments.size(), currentAttachmentMaxCount);
        }

        // A running animation would fight the new one over the rotation.
        if (expandAnimator != null) {
            expandAnimator.cancel();
        }
        expandAnimator = ValueAnimator.ofFloat(
                getExpandArrowRotation(wasExpanded),
                getExpandArrowRotation(expanded));
        expandAnimator.setInterpolator(new DecelerateInterpolator(2f));
        expandAnimator.setDuration(400);
        expandAnimator.addUpdateListener(animation ->
                moreDropdown.setRotation((float) animation.getAnimatedValue()));
        expandAnimator.start();
    }

    public boolean isExpanded() {
        return expanded;
    }

    private float getExpandArrowRotation(boolean expanded) {
        if (ChanSettings.bottomReply.get()) {
            return expanded ? 0f : 1f;
        }
        return expanded ? 1f : 0f;
    }

    @Override
    public void openNameOptions(boolean open) {
        openingName = open;
        // Keep the row visible if the flag button is showing (board has custom flags).
        boolean flagVisible = flag.getVisibility() == View.VISIBLE;
        nameOptions.setVisibility((open || flagVisible) ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openSubject(boolean open) {
        subject.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentQuoteButton(boolean open) {
        commentQuoteButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentSpoilerButton(boolean open) {
        commentSpoilerButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentCodeButton(boolean open) {
        commentCodeButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentMathButton(boolean open) {
        commentMathButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentEqnButton(boolean open) {
        commentEqnButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentRedtextButton(boolean open) {
        commentRedtextButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentItalicButton(boolean open) {
        commentItalicButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openCommentBoldButton(boolean open) {
        commentBoldButton.setVisibility(open ? View.VISIBLE : View.GONE);
    }

    @Override
    public void openFileName(boolean open) {
        fileName.setVisibility(open ? View.VISIBLE : View.GONE);
        if (open) {
            setWrap(false);
            fileName.post(() -> {
                fileName.requestFocus();
                AndroidUtils.requestViewAndKeyboardFocus(fileName);
            });
        } else {
            setWrap(!presenter.isExpanded());
        }
    }

    @Override
    public void setFileName(String name) {
        fileName.setText(name);
    }

    @SuppressLint("SetTextI18n")
    @Override
    public void updateCommentCount(int count, int maxCount, boolean over) {
        commentCounter.setText(count + "/" + maxCount);
        //noinspection ResourceAsColor
        commentCounter.setTextColor(over ? 0xffff0000 : getAttrColor(getContext(), R.attr.text_color_secondary));
    }

    public void focusComment() {
        comment.post(() -> AndroidUtils.requestViewAndKeyboardFocus(comment));
    }

    @Override
    public void onFallbackToV1CaptchaView() {
        // fallback to v1 captcha window
        presenter.switchPage(ReplyPresenter.Page.AUTHENTICATION, true);
    }

    @Override
    public void openPreview(boolean show, File previewFile) {
        if (show) {
            theme().clearDrawable.apply(attach);
        } else {
            theme().imageDrawable.apply(attach);
        }

        if (show) {
            if (previewHolder.getParent() != null && previewHolder.getParent() != previewScroll) {
                ((ViewGroup) previewHolder.getParent()).removeView(previewHolder);
            }
            if (previewHolder.getParent() == null) {
                previewScroll.addView(previewHolder);
            }

            previewScroll.setVisibility(View.VISIBLE);
            previewHolder.setVisibility(View.VISIBLE);
            previewHolder.removeAllViews();
            
            previewSpacerLeft.setVisibility(View.VISIBLE);
            previewSpacerRight.setVisibility(View.VISIBLE);
            
            previewHolder.addView(previewSpacerLeft);
            previewHolder.addView(preview);
            previewHolder.addView(previewSpacerRight);
            
            ImageDecoder.decodeFileOnBackgroundThread(previewFile, dp(400), dp(300), this);
        } else {
            // Restore preview view to its original container if it was moved
            if (previewHolder.getParent() != null && previewHolder.getParent() != previewScroll) {
                ((ViewGroup) previewHolder.getParent()).removeView(previewHolder);
            }
            if (previewHolder.getParent() == null) {
                previewScroll.addView(previewHolder);
            }
            
            spoiler.setVisibility(View.GONE);
            previewScroll.setVisibility(View.GONE);
            previewHolder.setVisibility(View.GONE);
            previewMessage.setVisibility(View.GONE);
        }
    }

    @Override
    public void openPreviewMessage(boolean show, String message) {
        previewMessage.setVisibility(show ? VISIBLE : GONE);
        previewMessage.setText(message);
    }

    @Override
    public void openSpoiler(boolean show, boolean checked) {
        spoiler.setVisibility(show ? View.VISIBLE : View.GONE);
        spoiler.setChecked(checked);
    }

    @Override
    public void openFileAttachments(List<Reply.FileAttachment> attachments, int currentCount, int maxCount) {
        currentAttachments = new ArrayList<>(attachments);
        currentAttachmentMaxCount = maxCount;
        pruneAttachmentBitmaps(attachments);

        // The per-attachment controls replace the legacy global fields.
        spoiler.setVisibility(View.GONE);

        if (attachments.isEmpty()) {
            theme().imageDrawable.apply(attach);
        } else {
            theme().clearDrawable.apply(attach);
        }

        if (!attachments.isEmpty()) {
            // Hide the global filename field for multi-file mode
            fileName.setVisibility(View.GONE);

            // Clear previous previews - remove all child views
            previewHolder.removeAllViews();
            applyAttachmentLayout(attachments);
            createAttachmentViews(attachments);

            previewMessage.setText(currentCount + "/" + maxCount);
            previewMessage.setVisibility(maxCount > 1 ? View.VISIBLE : View.GONE);
            showReencodeImageHint();
        } else {
            // Restore preview view to its original container if it was moved
            // Get content container
            LinearLayout contentContainer = (LinearLayout)((ScrollView)replyInputLayout).getChildAt(0);
            contentContainer = (LinearLayout)contentContainer.getChildAt(0);

            // AGGRESSIVE removal: remove from both possible parents
            if (previewScroll.getChildCount() > 0) {
                for (int i = previewScroll.getChildCount() - 1; i >= 0; i--) {
                    if (previewScroll.getChildAt(i) == previewHolder) {
                        previewScroll.removeViewAt(i);
                        break;
                    }
                }
            }

            if (contentContainer.getChildCount() > 0) {
                for (int i = contentContainer.getChildCount() - 1; i >= 0; i--) {
                    if (contentContainer.getChildAt(i) == previewHolder) {
                        contentContainer.removeViewAt(i);
                        break;
                    }
                }
            }

            previewHolder.removeAllViews();
            previewScroll.setVisibility(View.GONE);
            previewHolder.setVisibility(View.GONE);
            previewMessage.setVisibility(View.GONE);

            fileName.setText("");
            fileName.setVisibility(View.GONE);
        }
    }

    // Drops the bitmaps of the attachments that are not there anymore.
    private void pruneAttachmentBitmaps(List<Reply.FileAttachment> attachments) {
        if (attachmentBitmaps.isEmpty()) return;
        java.util.Iterator<String> it = attachmentBitmaps.keySet().iterator();
        while (it.hasNext()) {
            String key = it.next();
            String path = key.substring(0, key.lastIndexOf('|'));
            boolean stillUsed = false;
            for (Reply.FileAttachment attachment : attachments) {
                if (attachment.file != null && attachment.file.getAbsolutePath().equals(path)) {
                    stillUsed = true;
                    break;
                }
            }
            if (!stillUsed) {
                it.remove();
            }
        }
    }


    // Places the attachments, the views are not touched.
    private void applyAttachmentLayout(List<Reply.FileAttachment> attachments) {
        // Get content container early; bail out (leaving previous previews) if
        // the layout structure ever changes instead of crashing.
        if (!(replyInputLayout instanceof ScrollView)) return;
        View scrollChild = ((ScrollView) replyInputLayout).getChildAt(0);
        if (!(scrollChild instanceof LinearLayout)) return;
        View innerChild = ((LinearLayout) scrollChild).getChildAt(0);
        if (!(innerChild instanceof LinearLayout)) return;
        LinearLayout contentContainer = (LinearLayout) innerChild;

        // AGGRESSIVE removal: remove from both possible parents to ensure clean state
        // Check previewScroll
        if (previewScroll.getChildCount() > 0) {
            for (int i = previewScroll.getChildCount() - 1; i >= 0; i--) {
                if (previewScroll.getChildAt(i) == previewHolder) {
                    previewScroll.removeViewAt(i);
                    break;
                }
            }
        }

        // Check contentContainer
        if (contentContainer.getChildCount() > 0) {
            for (int i = contentContainer.getChildCount() - 1; i >= 0; i--) {
                if (contentContainer.getChildAt(i) == previewHolder) {
                    contentContainer.removeViewAt(i);
                    break;
                }
            }
        }

        // Set orientation based on expanded state
        int orientation = expanded ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL;
        previewHolder.setOrientation(orientation);

        // Update previewHolder width and height based on expanded state
        ViewGroup.LayoutParams holderParams = previewHolder.getLayoutParams();
        if (holderParams != null) {
            holderParams.width = expanded ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
            holderParams.height = expanded ? ViewGroup.LayoutParams.WRAP_CONTENT : dp(100);
            previewHolder.setLayoutParams(holderParams);
        }

        // Adjust scroll view based on expanded state
        if (expanded) {
            previewScroll.setVisibility(View.GONE);
        } else {
            previewScroll.setVisibility(View.VISIBLE);
        }

        previewHolder.setVisibility(View.VISIBLE);

        // Hide spacers in multi-file mode
        previewSpacerLeft.setVisibility(View.GONE);
        previewSpacerRight.setVisibility(View.GONE);

        if (expanded) {
            if (ChanSettings.bottomReply.get()) {
                // The reply is at the bottom of the screen and grows upwards,
                // so the attachments have to go to the end of the content to
                // stay visible.
                contentContainer.addView(previewHolder, contentContainer.getChildCount());
            } else {
                // Add it before the comment_counter or after spoiler
                int index = contentContainer.indexOfChild(spoiler);
                contentContainer.addView(previewHolder, index >= 0 ? index + 1 : contentContainer.getChildCount());
            }
        } else {
            // In collapsed mode, add to previewScroll
            previewScroll.addView(previewHolder);
        }
    }


    // Creates the views of the attachments, the images are decoded again.
    private void createAttachmentViews(List<Reply.FileAttachment> attachments) {
        if (expanded) {
            // Expanded mode: show images vertically with full controls
            for (int i = 0; i < attachments.size(); i++) {
                final Reply.FileAttachment attachment = attachments.get(i);
                final int index = i;
                
                // Card around each file so its controls stay with its image
                LinearLayout fileContainer = new LinearLayout(getContext());
                fileContainer.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                containerParams.setMarginStart(dp(8));
                containerParams.setMarginEnd(dp(8));
                containerParams.topMargin = dp(8);
                containerParams.bottomMargin = dp(8);
                fileContainer.setLayoutParams(containerParams);

                GradientDrawable card = new GradientDrawable();
                card.setCornerRadius(dp(8));
                card.setColor(getAttrColor(getContext(), R.attr.backcolor));
                card.setStroke(dp(1), getAttrColor(getContext(), R.attr.divider_color));
                fileContainer.setBackground(card);
                fileContainer.setPadding(dp(8), dp(8), dp(8), dp(8));

                // Image with the spoiler and remove controls on top of it
                FrameLayout imageContainer = new FrameLayout(getContext());
                imageContainer.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        dp(200)
                ));

                final ImageView imageView = new ImageView(getContext());
                imageView.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
                imageView.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                ));

                // Add click listener to show reencode options
                imageView.setOnClickListener(v -> {
                    AndroidUtils.hideKeyboard(ReplyLayout.this);
                    presenter.onImageAttachmentClicked(index);
                    callback.showImageReencodingWindow();
                });

                // Decode and display image - create separate closure for each iteration
                decodeImageAsync(attachment.file, dp(400), dp(300), (file, bitmap) -> {
                    if (bitmap != null) {
                        imageView.setImageBitmap(bitmap);
                    }
                });
                imageContainer.addView(imageView);

                CheckBox spoilerCheckbox = new CheckBox(getContext());
                spoilerCheckbox.setText("Spoiler");
                spoilerCheckbox.setTextSize(12);
                spoilerCheckbox.setTextColor(getAttrColor(getContext(), R.attr.text_color_primary));
                spoilerCheckbox.setMinHeight(0);
                spoilerCheckbox.setMinWidth(0);
                spoilerCheckbox.setChecked(attachment.spoiler);
                spoilerCheckbox.setOnCheckedChangeListener((buttonView, isChecked) ->
                        presenter.setFileAttachmentSpoiler(index, isChecked)
                );
                GradientDrawable checkboxBackground = new GradientDrawable();
                checkboxBackground.setCornerRadius(dp(12));
                checkboxBackground.setColor(
                        (getAttrColor(getContext(), R.attr.backcolor) & 0x00FFFFFF) | 0xCC000000);
                spoilerCheckbox.setBackground(checkboxBackground);
                spoilerCheckbox.setPadding(dp(6), dp(2), dp(8), dp(2));
                FrameLayout.LayoutParams checkboxParams = new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP | Gravity.START
                );
                checkboxParams.setMargins(dp(6), dp(6), 0, 0);
                imageContainer.addView(spoilerCheckbox, checkboxParams);

                TextView removeButton = new TextView(getContext());
                removeButton.setText("✕");
                removeButton.setTextSize(16);
                removeButton.setGravity(Gravity.CENTER);
                removeButton.setTextColor(getAttrColor(getContext(), R.attr.text_color_primary));
                GradientDrawable removeBackground = new GradientDrawable();
                removeBackground.setShape(GradientDrawable.OVAL);
                removeBackground.setColor(
                        (getAttrColor(getContext(), R.attr.backcolor_secondary) & 0x00FFFFFF) | 0xCC000000);
                removeButton.setBackground(removeBackground);
                removeButton.setOnClickListener(v -> presenter.removeFileAttachment(index));
                FrameLayout.LayoutParams removeParams = new FrameLayout.LayoutParams(
                        dp(32), dp(32), Gravity.TOP | Gravity.END);
                removeParams.setMargins(0, dp(6), dp(6), 0);
                imageContainer.addView(removeButton, removeParams);

                fileContainer.addView(imageContainer);

                // Dimensions and size between the image and the filename
                TextView fileInfo = new TextView(getContext());
                fileInfo.setTextSize(10);
                fileInfo.setTextColor(getAttrColor(getContext(), R.attr.text_color_secondary));
                fileInfo.setGravity(Gravity.CENTER_HORIZONTAL);
                fileInfo.setPadding(0, dp(2), 0, 0);
                String fileSize = AndroidUtils.getReadableFileSize(attachment.file.length());
                fileInfo.setText(fileSize);
                ImageDecoder.decodeImageSizeOnBackgroundThread(attachment.file, (width, height) -> {
                    if (width > 0 && height > 0) {
                        fileInfo.setText(width + " x " + height + " • " + fileSize);
                    }
                });
                fileContainer.addView(fileInfo);

                // Filename is the last element of the card
                EditText filenameEdit = new EditText(getContext());
                String displayName = (attachment.fileName != null && !attachment.fileName.isEmpty()) ? 
                        attachment.fileName : attachment.file.getName();
                filenameEdit.setText(displayName);
                filenameEdit.setHint(R.string.reply_file_name);
                filenameEdit.setTextSize(14);
                filenameEdit.setPadding(dp(4), dp(8), dp(4), dp(8));
                filenameEdit.addTextChangedListener(new TextWatcher() {
                    @Override
                    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                    @Override
                    public void onTextChanged(CharSequence s, int start, int before, int count) {}
                    @Override
                    public void afterTextChanged(Editable s) {
                        presenter.setFileAttachmentFileName(index, s.toString());
                    }
                });
                fileContainer.addView(filenameEdit);

                previewHolder.addView(fileContainer);
            }
        } else {
            // Collapsed mode: show thumbnails horizontally
            int thumbnailSize = dp(100);
            
            for (int i = 0; i < attachments.size(); i++) {
                final Reply.FileAttachment attachment = attachments.get(i);
                final int index = i;
                
                // Image thumbnail
                final ImageView imageView = new ImageView(getContext());
                imageView.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(
                        thumbnailSize,
                        thumbnailSize
                );
                imageParams.setMarginStart(dp(2));
                imageParams.setMarginEnd(dp(2));
                imageView.setLayoutParams(imageParams);
                
                // Add click listener for reencode
                imageView.setOnClickListener(v -> {
                    AndroidUtils.hideKeyboard(ReplyLayout.this);
                    presenter.onImageAttachmentClicked(index);
                    callback.showImageReencodingWindow();
                });
                
                // Decode and display thumbnail - separate closure for each iteration
                decodeImageAsync(attachment.file, thumbnailSize, thumbnailSize, (file, bitmap) -> {
                    if (bitmap != null) {
                        imageView.setImageBitmap(bitmap);
                    }
                });
                
                previewHolder.addView(imageView);
            }
        }
    }
    
    /**
     * Asynchronously decode an image on background thread.
     * Creates a separate closure to avoid capturing loop variables.
     */
    private void decodeImageAsync(File file, int reqWidth, int reqHeight,
                                  ImageDecoder.ImageDecoderCallback callback) {
        // The attachment views are rebuilt when the reply is expanded, the
        // bitmaps are kept so that the images are not decoded again.
        String key = file.getAbsolutePath() + "|" + reqWidth + "x" + reqHeight;
        Bitmap cached = attachmentBitmaps.get(key);
        if (cached != null) {
            callback.onImageBitmap(file, cached);
            return;
        }
        ImageDecoder.decodeFileOnBackgroundThread(file, reqWidth, reqHeight, (f, bitmap) -> {
            if (bitmap != null) {
                attachmentBitmaps.put(key, bitmap);
            }
            callback.onImageBitmap(f, bitmap);
        });
    }

    @Override
    public void removeFileAttachment(int index) {
        presenter.removeFileAttachment(index);
    }

    @Override
    public void onImageBitmap(File file, Bitmap bitmap) {
        if (bitmap != null) {
            preview.setImageBitmap(bitmap);
            if (!expanded) previewScroll.setVisibility(View.VISIBLE);
            previewHolder.setVisibility(View.VISIBLE);

            showReencodeImageHint();
        } else {
            openPreviewMessage(true, getString(R.string.reply_no_preview));
        }
    }

    @Override
    public void onFilePickLoading() {
        // TODO
    }

    @Override
    public void onFilePickError() {
        AndroidUtils.showThemedSnackbar(this, R.string.reply_file_open_failed, Snackbar.LENGTH_LONG);
    }

    @Override
    public void highlightPostNo(int no) {
        callback.highlightPostNo(no);
    }

    @Override
    public void onSelectionChanged(int selStart, int selEnd) {
        if (!blockSelectionChange) {
            presenter.onSelectionChanged();
        }
    }

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {
    }

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {
    }

    @Override
    public void afterTextChanged(Editable s) {
        presenter.onCommentTextChanged(comment.getText());
    }

    @Override
    public void showThread(Loadable loadable) {
        callback.showThread(loadable);
    }

    @Override
    public void onUploadingProgress(int percent) {
        if (currentProgress != null) {
            if (percent <= 0) {
                currentProgress.setVisibility(View.VISIBLE);
            }

            currentProgress.setText(String.format(Locale.getDefault(), "%d", percent));
        }
    }

    @Override
    public ImagePickDelegate getImagePickDelegate() {
        return ((StartActivity) getContext()).getImagePickDelegate();
    }

    @Override
    public ChanThread getThread() {
        return callback.getThread();
    }

    public void onImageOptionsApplied(Reply reply) {
        // Update the filename EditText. Otherwise it will change back the image name upon changing
        // the message comment (because of the textwatcher)
        fileName.setText(reply.fileName);

        presenter.onImageOptionsApplied(reply);
    }

    private void showReencodeImageHint() {
        if (!ChanSettings.reencodeHintShown.get()) {
            String message = getContext().getString(R.string.click_image_for_extra_options);
            HintPopup hintPopup = HintPopup.show(getContext(), preview, message, dp(-32), dp(16));
            hintPopup.wiggle();

            ChanSettings.reencodeHintShown.set(true);
        }
    }

    public interface ReplyLayoutCallback {
        void highlightPostNo(int no);

        void openReply(boolean open);

        void onReplyPageChanged();

        void showThread(Loadable loadable);

        void requestNewPostLoad();

        ChanThread getThread();

        void showImageReencodingWindow();

        void openSiteSetup();
    }

    private static String guessClipFilename(Context context, Uri uri) {
        try {
            android.database.Cursor cursor = context.getContentResolver().query(uri, null, null, null, null);
            if (cursor != null) {
                cursor.moveToFirst();
                int nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (nameIdx >= 0) {
                    String name = cursor.getString(nameIdx);
                    cursor.close();
                    if (name != null && name.contains(".")) return name;
                }
                cursor.close();
            }
        } catch (Exception ignored) {}
        String path = uri.getLastPathSegment();
        if (path != null) {
            int dot = path.lastIndexOf('.');
            if (dot >= 0 && path.length() - dot <= 6) return "clipboard." + path.substring(dot + 1);
        }
        return "clipboard.png";
    }
}
