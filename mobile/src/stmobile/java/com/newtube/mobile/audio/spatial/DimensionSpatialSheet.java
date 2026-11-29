package com.newtube.mobile.audio.spatial;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.liskovsoft.smartyoutubetv2.tv.R;

import java.util.Locale;

public final class DimensionSpatialSheet {

    private DimensionSpatialSheet() {
    }

    public static BottomSheetDialog show(@NonNull Context context) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View root = LayoutInflater.from(context).inflate(R.layout.sheet_dimension_spatial, null);
        dialog.setContentView(root);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        dialog.setOnShowListener(d -> {
            BottomSheetDialog bsd = (BottomSheetDialog) d;
            View bottomSheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundResource(R.drawable.bg_dimension_sheet);
                androidx.core.view.ViewCompat.setBackgroundTintList(bottomSheet,
                        android.content.res.ColorStateList.valueOf(ContextCompat.getColor(context, R.color.mobile_color_surface)));
            }
        });

        // Hide inner header row inside sheet to avoid duplicate title & buttons
        View innerHeader = root.findViewById(R.id.dimension_header_row);
        if (innerHeader != null) {
            innerHeader.setVisibility(View.GONE);
        }

        // Always ensure sliders are visible in the sheet
        View sliders = root.findViewById(R.id.dimension_sliders_container);
        if (sliders != null) {
            sliders.setVisibility(View.VISIBLE);
        }

        Spatial8DEngine engine = Spatial8DEngine.instance();

        TextView preset8d = root.findViewById(R.id.dimension_preset_8d);
        TextView presetSlow = root.findViewById(R.id.dimension_preset_slow);
        TextView presetNight = root.findViewById(R.id.dimension_preset_night);

        TextView modeOff = root.findViewById(R.id.dimension_mode_off);
        TextView mode3d = root.findViewById(R.id.dimension_mode_3d);
        TextView mode8d = root.findViewById(R.id.dimension_mode_8d);
        TextView mode16d = root.findViewById(R.id.dimension_mode_16d);

        SeekBar seekSpeed = root.findViewById(R.id.dimension_seek_speed);
        SeekBar seekPitch = root.findViewById(R.id.dimension_seek_pitch);
        SeekBar seekOrbit = root.findViewById(R.id.dimension_seek_orbit);
        SeekBar seekBass = root.findViewById(R.id.dimension_seek_bass);

        TextView valSpeed = root.findViewById(R.id.dimension_val_speed);
        TextView valPitch = root.findViewById(R.id.dimension_val_pitch);
        TextView valOrbit = root.findViewById(R.id.dimension_val_orbit);
        TextView valBass = root.findViewById(R.id.dimension_val_bass);

        TextView reverbBtn = root.findViewById(R.id.dimension_reverb_btn);
        View sheetReset = root.findViewById(R.id.dimension_sheet_reset);

        Runnable updateUi = new Runnable() {
            @Override
            public void run() {
                Spatial8DEngine.AudioMode mode = engine.getMode();
                Spatial8DEngine.AudioPreset preset = engine.getPreset();

                int textNormal = ContextCompat.getColor(context, R.color.mobile_color_on_surface);

                if (preset8d != null) {
                    boolean sel = (preset == Spatial8DEngine.AudioPreset.NORMAL && mode != Spatial8DEngine.AudioMode.OFF);
                    preset8d.setTextColor(sel ? 0xFF00D2FF : textNormal);
                    preset8d.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }
                if (presetSlow != null) {
                    boolean sel = (preset == Spatial8DEngine.AudioPreset.SLOWED_REVERB && mode != Spatial8DEngine.AudioMode.OFF);
                    presetSlow.setTextColor(sel ? 0xFFBA68C8 : textNormal);
                    presetSlow.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }
                if (presetNight != null) {
                    boolean sel = (preset == Spatial8DEngine.AudioPreset.NIGHTCORE && mode != Spatial8DEngine.AudioMode.OFF);
                    presetNight.setTextColor(sel ? 0xFFFF4081 : textNormal);
                    presetNight.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }

                if (modeOff != null) {
                    boolean sel = (mode == Spatial8DEngine.AudioMode.OFF);
                    modeOff.setTextColor(sel ? 0xFFFF5252 : textNormal);
                    modeOff.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }
                if (mode3d != null) {
                    boolean sel = (mode == Spatial8DEngine.AudioMode.MODE_3D);
                    mode3d.setTextColor(sel ? 0xFF00D2FF : textNormal);
                    mode3d.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }
                if (mode8d != null) {
                    boolean sel = (mode == Spatial8DEngine.AudioMode.MODE_8D);
                    mode8d.setTextColor(sel ? 0xFF00D2FF : textNormal);
                    mode8d.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }
                if (mode16d != null) {
                    boolean sel = (mode == Spatial8DEngine.AudioMode.MODE_16D);
                    mode16d.setTextColor(sel ? 0xFF00D2FF : textNormal);
                    mode16d.setBackgroundResource(sel ? R.drawable.bg_dimension_button_selected : R.drawable.bg_dimension_button);
                }

                if (seekSpeed != null) {
                    float spd = engine.getTrackSpeed();
                    int prog = Math.round((spd - 0.5f) / 1.5f * 100f);
                    seekSpeed.setProgress(Math.max(0, Math.min(100, prog)));
                    if (valSpeed != null) valSpeed.setText(String.format(Locale.US, "%.2fx", spd));
                }
                if (seekPitch != null) {
                    float pit = engine.getVoicePitch();
                    int prog = Math.round((pit - 0.5f) / 1.0f * 100f);
                    seekPitch.setProgress(Math.max(0, Math.min(100, prog)));
                    if (valPitch != null) valPitch.setText(String.format(Locale.US, "%.2fx", pit));
                }
                if (seekOrbit != null) {
                    float orb = engine.getSpeedMultiplier() * 0.5f;
                    int prog = Math.round(orb / 1.5f * 100f);
                    seekOrbit.setProgress(Math.max(0, Math.min(100, prog)));
                    if (valOrbit != null) valOrbit.setText(String.format(Locale.US, "%.2fx", orb));
                }
                if (seekBass != null) {
                    int bass = engine.getBassStrength();
                    seekBass.setProgress(Math.max(0, Math.min(100, bass / 10)));
                    if (valBass != null) valBass.setText((bass / 10) + "%");
                }
                if (reverbBtn != null) {
                    reverbBtn.setText("🏛️ Reverb: " + engine.getReverbPresetName() + " ▾");
                    reverbBtn.setBackgroundResource(R.drawable.bg_dimension_button);
                }
            }
        };

        if (sheetReset != null) {
            sheetReset.setOnClickListener(v -> {
                engine.resetToDefaults(context);
                updateUi.run();
            });
        }

        if (preset8d != null) {
            preset8d.setOnClickListener(v -> {
                engine.applyPreset(Spatial8DEngine.AudioPreset.NORMAL);
                engine.saveStateAuto();
                updateUi.run();
            });
        }
        if (presetSlow != null) {
            presetSlow.setOnClickListener(v -> {
                engine.applyPreset(Spatial8DEngine.AudioPreset.SLOWED_REVERB);
                engine.saveStateAuto();
                updateUi.run();
            });
        }
        if (presetNight != null) {
            presetNight.setOnClickListener(v -> {
                engine.applyPreset(Spatial8DEngine.AudioPreset.NIGHTCORE);
                engine.saveStateAuto();
                updateUi.run();
            });
        }

        if (modeOff != null) {
            modeOff.setOnClickListener(v -> {
                engine.setMode(Spatial8DEngine.AudioMode.OFF);
                engine.saveStateAuto();
                updateUi.run();
            });
        }
        if (mode3d != null) {
            mode3d.setOnClickListener(v -> {
                engine.setMode(Spatial8DEngine.AudioMode.MODE_3D);
                engine.saveStateAuto();
                updateUi.run();
            });
        }
        if (mode8d != null) {
            mode8d.setOnClickListener(v -> {
                engine.setMode(Spatial8DEngine.AudioMode.MODE_8D);
                engine.saveStateAuto();
                updateUi.run();
            });
        }
        if (mode16d != null) {
            mode16d.setOnClickListener(v -> {
                engine.setMode(Spatial8DEngine.AudioMode.MODE_16D);
                engine.saveStateAuto();
                updateUi.run();
            });
        }

        if (seekSpeed != null) {
            seekSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        float spd = 0.5f + (progress / 100f) * 1.5f;
                        engine.setTrackSpeed(spd);
                        if (valSpeed != null) valSpeed.setText(String.format(Locale.US, "%.2fx", spd));
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { engine.saveStateAuto(); }
            });
        }

        if (seekPitch != null) {
            seekPitch.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        float pit = 0.5f + (progress / 100f) * 1.0f;
                        engine.setVoicePitch(pit);
                        if (valPitch != null) valPitch.setText(String.format(Locale.US, "%.2fx", pit));
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { engine.saveStateAuto(); }
            });
        }

        if (seekOrbit != null) {
            seekOrbit.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        float orb = (progress / 100f) * 1.5f;
                        engine.setSpeedMultiplier(orb / 0.5f);
                        if (valOrbit != null) valOrbit.setText(String.format(Locale.US, "%.2fx", orb));
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { engine.saveStateAuto(); }
            });
        }

        if (seekBass != null) {
            seekBass.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser) {
                        engine.setBassStrength(progress * 10);
                        if (valBass != null) valBass.setText(progress + "%");
                    }
                }
                @Override public void onStartTrackingTouch(SeekBar seekBar) {}
                @Override public void onStopTrackingTouch(SeekBar seekBar) { engine.saveStateAuto(); }
            });
        }

        if (reverbBtn != null) {
            reverbBtn.setOnClickListener(v -> ReverbPickerSheet.show(context, () -> {
                engine.saveStateAuto();
                updateUi.run();
            }));
        }

        updateUi.run();
        dialog.show();
        return dialog;
    }
}
