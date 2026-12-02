package com.newtube.mobile.ui.playback;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.Haptics;
import com.newtube.mobile.ui.common.MobileSheets;
import com.newtube.mobile.ui.common.MobileSnackbar;
import com.newtube.mobile.ui.common.SheetGlass;

import java.util.List;
import java.util.Locale;

/**
 * Liquid Glass share sheet for a video: shows quick-share app targets, a one-tap "Copy" link box,
 * and a "Start at X:XX" toggle.
 */
public class ShareVideoSheet extends BottomSheetDialogFragment {

    private static final String TAG_SHEET = "mobile_share_video_sheet";
    private static final String ARG_VIDEO_ID = "video_id";
    private static final String ARG_POSITION_SEC = "position_sec";
    private static final String ARG_START_AT = "start_at";
    private static final String ARG_IS_LIVE = "is_live";

    private String mVideoId;
    private long mPositionSec;
    private boolean mIsLive;

    private TextView mLinkText;
    private CheckBox mStartAtCheck;

    public static void show(@NonNull androidx.fragment.app.FragmentManager fm,
                            @NonNull String videoId, long positionSec, boolean startAt, boolean isLive) {
        if (TextUtils.isEmpty(videoId) || fm.isStateSaved() || fm.findFragmentByTag(TAG_SHEET) != null) {
            return;
        }
        ShareVideoSheet sheet = new ShareVideoSheet();
        Bundle args = new Bundle();
        args.putString(ARG_VIDEO_ID, videoId);
        args.putLong(ARG_POSITION_SEC, Math.max(0L, positionSec));
        args.putBoolean(ARG_START_AT, startAt);
        args.putBoolean(ARG_IS_LIVE, isLive);
        sheet.setArguments(args);
        sheet.show(fm, TAG_SHEET);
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
        return inflater.inflate(R.layout.sheet_mobile_share_video, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = getArguments();
        mVideoId = args != null ? args.getString(ARG_VIDEO_ID, "") : "";
        mPositionSec = args != null ? args.getLong(ARG_POSITION_SEC, 0L) : 0L;
        mIsLive = args != null && args.getBoolean(ARG_IS_LIVE, false);
        boolean startAt = args != null && args.getBoolean(ARG_START_AT, false) && !mIsLive && mPositionSec > 0;

        mLinkText = view.findViewById(R.id.share_link_text);
        mStartAtCheck = view.findViewById(R.id.share_start_at_check);
        TextView startAtLabel = view.findViewById(R.id.share_start_at_label);
        View startAtRow = view.findViewById(R.id.share_start_at_row);

        view.findViewById(R.id.share_close_btn).setOnClickListener(v -> dismissAllowingStateLoss());

        if (mIsLive || mPositionSec <= 0) {
            startAtRow.setVisibility(View.GONE);
        } else {
            startAtRow.setVisibility(View.VISIBLE);
            mStartAtCheck.setChecked(startAt);
            startAtLabel.setText(getString(R.string.mobile_watch_share_at, formatTimestamp(mPositionSec)));
            startAtRow.setOnClickListener(v -> {
                mStartAtCheck.setChecked(!mStartAtCheck.isChecked());
                updateLinkText();
            });
        }

        updateLinkText();

        View.OnClickListener copyClick = v -> copyCurrentLink();
        view.findViewById(R.id.share_copy_btn).setOnClickListener(copyClick);
        view.findViewById(R.id.share_link_card).setOnClickListener(copyClick);

        populateShareApps(view.findViewById(R.id.share_apps_row));
    }

    @Override
    public void onStart() {
        super.onStart();
        Dialog dialog = getDialog();
        if (dialog == null) return;
        Window window = dialog.getWindow();
        if (window != null) {
            MobileSheets.showSystemBars(window);
            window.getDecorView().post(() -> SheetGlass.frost(dialog, true));
        }
        View frame = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (frame != null) {
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(frame);
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        }
    }

    private String currentUrl() {
        String url = "https://youtu.be/" + mVideoId;
        if (!mIsLive && mPositionSec > 0 && mStartAtCheck != null && mStartAtCheck.isChecked()) {
            url += "?t=" + mPositionSec;
        }
        return url;
    }

    private void updateLinkText() {
        if (mLinkText != null) {
            mLinkText.setText(currentUrl());
        }
    }

    private void copyCurrentLink() {
        Context ctx = requireContext();
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("Video link", currentUrl()));
            MobileSnackbar.show(ctx, "Link copied");
        }
        dismissAllowingStateLoss();
    }

    private void populateShareApps(@NonNull LinearLayout row) {
        Context ctx = requireContext();
        PackageManager pm = ctx.getPackageManager();
        Intent probe = new Intent(Intent.ACTION_SEND);
        probe.setType("text/plain");
        List<ResolveInfo> resolved = pm.queryIntentActivities(probe, 0);

        String selfPkg = ctx.getPackageName();
        float d = ctx.getResources().getDisplayMetrics().density;
        int itemW = Math.round(72 * d);
        int iconSize = Math.round(46 * d);
        int labelColor = ContextCompat.getColor(ctx, R.color.mobile_color_on_surface_secondary);

        int added = 0;
        for (ResolveInfo info : resolved) {
            if (info.activityInfo == null || selfPkg.equals(info.activityInfo.packageName)) {
                continue;
            }
            if (added >= 12) break;
            added++;

            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setLayoutParams(new LinearLayout.LayoutParams(itemW, ViewGroup.LayoutParams.WRAP_CONTENT));
            item.setPadding(Math.round(4 * d), Math.round(4 * d), Math.round(4 * d), Math.round(4 * d));
            item.setClickable(true);
            item.setFocusable(true);
            item.setBackgroundResource(R.drawable.glass_press_card);

            ImageView icon = new ImageView(ctx);
            icon.setLayoutParams(new LinearLayout.LayoutParams(iconSize, iconSize));
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            icon.setImageDrawable(info.loadIcon(pm));
            item.addView(icon);

            TextView label = new TextView(ctx);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(6 * d);
            label.setLayoutParams(lp);
            label.setGravity(Gravity.CENTER);
            label.setMaxLines(2);
            label.setEllipsize(TextUtils.TruncateAt.END);
            label.setTextSize(11.5f);
            label.setTextColor(labelColor);
            label.setText(info.loadLabel(pm));
            item.addView(label);

            ComponentName target = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
            item.setOnClickListener(v -> {
                Intent send = new Intent(Intent.ACTION_SEND);
                send.setType("text/plain");
                send.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.mobile_watch_share_subject));
                send.putExtra(Intent.EXTRA_TEXT, currentUrl());
                send.setComponent(target);
                startActivity(send);
                dismissAllowingStateLoss();
            });
            row.addView(item);
        }

        // Fallback "More" button opening the system chooser
        LinearLayout more = new LinearLayout(ctx);
        more.setOrientation(LinearLayout.VERTICAL);
        more.setGravity(Gravity.CENTER_HORIZONTAL);
        more.setLayoutParams(new LinearLayout.LayoutParams(itemW, ViewGroup.LayoutParams.WRAP_CONTENT));
        more.setPadding(Math.round(4 * d), Math.round(4 * d), Math.round(4 * d), Math.round(4 * d));
        more.setClickable(true);
        more.setFocusable(true);
        more.setBackgroundResource(R.drawable.glass_press_card);

        ImageView moreIcon = new ImageView(ctx);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        moreIcon.setLayoutParams(iconLp);
        moreIcon.setPadding(Math.round(11 * d), Math.round(11 * d), Math.round(11 * d), Math.round(11 * d));
        moreIcon.setBackgroundResource(R.drawable.bg_glass_pill);
        moreIcon.setImageResource(R.drawable.ic_watch_share);
        moreIcon.setColorFilter(ContextCompat.getColor(ctx, R.color.mobile_color_on_surface));
        more.addView(moreIcon);

        TextView moreLabel = new TextView(ctx);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.topMargin = Math.round(6 * d);
        moreLabel.setLayoutParams(lblLp);
        moreLabel.setGravity(Gravity.CENTER);
        moreLabel.setMaxLines(1);
        moreLabel.setTextSize(11.5f);
        moreLabel.setTextColor(labelColor);
        moreLabel.setText(R.string.mobile_watch_share);
        more.addView(moreLabel);

        more.setOnClickListener(v -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, getString(R.string.mobile_watch_share_subject));
            send.putExtra(Intent.EXTRA_TEXT, currentUrl());
            startActivity(Intent.createChooser(send, getString(R.string.mobile_watch_share)));
            dismissAllowingStateLoss();
        });
        row.addView(more);
    }

    private static String formatTimestamp(long seconds) {
        long h = seconds / 3600;
        long m = (seconds % 3600) / 60;
        long s = seconds % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%d:%02d", m, s);
    }
}
