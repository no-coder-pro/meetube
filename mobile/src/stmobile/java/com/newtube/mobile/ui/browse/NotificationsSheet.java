package com.newtube.mobile.ui.browse;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.liskovsoft.smartyoutubetv2.common.app.models.data.Video;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.ChannelUploadsPresenter;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.web.WebSession;
import com.liskovsoft.youtubeapi.web.WebSessionException;
import com.newtube.mobile.notify.WebNotificationsApi;
import com.newtube.mobile.ui.common.Haptics;
import com.newtube.mobile.ui.common.MobileSheets;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.settings.MobileSettingsActivity;
import com.newtube.mobile.ui.settings.SettingsPages;
import com.newtube.mobile.ui.signin.MobileWebSignInActivity;

import java.util.ArrayList;
import java.util.List;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Liquid Glass bottom sheet showing the user's YouTube Notification Inbox fetched via
 * {@link WebNotificationsApi} with infinite scroll pagination and inline Comments sub-view.
 */
public class NotificationsSheet extends BottomSheetDialogFragment {

    private static final String TAG_SHEET = "mobile_notifications_sheet";

    private RecyclerView mList;
    private ScrollView mCommentsScroll;
    private LinearLayout mCommentsContainer;
    private ImageButton mBackBtn;
    private ImageButton mSettingsBtn;
    private TextView mTitleView;
    private ProgressBar mProgress;
    private View mEmptyCard;
    private TextView mEmptyText;
    private TextView mActionBtn;
    private Disposable mLoadDisposable;
    private final List<WebNotificationsApi.NotificationItem> mItems = new ArrayList<>();
    private Adapter mAdapter;
    @Nullable
    private String mContinuation;
    private boolean mLoadingMore;
    private boolean mShowingComments;

    private final ActivityResultLauncher<Intent> mWebSignIn = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == Activity.RESULT_OK) {
                    loadNotifications();
                }
            });

    public static void show(FragmentManager fm) {
        if (fm.isStateSaved() || fm.findFragmentByTag(TAG_SHEET) != null) return;
        new NotificationsSheet().show(fm, TAG_SHEET);
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        return Haptics.watch(super.onCreateDialog(savedInstanceState));
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_mobile_notifications, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mList = view.findViewById(R.id.notifications_list);
        mCommentsScroll = view.findViewById(R.id.notifications_comments_scroll);
        mCommentsContainer = view.findViewById(R.id.notifications_comments_container);
        mBackBtn = view.findViewById(R.id.notifications_back_btn);
        mSettingsBtn = view.findViewById(R.id.notifications_settings_btn);
        mTitleView = view.findViewById(R.id.notifications_title);
        mProgress = view.findViewById(R.id.notifications_progress);
        mEmptyCard = view.findViewById(R.id.notifications_empty_card);
        mEmptyText = view.findViewById(R.id.notifications_empty_text);
        mActionBtn = view.findViewById(R.id.notifications_action_btn);

        LinearLayoutManager lm = new LinearLayoutManager(requireContext());
        mList.setLayoutManager(lm);
        mAdapter = new Adapter();
        mList.setAdapter(mAdapter);
        mList.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (dy <= 0 || mLoadingMore || mShowingComments || TextUtils.isEmpty(mContinuation)) return;
                int last = lm.findLastVisibleItemPosition();
                if (last >= mItems.size() - 4) {
                    loadMore();
                }
            }
        });

        mBackBtn.setOnClickListener(v -> showInboxMode());
        view.findViewById(R.id.notifications_close_btn).setOnClickListener(v -> dismissAllowingStateLoss());
        mSettingsBtn.setOnClickListener(v -> {
            dismissAllowingStateLoss();
            startActivity(MobileSettingsActivity.intent(requireContext(), SettingsPages.NOTIFICATIONS));
        });

        loadNotifications();
    }

    @Override
    public void onStart() {
        super.onStart();
        MobileSheets.expandTo(getDialog(), 0.72f);
    }

    @Override
    public void onDestroyView() {
        if (mLoadDisposable != null) mLoadDisposable.dispose();
        super.onDestroyView();
    }

    private void showInboxMode() {
        mShowingComments = false;
        mBackBtn.setVisibility(View.GONE);
        mSettingsBtn.setVisibility(View.VISIBLE);
        mTitleView.setText(R.string.mobile_settings_notifications);
        mCommentsScroll.setVisibility(View.GONE);
        mList.setVisibility(View.VISIBLE);
        mProgress.setVisibility(View.GONE);
    }

    private void openCommentsSubView(WebNotificationsApi.NotificationItem item) {
        mShowingComments = true;
        mBackBtn.setVisibility(View.VISIBLE);
        mSettingsBtn.setVisibility(View.GONE);
        mTitleView.setText("Comments");
        mList.setVisibility(View.GONE);
        mEmptyCard.setVisibility(View.GONE);
        mCommentsContainer.removeAllViews();
        mCommentsScroll.setVisibility(View.VISIBLE);
        mProgress.setVisibility(View.VISIBLE);

        if (mLoadDisposable != null) mLoadDisposable.dispose();
        mLoadDisposable = Single.fromCallable(() ->
                        WebNotificationsApi.fetchComments(item.videoId, item.linkedCommentId))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    mProgress.setVisibility(View.GONE);
                    renderCommentsPage(page);
                }, err -> {
                    mProgress.setVisibility(View.GONE);
                    MobileSnackbar.show(requireContext(), "Could not load comment thread.");
                    showInboxMode();
                });
    }

    private void renderCommentsPage(WebNotificationsApi.CommentsPage page) {
        mCommentsContainer.removeAllViews();
        float d = getResources().getDisplayMetrics().density;
        int onSurface = ContextCompat.getColor(requireContext(), R.color.mobile_color_on_surface);
        int onSecondary = ContextCompat.getColor(requireContext(), R.color.mobile_color_on_surface_secondary);

        // Video header card (tap opens the video if desired)
        LinearLayout headerCard = new LinearLayout(requireContext());
        headerCard.setOrientation(LinearLayout.HORIZONTAL);
        headerCard.setGravity(Gravity.CENTER_VERTICAL);
        headerCard.setBackgroundResource(R.drawable.bg_glass_card);
        headerCard.setForeground(ContextCompat.getDrawable(requireContext(), R.drawable.glass_press_card));
        int p12 = Math.round(12 * d);
        headerCard.setPadding(p12, p12, p12, p12);
        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hLp.bottomMargin = Math.round(12 * d);
        headerCard.setLayoutParams(hLp);

        TextView headerTitle = new TextView(requireContext());
        headerTitle.setText(page.headerTitle);
        headerTitle.setTextColor(onSurface);
        headerTitle.setTextSize(13.5f);
        headerTitle.setMaxLines(3);
        headerTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams htLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htLp.setMarginEnd(Math.round(10 * d));
        headerTitle.setLayoutParams(htLp);
        headerCard.addView(headerTitle);

        if (!TextUtils.isEmpty(page.videoThumb)) {
            ImageView thumb = new ImageView(requireContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setLayoutParams(new LinearLayout.LayoutParams(Math.round(88 * d), Math.round(50 * d)));
            Glide.with(thumb).load(page.videoThumb)
                    .transform(new RoundedCorners(Math.round(8 * d))).into(thumb);
            headerCard.addView(thumb);
        }

        headerCard.setOnClickListener(v -> {
            Activity act = getActivity();
            if (act != null && !TextUtils.isEmpty(page.videoId)) {
                dismissAllowingStateLoss();
                PlaybackPresenter.instance(act).openVideo(page.videoId);
            }
        });
        mCommentsContainer.addView(headerCard);

        for (WebNotificationsApi.CommentItem c : page.comments) {
            mCommentsContainer.addView(buildCommentCard(c, onSurface, onSecondary, d));
        }
    }

    private View buildCommentCard(WebNotificationsApi.CommentItem c, int onSurface, int onSecondary, float d) {
        LinearLayout wrapper = new LinearLayout(requireContext());
        wrapper.setOrientation(LinearLayout.VERTICAL);
        if (c.isReply) {
            wrapper.setPadding(Math.round(28 * d), 0, 0, 0);
        }

        if (!TextUtils.isEmpty(c.highlightedLabel)) {
            TextView badge = new TextView(requireContext());
            badge.setText(c.highlightedLabel);
            badge.setTextColor(0xFF3EA6FF);
            badge.setTextSize(12f);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setPadding(Math.round(12 * d), Math.round(4 * d), Math.round(12 * d), 0);
            wrapper.addView(badge);
        }

        View row = LayoutInflater.from(requireContext())
                .inflate(R.layout.item_mobile_comment, wrapper, false);
        ImageView avatar = row.findViewById(R.id.comment_avatar);
        TextView meta = row.findViewById(R.id.comment_meta);
        TextView body = row.findViewById(R.id.comment_message);
        View likeBtn = row.findViewById(R.id.comment_like);
        ImageView likeIcon = row.findViewById(R.id.comment_like_icon);
        TextView likeCount = row.findViewById(R.id.comment_like_count);
        View replyBtn = row.findViewById(R.id.comment_reply);
        View repliesBtn = row.findViewById(R.id.comment_replies);
        TextView repliesLabel = row.findViewById(R.id.comment_replies_label);

        if (!TextUtils.isEmpty(c.authorAvatar)) {
            Glide.with(avatar).load(c.authorAvatar).circleCrop().into(avatar);
        }
        meta.setText(TextUtils.isEmpty(c.publishedTime)
                ? c.authorName
                : c.authorName + "  ·  " + c.publishedTime);
        body.setText(c.content);
        body.setTextIsSelectable(true);
        likeCount.setText("");

        final boolean[] liked = { false };
        likeBtn.setOnClickListener(v -> {
            liked[0] = !liked[0];
            likeIcon.setImageResource(liked[0]
                    ? R.drawable.ic_watch_thumb_up
                    : R.drawable.ic_watch_thumb_up_outline);
        });
        replyBtn.setVisibility(View.GONE);

        wrapper.addView(row);

        if (!TextUtils.isEmpty(c.repliesLabel) && !TextUtils.isEmpty(c.repliesToken)) {
            LinearLayout repliesHolder = new LinearLayout(requireContext());
            repliesHolder.setOrientation(LinearLayout.VERTICAL);
            wrapper.addView(repliesHolder);

            repliesBtn.setVisibility(View.VISIBLE);
            repliesLabel.setText(c.repliesLabel);
            repliesBtn.setOnClickListener(v -> {
                repliesLabel.setText("Loading...");
                repliesBtn.setEnabled(false);
                mLoadDisposable = Single.fromCallable(() -> WebNotificationsApi.fetchReplies(c.repliesToken))
                        .subscribeOn(Schedulers.io())
                        .observeOn(AndroidSchedulers.mainThread())
                        .subscribe(replies -> {
                            repliesBtn.setVisibility(View.GONE);
                            for (WebNotificationsApi.CommentItem r : replies) {
                                repliesHolder.addView(buildCommentCard(r, onSurface, onSecondary, d));
                            }
                        }, err -> {
                            repliesLabel.setText(c.repliesLabel);
                            repliesBtn.setEnabled(true);
                        });
            });
        } else {
            repliesBtn.setVisibility(View.GONE);
        }

        return wrapper;
    }

    private void loadNotifications() {
        if (!WebSession.isSignedIn()) {
            showSignInPrompt();
            return;
        }
        mProgress.setVisibility(View.VISIBLE);
        mEmptyCard.setVisibility(View.GONE);
        mContinuation = null;
        mLoadingMore = false;
        if (mLoadDisposable != null) mLoadDisposable.dispose();
        mLoadDisposable = Single.fromCallable(() -> WebNotificationsApi.fetchInbox(null))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    mProgress.setVisibility(View.GONE);
                    mItems.clear();
                    mItems.addAll(page.items);
                    mContinuation = page.continuation;
                    mAdapter.notifyDataSetChanged();
                    if (mItems.isEmpty()) {
                        mEmptyCard.setVisibility(View.VISIBLE);
                        mEmptyText.setText("No notifications yet.");
                        mActionBtn.setVisibility(View.GONE);
                    }
                }, err -> {
                    mProgress.setVisibility(View.GONE);
                    if (err instanceof WebSessionException &&
                            ((WebSessionException) err).getKind() != WebSessionException.Kind.FAILED) {
                        showSignInPrompt();
                    } else {
                        mEmptyCard.setVisibility(View.VISIBLE);
                        mEmptyText.setText("Could not load notifications right now.");
                        mActionBtn.setVisibility(View.VISIBLE);
                        mActionBtn.setText("Retry");
                        mActionBtn.setOnClickListener(v -> loadNotifications());
                    }
                });
    }

    private void loadMore() {
        String token = mContinuation;
        if (TextUtils.isEmpty(token) || mLoadingMore) return;
        mLoadingMore = true;
        if (mLoadDisposable != null) mLoadDisposable.dispose();
        mLoadDisposable = Single.fromCallable(() -> WebNotificationsApi.fetchInbox(token))
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(page -> {
                    mLoadingMore = false;
                    mContinuation = page.continuation;
                    if (!page.items.isEmpty()) {
                        int start = mItems.size();
                        mItems.addAll(page.items);
                        mAdapter.notifyItemRangeInserted(start, page.items.size());
                    }
                }, err -> mLoadingMore = false);
    }

    private void showSignInPrompt() {
        mProgress.setVisibility(View.GONE);
        mItems.clear();
        mAdapter.notifyDataSetChanged();
        mEmptyCard.setVisibility(View.VISIBLE);
        mEmptyText.setText("Sign in to a Web account to view your YouTube notifications (likes, comments, uploads).");
        mActionBtn.setVisibility(View.VISIBLE);
        mActionBtn.setText(R.string.mobile_web_signin_add);
        mActionBtn.setOnClickListener(v -> mWebSignIn.launch(
                new Intent(requireContext(), MobileWebSignInActivity.class)));
    }

    private final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_mobile_notification, parent, false);
            return new Holder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int position) {
            WebNotificationsApi.NotificationItem item = mItems.get(position);
            String prevSection = position > 0 ? mItems.get(position - 1).sectionTitle : "";
            if (!TextUtils.isEmpty(item.sectionTitle) && !item.sectionTitle.equals(prevSection)) {
                h.sectionHeader.setVisibility(View.VISIBLE);
                h.sectionHeader.setText(item.sectionTitle);
            } else {
                h.sectionHeader.setVisibility(View.GONE);
            }

            boolean isRead = item.read || WebNotificationsApi.isLocallyRead(h.card.getContext(), item);
            h.unreadDot.setVisibility(isRead ? View.INVISIBLE : View.VISIBLE);
            h.message.setText(item.message);
            h.time.setText(item.timeText);
            h.time.setVisibility(TextUtils.isEmpty(item.timeText) ? View.GONE : View.VISIBLE);

            if (!TextUtils.isEmpty(item.channelThumb)) {
                h.avatar.setBackground(null);
                h.avatar.setPadding(0, 0, 0, 0);
                Glide.with(h.avatar).load(item.channelThumb).circleCrop().into(h.avatar);
            } else {
                Glide.with(h.avatar).clear(h.avatar);
                int pad = Math.round(9 * h.avatar.getResources().getDisplayMetrics().density);
                h.avatar.setBackgroundResource(R.drawable.bg_glass_circle);
                h.avatar.setPadding(pad, pad, pad, pad);
                h.avatar.setImageResource(item.isLike
                        ? R.drawable.ic_watch_thumb_up_outline
                        : R.drawable.ic_menu_bell);
            }

            if (!TextUtils.isEmpty(item.videoThumb)) {
                h.videoThumb.setVisibility(View.VISIBLE);
                int r = (int) (h.videoThumb.getResources().getDisplayMetrics().density * 8);
                Glide.with(h.videoThumb).load(item.videoThumb)
                        .transform(new RoundedCorners(r)).into(h.videoThumb);
            } else {
                Glide.with(h.videoThumb).clear(h.videoThumb);
                h.videoThumb.setVisibility(View.GONE);
            }

            h.card.setOnClickListener(v -> {
                WebNotificationsApi.markRead(v.getContext(), item);
                h.unreadDot.setVisibility(View.INVISIBLE);
                if (item.isCommentNotification && !TextUtils.isEmpty(item.videoId)) {
                    com.newtube.mobile.ui.playback.NotificationCommentsSheet.open(
                            getParentFragmentManager(), item.videoId);
                    return;
                }
                Activity act = getActivity();
                if (act == null) return;
                if (!TextUtils.isEmpty(item.videoId)) {
                    dismissAllowingStateLoss();
                    PlaybackPresenter.instance(act).openVideo(item.videoId);
                } else if (!TextUtils.isEmpty(item.browseId)) {
                    dismissAllowingStateLoss();
                    Video channel = new Video();
                    channel.channelId = item.browseId;
                    channel.title = item.message;
                    ChannelUploadsPresenter.instance(act).openChannel(channel);
                } else if (!TextUtils.isEmpty(item.url)) {
                    dismissAllowingStateLoss();
                    String target = item.url.startsWith("http")
                            ? item.url
                            : "https://www.youtube.com" + item.url;
                    act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(target)));
                }
            });
        }

        @Override
        public int getItemCount() {
            return mItems.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final TextView sectionHeader;
            final View card;
            final View unreadDot;
            final ImageView avatar;
            final TextView message;
            final TextView time;
            final ImageView videoThumb;

            Holder(@NonNull View v) {
                super(v);
                sectionHeader = v.findViewById(R.id.notification_section_header);
                card = v.findViewById(R.id.notification_card);
                unreadDot = v.findViewById(R.id.notification_unread_dot);
                avatar = v.findViewById(R.id.notification_avatar);
                message = v.findViewById(R.id.notification_message);
                time = v.findViewById(R.id.notification_time);
                videoThumb = v.findViewById(R.id.notification_video_thumb);
            }
        }
    }
}
