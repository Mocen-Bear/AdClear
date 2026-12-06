package com.adoff.mock;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

public class SplashActivity extends Activity {

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView skip;
    private int remaining = 5;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (remaining > 0) {
                skip.setText("跳过 " + remaining);
                remaining--;
                handler.postDelayed(this, 1000);
            } else {
                openContent();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);
        skip = findViewById(R.id.skip);
        skip.setText("跳过 5");
        skip.setOnClickListener(v -> openContent());
        handler.postDelayed(tick, 1000);
    }

    private void openContent() {
        handler.removeCallbacksAndMessages(null);
        startActivity(new Intent(this, ContentActivity.class));
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
