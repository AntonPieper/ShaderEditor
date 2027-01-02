package de.markusfisch.android.shadereditor.activity.managers;

import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import java.io.File;
import java.util.ArrayList;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * The film of what Full screen shows, and over it, not in it, the red dot
 * with its seconds, which ends it, and what is to be known of it. A turn
 * and the way to the background end it too; what there is by then is handed
 * on once the screen is there again. Main thread only.
 */
public final class Filming {
	private record Ended(@Nullable File film, @Nullable Film.Problem problem) {
	}

	/** What a turn keeps: the film that nobody got yet, or null. */
	public static final class State extends ViewModel {
		final MutableLiveData<Ended> ended = new MutableLiveData<>();
	}

	// For a sentence or two.
	private static final int HINT_MILLIS = 6000;
	private static final int LEAST_MILLIS = 100;

	private final AppCompatActivity activity;
	private final ShaderView picture;
	private final View over;
	private final TextView dot;
	private final TextView hint;
	private final State state;
	private final Runnable count = this::count;
	private final Runnable hideHint = this::hideHint;
	private Consumer<File> onFilm = film -> {
	};
	private Runnable before = () -> {
	};
	// Of the film that is being made; one that ended may take a while still.
	@Nullable
	private Film.Listener current;

	Filming(@NonNull AppCompatActivity activity, @NonNull ShaderView picture) {
		this.activity = activity;
		this.picture = picture;
		over = activity.findViewById(R.id.film_over);
		dot = activity.findViewById(R.id.film_dot);
		hint = activity.findViewById(R.id.film_hint);
		dot.setOnClickListener(v -> end());
		ViewCompat.setOnApplyWindowInsetsListener(over, (v, insets) -> {
			place();
			return insets;
		});
		state = new ViewModelProvider(activity).get(State.class);
		state.ended.observe(activity, ended -> {
			if (ended != null) {
				state.ended.setValue(null);
				tell(ended);
			}
		});
	}

	/** Take what gets each film; its file goes after a day. */
	public void setOnFilm(@NonNull Consumer<File> onFilm) {
		this.onFilm = onFilm;
	}

	/** Take what is done before each film. */
	void setBefore(@NonNull Runnable before) {
		this.before = before;
	}

	/** As {@link ShaderView#canFilm()}. */
	@NonNull
	public Supplier<Boolean> isPossible() {
		return picture.canFilm();
	}

	/** Begin, in a file called name; false where it cannot, which it says. */
	boolean start(@NonNull String name) {
		before.run();
		// Not of this screen, which a turn may end before the film.
		var ended = state.ended;
		var listener = new Film.Listener() {
			@Override
			public void onBegun() {
				if (current == this) {
					place();
					dot.setVisibility(View.VISIBLE);
					showHint();
					count();
				}
			}

			@Override
			public void onEnded(@Nullable File film,
					@Nullable Film.Problem problem) {
				if (current == this) {
					hide();
				}
				ended.setValue(new Ended(film, problem));
			}
		};
		if (!picture.startFilm(name, listener)) {
			say(Film.Problem.FAILED);
			return false;
		}
		current = listener;
		return true;
	}

	void end() {
		picture.endFilm();
		hide();
	}

	private void hide() {
		current = null;
		dot.removeCallbacks(count);
		dot.setVisibility(View.GONE);
		hideHint();
	}

	private void showHint() {
		var says = new ArrayList<String>();
		if (!ShaderEditorApp.preferences.isFilmEndKnown()) {
			ShaderEditorApp.preferences.setFilmEndKnown();
			says.add(activity.getString(R.string.film_hint));
		}
		int heard = picture.withheldSound();
		if (heard != 0) {
			says.add(activity.getString(switch (heard) {
				case ShaderEngine.HEARS_MICROPHONE -> R.string.film_silent;
				case ShaderEngine.HEARS_PLAYBACK ->
						R.string.film_silent_playback;
				default -> R.string.film_silent_both;
			}));
		}
		if (!says.isEmpty()) {
			showHint(TextUtils.join("\n", says));
		}
	}

	private void showHint(@NonNull String says) {
		hint.setText(says);
		hint.setVisibility(View.VISIBLE);
		hint.postDelayed(hideHint, HINT_MILLIS);
	}

	private void hideHint() {
		hint.removeCallbacks(hideHint);
		hint.setVisibility(View.GONE);
	}

	// Seconds of the film, which may be slower than the clock on the wall.
	private void count() {
		long millis = picture.filmMillis();
		if (millis < 0) {
			// It ended by itself and is being written.
			return;
		} else if (millis >= Film.LONGEST / 1000000) {
			end();
			return;
		}
		int seconds = (int) (millis / 1000);
		dot.setText(String.valueOf(seconds));
		dot.setContentDescription(activity.getResources().getQuantityString(
				R.plurals.film_seconds, seconds, seconds));
		// The film's time stands between two pictures, a moment short of a
		// second too.
		dot.postDelayed(count, Math.max(LEAST_MILLIS, 1000 - millis % 1000));
		// After what stands there already.
		if (hint.getVisibility() != View.VISIBLE && picture.isFilmSlow() &&
				!ShaderEditorApp.preferences.isFilmSlowKnown()) {
			ShaderEditorApp.preferences.setFilmSlowKnown();
			showHint(activity.getString(R.string.film_slow));
		}
	}

	private void tell(@NonNull Ended ended) {
		if (ended.film != null) {
			onFilm.accept(ended.film);
		} else if (ended.problem != null) {
			say(ended.problem);
		}
	}

	void say(@NonNull Film.Problem problem) {
		Message.show(activity, switch (problem) {
			case SPACE -> R.string.film_no_space;
			case SHORT -> R.string.film_too_short;
			case FAILED, CAMERA, CONTEXT, SHADER -> R.string.film_failed;
		});
	}

	// Where Android's bars and a cutout leave room, also while they are away.
	private void place() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(over);
		if (insets == null) {
			return;
		}
		Insets taken = insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.displayCutout());
		int side = over.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen);
		var params = (ViewGroup.MarginLayoutParams) over.getLayoutParams();
		if (params.topMargin != taken.top ||
				params.leftMargin != side + taken.left ||
				params.rightMargin != side + taken.right) {
			params.setMargins(side + taken.left, taken.top,
					side + taken.right, 0);
			over.setLayoutParams(params);
		}
	}
}
