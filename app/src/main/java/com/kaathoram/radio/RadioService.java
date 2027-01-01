package com.kaathoram.radio;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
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
    public static final String ACTION_PAUSE = "com.kaathoram.radio.ACTION_PAUSE";
    public static final String ACTION_STOP = "com.kaathoram.radio.ACTION_STOP";

    private static final String CHANNEL_ID = "kaathoram_radio_channel";
    private static final int NOTIFICATION_ID = 101;

    // Live stream URLs (Kaathoram Radio)
    private static final String STREAM_URL = "https://centova92.instainternet.com/proxy/qeiobolf/stream";
    private static final String BACKUP_STREAM_URL = "http://centova92.instainternet.com:8102/stream";

    private ExoPlayer player;
    private boolean usingBackupStream = false;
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
        createNotificationChannel();
        initExoPlayer();
    }

    private void initExoPlayer() {
        DefaultHttpDataSource.Factory httpDataSourceFactory = new DefaultHttpDataSource.Factory()
                .setUserAgent("AccessibleRadioApp/1.0 (Linux; Android)")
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
                        stateText = player.isPlaying() ? getString(R.string.status_playing) : getString(R.string.status_paused);
                        break;
                    case Player.STATE_IDLE:
                    case Player.STATE_ENDED:
                    default:
                        stateText = getString(R.string.status_stopped);
                        break;
                }
                notifyStateChanged(stateText);
                updateNotification(stateText);
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                String stateText;
                if (isPlaying) {
                    stateText = getString(R.string.status_playing);
                } else if (player.getPlaybackState() == Player.STATE_BUFFERING) {
                    stateText = getString(R.string.status_buffering);
                } else {
                    stateText = getString(R.string.status_paused);
                }
                notifyStateChanged(stateText);
                updateNotification(stateText);
            }

            @Override
            public void onPlayerError(@NonNull PlaybackException error) {
                Log.e(TAG, "ExoPlayer Playback Error (" + (usingBackupStream ? "backup" : "primary") + "): " + error.getMessage(), error);
                if (!usingBackupStream) {
                    Log.w(TAG, "Switching to backup stream URL.");
                    usingBackupStream = true;
                    playStream(BACKUP_STREAM_URL);
                    return;
                }
                String errorText = getString(R.string.status_error);
                notifyStateChanged(errorText);
                updateNotification(errorText);
            }
        });
    }

    public void setPlaybackStateListener(PlaybackStateListener listener) {
        this.stateListener = listener;
    }

    private void notifyStateChanged(String stateText) {
        if (stateListener != null) {
            stateListener.onStateChanged(stateText);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            switch (intent.getAction()) {
                case ACTION_PLAY:
                    play();
                    break;
                case ACTION_PAUSE:
                    pause();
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
            return;
        }
        MediaItem mediaItem = MediaItem.fromUri(Uri.parse(url));
        player.setMediaItem(mediaItem);
        player.prepare();
        player.play();
    }

    public void play() {
        if (player == null) {
            initExoPlayer();
        }

        if (player.getPlaybackState() == Player.STATE_IDLE) {
            usingBackupStream = false;
            playStream(STREAM_URL);
        } else {
            player.play();
        }

        startForegroundWithNotification(getString(R.string.status_buffering));
    }

    public void pause() {
        if (player != null && player.isPlaying()) {
            player.pause();
            updateNotification(getString(R.string.status_paused));
        }
    }

    public void stop() {
        usingBackupStream = false;
        if (player != null) {
            player.stop();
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

        PendingIntent pausePendingIntent = PendingIntent.getService(
                this, 2, new Intent(this, RadioService.class).setAction(ACTION_PAUSE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        PendingIntent stopPendingIntent = PendingIntent.getService(
                this, 3, new Intent(this, RadioService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.station_title))
                .setContentText(statusText)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(pendingIntent)
                .addAction(android.R.drawable.ic_media_play, getString(R.string.action_play), playPendingIntent)
                .addAction(android.R.drawable.ic_media_pause, getString(R.string.action_pause), pausePendingIntent)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.action_stop), stopPendingIntent)
                .setOngoing(isPlaying())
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
        super.onDestroy();
        if (player != null) {
            player.release();
            player = null;
        }
    }
}
