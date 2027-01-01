package de.markusfisch.android.shadereditor.fragment;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;

import androidx.annotation.NonNull;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.preference.EditTextPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;

import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Address;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.weather.Town;
import de.markusfisch.android.shadereditor.weather.WeatherKeeper;
import de.markusfisch.android.shadereditor.widget.Message;

// The settings' rows of the weather: whose it is and who is asked.
final class WeatherRows {
	private WeatherRows() {
	}

	// Hidden where the app has no way to the network.
	static void wire(@NonNull PreferenceFragmentCompat fragment) {
		WeatherKeeper keeper = WeatherKeeper.get(fragment.requireContext());
		if (keeper == null) {
			row(fragment, "weather").setVisible(false);
			return;
		}
		Handler main = new Handler(Looper.getMainLooper());
		Preference place = row(fragment, "weather_place");
		place.setOnPreferenceClickListener(preference -> {
			WeatherSheet.show(fragment.requireContext());
			return true;
		});
		EditTextPreference server = (EditTextPreference) row(fragment,
				Preferences.WEATHER_SERVER);
		server.setOnBindEditTextListener(field -> {
			field.setInputType(InputType.TYPE_CLASS_TEXT |
					InputType.TYPE_TEXT_VARIATION_URI);
			field.setHint(Preferences.OPEN_METEO);
		});
		server.setOnPreferenceChangeListener((preference, typed) -> {
			String address = typed.toString().trim();
			if (!address.isEmpty() && Address.root(address) == null) {
				Message.show(fragment.requireActivity(),
						R.string.weather_server_https);
				return false;
			}
			// Asked once it is kept.
			main.post(keeper::tryAgain);
			return true;
		});
		server.setSummaryProvider(preference -> Uri.parse(
				ShaderEditorApp.preferences.getWeatherServer())
				.getAuthority());
		place.setSummaryProvider(preference -> {
			Town town = keeper.town();
			return town == null ? fragment.getString(R.string.state_off)
					: town.region().isEmpty()
					? WeatherSheet.name(fragment.requireContext(), town)
					: town.name() + ", " + town.region();
		});
		fragment.getLifecycle().addObserver(new DefaultLifecycleObserver() {
			private Runnable unwatch;

			// Reading the summary provider anew shows what it says now.
			private void update() {
				place.setSummaryProvider(place.getSummaryProvider());
			}

			@Override
			public void onStart(@NonNull LifecycleOwner owner) {
				unwatch = keeper.watch(() -> main.post(this::update));
				update();
			}

			@Override
			public void onStop(@NonNull LifecycleOwner owner) {
				unwatch.run();
			}
		});
	}

	@NonNull
	private static Preference row(@NonNull PreferenceFragmentCompat fragment,
			@NonNull String key) {
		return Objects.requireNonNull(fragment.findPreference(key));
	}
}
