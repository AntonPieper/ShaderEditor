package de.markusfisch.android.shadereditor.fragment;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.service.ShaderDreamService;

// The settings' way to Android's page of screensavers, and what is set there.
final class ScreensaverRows {
	static final String TURN_ON = "screensaver_turn_on";

	private ScreensaverRows() {
	}

	// Hidden where Android has no such page.
	static void wire(@NonNull PreferenceFragmentCompat fragment) {
		Preference row = Objects.requireNonNull(
				fragment.findPreference(TURN_ON));
		Intent page = new Intent(Settings.ACTION_DREAM_SETTINGS);
		row.setVisible(page.resolveActivity(
				fragment.requireContext().getPackageManager()) != null);
		row.setOnPreferenceClickListener(preference -> {
			try {
				fragment.startActivity(page);
			} catch (ActivityNotFoundException e) {
				preference.setVisible(false);
			}
			return true;
		});
	}

	// The section's heading goes to the top, its rows under it.
	static void scrollTo(@NonNull PreferenceFragmentCompat fragment) {
		fragment.scrollToPreference("screensaver");
	}

	// Whether ours is the screensaver and is on; null where Android does
	// not tell. The names are Android's own, but not in its API.
	@Nullable
	static String state(@NonNull Context context) {
		ContentResolver settings = context.getContentResolver();
		String enabled;
		String components;
		try {
			enabled = Settings.Secure.getString(settings,
					"screensaver_enabled");
			components = Settings.Secure.getString(settings,
					"screensaver_components");
		} catch (SecurityException e) {
			return null;
		}
		if ("0".equals(enabled)) {
			return context.getString(R.string.screensaver_off);
		} else if (enabled == null || components == null) {
			return null;
		}
		ComponentName ours = new ComponentName(context,
				ShaderDreamService.class);
		for (String component : components.split(",")) {
			if (ours.equals(ComponentName.unflattenFromString(component))) {
				return context.getString(R.string.screensaver_on);
			}
		}
		return context.getString(R.string.screensaver_off);
	}
}
