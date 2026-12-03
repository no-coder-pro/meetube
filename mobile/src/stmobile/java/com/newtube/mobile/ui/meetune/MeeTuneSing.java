package com.newtube.mobile.ui.meetune;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;

import com.liskovsoft.smartyoutubetv2.tv.R;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Port of Auris's Sing feature (VocalCutProcessor + Classic / Band / Smart engines) for MeeTune,
 * enhanced with:
 * - 175 Hz - 8 kHz vocal band (preserves deeper bass/kick punch and crisp hi-hat/cymbal air),
 * - Adaptive side makeup gain scaled with effective cut + soft limiter (keeps backing music full),
 * - Per-sample parameter smoothing & seamless voice gate transitions (zero slider/gate clicks),
 * - Automatic live headphone <-> mono speaker output route detection.
 */
public final class MeeTuneSing {

    public enum Method {
        ORIGINAL(R.string.sing_method_original),
        BAND_LIMITED(R.string.sing_method_band),
        VOICE_GATE(R.string.sing_method_gate),
        SPECTRAL(R.string.sing_method_spectral);

        public final int labelRes;

        Method(int labelRes) {
            this.labelRes = labelRes;
        }

        public static Method fromName(@Nullable String name) {
            if (name != null) {
                for (Method m : values()) {
                    if (m.name().equals(name)) return m;
                }
            }
            return SPECTRAL;
        }
    }

    interface Engine {
        void configure(int sampleRate);
        void processSpan(float[] samples, int sampleCount, float cut);
        boolean isIdle();
        void reset();
    }

    private static final String PREFS = "meetune_sing";
    private static final String KEY_LEVEL = "level";
    private static final String KEY_METHOD = "method";

    private static volatile float sLevel = 0f;
    private static volatile Method sMethod = Method.SPECTRAL;
    private static volatile boolean sMonoSpeaker = false;
    private static volatile boolean sLoaded;
    private static volatile boolean sRouteWatched;
    private static final CopyOnWriteArrayList<Runnable> sListeners = new CopyOnWriteArrayList<>();

    private MeeTuneSing() {
    }

    public static void addListener(@NonNull Runnable listener) {
        sListeners.addIfAbsent(listener);
    }

    public static void removeListener(@NonNull Runnable listener) {
        sListeners.remove(listener);
    }

    private static void notifyListeners() {
        for (Runnable r : sListeners) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void ensureRouteWatcher(Context context) {
        if (sRouteWatched || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return;
        synchronized (MeeTuneSing.class) {
            if (sRouteWatched) return;
            try {
                Context app = context.getApplicationContext();
                AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.registerAudioDeviceCallback(new AudioDeviceCallback() {
                        @Override
                        public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                            refreshOutputRoute(app);
                        }

                        @Override
                        public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                            refreshOutputRoute(app);
                        }
                    }, null);
                    sRouteWatched = true;
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void refreshOutputRoute(Context context) {
        try {
            AudioManager am = (AudioManager)
                    context.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return;
            boolean externalStereo = false;
            for (AudioDeviceInfo dev : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = dev.getType();
                if (t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_DEVICE
                        || t == AudioDeviceInfo.TYPE_LINE_ANALOG
                        || t == AudioDeviceInfo.TYPE_LINE_DIGITAL) {
                    externalStereo = true;
                    break;
                }
            }
            sMonoSpeaker = !externalStereo;
        } catch (Throwable ignored) {
        }
    }

    private static void ensureLoaded(Context context) {
        ensureRouteWatcher(context);
        refreshOutputRoute(context);
        if (sLoaded) return;
        synchronized (MeeTuneSing.class) {
            if (sLoaded) return;
            SharedPreferences sp = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            sLevel = Math.max(0f, Math.min(1f, sp.getFloat(KEY_LEVEL, 0f)));
            sMethod = Method.fromName(sp.getString(KEY_METHOD, Method.SPECTRAL.name()));
            sLoaded = true;
        }
    }

    public static float getLevel(Context context) {
        ensureLoaded(context);
        return sLevel;
    }

    public static void setLevel(Context context, float level) {
        ensureLoaded(context);
        float clamped = Math.max(0f, Math.min(1f, level));
        sLevel = clamped;
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putFloat(KEY_LEVEL, clamped).apply();
        notifyListeners();
    }

    public static Method getMethod(Context context) {
        ensureLoaded(context);
        return sMethod;
    }

    public static void setMethod(Context context, Method method) {
        ensureLoaded(context);
        if (method == null) method = Method.VOICE_GATE;
        sMethod = method;
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_METHOD, method.name()).apply();
        notifyListeners();
    }

    @Nullable
    public static String summary(Context context) {
        ensureLoaded(context);
        if (sLevel <= 0.001f) return null;
        return context.getString(sMethod.labelRes) + " • " + Math.round(sLevel * 100f) + "%";
    }

    public static AudioProcessor processor(Context context) {
        ensureLoaded(context);
        return new Processor(context.getApplicationContext());
    }

    private static Engine engineFor(Method method) {
        switch (method) {
            case ORIGINAL:
                return new OriginalEngine();
            case BAND_LIMITED:
                return new BandLimitedEngine();
            case VOICE_GATE:
                return new VoiceGateEngine();
            case SPECTRAL:
            default:
                return new SpectralEngine();
        }
    }

    private static final class Processor extends BaseAudioProcessor {
        private final Context mAppContext;
        private volatile Engine mEngine = engineFor(sMethod);
        private Method mEngineMethod = sMethod;
        private int mSampleRate = 48_000;
        private float[] mSamples = new float[0];

        Processor(Context appContext) {
            mAppContext = appContext;
        }

        @NonNull
        @Override
        protected AudioFormat onConfigure(@NonNull AudioFormat inputAudioFormat) throws UnhandledAudioFormatException {
            ensureRouteWatcher(mAppContext);
            refreshOutputRoute(mAppContext);
            if ((inputAudioFormat.encoding != C.ENCODING_PCM_16BIT
                    && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
                    || inputAudioFormat.channelCount != 2) {
                return AudioFormat.NOT_SET;
            }
            if (inputAudioFormat.sampleRate > 0) {
                mSampleRate = inputAudioFormat.sampleRate;
                mEngine.configure(mSampleRate);
            }
            return inputAudioFormat;
        }

        @Override
        protected void onFlush() {
            mEngine.reset();
        }

        @Override
        protected void onReset() {
            mEngine.reset();
        }

        @Override
        public void queueInput(@NonNull ByteBuffer inputBuffer) {
            int remaining = inputBuffer.remaining();
            if (remaining <= 0) return;

            Method target = sMethod;
            if (target != mEngineMethod) {
                mEngineMethod = target;
                Engine next = engineFor(target);
                next.configure(mSampleRate);
                next.reset();
                mEngine = next;
            }

            float cut = sLevel;
            ByteBuffer outputBuffer = replaceOutputBuffer(remaining);
            if (!MeeTuneEq.isPlaying() || (cut <= 0.001f && mEngine.isIdle())) {
                outputBuffer.put(inputBuffer);
                outputBuffer.flip();
                return;
            }

            inputBuffer.order(ByteOrder.nativeOrder());
            outputBuffer.order(ByteOrder.nativeOrder());

            boolean isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT;
            int sampleCount = isFloat ? (remaining / 4) : (remaining / 2);
            if (mSamples.length < sampleCount) {
                mSamples = new float[sampleCount];
            }
            if (isFloat) {
                for (int i = 0; i < sampleCount; i++) {
                    mSamples[i] = inputBuffer.getFloat();
                }
            } else {
                for (int i = 0; i < sampleCount; i++) {
                    mSamples[i] = inputBuffer.getShort() / 32768.0f;
                }
            }
            int stereoSamples = sampleCount & ~1;
            mEngine.processSpan(mSamples, stereoSamples, cut);
            if (isFloat) {
                for (int i = 0; i < sampleCount; i++) {
                    outputBuffer.putFloat(mSamples[i]);
                }
            } else {
                for (int i = 0; i < sampleCount; i++) {
                    int v = Math.round(mSamples[i] * 32767.0f);
                    if (v > Short.MAX_VALUE) v = Short.MAX_VALUE;
                    else if (v < Short.MIN_VALUE) v = Short.MIN_VALUE;
                    outputBuffer.putShort((short) v);
                }
            }
            outputBuffer.flip();
        }
    }

    /** Classic: full-spectrum center cut with smooth parameter ramp, unity-to-2x makeup gain, and soft limiter. */
    private static final class OriginalEngine implements Engine {
        private static final double CUT_SMOOTH_MS = 12.0;
        private float smoothCut = 0f;
        private float cutSmoothA;

        OriginalEngine() {
            configure(48_000);
        }

        @Override
        public void configure(int sampleRate) {
            double sr = Math.max(8_000, sampleRate);
            cutSmoothA = (float) timeConst(CUT_SMOOTH_MS, sr);
        }

        @Override
        public boolean isIdle() {
            return smoothCut <= 0.0005f;
        }

        @Override
        public void reset() {
            smoothCut = 0f;
        }

        @Override
        public void processSpan(float[] samples, int sampleCount, float cut) {
            float targetCut = Math.max(0f, Math.min(1f, cut));
            boolean mono = sMonoSpeaker;
            for (int i = 0; i < sampleCount; i += 2) {
                smoothCut += cutSmoothA * (targetCut - smoothCut);
                float c = smoothCut;
                if (c <= 0.0005f) continue;
                float gain = 1f / (1f - 0.5f * c);
                float left = samples[i];
                float right = samples[i + 1];
                float mid = (left + right) * 0.5f;
                if (mono) {
                    float side = (left - right) * 0.5f;
                    float rem = (1f - c) * mid;
                    samples[i] = VoiceGateEngine.softLimit((rem + side) * gain);
                    samples[i + 1] = VoiceGateEngine.softLimit((rem + side * (2f * c - 1f)) * gain);
                } else {
                    samples[i] = VoiceGateEngine.softLimit((left - c * mid) * gain);
                    samples[i + 1] = VoiceGateEngine.softLimit((right - c * mid) * gain);
                }
            }
            if (targetCut <= 0.001f && smoothCut <= 0.0005f) smoothCut = 0f;
        }
    }

    /** Band: 175 Hz - 8 kHz 24dB/oct Linkwitz-Riley split + drum transient bypass + adaptive +2.2 dB side makeup. */
    private static final class BandLimitedEngine implements Engine {
        private static final double LOW_CUTOFF_HZ = 175.0;
        private static final double HIGH_CUTOFF_HZ = 8_000.0;
        private static final double ENV_FAST_MS = 1.0;
        private static final double ENV_SLOW_MS = 60.0;
        private static final double BYPASS_ATTACK_MS = 0.5;
        private static final double BYPASS_RELEASE_MS = 25.0;
        private static final double CUT_SMOOTH_MS = 12.0;
        private static final float TRANSIENT_RATIO = 3.0f;
        private static final float NOISE_FLOOR = 0.004f;
        private static final double SIDE_MAKEUP_DB = 2.2;

        private float b0, b1, b2, a1, a2;
        private float c0, c1, c2, d1, d2;
        private final float[] low1L = new float[4], low2L = new float[4];
        private final float[] low1R = new float[4], low2R = new float[4];
        private final float[] high1L = new float[4], high2L = new float[4];
        private final float[] high1R = new float[4], high2R = new float[4];
        private float envFast, envSlow, bypass, smoothCut;
        private float envFastA, envSlowA, bypassAttackA, bypassReleaseA, cutSmoothA, makeupComp;

        BandLimitedEngine() {
            configure(48_000);
        }

        @Override
        public void configure(int sampleRate) {
            double sr = Math.max(8_000, sampleRate);
            double[] low = computeLowpass(LOW_CUTOFF_HZ / sr);
            b0 = (float) low[0]; b1 = (float) low[1]; b2 = (float) low[2]; a1 = (float) low[3]; a2 = (float) low[4];
            double[] high = computeLowpass(HIGH_CUTOFF_HZ / sr);
            c0 = (float) high[0]; c1 = (float) high[1]; c2 = (float) high[2]; d1 = (float) high[3]; d2 = (float) high[4];
            envFastA = (float) timeConst(ENV_FAST_MS, sr);
            envSlowA = (float) timeConst(ENV_SLOW_MS, sr);
            bypassAttackA = (float) timeConst(BYPASS_ATTACK_MS, sr);
            bypassReleaseA = (float) timeConst(BYPASS_RELEASE_MS, sr);
            cutSmoothA = (float) timeConst(CUT_SMOOTH_MS, sr);
            makeupComp = (float) (Math.pow(10.0, SIDE_MAKEUP_DB / 20.0) - 1.0);
            reset();
        }

        @Override
        public boolean isIdle() {
            return smoothCut <= 0.0005f;
        }

        @Override
        public void reset() {
            Arrays.fill(low1L, 0f); Arrays.fill(low2L, 0f); Arrays.fill(low1R, 0f); Arrays.fill(low2R, 0f);
            Arrays.fill(high1L, 0f); Arrays.fill(high2L, 0f); Arrays.fill(high1R, 0f); Arrays.fill(high2R, 0f);
            envFast = 0f; envSlow = 0f; bypass = 0f; smoothCut = 0f;
        }

        @Override
        public void processSpan(float[] samples, int sampleCount, float cut) {
            float targetCut = Math.max(0f, Math.min(1f, cut));
            boolean mono = sMonoSpeaker;
            for (int i = 0; i < sampleCount; i += 2) {
                smoothCut += cutSmoothA * (targetCut - smoothCut);
                float l = samples[i];
                float r = samples[i + 1];
                float lowL = biquad(biquad(l, b0, b1, b2, a1, a2, low1L), b0, b1, b2, a1, a2, low2L);
                float lowR = biquad(biquad(r, b0, b1, b2, a1, a2, low1R), b0, b1, b2, a1, a2, low2R);
                float highL = l - biquad(biquad(l, c0, c1, c2, d1, d2, high1L), c0, c1, c2, d1, d2, high2L);
                float highR = r - biquad(biquad(r, c0, c1, c2, d1, d2, high1R), c0, c1, c2, d1, d2, high2R);
                float midL = l - lowL - highL;
                float midR = r - lowR - highR;
                float midMid = (midL + midR) * 0.5f;

                float mag = Math.abs(midMid);
                envFast += envFastA * (mag - envFast);
                envSlow += envSlowA * (mag - envSlow);
                float hit = envFast > Math.max(envSlow * TRANSIENT_RATIO, NOISE_FLOOR) ? 1f : 0f;
                float smooth = hit > bypass ? bypassAttackA : bypassReleaseA;
                bypass += smooth * (hit - bypass);

                if (smoothCut > 0.0005f) {
                    float effCut = smoothCut * (1f - bypass);
                    float sideGain = 1f + makeupComp * effCut;
                    float midSide = (midL - midR) * 0.5f;
                    float rem = (1f - effCut) * midMid;
                    if (mono) {
                        samples[i] = VoiceGateEngine.softLimit(lowL + highL + rem + midSide * sideGain);
                        samples[i + 1] = VoiceGateEngine.softLimit(lowR + highR + rem + midSide * sideGain * (2f * effCut - 1f));
                    } else {
                        samples[i] = VoiceGateEngine.softLimit(lowL + highL + rem + midSide * sideGain);
                        samples[i + 1] = VoiceGateEngine.softLimit(lowR + highR + rem - midSide * sideGain);
                    }
                }
            }
            if (targetCut <= 0.001f && smoothCut <= 0.0005f) smoothCut = 0f;
        }
    }

    /** Smart: 175 Hz - 8 kHz true bandpass, proportional transient bypass, adaptive +2.6 dB side makeup, seamless voice gate, soft limiter. */
    private static final class VoiceGateEngine implements Engine {
        private static final double LOW_CUTOFF_HZ = 175.0;
        private static final double HIGH_CUTOFF_HZ = 8_000.0;
        private static final double ENV_FAST_MS = 1.0;
        private static final double ENV_SLOW_MS = 60.0;
        private static final double BYPASS_ATTACK_MS = 0.5;
        private static final double BYPASS_RELEASE_MS = 25.0;
        private static final double CUT_SMOOTH_MS = 12.0;
        private static final float TRANSIENT_RATIO = 3.0f;
        private static final float TRANSIENT_SLOPE = 0.5f;
        private static final float NOISE_FLOOR = 0.004f;
        private static final double SIDE_MAKEUP_DB = 2.6;
        private static final float LIMIT_KNEE = 0.9f;
        private static final int VAD_DECIM = 4;
        private static final int VAD_WIN = 256;
        private static final int VAD_MIN_LAG = 18;
        private static final int VAD_MAX_LAG = 176;
        private static final int VAD_HOP = 256;
        private static final double VAD_ATTACK_MS = 50.0;
        private static final double VAD_RELEASE_MS = 400.0;
        private static final double VAD_VOICED_FLOOR = 0.35;

        private float b0, b1, b2, a1, a2;
        private float c0, c1, c2, d1, d2;
        private float e0, e1, e2, f1, f2;
        private final float[] low1L = new float[4], low2L = new float[4];
        private final float[] low1R = new float[4], low2R = new float[4];
        private final float[] high1L = new float[4], high2L = new float[4];
        private final float[] high1R = new float[4], high2R = new float[4];
        private final float[] mid1L = new float[4], mid2L = new float[4];
        private final float[] mid1R = new float[4], mid2R = new float[4];
        private float envFast, envSlow, bypass, voiceGate = 1f, smoothCut;
        private float envFastA, envSlowA, bypassAttackA, bypassReleaseA, vadAttackA, vadReleaseA, cutSmoothA, makeupComp;
        private final float[] vadRing = new float[VAD_WIN + VAD_MAX_LAG];
        private int vadPos, vadDecimCount, vadHopCount, vadFilled;

        VoiceGateEngine() {
            configure(48_000);
        }

        @Override
        public void configure(int sampleRate) {
            double sr = Math.max(8_000, sampleRate);
            double[] low = computeLowpass(LOW_CUTOFF_HZ / sr);
            b0 = (float) low[0]; b1 = (float) low[1]; b2 = (float) low[2]; a1 = (float) low[3]; a2 = (float) low[4];
            double[] top = computeLowpass(HIGH_CUTOFF_HZ / sr);
            c0 = (float) top[0]; c1 = (float) top[1]; c2 = (float) top[2]; d1 = (float) top[3]; d2 = (float) top[4];
            double[] hp = computeHighpass(LOW_CUTOFF_HZ / sr);
            e0 = (float) hp[0]; e1 = (float) hp[1]; e2 = (float) hp[2]; f1 = (float) hp[3]; f2 = (float) hp[4];
            envFastA = (float) timeConst(ENV_FAST_MS, sr);
            envSlowA = (float) timeConst(ENV_SLOW_MS, sr);
            bypassAttackA = (float) timeConst(BYPASS_ATTACK_MS, sr);
            bypassReleaseA = (float) timeConst(BYPASS_RELEASE_MS, sr);
            cutSmoothA = (float) timeConst(CUT_SMOOTH_MS, sr);
            double hopSec = VAD_HOP / sr;
            vadAttackA = (float) (1.0 - Math.exp(-hopSec / (VAD_ATTACK_MS / 1000.0)));
            vadReleaseA = (float) (1.0 - Math.exp(-hopSec / (VAD_RELEASE_MS / 1000.0)));
            makeupComp = (float) (Math.pow(10.0, SIDE_MAKEUP_DB / 20.0) - 1.0);
            reset();
        }

        @Override
        public boolean isIdle() {
            return smoothCut <= 0.0005f;
        }

        @Override
        public void reset() {
            Arrays.fill(low1L, 0f); Arrays.fill(low2L, 0f); Arrays.fill(low1R, 0f); Arrays.fill(low2R, 0f);
            Arrays.fill(high1L, 0f); Arrays.fill(high2L, 0f); Arrays.fill(high1R, 0f); Arrays.fill(high2R, 0f);
            Arrays.fill(mid1L, 0f); Arrays.fill(mid2L, 0f); Arrays.fill(mid1R, 0f); Arrays.fill(mid2R, 0f);
            envFast = 0f; envSlow = 0f; bypass = 0f; voiceGate = 1f; smoothCut = 0f;
            Arrays.fill(vadRing, 0f); vadPos = 0; vadDecimCount = 0; vadHopCount = 0; vadFilled = 0;
        }

        private static float softLimit(float x) {
            float a = Math.abs(x);
            if (a <= LIMIT_KNEE) return x;
            float over = (a - LIMIT_KNEE) / (1f - LIMIT_KNEE);
            return (x < 0f ? -1f : 1f) * (LIMIT_KNEE + (1f - LIMIT_KNEE) * (float) Math.tanh(over));
        }

        private void updateVoiceGate(float midMid) {
            vadDecimCount++;
            if (vadDecimCount >= VAD_DECIM) {
                vadDecimCount = 0;
                vadRing[vadPos] = midMid;
                vadPos = (vadPos + 1) % vadRing.length;
                if (vadFilled < vadRing.length) vadFilled++;
            } else {
                return;
            }
            vadHopCount++;
            if (vadHopCount < VAD_HOP / VAD_DECIM || vadFilled < vadRing.length) return;
            vadHopCount = 0;
            int len = vadRing.length;
            double r0 = 0.0;
            for (int i = 0; i < VAD_WIN; i++) {
                double x = vadRing[(vadPos - 1 - i + len * 2) % len];
                r0 += x * x;
            }
            if (r0 < 1e-9) return;
            double peak = 0.0;
            for (int lag = VAD_MIN_LAG; lag <= VAD_MAX_LAG; lag++) {
                double r = 0.0;
                for (int i = 0; i < VAD_WIN; i++) {
                    double a = vadRing[(vadPos - 1 - i + len * 2) % len];
                    double b = vadRing[(vadPos - 1 - i - lag + len * 3) % len];
                    r += a * b;
                }
                double norm = r / r0;
                if (norm > peak) peak = norm;
            }
            float target = (float) Math.max(0.0, Math.min(1.0, (peak - VAD_VOICED_FLOOR) / (1.0 - VAD_VOICED_FLOOR)));
            float smooth = target > voiceGate ? vadAttackA : vadReleaseA;
            voiceGate += smooth * (target - voiceGate);
        }

        @Override
        public void processSpan(float[] samples, int sampleCount, float cut) {
            float targetCut = Math.max(0f, Math.min(1f, cut));
            boolean mono = sMonoSpeaker;
            for (int i = 0; i < sampleCount; i += 2) {
                smoothCut += cutSmoothA * (targetCut - smoothCut);
                float l = samples[i];
                float r = samples[i + 1];
                float lowL = biquad(biquad(l, b0, b1, b2, a1, a2, low1L), b0, b1, b2, a1, a2, low2L);
                float lowR = biquad(biquad(r, b0, b1, b2, a1, a2, low1R), b0, b1, b2, a1, a2, low2R);
                float topL = biquad(biquad(l, c0, c1, c2, d1, d2, high1L), c0, c1, c2, d1, d2, high2L);
                float topR = biquad(biquad(r, c0, c1, c2, d1, d2, high1R), c0, c1, c2, d1, d2, high2R);
                float highL = l - topL;
                float highR = r - topR;
                float midL = biquad(biquad(topL, e0, e1, e2, f1, f2, mid1L), e0, e1, e2, f1, f2, mid2L);
                float midR = biquad(biquad(topR, e0, e1, e2, f1, f2, mid1R), e0, e1, e2, f1, f2, mid2R);
                float midMid = (midL + midR) * 0.5f;

                float mag = Math.abs(midMid);
                envFast += envFastA * (mag - envFast);
                envSlow += envSlowA * (mag - envSlow);
                float ratio = envSlow > NOISE_FLOOR ? envFast / envSlow : 0f;
                float target = Math.max(0f, Math.min(1f, (ratio - TRANSIENT_RATIO) * TRANSIENT_SLOPE));
                float smooth = target > bypass ? bypassAttackA : bypassReleaseA;
                bypass += smooth * (target - bypass);

                updateVoiceGate(midMid);

                if (smoothCut > 0.0005f) {
                    float effCut = smoothCut * (1f - bypass) * voiceGate;
                    float sideGain = 1f + makeupComp * effCut;
                    float midSide = (midL - midR) * 0.5f;
                    float rem = (1f - effCut) * midMid;
                    if (mono) {
                        samples[i] = softLimit(lowL + highL + rem + midSide * sideGain);
                        samples[i + 1] = softLimit(lowR + highR + rem + midSide * sideGain * (2f * effCut - 1f));
                    } else {
                        samples[i] = softLimit(lowL + highL + rem + midSide * sideGain);
                        samples[i + 1] = softLimit(lowR + highR + rem - midSide * sideGain);
                    }
                }
            }
            if (targetCut <= 0.001f && smoothCut <= 0.0005f) smoothCut = 0f;
        }
    }

    /**
     * Pro (Real-Time Spectral STFT): 1024-pt Radix-2 FFT with 50% overlap-add sqrt-Hann windows.
     * Evaluates per-bin stereo center coherence across 140 Hz - 9.5 kHz, cuts only dead-center
     * vocal bins via temporally-smoothed Wiener soft masking, preserves stereo instruments with
     * adaptive +2.4 dB side makeup, and applies mono-speaker phase protection at the bin level.
     */
    private static final class SpectralEngine implements Engine {
        private static final int N = 1024;
        private static final int HOP = N / 2;
        private static final int BINS = N / 2 + 1;
        private static final double LOW_START_HZ = 140.0;
        private static final double LOW_FULL_HZ = 210.0;
        private static final double HIGH_FULL_HZ = 7_500.0;
        private static final double HIGH_END_HZ = 9_500.0;
        private static final double SIDE_MAKEUP_DB = 2.4;
        private static final double CUT_SMOOTH_MS = 12.0;

        private static final float[] WIN = new float[N];
        private static final int[] BIT_REV = new int[N];
        private static final float[] COS_TBL = new float[N / 2];
        private static final float[] SIN_TBL = new float[N / 2];

        static {
            int bits = Integer.numberOfTrailingZeros(N);
            for (int i = 0; i < N; i++) {
                WIN[i] = (float) Math.sin(Math.PI * (i + 0.5) / N);
                BIT_REV[i] = Integer.reverse(i) >>> (32 - bits);
            }
            for (int i = 0; i < N / 2; i++) {
                double ang = 2.0 * Math.PI * i / N;
                COS_TBL[i] = (float) Math.cos(ang);
                SIN_TBL[i] = (float) Math.sin(ang);
            }
        }

        private final float[] bandWeight = new float[BINS];
        private final float[] binCenter = new float[BINS];
        private final float[] inL = new float[N];
        private final float[] inR = new float[N];
        private final float[] olaL = new float[N];
        private final float[] olaR = new float[N];
        private final float[] outL = new float[HOP];
        private final float[] outR = new float[HOP];
        private final float[] reL = new float[N];
        private final float[] imL = new float[N];
        private final float[] reR = new float[N];
        private final float[] imR = new float[N];

        private int hopPos = 0;
        private float smoothCut = 0f;
        private float cutSmoothA;
        private float makeupComp;

        SpectralEngine() {
            configure(48_000);
        }

        @Override
        public void configure(int sampleRate) {
            double sr = Math.max(8_000, sampleRate);
            double binHz = sr / N;
            for (int k = 0; k < BINS; k++) {
                double f = k * binHz;
                double w;
                if (f <= LOW_START_HZ || f >= HIGH_END_HZ) {
                    w = 0.0;
                } else if (f < LOW_FULL_HZ) {
                    double t = (f - LOW_START_HZ) / (LOW_FULL_HZ - LOW_START_HZ);
                    w = t * t * (3.0 - 2.0 * t);
                } else if (f > HIGH_FULL_HZ) {
                    double t = (HIGH_END_HZ - f) / (HIGH_END_HZ - HIGH_FULL_HZ);
                    w = t * t * (3.0 - 2.0 * t);
                } else {
                    w = 1.0;
                }
                bandWeight[k] = (float) w;
            }
            cutSmoothA = (float) timeConst(CUT_SMOOTH_MS, sr);
            makeupComp = (float) (Math.pow(10.0, SIDE_MAKEUP_DB / 20.0) - 1.0);
            reset();
        }

        @Override
        public boolean isIdle() {
            return smoothCut <= 0.0005f;
        }

        @Override
        public void reset() {
            Arrays.fill(inL, 0f);
            Arrays.fill(inR, 0f);
            Arrays.fill(olaL, 0f);
            Arrays.fill(olaR, 0f);
            Arrays.fill(outL, 0f);
            Arrays.fill(outR, 0f);
            Arrays.fill(binCenter, 0f);
            hopPos = 0;
            smoothCut = 0f;
        }

        @Override
        public void processSpan(float[] samples, int sampleCount, float cut) {
            float targetCut = Math.max(0f, Math.min(1f, cut));
            boolean mono = sMonoSpeaker;
            for (int i = 0; i < sampleCount; i += 2) {
                smoothCut += cutSmoothA * (targetCut - smoothCut);
                inL[HOP + hopPos] = samples[i];
                inR[HOP + hopPos] = samples[i + 1];
                samples[i] = VoiceGateEngine.softLimit(outL[hopPos]);
                samples[i + 1] = VoiceGateEngine.softLimit(outR[hopPos]);
                hopPos++;
                if (hopPos == HOP) {
                    processFrame(smoothCut, mono);
                    System.arraycopy(olaL, 0, outL, 0, HOP);
                    System.arraycopy(olaR, 0, outR, 0, HOP);
                    System.arraycopy(olaL, HOP, olaL, 0, HOP);
                    System.arraycopy(olaR, HOP, olaR, 0, HOP);
                    Arrays.fill(olaL, HOP, N, 0f);
                    Arrays.fill(olaR, HOP, N, 0f);
                    System.arraycopy(inL, HOP, inL, 0, HOP);
                    System.arraycopy(inR, HOP, inR, 0, HOP);
                    hopPos = 0;
                }
            }
            if (targetCut <= 0.001f && smoothCut <= 0.0005f) smoothCut = 0f;
        }

        private void processFrame(float c, boolean mono) {
            for (int n = 0; n < N; n++) {
                float w = WIN[n];
                reL[n] = inL[n] * w;
                imL[n] = 0f;
                reR[n] = inR[n] * w;
                imR[n] = 0f;
            }
            fft(reL, imL, false);
            fft(reR, imR, false);

            for (int k = 0; k < BINS; k++) {
                float bw = bandWeight[k];
                if (bw <= 0f || c <= 0.0005f) continue;

                float lRe = reL[k], lIm = imL[k];
                float rRe = reR[k], rIm = imR[k];
                float mRe = (lRe + rRe) * 0.5f;
                float mIm = (lIm + rIm) * 0.5f;
                float sRe = (lRe - rRe) * 0.5f;
                float sIm = (lIm - rIm) * 0.5f;

                float magM2 = mRe * mRe + mIm * mIm;
                float magS2 = sRe * sRe + sIm * sIm;
                float centerRatio = magM2 / (magM2 + magS2 + 1e-12f);

                float prev = binCenter[k];
                float alpha = centerRatio > prev ? 0.55f : 0.25f;
                float smoothed = prev + alpha * (centerRatio - prev);
                binCenter[k] = smoothed;

                float vp = Math.max(0f, Math.min(1f, (smoothed - 0.30f) / 0.70f));
                vp = vp * vp * (3f - 2f * vp);
                float binCut = c * vp * bw;
                float rem = 1f - binCut;
                float sideGain = 1f + makeupComp * binCut;

                float outLRe = rem * mRe + sideGain * sRe;
                float outLIm = rem * mIm + sideGain * sIm;
                float outRRe;
                float outRIm;
                if (mono) {
                    float monoSign = 2f * binCut - 1f;
                    outRRe = rem * mRe + sideGain * monoSign * sRe;
                    outRIm = rem * mIm + sideGain * monoSign * sIm;
                } else {
                    outRRe = rem * mRe - sideGain * sRe;
                    outRIm = rem * mIm - sideGain * sIm;
                }

                reL[k] = outLRe;
                imL[k] = outLIm;
                reR[k] = outRRe;
                imR[k] = outRIm;
                if (k > 0 && k < N / 2) {
                    int mirror = N - k;
                    reL[mirror] = outLRe;
                    imL[mirror] = -outLIm;
                    reR[mirror] = outRRe;
                    imR[mirror] = -outRIm;
                }
            }

            fft(reL, imL, true);
            fft(reR, imR, true);

            for (int n = 0; n < N; n++) {
                float w = WIN[n];
                olaL[n] += reL[n] * w;
                olaR[n] += reR[n] * w;
            }
        }

        private static void fft(float[] re, float[] im, boolean inverse) {
            for (int i = 0; i < N; i++) {
                int j = BIT_REV[i];
                if (j > i) {
                    float tr = re[i]; re[i] = re[j]; re[j] = tr;
                    float ti = im[i]; im[i] = im[j]; im[j] = ti;
                }
            }
            for (int len = 2; len <= N; len <<= 1) {
                int half = len >>> 1;
                int step = N / len;
                for (int i = 0; i < N; i += len) {
                    int tw = 0;
                    for (int j = 0; j < half; j++) {
                        float wr = COS_TBL[tw];
                        float wi = inverse ? SIN_TBL[tw] : -SIN_TBL[tw];
                        tw += step;
                        int u = i + j;
                        int v = u + half;
                        float vr = re[v] * wr - im[v] * wi;
                        float vi = re[v] * wi + im[v] * wr;
                        re[v] = re[u] - vr;
                        im[v] = im[u] - vi;
                        re[u] += vr;
                        im[u] += vi;
                    }
                }
            }
            if (inverse) {
                float invN = 1.0f / N;
                for (int i = 0; i < N; i++) {
                    re[i] *= invN;
                    im[i] *= invN;
                }
            }
        }
    }

    private static float biquad(float x, float b0, float b1, float b2, float a1, float a2, float[] st) {
        float y = b0 * x + b1 * st[0] + b2 * st[1] - a1 * st[2] - a2 * st[3];
        st[1] = st[0]; st[0] = x; st[3] = st[2]; st[2] = y;
        return y;
    }

    private static double[] computeLowpass(double normalized) {
        double n = Math.max(0.0001, Math.min(0.4999, normalized));
        double w0 = 2.0 * Math.PI * n;
        double alpha = Math.sin(w0) / (2.0 * 0.70710678);
        double a0inv = 1.0 / (1.0 + alpha);
        return new double[] {
                ((1.0 - Math.cos(w0)) / 2.0) * a0inv,
                (1.0 - Math.cos(w0)) * a0inv,
                ((1.0 - Math.cos(w0)) / 2.0) * a0inv,
                (-2.0 * Math.cos(w0)) * a0inv,
                (1.0 - alpha) * a0inv
        };
    }

    private static double[] computeHighpass(double normalized) {
        double n = Math.max(0.0001, Math.min(0.4999, normalized));
        double w0 = 2.0 * Math.PI * n;
        double alpha = Math.sin(w0) / (2.0 * 0.70710678);
        double a0inv = 1.0 / (1.0 + alpha);
        return new double[] {
                ((1.0 + Math.cos(w0)) / 2.0) * a0inv,
                -(1.0 + Math.cos(w0)) * a0inv,
                ((1.0 + Math.cos(w0)) / 2.0) * a0inv,
                (-2.0 * Math.cos(w0)) * a0inv,
                (1.0 - alpha) * a0inv
        };
    }

    private static double timeConst(double ms, double sr) {
        return 1.0 - Math.exp(-1.0 / (ms / 1000.0 * sr));
    }
}
