package com.adoff.mock;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public class ContentActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_content);
        findViewById(R.id.replay).setOnClickListener(v -> {
            startActivity(new Intent(this, SplashActivity.class));
            finish();
        });
    }
}
