package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;

import com.google.android.material.snackbar.Snackbar;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.fragment.WeatherSheet;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.widget.Message;

/**
 * Offers to set a place once a shader reads the weather and none is set, in
 * place of the warning. Once a screen, and never again after somebody took
 * it or swiped it away: the line in the code and the settings offer it too.
 */
public final class WeatherOffer {
	private final Activity activity;
	private boolean shown;

	public WeatherOffer(@NonNull Activity activity) {
		this.activity = activity;
	}

	/** Whether warning says that no place is set. */
	public static boolean isOf(@NonNull ProjectDiagnostic warning) {
		var said = warning.said();
		return said != null && said.kind() == Said.Kind.WEATHER_NO_PLACE;
	}

	public boolean isDue(@NonNull List<ProjectDiagnostic> reported) {
		if (shown || ShaderEditorApp.preferences.isWeatherKnown()) {
			return false;
		}
		for (var warning : reported) {
			if (isOf(warning)) {
				return true;
			}
		}
		return false;
	}

	public void show() {
		shown = true;
		var bar = Message.make(activity,
				activity.getText(R.string.weather_offer), Snackbar.LENGTH_LONG);
		bar.addCallback(new Snackbar.Callback() {
			@Override
			public void onDismissed(Snackbar gone, int event) {
				if (event == DISMISS_EVENT_SWIPE ||
						event == DISMISS_EVENT_ACTION) {
					ShaderEditorApp.preferences.setWeatherKnown();
				}
			}
		});
		Message.hold(bar.setAction(R.string.weather_set_place,
				v -> WeatherSheet.show(activity)));
	}
}
