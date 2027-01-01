package com.kaathoram.radio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

public class RadioService extends Service {

    private static final String TAG = "RadioService";

    public static final String ACTION_PLAY = "com.kaathoram.radio.ACTION_PLAY";
    public static final String ACTION_STOP = "com.kaathoram.radio.ACTION_STOP";

    private static final String CHANNEL_ID = "kaathoram_radio_channel";
    private static final int NOTIFICATION_ID = 101;

    // Live stream URLs (Kaathoram Radio)
    private static final String STREAM_URL = "https://centova92.instainternet.com/proxy/qeiobolf/stream";
    private static final String BACKUP_STREAM_URL = "http://centova92.instainternet.com:8102/stream";

    // Auto-reconnect backoff delays (ms)
    private static final long[] RECONNECT_DELAYS_MS = {3000L, 5000L, 10000L, 15000L, 30000L};

    private ExoPlayer player;
    private boolean usingBackupStream = false;
    private boolean userWantsPlayback = false;
    private int retryAttempt = 0;
    private String currentStatusText;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable reconnectRunnable = new Runnable() {
        @Override
        public void run() {
            if (!userWantsPlayback) {
                return;
            }
            Log.i(TAG, "Auto-reconnecting to primary stream (attempt " + (retryAttempt + 1) + ")");
            usingBackupStream = false;
            playStream(STREAM_URL);
        }
    };

    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean isNetworkCallbackRegistered = false;

    private final IBinder binder = new RadioBinder();
    private PlaybackStateListener stateListener;

    public interface PlaybackStateListener {
        void onStateChanged(String statusText);
    }

    public class RadioBinder extends Binder {
        public RadioService getService() {
            return RadioService.this;
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        currentStatusText = getString(R.string.status_stopped);
        createNotificationChannel();
        initExoPlayer();
        registerNetworkCallback();
    }

    private void initExoPlayer() {
        DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("KaathoramRadio/1.0 (Linux; Android)")
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(15000);

        DefaultMediaSourceFactory mediaSourceFactory = new DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpDataSourceFactory);

        AudioAttributes audioAttributes = new AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build();

        player = new ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .setAudioAttributes(audioAttributes, true)
                .setWakeMode(C.WAKE_MODE_NETWORK)
                .build();

        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                String stateText;
                switch (playbackState) {
                    case Player.STATE_BUFFERING:
                        stateText = getString(R.string.status_buffering);
                        break;
                    case Player.STATE_READY:
                        if (player.isPlaying()) {
                            resetReconnectState();
                            stateText = getString(R.string.status_playing);
                        } else {
                            stateText = userWantsPlayback
                                    ? getString(R.string.status_buffering)
                                    : getString(R.string.status_stopped);
                        }
                        break;
                    case Player.STATE_ENDED:
                        if (userWantsPlayback) {
                            stateText = getString(R.string.status_reconnecting);
                            scheduleReconnect();
                        } else {
                            stateText = getString(R.string.status_stopped);
                        }
                        break;
                    case Player.STATE_IDLE:
                    default:
                        stateText = userWantsPlayback
                                ? getString(R.string.status_reconnecting)
                                : getString(R.string.status_stopped);
                        break;
                }
                updateStatus(stateText);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                String stateText;
                if (isPlaying) {
                    resetReconnectState();
                    stateText = getString(R.string.status_playing);
                } else if (userWantsPlayback) {
                    stateText = (player.getPlaybackState() == Player.STATE_BUFFERING)
                            ? getString(R.string.status_buffering)
                            : getString(R.string.status_reconnecting);
                } else {
                    stateText = getString(R.string.status_stopped);
                }
                updateStatus(stateText);
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                Log.e(TAG, "ExoPlayer Playback Error (" + (usingBackupStream ? "backup" : "primary") + "): " + error.getMessage(), error);
                if (!userWantsPlayback) {
                    return;
                }
                if (!usingBackupStream) {
                    Log.w(TAG, "Switching to backup stream URL.");
                    usingBackupStream = true;
                    updateStatus(getString(R.string.status_reconnecting));
                    playStream(BACKUP_STREAM_URL);
                    return;
                }
                updateStatus(getString(R.string.status_reconnecting));
                scheduleReconnect();
            }
        });
    }

    private void registerNetworkCallback() {
        connectivityManager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connectivityManager == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                mainHandler.post(() -> {
                    if (userWantsPlayback && (player == null || !player.isPlaying())) {
                        Log.i(TAG, "Network available, reconnecting stream.");
                        cancelReconnect();
                        retryAttempt = 0;
                        usingBackupStream = false;
                        updateStatus(getString(R.string.status_buffering));
                        playStream(STREAM_URL);
                    }
                });
            }

            @Override
            public void onLost(@NonNull Network network) {
                mainHandler.post(() -> {
                    if (userWantsPlayback) {
                        Log.w(TAG, "Network lost, waiting to reconnect.");
                        updateStatus(getString(R.string.status_reconnecting));
                    }
                });
            }
        };
        try {
            connectivityManager.registerDefaultNetworkCallback(networkCallback);
            isNetworkCallbackRegistered = true;
        } catch (Exception e) {
            Log.w(TAG, "Could not register network callback: " + e.getMessage());
        }
    }

    private void unregisterNetworkCallback() {
        if (connectivityManager != null && networkCallback != null && isNetworkCallbackRegistered) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception e) {
                Log.w(TAG, "Could not unregister network callback: " + e.getMessage());
            }
            isNetworkCallbackRegistered = false;
        }
    }

    private void scheduleReconnect() {
        if (!userWantsPlayback) {
            return;
        }
        cancelReconnect();
        long delayMs = RECONNECT_DELAYS_MS[Math.min(retryAttempt, RECONNECT_DELAYS_MS.length - 1)];
        retryAttempt++;
        Log.i(TAG, "Scheduling auto-reconnect in " + delayMs + "ms");
        mainHandler.postDelayed(reconnectRunnable, delayMs);
    }

    private void cancelReconnect() {
        mainHandler.removeCallbacks(reconnectRunnable);
    }

    private void resetReconnectState() {
        cancelReconnect();
        retryAttempt = 0;
    }

    public void setPlaybackStateListener(PlaybackStateListener listener) {
        this.stateListener = listener;
    }

    public String getCurrentStatusText() {
        return currentStatusText != null ? currentStatusText : getString(R.string.status_stopped);
    }

    private void updateStatus(String stateText) {
        if (stateText == null || stateText.equals(currentStatusText)) {
            return;
        }
        currentStatusText = stateText;
        if (stateListener != null) {
            stateListener.onStateChanged(stateText);
        }
        if (userWantsPlayback) {
            updateNotification(stateText);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_PLAY:
                    play();
                    break;
                case ACTION_STOP:
                    stop();
                    break;
            }
        }
        return START_NOT_STICKY;
    }

    private void playStream(String url) {
        if (player == null) {
            initExoPlayer();
        }
        MediaItem mediaItem = MediaItem.fromUri(Uri.parse(url));
        player.setMediaItem(mediaItem);
        player.prepare();
        player.play();
    }

    public void play() {
        userWantsPlayback = true;
        cancelReconnect();
        retryAttempt = 0;

        if (player == null) {
            initExoPlayer();
        }

        String initialStatus = player.isPlaying()
                ? getString(R.string.status_playing)
                : getString(R.string.status_buffering);

        startForegroundWithNotification(initialStatus);

        if (player.getPlaybackState() == Player.STATE_IDLE || player.getPlaybackState() == Player.STATE_ENDED) {
            usingBackupStream = false;
            updateStatus(getString(R.string.status_buffering));
            playStream(STREAM_URL);
        } else if (!player.isPlaying()) {
            player.play();
        }
    }

    public void stop() {
        userWantsPlayback = false;
        usingBackupStream = false;
        resetReconnectState();

        if (player != null) {
            player.stop();
        }

        String stoppedText = getString(R.string.status_stopped);
        currentStatusText = stoppedText;
        if (stateListener != null) {
            stateListener.onStateChanged(stoppedText);
        }

        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    public boolean isPlaying() {
        return player != null && player.isPlaying();
    }

    private void startForegroundWithNotification(String statusText) {
        Notification notification = buildNotification(statusText);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private Notification buildNotification(String statusText) {
        Intent notificationIntent = new Intent(this, MainActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(
                this, 0, notificationIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        PendingIntent playPendingIntent = PendingIntent.getService(
                this, 1, new Intent(this, RadioService.class).setAction(ACTION_PLAY),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 2, new Intent(this, RadioService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.station_title))
                .setContentText(statusText)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pendingIntent)
                .addAction(android.R.drawable.ic_media_play, getString(R.string.action_play), playPendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.action_stop), stopPendingIntent)
                .setOngoing(userWantsPlayback)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void updateNotification(String statusText) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(statusText));
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription(getString(R.string.notification_channel_desc));
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onDestroy() {
        userWantsPlayback = false;
        resetReconnectState();
        unregisterNetworkCallback();
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
