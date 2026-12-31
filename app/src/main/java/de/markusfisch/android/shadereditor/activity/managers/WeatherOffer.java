package de.markusfisch.android.shadereditor.activity.managers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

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
	/** Whether it was shown on this screen, also before a turn. */
	public static final class Shown extends ViewModel {
		private boolean once;
	}

	private final FragmentActivity activity;
	private final Shown shown;
	@Nullable
	private Snackbar bar;

	public WeatherOffer(@NonNull FragmentActivity activity) {
		this.activity = activity;
		shown = new ViewModelProvider(activity).get(Shown.class);
	}

	/** Whether warning says that no place is set. */
	public static boolean isOf(@NonNull ProjectDiagnostic warning) {
		var said = warning.said();
		return said != null && said.kind() == Said.Kind.WEATHER_NO_PLACE;
	}

	public boolean isDue(@NonNull List<ProjectDiagnostic> reported) {
		return !shown.once && !ShaderEditorApp.preferences.isWeatherKnown() &&
				lacks(reported);
	}

	/** Take it away where a place is set by now, or another shader runs. */
	public void reported(@NonNull List<ProjectDiagnostic> reported) {
		if (bar != null && !lacks(reported)) {
			Message.dismiss(bar);
			bar = null;
		}
	}

	private static boolean lacks(@NonNull List<ProjectDiagnostic> reported) {
		for (var warning : reported) {
			if (isOf(warning)) {
				return true;
			}
		}
		return false;
	}

	public void show() {
		shown.once = true;
		bar = Message.make(activity,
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
