package com.donut4u.hearing;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.media.audiofx.NoiseSuppressor;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Listens with the phone microphone and plays the sound into the earbuds. */
public class AmpService extends Service {
    static final String ACTION_STOP = "com.donut4u.hearing.STOP";
    static final int RATE = 44100;
    static final int CHUNK = 441; // 10 milliseconds

    static volatile boolean running = false;
    static volatile int level = 0;      // 0 to 100, shown on the meter
    static volatile int volume = 30;    // 0 to 100
    static volatile int clarity = 30;   // 0 to 100
    static volatile int noise = 50;     // 0 to 100, how much steady noise is lowered
    static volatile String problem = "";
    static volatile int stopMinutes = 0; // 0 means never

    private volatile boolean stopFlag;
    private Thread worker;
    private AudioManager audio;
    private AudioDeviceCallback deviceCallback;
    private MediaSession session;
    private android.media.AudioFocusRequest focus;

    /** A small filter used for the clearer voice setting. */
    static final class Biquad {
        float b0 = 1, b1, b2, a1, a2, z1, z2;

        void highPass(float f) {
            double w = 2 * Math.PI * f / RATE, cs = Math.cos(w);
            double al = Math.sin(w) / (2 * 0.7071), a0 = 1 + al;
            b0 = (float) ((1 + cs) / 2 / a0);
            b1 = (float) (-(1 + cs) / a0);
            b2 = b0;
            a1 = (float) (-2 * cs / a0);
            a2 = (float) ((1 - al) / a0);
        }

        void peaking(float f, float db) {
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / RATE, cs = Math.cos(w);
            double al = Math.sin(w) / (2 * 0.9), a0 = 1 + al / A;
            b0 = (float) ((1 + al * A) / a0);
            b1 = (float) (-2 * cs / a0);
            b2 = (float) ((1 - al * A) / a0);
            a1 = b1;
            a2 = (float) ((1 - al / A) / a0);
        }

        float process(float x) {
            float y = b0 * x + z1;
            z1 = b1 * x - a1 * y + z2;
            z2 = b2 * x - a2 * y;
            return y;
        }
    }

    /** True when earbuds or a headset are connected, so the speaker will not squeal. */
    static boolean hasHeadphones(Context c) {
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case AudioDeviceInfo.TYPE_HEARING_AID:
                case 26: // TYPE_BLE_HEADSET
                    return true;
                default:
            }
        }
        return false;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (worker != null) return START_NOT_STICKY;
        startInForeground();
        audio = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (!hasHeadphones(this)) {
            problem = "no_headphones";
            stopSelf();
            return START_NOT_STICKY;
        }
        deviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (!hasHeadphones(AmpService.this)) {
                    problem = "no_headphones";
                    stopSelf();
                }
            }
        };
        audio.registerAudioDeviceCallback(deviceCallback, new Handler(Looper.getMainLooper()));
        focus = new android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(change -> { })
                .build();
        audio.requestAudioFocus(focus);
        session = new MediaSession(this, "donut4u");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPause() {
                problem = "removed";
                stopSelf();
            }

            @Override
            public void onStop() {
                problem = "removed";
                stopSelf();
            }
        });
        session.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(PlaybackState.STATE_PLAYING, 0, 1f).build());
        session.setActive(true);
        problem = "";
        running = true;
        worker = new Thread(this::loop, "amp");
        worker.start();
        return START_NOT_STICKY;
    }

    private void startInForeground() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "amp", "Sound amplifier", NotificationManager.IMPORTANCE_LOW));
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, AmpService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "amp")
                .setContentTitle("donut4u Hearing is on")
                .setContentText("Tap to open")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentIntent(open)
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(
                        android.R.drawable.ic_media_pause, "Stop", stop).build())
                .build();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE);
        } else {
            startForeground(1, n);
        }
    }

    private AudioDeviceInfo phoneMic() {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) return d;
        }
        return null;
    }

    private void loop() {
        AudioRecord rec = null;
        AudioTrack track = null;
        NoiseSuppressor suppressor = null;
        try {
            AudioFormat in = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build();
            AudioFormat out = new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build();

            int minRec = AudioRecord.getMinBufferSize(RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            rec = new AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(in)
                    .setBufferSizeInBytes(Math.max(minRec, CHUNK * 2 * 4))
                    .build();
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("The microphone is not ready.");
            }
            // Use the phone's own microphone, not the small one in the earbuds.
            AudioDeviceInfo mic = phoneMic();
            if (mic != null) rec.setPreferredDevice(mic);
            if (NoiseSuppressor.isAvailable()) {
                suppressor = NoiseSuppressor.create(rec.getAudioSessionId());
            }

            int minTrack = AudioTrack.getMinBufferSize(RATE,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    .setAudioFormat(out)
                    .setBufferSizeInBytes(Math.max(minTrack, CHUNK * 2 * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .build();

            rec.startRecording();
            track.play();

            short[] buffer = new short[CHUNK];
            short[] result = new short[CHUNK];
            Biquad highPass = new Biquad();
            Biquad presence = new Biquad();
            Biquad presence2 = new Biquad();
            int lastClarity = -1;
            float env = 0f, floor = 0.002f, gate = 1f;
            long startedAt = System.currentTimeMillis();
            while (!stopFlag) {
                if (stopMinutes > 0
                        && System.currentTimeMillis() - startedAt > stopMinutes * 60000L) {
                    problem = "timer";
                    break;
                }
                int n = rec.read(buffer, 0, CHUNK);
                if (n < 0) throw new IllegalStateException("Microphone error " + n);
                if (n == 0) continue;
                int c = clarity;
                if (c != lastClarity) {
                    lastClarity = c;
                    highPass.highPass(100f + c * 2.5f);  // cuts low rumble, 100 to 350 Hz
                    presence.peaking(1800f, c * 0.14f);  // lifts speech, up to +14 dB
                    presence2.peaking(3500f, c * 0.14f); // lifts consonants, up to +14 dB
                }
                float gain = (float) Math.pow(10, volume / 100.0 * 1.3)  // 1x to about 20x
                        * (1f + c / 100f * 1.5f);                    // makes up for the voice boost
                float cut = noise / 100f;
                float threshold = 1f + cut * 5f;
                float quiet = 1f - 0.85f * cut;
                int peak = 0;
                for (int i = 0; i < n; i++) {
                    float x = buffer[i] / 32768f;
                    // Follow the steady background noise and turn it down between voices.
                    float mag = Math.abs(x);
                    env += (mag > env ? 0.05f : 0.002f) * (mag - env);
                    floor += (env < floor ? 0.001f : 0.000002f) * (env - floor);
                    if (floor < 0.0005f) floor = 0.0005f;
                    float target = env < floor * threshold ? quiet : 1f;
                    gate += (target - gate) * (target > gate ? 0.02f : 0.0005f);
                    float y = presence2.process(presence.process(highPass.process(x))) * gate * gain;
                    // Soft limiter: only loud sounds are squeezed so they cannot hurt the ears.
                    float ay = Math.abs(y);
                    float o = ay <= 0.5f ? y : Math.signum(y)
                            * (0.5f + 0.4f * (float) Math.tanh((ay - 0.5f) / 0.4f));
                    result[i] = (short) (o * 32767f);
                    int a = Math.abs((int) buffer[i]);
                    if (a > peak) peak = a;
                }
                level = (int) Math.min(100, Math.sqrt(peak / 32768.0) * 100);
                track.write(result, 0, n);
            }
        } catch (Exception e) {
            problem = "error";
        } finally {
            level = 0;
            if (suppressor != null) suppressor.release();
            if (rec != null) {
                try { rec.stop(); } catch (Exception ignored) { }
                rec.release();
            }
            if (track != null) {
                try { track.stop(); } catch (Exception ignored) { }
                track.release();
            }
            new Handler(Looper.getMainLooper()).post(this::stopSelf);
        }
    }

    @Override
    public void onDestroy() {
        stopFlag = true;
        running = false;
        level = 0;
        if (audio != null && deviceCallback != null) {
            audio.unregisterAudioDeviceCallback(deviceCallback);
        }
        if (audio != null && focus != null) audio.abandonAudioFocusRequest(focus);
        if (session != null) {
            session.setActive(false);
            session.release();
        }
        super.onDestroy();
    }
}
