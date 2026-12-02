package com.newtube.mobile.audio.spatial;

import android.content.Context;
import android.graphics.Typeface;
import android.media.audiofx.PresetReverb;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;

public final class ReverbPickerSheet {

    public static class ReverbItem {
        final short preset;
        final String emoji;
        final String title;
        final String desc;

        ReverbItem(short preset, String emoji, String title, String desc) {
            this.preset = preset;
            this.emoji = emoji;
            this.title = title;
            this.desc = desc;
        }
    }

    private static final ReverbItem[] PRESETS = new ReverbItem[] {
            new ReverbItem(PresetReverb.PRESET_LARGEHALL, "🏛️", "Large Hall", "Concert Hall acoustics with lush lingering echoes"),
            new ReverbItem(PresetReverb.PRESET_MEDIUMHALL, "🎭", "Medium Hall", "Auditorium space ideal for vocal clarity and depth"),
            new ReverbItem(PresetReverb.PRESET_LARGEROOM, "🎙️", "Large Room", "Studio sound with controlled warm reflections"),
            new ReverbItem(PresetReverb.PRESET_MEDIUMROOM, "🎸", "Medium Room", "Natural acoustic environment for intimate tracks"),
            new ReverbItem(PresetReverb.PRESET_PLATE, "✨", "Plate Reverb", "Bright metallic shimmer with rapid high-frequency decay")
    };

    public static void show(Context context, Runnable onUpdated) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View root = LayoutInflater.from(context).inflate(R.layout.sheet_reverb_picker, null);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        dialog.setOnShowListener(d -> {
            BottomSheetDialog bsd = (BottomSheetDialog) d;
            com.newtube.mobile.ui.common.SheetGlass.frost(bsd, true);
        });

        LinearLayout list = root.findViewById(R.id.reverb_options_list);
        short currentPreset = Spatial8DEngine.instance().getReverbPreset();
        float dp = context.getResources().getDisplayMetrics().density;
        int colorOnSurface = ContextCompat.getColor(context, R.color.mobile_color_on_surface);
        int colorSecondary = ContextCompat.getColor(context, R.color.mobile_color_on_surface_secondary);
        int glassFill = ContextCompat.getColor(context, R.color.meetube_glass_fill);
        int glassStroke = ContextCompat.getColor(context, R.color.meetube_glass_stroke);

        for (ReverbItem item : PRESETS) {
            boolean isSelected = (item.preset == currentPreset);

            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(Math.round(16 * dp), Math.round(12 * dp), Math.round(16 * dp), Math.round(12 * dp));
            row.setClickable(true);
            row.setFocusable(true);

            android.graphics.drawable.GradientDrawable cardBg = new android.graphics.drawable.GradientDrawable();
            cardBg.setCornerRadius(18 * dp);
            if (isSelected) {
                cardBg.setColor(0x2200D2FF);
                cardBg.setStroke(Math.max(1, Math.round(1f * dp)), 0x8000D2FF);
            } else {
                cardBg.setColor(glassFill);
                cardBg.setStroke(Math.max(1, Math.round(0.5f * dp)), glassStroke);
            }
            row.setBackground(cardBg);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Math.round(8 * dp);
            row.setLayoutParams(rowLp);

            // Emoji icon
            TextView emojiTv = new TextView(context);
            emojiTv.setText(item.emoji);
            emojiTv.setTextSize(20);
            emojiTv.setPadding(0, 0, Math.round(14 * dp), 0);
            row.addView(emojiTv);

            // Texts column
            LinearLayout textCol = new LinearLayout(context);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            textCol.setLayoutParams(lp);

            TextView titleTv = new TextView(context);
            titleTv.setText(item.title);
            titleTv.setTextSize(15);
            titleTv.setTypeface(null, isSelected ? Typeface.BOLD : Typeface.NORMAL);
            titleTv.setTextColor(isSelected ? 0xFF00D2FF : colorOnSurface);
            textCol.addView(titleTv);

            TextView descTv = new TextView(context);
            descTv.setText(item.desc);
            descTv.setTextSize(12);
            descTv.setTextColor(isSelected ? 0xCC00D2FF : colorSecondary);
            descTv.setPadding(0, Math.round(2 * dp), 0, 0);
            textCol.addView(descTv);

            row.addView(textCol);

            // Selection indicator
            if (isSelected) {
                TextView checkTv = new TextView(context);
                checkTv.setText("✓");
                checkTv.setTextColor(0xFF00D2FF);
                checkTv.setTextSize(18);
                checkTv.setTypeface(null, Typeface.BOLD);
                row.addView(checkTv);
            }

            final short presetVal = item.preset;
            row.setOnClickListener(v -> {
                Spatial8DEngine.instance().setReverbPreset(presetVal);
                dialog.dismiss();
                if (onUpdated != null) {
                    onUpdated.run();
                }
            });

            if (list != null) {
                list.addView(row);
            }
        }

        dialog.show();
    }
}
