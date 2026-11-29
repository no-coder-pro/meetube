package com.newtube.mobile.audio.spatial;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.audiofx.BassBoost;
import android.media.audiofx.PresetReverb;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import androidx.annotation.Nullable;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;

public class Spatial8DEngine {

    public enum AudioMode {
        OFF, MODE_3D, MODE_8D, MODE_16D
    }

    public enum AudioPreset {
        NORMAL, SLOWED_REVERB, NIGHTCORE
    }

    public interface OnSpatialUpdateListener {
        void onSpatialUpdate(float angle, float leftVol, float rightVol);
    }

    public interface PlaybackParamApplier {
        void applyPlaybackParams(float speed, float pitch);
    }

    private static volatile Spatial8DEngine sInstance;

    public static Spatial8DEngine instance() {
        if (sInstance == null) {
            synchronized (Spatial8DEngine.class) {
                if (sInstance == null) {
                    sInstance = new Spatial8DEngine();
                }
            }
        }
        return sInstance;
    }

    private final SpatialAudioProcessor spatialAudioProcessor;
    private PresetReverb presetReverb;
    private BassBoost bassBoost;

    private boolean bypassed = false;
    private AudioMode currentMode = AudioMode.OFF;
    private AudioPreset currentPreset = AudioPreset.NORMAL;
    private boolean isRunning = false;
    private float angle = 0.0f;
    private float baseSpeed = 0.045f;
    private float speedMultiplier = 1.0f;

    private float trackSpeed = 1.00f;
    private float voicePitch = 1.00f;
    private short bassStrength = 600;
    private short reverbPreset = PresetReverb.PRESET_LARGEHALL;

    private OnSpatialUpdateListener updateListener;
    private PlaybackParamApplier paramApplier;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private HandlerThread bgThread;
    private Handler bgHandler;
    private final Runnable panRunnable = new Runnable() {
        @Override
        public void run() {
            if (isRunning) {
                applySpatialPanning();
                if (bgHandler != null) {
                    bgHandler.postDelayed(this, 25);
                }
            }
        }
    };

    private int attachedSessionId = -1;
    private Context mAppContext;

    private Spatial8DEngine() {
        spatialAudioProcessor = new SpatialAudioProcessor();
        bgThread = new HandlerThread("Spatial8DOrbitThread", android.os.Process.THREAD_PRIORITY_AUDIO);
        bgThread.start();
        bgHandler = new Handler(bgThread.getLooper());
    }

    public void init(Context context) {
        if (context != null && mAppContext == null) {
            mAppContext = context.getApplicationContext();
            loadState(mAppContext);
        }
    }

    public SpatialAudioProcessor getAudioProcessor() {
        return spatialAudioProcessor;
    }

    public void setOnSpatialUpdateListener(OnSpatialUpdateListener listener) {
        this.updateListener = listener;
    }

    public void setPlaybackParamApplier(PlaybackParamApplier applier) {
        this.paramApplier = applier;
    }

    public void attachAudioSession(int sessionId) {
        if (sessionId <= 0) return;
        if (attachedSessionId == sessionId && bassBoost != null && presetReverb != null) {
            return;
        }
        attachedSessionId = sessionId;

        try {
            try {
                if (presetReverb != null) presetReverb.release();
                presetReverb = new PresetReverb(0, sessionId);
                presetReverb.setPreset(reverbPreset);
                presetReverb.setEnabled(!bypassed && currentMode != AudioMode.OFF);
            } catch (Exception ignored) {}

            try {
                if (bassBoost != null) bassBoost.release();
                bassBoost = new BassBoost(0, sessionId);
                bassBoost.setStrength(bassStrength);
                bassBoost.setEnabled(!bypassed && currentMode != AudioMode.OFF && bassStrength > 0);
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
    }

    public void setBypassed(boolean bypassed) {
        if (this.bypassed == bypassed) return;
        this.bypassed = bypassed;
        spatialAudioProcessor.setBypassed(bypassed);
        if (bypassed) {
            pause();
            if (paramApplier != null && (Math.abs(trackSpeed - 1.0f) > 0.001f || Math.abs(voicePitch - 1.0f) > 0.001f)) {
                paramApplier.applyPlaybackParams(1.0f, 1.0f);
            }
            if (presetReverb != null) {
                try { presetReverb.setEnabled(false); } catch (Exception ignored) {}
            }
            if (bassBoost != null) {
                try { bassBoost.setEnabled(false); } catch (Exception ignored) {}
            }
        } else {
            if (currentMode != AudioMode.OFF) {
                start();
            }
            applyPlaybackParamsNow();
            if (presetReverb != null) {
                try { presetReverb.setEnabled(currentMode != AudioMode.OFF); } catch (Exception ignored) {}
            }
            if (bassBoost != null) {
                try { bassBoost.setEnabled(currentMode != AudioMode.OFF && bassStrength > 0); } catch (Exception ignored) {}
            }
        }
    }

    public boolean isBypassed() {
        return bypassed;
    }

    private static final String PREF_NAME = "dimension_spatial_audio_prefs";

    public void saveStateAuto() {
        if (mAppContext != null) {
            saveState(mAppContext);
        }
    }

    public void saveState(Context context) {
        if (context == null) return;
        try {
            SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            sp.edit()
                    .putString("mode", currentMode.name())
                    .putString("preset", currentPreset.name())
                    .putFloat("speedMultiplier", speedMultiplier)
                    .putFloat("trackSpeed", trackSpeed)
                    .putFloat("voicePitch", voicePitch)
                    .putInt("bassStrength", bassStrength)
                    .putInt("reverbPreset", reverbPreset)
                    .apply();
        } catch (Exception ignored) {}
    }

    public void loadState(Context context) {
        if (context == null) return;
        try {
            SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
            try {
                String modeStr = sp.getString("mode", AudioMode.OFF.name());
                this.currentMode = AudioMode.valueOf(modeStr);
            } catch (Exception ignored) {}
            try {
                String presetStr = sp.getString("preset", AudioPreset.NORMAL.name());
                this.currentPreset = AudioPreset.valueOf(presetStr);
            } catch (Exception ignored) {}
            this.speedMultiplier = sp.getFloat("speedMultiplier", 1.0f);
            this.trackSpeed = sp.getFloat("trackSpeed", 1.0f);
            this.voicePitch = sp.getFloat("voicePitch", 1.0f);
            this.bassStrength = (short) sp.getInt("bassStrength", 600);
            this.reverbPreset = (short) sp.getInt("reverbPreset", PresetReverb.PRESET_LARGEHALL);

            if (currentMode != AudioMode.OFF) {
                start();
            } else {
                pause();
            }
            applyPlaybackParamsNow();
        } catch (Exception ignored) {}
    }

    public void resetToDefaults(Context context) {
        this.currentMode = AudioMode.OFF;
        this.currentPreset = AudioPreset.NORMAL;
        this.speedMultiplier = 1.0f;
        this.trackSpeed = 1.0f;
        this.voicePitch = 1.0f;
        this.bassStrength = 600;
        this.reverbPreset = PresetReverb.PRESET_LARGEHALL;

        baseSpeed = 0f;
        pause();
        applyPlaybackParamsNow();

        if (presetReverb != null) {
            try {
                presetReverb.setPreset(reverbPreset);
                presetReverb.setEnabled(false);
            } catch (Exception ignored) {}
        }
        if (bassBoost != null) {
            try {
                bassBoost.setStrength(bassStrength);
                bassBoost.setEnabled(false);
            } catch (Exception ignored) {}
        }
        spatialAudioProcessor.setSpatialState(AudioMode.OFF, 0f, 0f, 1.0f);
        if (context != null) {
            saveState(context);
        }
    }

    public void start() {
        isRunning = true;
        if (bgHandler != null) {
            bgHandler.removeCallbacks(panRunnable);
            bgHandler.post(panRunnable);
        }
    }

    public void pause() {
        isRunning = false;
        if (bgHandler != null) {
            bgHandler.removeCallbacks(panRunnable);
        }
    }

    public void setMode(AudioMode mode) {
        this.currentMode = mode;
        switch (mode) {
            case OFF:
                baseSpeed = 0f;
                pause();
                if (presetReverb != null) {
                    try { presetReverb.setEnabled(false); } catch (Exception ignored) {}
                }
                if (bassBoost != null) {
                    try { bassBoost.setEnabled(false); } catch (Exception ignored) {}
                }
                spatialAudioProcessor.setSpatialState(AudioMode.OFF, 0f, 0f, 1.0f);
                break;
            case MODE_3D:
                baseSpeed = 0.040f;
                enableAudioFx(PresetReverb.PRESET_MEDIUMHALL);
                start();
                break;
            case MODE_8D:
                baseSpeed = 0.045f;
                enableAudioFx(reverbPreset);
                start();
                break;
            case MODE_16D:
                baseSpeed = 0.085f;
                enableAudioFx(PresetReverb.PRESET_LARGEROOM);
                start();
                break;
        }

        if (updateListener != null) {
            final float curAngle = angle;
            uiHandler.post(() -> {
                if (updateListener != null) updateListener.onSpatialUpdate(curAngle, 1.0f, 1.0f);
            });
        }
        saveStateAuto();
    }

    private void enableAudioFx(short preset) {
        if (presetReverb != null) {
            try {
                presetReverb.setPreset(preset);
                presetReverb.setEnabled(true);
            } catch (Exception ignored) {}
        }
        if (bassBoost != null) {
            try {
                bassBoost.setStrength(bassStrength);
                bassBoost.setEnabled(bassStrength > 0);
            } catch (Exception ignored) {}
        }
    }

    public AudioMode getMode() {
        return currentMode;
    }

    public AudioPreset getPreset() {
        return currentPreset;
    }

    public void applyPreset(AudioPreset preset) {
        this.currentPreset = preset;
        switch (preset) {
            case NORMAL:
                trackSpeed = 1.00f;
                voicePitch = 1.00f;
                speedMultiplier = 1.00f; // 0.5x UI orbit
                bassStrength = 600;
                reverbPreset = PresetReverb.PRESET_LARGEHALL;
                setMode(AudioMode.MODE_8D);
                break;
            case SLOWED_REVERB:
                trackSpeed = 0.82f;
                voicePitch = 0.82f;
                speedMultiplier = 0.80f; // 0.4x UI orbit
                bassStrength = 850;
                reverbPreset = PresetReverb.PRESET_LARGEHALL;
                setMode(AudioMode.MODE_8D);
                break;
            case NIGHTCORE:
                trackSpeed = 1.25f;
                voicePitch = 1.25f;
                speedMultiplier = 2.00f; // 1.0x UI orbit
                bassStrength = 500;
                reverbPreset = PresetReverb.PRESET_LARGEROOM;
                setMode(AudioMode.MODE_16D);
                break;
        }
        applyPlaybackParamsNow();
        saveStateAuto();
    }

    public void setTrackSpeed(float speed) {
        this.trackSpeed = Math.max(0.25f, Math.min(2.0f, speed));
        if (!bypassed) applyPlaybackParamsNow();
        saveStateAuto();
    }

    public float getTrackSpeed() {
        return trackSpeed;
    }

    public void setVoicePitch(float pitch) {
        this.voicePitch = Math.max(0.5f, Math.min(1.5f, pitch));
        if (!bypassed) applyPlaybackParamsNow();
        saveStateAuto();
    }

    public float getVoicePitch() {
        return voicePitch;
    }

    private void applyPlaybackParamsNow() {
        if (paramApplier != null) {
            paramApplier.applyPlaybackParams(trackSpeed, voicePitch);
        }
    }

    public void setSpeedMultiplier(float multiplier) {
        this.speedMultiplier = Math.max(0.1f, Math.min(3.0f, multiplier));
        saveStateAuto();
    }

    public float getSpeedMultiplier() {
        return speedMultiplier;
    }

    public void setBassStrength(int strength) {
        short target = (short) Math.max(0, Math.min(1000, strength));
        this.bassStrength = target;
        if (bassBoost != null) {
            try {
                bassBoost.setStrength(this.bassStrength);
                bassBoost.setEnabled(currentMode != AudioMode.OFF && this.bassStrength > 0);
            } catch (Exception ignored) {}
        }
        saveStateAuto();
    }

    public int getBassStrength() {
        return bassStrength;
    }

    public void setReverbPreset(short preset) {
        this.reverbPreset = preset;
        if (presetReverb != null) {
            try {
                presetReverb.setPreset(preset);
                presetReverb.setEnabled(currentMode != AudioMode.OFF);
            } catch (Exception ignored) {}
        }
        saveStateAuto();
    }

    public short getReverbPreset() {
        return reverbPreset;
    }

    public String getReverbPresetName() {
        switch (reverbPreset) {
            case PresetReverb.PRESET_LARGEHALL: return "Large Hall (Concert Hall)";
            case PresetReverb.PRESET_MEDIUMHALL: return "Medium Hall (Auditorium)";
            case PresetReverb.PRESET_LARGEROOM: return "Large Room (Studio)";
            case PresetReverb.PRESET_MEDIUMROOM: return "Medium Room (Acoustic)";
            case PresetReverb.PRESET_PLATE: return "Plate Reverb (Bright)";
            default: return "Concert Hall";
        }
    }

    private void applySpatialPanning() {
        if (currentMode == AudioMode.OFF) {
            spatialAudioProcessor.setSpatialState(AudioMode.OFF, 0f, 0f, 1.0f);
            if (updateListener != null) {
                uiHandler.post(() -> {
                    if (updateListener != null) updateListener.onSpatialUpdate(0f, 1.0f, 1.0f);
                });
            }
            return;
        }

        angle += (baseSpeed * speedMultiplier);
        if (angle > (2 * Math.PI)) {
            angle = (float) (angle - (2 * Math.PI));
        }

        float azimuth = angle;
        float elevation = 0.0f;
        float radius = 1.0f;
        float leftVol;
        float rightVol;
        float visualAngle = angle;

        if (currentMode == AudioMode.MODE_3D) {
            azimuth = (float) Math.sin(angle);
            elevation = 0.0f;
            radius = 1.2f;
            visualAngle = (float) (Math.PI * 0.5f - azimuth * (Math.PI * 0.44f));
            float norm = (azimuth + 1.0f) * 0.5f;
            leftVol = 0.06f + 0.94f * (1.0f - norm);
            rightVol = 0.06f + 0.94f * norm;
        } else if (currentMode == AudioMode.MODE_8D) {
            elevation = (float) (Math.sin(azimuth) * 0.15f);
            radius = 1.0f;
            visualAngle = angle;
            float sinVal = (float) Math.sin(azimuth);
            leftVol = 0.08f + 0.92f * ((1.0f - sinVal) / 2.0f);
            rightVol = 0.08f + 0.92f * ((1.0f + sinVal) / 2.0f);
        } else { // MODE_16D
            elevation = (float) (Math.sin(azimuth * 2.0) * (Math.PI / 3.0));
            radius = 1.0f + 0.25f * (float) Math.cos(azimuth * 3.0);
            visualAngle = angle;
            float sinVal = (float) Math.sin(azimuth);
            leftVol = 0.06f + 0.94f * ((1.0f - sinVal * (float) Math.cos(elevation)) / 2.0f);
            rightVol = 0.06f + 0.94f * ((1.0f + sinVal * (float) Math.cos(elevation)) / 2.0f);
        }

        spatialAudioProcessor.setSpatialState(currentMode, azimuth, elevation, radius);

        if (updateListener != null) {
            final float curAngle = visualAngle;
            final float l = leftVol;
            final float r = rightVol;
            uiHandler.post(() -> {
                if (updateListener != null) updateListener.onSpatialUpdate(curAngle, l, r);
            });
        }
    }

    public void release() {
        isRunning = false;
        if (bgHandler != null) {
            bgHandler.removeCallbacks(panRunnable);
        }
        if (bgThread != null) {
            bgThread.quitSafely();
            bgThread = null;
            bgHandler = null;
        }
        if (presetReverb != null) {
            try { presetReverb.release(); } catch (Exception ignored) {}
        }
        if (bassBoost != null) {
            try { bassBoost.release(); } catch (Exception ignored) {}
        }
    }
}
