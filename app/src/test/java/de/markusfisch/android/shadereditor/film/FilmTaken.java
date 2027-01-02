package de.markusfisch.android.shadereditor.film;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.ShaderEngine;

// What a Film takes and when it is shown in it, without encoders.
public final class FilmTaken implements ShaderEngine.FrameTaker {
	// In nanoseconds after the first.
	public final List<Long> times = new ArrayList<>();
	private final FilmTimes film = new FilmTimes();
	private final Runnable onTaken;

	public FilmTaken(@NonNull Runnable onTaken) {
		this.onTaken = onTaken;
	}

	@Override
	public boolean frame(long nanos, long soundPlace) {
		long at = film.frame(nanos);
		if (at == FilmTimes.SKIPPED) {
			return false;
		}
		times.add(at);
		onTaken.run();
		return true;
	}

	@Override
	public boolean wantsLast(long nanos) {
		return film.wantsLast(nanos);
	}

	@Override
	public void lost() {
	}
}
