package de.markusfisch.android.shadereditor.activity;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

public class SplashActivity extends AppCompatActivity {
	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);

		// It's important _not_ to inflate a layout file here
		// because that would happen after the app is fully
		// initialized what is too late.

		// A launch into the task where the app already runs, as the
		// package installer's "Open" and then the icon do, would put
		// a second main screen on top. Show the running one instead.
		if (!isTaskRoot() &&
				Intent.ACTION_MAIN.equals(getIntent().getAction())) {
			finish();
			return;
		}

		startActivity(new Intent(this, MainActivity.class));
		finish();
	}
}
