package de.markusfisch.android.shadereditor.activity.managers;

import android.os.SystemClock;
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

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.film.Film;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.ShaderView;

/**
 * The film of what Full screen shows, and the red dot with its seconds,
 * which ends it. A turn and the way to the background end it too; what there
 * is by then is handed on once the screen is there again. Main thread only.
 */
public final class Filming {
	private record Ended(@Nullable File film, @Nullable Film.Problem problem) {
	}

	/** What a turn keeps: the film that nobody got yet, or null. */
	public static final class State extends ViewModel {
		final MutableLiveData<Ended> ended = new MutableLiveData<>();
	}

	private final AppCompatActivity activity;
	private final ShaderView picture;
	private final TextView dot;
	private final State state;
	private final Runnable count = this::count;
	private Consumer<File> onFilm = film -> {
	};
	// Of the film that is being made; one that ended may take a while still.
	@Nullable
	private Film.Listener current;
	private long begun;

	Filming(@NonNull AppCompatActivity activity, @NonNull ShaderView picture) {
		this.activity = activity;
		this.picture = picture;
		dot = activity.findViewById(R.id.film_dot);
		dot.setOnClickListener(v -> end());
		ViewCompat.setOnApplyWindowInsetsListener(dot, (v, insets) -> {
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

	/** As {@link ShaderView#canFilm()}. */
	@NonNull
	public Supplier<Boolean> isPossible() {
		return picture.canFilm();
	}

	/** Begin, in a file called name; false where it cannot, which it says. */
	boolean start(@NonNull String name) {
		// Not of this screen, which a turn may end before the film.
		var ended = state.ended;
		var listener = new Film.Listener() {
			@Override
			public void onBegun() {
				if (current == this) {
					begun = SystemClock.elapsedRealtime();
					place();
					dot.setVisibility(View.VISIBLE);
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
	}

	private void count() {
		long millis = SystemClock.elapsedRealtime() - begun;
		int seconds = (int) (millis / 1000);
		dot.setText(String.valueOf(seconds));
		dot.setContentDescription(activity.getResources().getQuantityString(
				R.plurals.film_seconds, seconds, seconds));
		dot.postDelayed(count, 1000 - millis % 1000);
	}

	private void tell(@NonNull Ended ended) {
		if (ended.film != null) {
			onFilm.accept(ended.film);
		} else if (ended.problem != null) {
			say(ended.problem);
		}
	}

	private void say(@NonNull Film.Problem problem) {
		Message.show(activity, switch (problem) {
			case SPACE -> R.string.film_no_space;
			case SHORT -> R.string.film_too_short;
			case FAILED -> R.string.film_failed;
		});
	}

	// Where Android's bars and a cutout leave room, also while they are away.
	private void place() {
		WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(dot);
		if (insets == null) {
			return;
		}
		Insets taken = insets.getInsetsIgnoringVisibility(
				WindowInsetsCompat.Type.systemBars() |
						WindowInsetsCompat.Type.displayCutout());
		int side = dot.getResources()
				.getDimensionPixelSize(R.dimen.se_margin_screen);
		var params = (ViewGroup.MarginLayoutParams) dot.getLayoutParams();
		if (params.topMargin != taken.top ||
				params.leftMargin != side + taken.left ||
				params.rightMargin != side + taken.right) {
			params.setMargins(side + taken.left, taken.top,
					side + taken.right, 0);
			dot.setLayoutParams(params);
		}
	}
}
