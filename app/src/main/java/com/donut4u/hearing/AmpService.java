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
    static volatile String problem = "";

    private volatile boolean stopFlag;
    private Thread worker;
    private AudioManager audio;
    private AudioDeviceCallback deviceCallback;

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
            float low = 0f;
            while (!stopFlag) {
                int n = rec.read(buffer, 0, CHUNK);
                if (n < 0) throw new IllegalStateException("Microphone error " + n);
                if (n == 0) continue;
                float gain = (float) Math.pow(10, volume / 100.0 * 1.1); // 1x to about 12x
                float boost = clarity / 100f * 2f;                       // more high sounds
                int peak = 0;
                for (int i = 0; i < n; i++) {
                    float x = buffer[i] / 32768f;
                    low += 0.19f * (x - low);
                    float y = (x + boost * (x - low)) * gain;
                    // Soft limiter: loud sounds are squeezed so they cannot hurt the ears.
                    float o = (float) Math.tanh(y) * 0.9f;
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
        super.onDestroy();
    }
}
