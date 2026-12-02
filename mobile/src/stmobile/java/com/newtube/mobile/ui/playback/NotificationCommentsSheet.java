package com.newtube.mobile.ui.playback;

import android.app.Dialog;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata;
import com.liskovsoft.smartyoutubetv2.common.app.presenters.PlaybackPresenter;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager;
import com.newtube.mobile.ui.common.Haptics;
import com.newtube.mobile.ui.common.MobileSheets;
import com.newtube.mobile.ui.common.MobileSnackbar;

import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.schedulers.Schedulers;

/**
 * Opens the exact same {@link CommentsPanel} used on the watch page inside a Liquid Glass bottom
 * sheet when tapping a comment-related notification, without launching the video player.
 */
public class NotificationCommentsSheet extends BottomSheetDialogFragment {

    private static final String TAG_SHEET = "mobile_notification_comments_sheet";
    private static final String ARG_VIDEO_ID = "video_id";

    private String mVideoId;
    private CommentsPanel mPanel;
    private Disposable mMetaDisposable;
    private boolean mClosingFromPanel;

    public static void open(FragmentManager fm, String videoId) {
        if (TextUtils.isEmpty(videoId) || fm.isStateSaved() || fm.findFragmentByTag(TAG_SHEET) != null) {
            return;
        }
        NotificationCommentsSheet sheet = new NotificationCommentsSheet();
        Bundle args = new Bundle();
        args.putString(ARG_VIDEO_ID, videoId);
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
        return inflater.inflate(R.layout.mobile_comments_panel, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = getArguments();
        mVideoId = args != null ? args.getString(ARG_VIDEO_ID, "") : "";

        CommentsPanelLayout layout = (CommentsPanelLayout) view;
        View scrim = view.findViewById(R.id.comments_scrim);
        if (scrim != null) scrim.setVisibility(View.GONE);

        mPanel = new CommentsPanel(requireActivity(), layout, new CommentsPanel.Host() {
            @Override
            public void onCommentTimestamp(long positionMs) {
                if (getActivity() != null && !TextUtils.isEmpty(mVideoId)) {
                    dismissAllowingStateLoss();
                    PlaybackPresenter.instance(getActivity()).openVideo(mVideoId, false, positionMs, false);
                }
            }

            @Override
            public void onCommentVideoLink(String videoId) {
                if (getActivity() != null && !TextUtils.isEmpty(videoId)) {
                    dismissAllowingStateLoss();
                    PlaybackPresenter.instance(getActivity()).openVideo(videoId);
                }
            }

            @Override
            public void onCommentsPanelShown(boolean shown) {
                if (!shown && !mClosingFromPanel) {
                    mClosingFromPanel = true;
                    dismissAllowingStateLoss();
                }
            }
        });

        loadMetadata();
    }

    @Override
    public void onStart() {
        super.onStart();
        MobileSheets.expandTo(getDialog(), 0.78f);
    }

    @Override
    public void onDestroyView() {
        if (mMetaDisposable != null) mMetaDisposable.dispose();
        if (mPanel != null) mPanel.release();
        super.onDestroyView();
    }

    private void loadMetadata() {
        if (TextUtils.isEmpty(mVideoId)) {
            dismissAllowingStateLoss();
            return;
        }
        mMetaDisposable = YouTubeServiceManager.instance().getMediaItemService()
                .getMetadataObserve(mVideoId)
                .subscribeOn(Schedulers.io())
                .observeOn(AndroidSchedulers.mainThread())
                .subscribe(this::onMetadataLoaded, err -> {
                    if (isAdded()) {
                        MobileSnackbar.show(requireContext(), "Could not load comments.");
                        dismissAllowingStateLoss();
                    }
                });
    }

    private void onMetadataLoaded(MediaItemMetadata metadata) {
        if (!isAdded() || mPanel == null) return;
        String topKey = metadata.getCommentsKey();
        if (TextUtils.isEmpty(topKey)) {
            MobileSnackbar.show(requireContext(), "Comments are turned off for this video.");
            dismissAllowingStateLoss();
            return;
        }
        mPanel.setSource(mVideoId, topKey, metadata.getNewestCommentsKey(), metadata.getCommentsCount());
        mPanel.open();
    }
}
