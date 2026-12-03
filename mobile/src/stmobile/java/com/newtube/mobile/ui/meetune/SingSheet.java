package com.newtube.mobile.ui.meetune;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.liskovsoft.smartyoutubetv2.tv.R;
import com.newtube.mobile.ui.common.Haptics;
import com.newtube.mobile.ui.common.MobileSheets;
import com.newtube.mobile.ui.common.SheetGlass;

/**
 * Compact Liquid Glass sheet for Sing: lets the listener pick Classic / Band / Smart / Pro
 * vocal removal and adjust the vocal cut slider (0..100%).
 */
public class SingSheet extends BottomSheetDialogFragment {

    private static final String TAG_SHEET = "meetune_sing_sheet";

    private ImageView mIcon;
    private TextView mChipOriginal;
    private TextView mChipBand;
    private TextView mChipGate;
    private TextView mChipSpectral;
    private TextView mPercent;
    private SeekBar mSlider;

    public static void show(@NonNull Activity activity) {
        if (!(activity instanceof FragmentActivity) || activity.isFinishing()) return;
        androidx.fragment.app.FragmentManager fm = ((FragmentActivity) activity).getSupportFragmentManager();
        if (fm.isStateSaved() || fm.findFragmentByTag(TAG_SHEET) != null) return;
        new SingSheet().show(fm, TAG_SHEET);
    }

    @NonNull
    @Override
    public android.app.Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        return Haptics.watch(super.onCreateDialog(savedInstanceState));
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.sheet_meetune_sing, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        mIcon = view.findViewById(R.id.sing_icon);
        mChipOriginal = view.findViewById(R.id.sing_chip_original);
        mChipBand = view.findViewById(R.id.sing_chip_band);
        mChipGate = view.findViewById(R.id.sing_chip_gate);
        mChipSpectral = view.findViewById(R.id.sing_chip_spectral);
        mPercent = view.findViewById(R.id.sing_percent);
        mSlider = view.findViewById(R.id.sing_slider);

        mChipOriginal.setOnClickListener(v -> selectMethod(MeeTuneSing.Method.ORIGINAL, v));
        mChipBand.setOnClickListener(v -> selectMethod(MeeTuneSing.Method.BAND_LIMITED, v));
        mChipGate.setOnClickListener(v -> selectMethod(MeeTuneSing.Method.VOICE_GATE, v));
        mChipSpectral.setOnClickListener(v -> selectMethod(MeeTuneSing.Method.SPECTRAL, v));

        float initialLevel = MeeTuneSing.getLevel(requireContext());
        mSlider.setProgress(Math.round(initialLevel * 100f));
        mSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                    MeeTuneSing.setLevel(requireContext(), progress / 100f);
                    updateLevelUi(progress / 100f);
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });

        view.findViewById(R.id.sing_turn_off).setOnClickListener(v -> {
            Haptics.click(v);
            MeeTuneSing.setLevel(requireContext(), 0f);
            dismissAllowingStateLoss();
        });

        updateMethodUi(MeeTuneSing.getMethod(requireContext()));
        updateLevelUi(initialLevel);
    }

    @Override
    public void onStart() {
        super.onStart();
        android.app.Dialog dialog = getDialog();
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

    private void selectMethod(MeeTuneSing.Method method, View v) {
        Haptics.click(v);
        MeeTuneSing.setMethod(requireContext(), method);
        updateMethodUi(method);
    }

    private void updateMethodUi(MeeTuneSing.Method selected) {
        int onSurface = ContextCompat.getColor(requireContext(), R.color.mobile_color_on_surface);
        int secondary = ContextCompat.getColor(requireContext(), R.color.mobile_color_on_surface_secondary);

        styleChip(mChipOriginal, selected == MeeTuneSing.Method.ORIGINAL, secondary, onSurface);
        styleChip(mChipBand, selected == MeeTuneSing.Method.BAND_LIMITED, secondary, onSurface);
        styleChip(mChipGate, selected == MeeTuneSing.Method.VOICE_GATE, secondary, onSurface);
        styleChip(mChipSpectral, selected == MeeTuneSing.Method.SPECTRAL, secondary, onSurface);
    }

    private static void styleChip(TextView chip, boolean active, int secondary, int onSurface) {
        chip.setBackgroundResource(active ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
        chip.setTextColor(active ? onSurface : secondary);
        chip.setAlpha(active ? 1f : 0.85f);
    }

    private void updateLevelUi(float level) {
        int pct = Math.round(level * 100f);
        mPercent.setText(getString(R.string.sing_level_percent, pct));
        int color = ContextCompat.getColor(requireContext(),
                level > 0.001f ? R.color.mobile_color_primary : R.color.mobile_color_on_surface_secondary);
        mIcon.setImageTintList(ColorStateList.valueOf(color));
    }
}
