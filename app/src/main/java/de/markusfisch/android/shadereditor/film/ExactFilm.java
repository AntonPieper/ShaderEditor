package de.markusfisch.android.shadereditor.film;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Consumer;

import java.io.File;

import de.markusfisch.android.shadereditor.opengl.EngineHost;
import de.markusfisch.android.shadereditor.opengl.ExactRun;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

/**
 * A film drawn picture by picture: picture n shows the shader at n / fps
 * seconds, however long the phone takes for it. All of it or none. Main
 * thread. See ShaderView.startExactFilm().
 */
public final class ExactFilm {
	/**
	 * @param seconds how long the film is
	 * @param day     how many times as fast as time the clock on the wall goes
	 */
	public record Shot(int fps, int seconds, double day,
			@NonNull ExactRun.Start start) {
	}

	public interface Listener extends Film.Listener {
		/** So many of all are drawn. */
		void onPicture(int drawn, int all);
	}

	private ExactFilm() {
	}

	/**
	 * Begins one in a file called name, of a picture of width x height. To
	 * give it up, end the run: the listener is told of neither a film nor a
	 * problem. Null where the device has no encoder for it.
	 *
	 * @param host   of the view that shows the shader
	 * @param run    that draws it
	 * @param all    how many pictures it has
	 * @param rate   of its sound, 0 for none
	 * @param shader see ShaderEngine.again()
	 * @param sound  the film that has its sound, null to make it, and what of
	 *               its picture ran smoothly
	 */
	@Nullable
	public static ExactRun start(@NonNull EngineHost host,
			@NonNull String name, @NonNull ExactRun run, int all, int width,
			int height, int rate, @NonNull Consumer<ShaderEngine> shader,
			@Nullable File sound, @NonNull Listener listener) {
		var film = Film.of(width, height, sound != null ? 0 : rate, run.fps(),
				run.lasts(all), host.context(), name, run::end,
				listener);
		if (film == null) {
			return null;
		}
		film.recorded = sound;
		film.gaps = run::lacks;
		run.spare(film::has);
		var main = new Handler(Looper.getMainLooper());
		film.open(() -> new Thread(() -> {
			ExactRun.End end;
			try {
				end = run.run(width, height, engine -> {
					engine.setSoundTap(film);
					shader.accept(engine);
				}, all, (number, nanos) -> {
					if (number == 0 && !film.begin() || !film.picture(nanos)) {
						return false;
					}
					main.post(() -> listener.onPicture(number + 1, all));
					return true;
				});
			} catch (InterruptedException e) {
				end = ExactRun.End.ENDED;
			}
			film.close(end == ExactRun.End.WHOLE, switch (end) {
				case CAMERA -> Film.Problem.CAMERA;
				case LOST -> Film.Problem.CONTEXT;
				case BROKEN -> Film.Problem.SHADER;
				case WHOLE, ENDED -> null;
			});
		}, "ExactFilm").start());
		return run;
	}
}
