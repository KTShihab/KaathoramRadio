package com.kaathoram.radio;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

public class MainActivity extends AppCompatActivity implements RadioService.PlaybackStateListener {

    private TextView tvStatus;
    private Button btnPlay;
    private Button btnPause;
    private Button btnStop;

    private RadioService radioService;
    private boolean isBound = false;

    private final ServiceConnection connection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            RadioService.RadioBinder binder = (RadioService.RadioBinder) service;
            radioService = binder.getService();
            radioService.setPlaybackStateListener(MainActivity.this);
            isBound = true;

            // Reflect current state upon connecting
            if (radioService.isPlaying()) {
                onStateChanged(getString(R.string.status_playing));
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            radioService = null;
            isBound = false;
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        requestNotificationPermission();

        tvStatus = findViewById(R.id.tvStatus);
        btnPlay = findViewById(R.id.btnPlay);
        btnPause = findViewById(R.id.btnPause);
        btnStop = findViewById(R.id.btnStop);

        btnPlay.setOnClickListener(v -> {
            startRadioService(RadioService.ACTION_PLAY);
            if (isBound && radioService != null) {
                radioService.play();
            }
        });

        btnPause.setOnClickListener(v -> {
            if (isBound && radioService != null) {
                radioService.pause();
            }
        });

        btnStop.setOnClickListener(v -> {
            if (isBound && radioService != null) {
                radioService.stop();
            }
        });
    }

    private void startRadioService(String action) {
        Intent intent = new Intent(this, RadioService.class);
        intent.setAction(action);
        ContextCompat.startForegroundService(this, intent);
    }

    @Override
    protected void onStart() {
        super.onStart();
        Intent intent = new Intent(this, RadioService.class);
        bindService(intent, connection, Context.BIND_AUTO_CREATE);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (isBound) {
            if (radioService != null) {
                radioService.setPlaybackStateListener(null);
            }
            unbindService(connection);
            isBound = false;
        }
    }

    @Override
    public void onStateChanged(String statusText) {
        runOnUiThread(() -> {
            tvStatus.setText(statusText);
            // Accessibility announcement for TalkBack and Jieshuo
            tvStatus.announceForAccessibility(statusText);
        });
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.POST_NOTIFICATIONS}, 101);
            }
        }
    }
}
