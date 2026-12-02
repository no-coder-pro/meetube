package com.newtube.mobile.ui.playback;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.view.WindowCompat;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.web.WebSession;
import com.liskovsoft.youtubeapi.web.WebSessionException;
import com.newtube.mobile.ui.common.Haptics;
import com.newtube.mobile.ui.common.MobileSheets;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.common.SheetGlass;
import com.newtube.mobile.ui.signin.MobileWebSignInActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Liquid Glass "Ask about this video" bottom sheet powered by YouTube's native Gemini / youchat
 * endpoint via {@link YouChatApi}. Stays strictly below the video player and preserves chat
 * history while the user remains on the same video.
 */
public class AskVideoSheet extends BottomSheetDialogFragment {

    private static final String TAG_SHEET = "mobile_ask_video_sheet";
    private static final String ARG_VIDEO_ID = "video_id";
    private static final String ARG_POSITION_MS = "position_ms";

    // In-memory per-video chat cache so closing & reopening on the same video keeps all messages.
    private static String sCachedVideoId;
    private static YouChatApi.Session sCachedSession;
    private static final List<ChatMsg> sCachedMessages = new ArrayList<>();

    private static final class ChatMsg {
        final boolean fromUser;
        final CharSequence text;
        boolean animated;

        ChatMsg(boolean fromUser, CharSequence text, boolean animated) {
            this.fromUser = fromUser;
            this.text = text;
            this.animated = animated;
        }
    }

    private Controller mController;

    private final ViewTreeObserver.OnGlobalLayoutListener mPageLayout = this::placeUnderVideo;

    private final ActivityResultLauncher<Intent> mWebSignIn = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK && mController != null) {
                    mController.initYouChat();
                }
            });

    /**
     * Binds the "Ask about this video" Gemini UI directly to a docked {@link CommentsPanelLayout}
     * (used beside the video in landscape fullscreen). Returns a release callback.
     */
    @NonNull
    static Runnable bindPanel(@NonNull Activity activity, @NonNull CommentsPanelLayout panel,
                              @NonNull String videoId, long positionMs) {
        Controller controller = new Controller(activity, panel, videoId, positionMs, panel::close,
                () -> activity.startActivity(new Intent(activity, MobileWebSignInActivity.class)));
        return controller::release;
    }

    public static void dismissIfOpen(@NonNull FragmentManager fm) {
        if (fm.isStateSaved()) return;
        androidx.fragment.app.Fragment f = fm.findFragmentByTag(TAG_SHEET);
        if (f instanceof AskVideoSheet) {
            ((AskVideoSheet) f).dismissAllowingStateLoss();
        }
    }

    public static void show(FragmentManager fm, String videoId, long positionMs) {
        if (TextUtils.isEmpty(videoId) || fm.isStateSaved() || fm.findFragmentByTag(TAG_SHEET) != null) {
            return;
        }
        AskVideoSheet sheet = new AskVideoSheet();
        Bundle args = new Bundle();
        args.putString(ARG_VIDEO_ID, videoId);
        args.putLong(ARG_POSITION_MS, Math.max(0L, positionMs));
        sheet.setArguments(args);
        sheet.show(fm, TAG_SHEET);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        Dialog dialog = Haptics.watch(super.onCreateDialog(savedInstanceState));
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_mobile_ask_video, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = getArguments();
        String videoId = args != null ? args.getString(ARG_VIDEO_ID, "") : "";
        long positionMs = args != null ? args.getLong(ARG_POSITION_MS, 0L) : 0L;
        mController = new Controller(requireContext(), view, videoId, positionMs,
                this::dismissAllowingStateLoss,
                () -> mWebSignIn.launch(new Intent(requireContext(), MobileWebSignInActivity.class)));
    }

    @Override
    public void onStart() {
        super.onStart();
        Window window = requireDialog().getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            WindowCompat.setDecorFitsSystemWindows(window, false);
        }
        placeUnderVideo();
        requireActivity().getWindow().getDecorView().getViewTreeObserver()
                .addOnGlobalLayoutListener(mPageLayout);
    }

    @Override
    public void onStop() {
        requireActivity().getWindow().getDecorView().getViewTreeObserver()
                .removeOnGlobalLayoutListener(mPageLayout);
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        if (mController != null) {
            mController.release();
            mController = null;
        }
        super.onDestroyView();
    }

    private void placeUnderVideo() {
        Dialog dialog = getDialog();
        Window window = dialog != null ? dialog.getWindow() : null;
        if (window == null || !dialog.isShowing() || !isAdded()) return;

        View page = requireActivity().getWindow().getDecorView();
        View video = (getActivity() instanceof LiveChatSheet.Host)
                ? ((LiveChatSheet.Host) getActivity()).getChatVideoArea()
                : null;

        int targetHeight;
        int targetWidth;
        int gravity;
        if (video == null) {
            // Landscape / fullscreen: side column on the right
            int margin = Math.round(12 * getResources().getDisplayMetrics().density);
            targetWidth = Math.round(page.getWidth() * 0.42f);
            targetHeight = page.getHeight() - 2 * margin;
            gravity = Gravity.END | Gravity.CENTER_VERTICAL;
            MobileSheets.keepSystemBarsHidden(window);
        } else {
            // Portrait: strictly below the video player
            int[] at = new int[2];
            video.getLocationInWindow(at);
            int under = page.getHeight() - (at[1] + video.getHeight());
            targetWidth = ViewGroup.LayoutParams.MATCH_PARENT;
            targetHeight = under < page.getHeight() / 3 ? page.getHeight() / 2 : under;
            gravity = Gravity.BOTTOM;
            MobileSheets.showSystemBars(window);
        }

        WindowManager.LayoutParams lp = window.getAttributes();
        if (lp.width != targetWidth || lp.height != targetHeight || lp.gravity != gravity) {
            lp.width = targetWidth;
            lp.height = targetHeight;
            lp.gravity = gravity;
            lp.dimAmount = 0f;
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            lp.flags &= ~WindowManager.LayoutParams.FLAG_DIM_BEHIND;
            window.setAttributes(lp);
        }

        boolean rounded = video != null;
        window.getDecorView().post(() -> SheetGlass.frost(dialog, rounded));

        View frame = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (frame != null) {
            frame.getLayoutParams().height = ViewGroup.LayoutParams.MATCH_PARENT;
            frame.requestLayout();
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(frame);
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }

    private static final class Controller {
        private final android.content.Context mContext;
        private final String mVideoId;
        private final long mPositionMs;
        private final Runnable mOnSignIn;
        private YouChatApi.Session mSession;

        private final RecyclerView mList;
        private final LinearLayout mSuggestionsContainer;
        private final ProgressBar mLoading;
        private final View mStatusCard;
        private final TextView mStatusText;
        private final TextView mStatusAction;
        private final View mComposer;
        private final EditText mInput;
        private final ImageButton mSendBtn;
        private final ProgressBar mSendingProgress;

        private final List<ChatMsg> mMessages = new ArrayList<>();
        private final Adapter mAdapter;
        private Disposable mInitDisposable;
        private Disposable mAskDisposable;
        @Nullable
        private String mPendingPrompt;

        Controller(android.content.Context context, View view, String videoId, long positionMs,
                   Runnable onClose, Runnable onSignIn) {
            mContext = context;
            mVideoId = videoId != null ? videoId : "";
            mPositionMs = Math.max(0L, positionMs);
            mOnSignIn = onSignIn;

            mList = view.findViewById(R.id.ask_messages_list);
            mSuggestionsContainer = view.findViewById(R.id.ask_suggestions_container);
            mLoading = view.findViewById(R.id.ask_loading);
            mStatusCard = view.findViewById(R.id.ask_status_card);
            mStatusText = view.findViewById(R.id.ask_status_text);
            mStatusAction = view.findViewById(R.id.ask_status_action);
            mComposer = view.findViewById(R.id.ask_composer);
            mInput = view.findViewById(R.id.ask_input);
            mSendBtn = view.findViewById(R.id.ask_send_btn);
            mSendingProgress = view.findViewById(R.id.ask_sending_progress);

            mList.setLayoutManager(new LinearLayoutManager(mContext));
            mAdapter = new Adapter();
            mList.setAdapter(mAdapter);

            view.findViewById(R.id.ask_close_btn).setOnClickListener(v -> onClose.run());
            mSendBtn.setOnClickListener(v -> sendCurrentInput());
            mInput.setOnEditorActionListener((v, actionId, event) -> {
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendCurrentInput();
                    return true;
                }
                return false;
            });

            if (mVideoId.equals(sCachedVideoId) && sCachedSession != null) {
                mSession = sCachedSession;
                mMessages.clear();
                for (ChatMsg msg : sCachedMessages) {
                    mMessages.add(new ChatMsg(msg.fromUser, msg.text, true));
                }
                mAdapter.notifyDataSetChanged();
                mComposer.setVisibility(View.VISIBLE);
                if (mMessages.isEmpty()) {
                    showSuggestions(mSession.suggestions);
                } else {
                    mSuggestionsContainer.setVisibility(View.GONE);
                    mList.scrollToPosition(mMessages.size() - 1);
                }
            } else {
                sCachedVideoId = mVideoId;
                sCachedSession = null;
                sCachedMessages.clear();
                initYouChat();
            }
        }

        void release() {
            if (mInitDisposable != null) {
                mInitDisposable.dispose();
                mInitDisposable = null;
            }
            if (mAskDisposable != null) {
                mAskDisposable.dispose();
                mAskDisposable = null;
            }
        }

        void initYouChat() {
        if (!WebSession.isSignedIn()) {
            showStatus("Sign in to a Web account to use YouTube's Ask AI for this video.", true);
            return;
        }
        // Show suggestions & composer immediately (0ms) while initializing session in background.
        mLoading.setVisibility(View.GONE);
        mStatusCard.setVisibility(View.GONE);
        mComposer.setVisibility(View.VISIBLE);
        if (mMessages.isEmpty()) {
            showSuggestions(null);
        }

        if (mInitDisposable != null) mInitDisposable.dispose();
        mInitDisposable = Single.fromCallable(() -> YouChatApi.initSession(mVideoId))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(session -> {
                    mSession = session;
                    sCachedVideoId = mVideoId;
                    sCachedSession = session;
                    if (!TextUtils.isEmpty(mPendingPrompt)) {
                        String p = mPendingPrompt;
                        mPendingPrompt = null;
                        dispatchToApi(p);
                    }
                }, err -> {
                    mPendingPrompt = null;
                    setSending(false);
                    if (err instanceof WebSessionException) {
                        WebSessionException.Kind kind = ((WebSessionException) err).getKind();
                        String msg = kind == WebSessionException.Kind.REJECTED
                                ? "Your Web sign-in expired. Please sign in again."
                                : "Sign in to a Web account to use YouTube's Ask AI for this video.";
                        showStatus(msg, true);
                    } else if (mMessages.isEmpty()) {
                        showStatus(friendlyError(err), false);
                    }
                });
    }

    private void showStatus(String text, boolean showSignIn) {
        mStatusCard.setVisibility(View.VISIBLE);
        mStatusText.setText(text);
        mComposer.setVisibility(View.GONE);
        mSuggestionsContainer.setVisibility(View.GONE);
        if (showSignIn) {
            mStatusAction.setVisibility(View.VISIBLE);
            mStatusAction.setText(R.string.mobile_web_signin_add);
            mStatusAction.setOnClickListener(v -> mOnSignIn.run());
        } else {
            mStatusAction.setVisibility(View.GONE);
        }
    }

    private void showSuggestions(List<String> dynamic) {
        List<String> prompts = (dynamic != null && !dynamic.isEmpty())
                ? dynamic
                : Arrays.asList("Summarize the video", "Quiz me", "What are the key takeaways?");
        mSuggestionsContainer.removeAllViews();
        float d = mContext.getResources().getDisplayMetrics().density;
        int padH = Math.round(16 * d);
        int padV = Math.round(14 * d);
        int marginB = Math.round(10 * d);
        int textColor = ContextCompat.getColor(mContext, R.color.mobile_color_on_surface);

        for (String prompt : prompts) {
            TextView pill = new TextView(mContext);
            pill.setText(prompt);
            pill.setTextSize(14.5f);
            pill.setTextColor(textColor);
            pill.setBackgroundResource(R.drawable.bg_glass_card);
            pill.setForeground(ContextCompat.getDrawable(mContext, R.drawable.glass_press_card));
            pill.setPadding(padH, padV, padH, padV);
            pill.setClickable(true);
            pill.setFocusable(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = marginB;
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> sendPrompt(prompt));
            mSuggestionsContainer.addView(pill);
        }
        mSuggestionsContainer.setVisibility(View.VISIBLE);
    }

    private void sendCurrentInput() {
        String text = mInput.getText() != null ? mInput.getText().toString().trim() : "";
        if (text.isEmpty()) return;
        mInput.setText("");
        sendPrompt(text);
    }

    private void sendPrompt(String prompt) {
        if (TextUtils.isEmpty(prompt)) return;
        mSuggestionsContainer.setVisibility(View.GONE);
        ChatMsg userMsg = new ChatMsg(true, prompt, true);
        mMessages.add(userMsg);
        sCachedMessages.add(new ChatMsg(true, prompt, true));
        mAdapter.notifyItemInserted(mMessages.size() - 1);
        mList.scrollToPosition(mMessages.size() - 1);

        setSending(true);
        if (mSession == null) {
            mPendingPrompt = prompt;
            return;
        }
        dispatchToApi(prompt);
    }

    private void dispatchToApi(String prompt) {
        if (mSession == null) return;
        if (mAskDisposable != null) mAskDisposable.dispose();
        mAskDisposable = Single.fromCallable(() -> YouChatApi.ask(mSession, prompt, mPositionMs))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(reply -> {
                    setSending(false);
                    sCachedSession = mSession;
                    CharSequence formatted = formatMarkdown(reply.text);
                    ChatMsg aiMsg = new ChatMsg(false, formatted, false);
                    mMessages.add(aiMsg);
                    sCachedMessages.add(new ChatMsg(false, formatted, true));
                    mAdapter.notifyItemInserted(mMessages.size() - 1);
                    mList.smoothScrollToPosition(mMessages.size() - 1);
                }, err -> {
                    setSending(false);
                    if (err instanceof WebSessionException) {
                        WebSessionException.Kind kind = ((WebSessionException) err).getKind();
                        showStatus(kind == WebSessionException.Kind.REJECTED
                                ? "Your Web sign-in expired. Please sign in again."
                                : "Sign in to a Web account to use YouTube's Ask AI for this video.", true);
                    } else {
                        MobileSnackbar.show(mContext, friendlyError(err));
                    }
                });
    }

    private void setSending(boolean sending) {
        mSendBtn.setVisibility(sending ? View.INVISIBLE : View.VISIBLE);
        mSendingProgress.setVisibility(sending ? View.VISIBLE : View.GONE);
        mInput.setEnabled(!sending);
    }

    private String friendlyError(Throwable err) {
        for (Throwable t = err; t != null; t = t.getCause()) {
            if (t instanceof java.net.UnknownHostException
                    || t instanceof java.net.ConnectException
                    || t instanceof java.net.SocketException
                    || t instanceof java.net.SocketTimeoutException
                    || t instanceof javax.net.ssl.SSLException) {
                return "No internet connection. Check your connection and try again.";
            }
        }
        return "Ask about this video is unavailable right now.";
    }

    /**
     * Converts basic Markdown from YouTube Gemini replies (### headings, **bold**, *italic*, * / - bullets)
     * into clean styled {@link CharSequence}.
     */
    private static CharSequence formatMarkdown(String raw) {
        if (TextUtils.isEmpty(raw)) return "";
        // Normalize bullet points at line starts: "* " or "- " -> "•  "
        String normalized = raw.replaceAll("(?m)^\\s*[\\*\\-]\\s+", "•  ");

        SpannableStringBuilder sb = new SpannableStringBuilder();
        // Match ### heading lines, **bold**, then *italic*
        Pattern p = Pattern.compile("(?m)^#{1,6}\\s+(.+)$|\\*\\*(.+?)\\*\\*|\\*(.+?)\\*");
        Matcher m = p.matcher(normalized);
        int last = 0;
        while (m.find()) {
            sb.append(normalized, last, m.start());
            if (m.group(1) != null) {
                int start = sb.length();
                sb.append(m.group(1).trim());
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new android.text.style.RelativeSizeSpan(1.08f), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(2) != null) {
                int start = sb.length();
                sb.append(m.group(2));
                sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (m.group(3) != null) {
                int start = sb.length();
                sb.append(m.group(3));
                sb.setSpan(new StyleSpan(Typeface.ITALIC), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            last = m.end();
        }
        sb.append(normalized, last, normalized.length());
        return sb;
    }

    private final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_mobile_ask_message, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            ChatMsg msg = mMessages.get(position);
            if (msg.fromUser) {
                h.userText.setVisibility(View.VISIBLE);
                h.aiContainer.setVisibility(View.GONE);
                h.userText.setText(msg.text);
            } else {
                h.userText.setVisibility(View.GONE);
                h.aiContainer.setVisibility(View.VISIBLE);
                h.aiText.setText(msg.text);
                if (h.copyBtn != null) {
                    h.copyBtn.setOnClickListener(v -> {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                v.getContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("Ask AI", msg.text));
                            android.widget.Toast.makeText(v.getContext().getApplicationContext(),
                                    "Copied to clipboard", android.widget.Toast.LENGTH_SHORT).show();
                        }
                    });
                }
                if (!msg.animated) {
                    msg.animated = true;
                    float dy = 14f * h.aiContainer.getResources().getDisplayMetrics().density;
                    h.aiContainer.setAlpha(0f);
                    h.aiContainer.setTranslationY(dy);
                    h.aiContainer.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(280)
                            .setInterpolator(new DecelerateInterpolator())
                            .start();
                } else {
                    h.aiContainer.setAlpha(1f);
                    h.aiContainer.setTranslationY(0f);
                }
            }
        }

        @Override
        public int getItemCount() {
            return mMessages.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final TextView userText;
            final View aiContainer;
            final TextView aiText;
            final View copyBtn;

            Holder(@NonNull View v) {
                super(v);
                userText = v.findViewById(R.id.ask_msg_user);
                aiContainer = v.findViewById(R.id.ask_msg_ai_container);
                aiText = v.findViewById(R.id.ask_msg_ai);
                copyBtn = v.findViewById(R.id.ask_msg_copy);
            }
        }
    }
    }
}
