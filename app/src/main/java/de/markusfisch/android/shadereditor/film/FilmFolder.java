package de.markusfisch.android.shadereditor.film;

import android.os.Process;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Where a film lies: in a folder of its own among what is shared
 * (project/Sharing), which goes after a day, or at the next start if the
 * process ended while it was made.
 */
public record FilmFolder(@NonNull File film, @NonNull File making) {
	/** cache: the app's; name: of the shader, without an ending. */
	public static FilmFolder in(@NonNull File cache, @NonNull String name,
			long time) {
		var folder = new File(new File(cache, "share"),
				String.valueOf(time));
		return new FilmFolder(new File(folder, name + ".mp4"),
				new File(folder, Process.myPid() + ".part"));
	}

	/** Leave nothing of a film that is none. */
	void remove() {
		making.delete();
		film.getParentFile().delete();
	}
}
