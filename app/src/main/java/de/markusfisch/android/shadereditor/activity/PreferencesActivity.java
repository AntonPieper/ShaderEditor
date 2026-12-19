package de.markusfisch.android.shadereditor.activity;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;

import de.markusfisch.android.shadereditor.fragment.PreferencesFragment;

public class PreferencesActivity extends AbstractContentActivity {
	/** The key of the setting to scroll to. */
	public static final String SETTING = "setting";

	/** Opens the settings at the one of key. */
	@NonNull
	public static Intent at(@NonNull Context context, @NonNull String key) {
		return new Intent(context, PreferencesActivity.class)
				.putExtra(SETTING, key);
	}

	@Override
	protected Fragment defaultFragment() {
		return new PreferencesFragment();
	}
}
