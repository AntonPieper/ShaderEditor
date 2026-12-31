package de.markusfisch.android.shadereditor.film;

import android.os.Process;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Where a film lies, in a folder of its own that goes after a day, or at the
 * next start where the process ended while it was made (project/Leftovers).
 * Outside of the cache, as Android empties that when the storage is low, also
 * under who writes, and under who was handed the film: unlike a picture it
 * cannot be made again. A song made smaller lies there too (SmallerSong). In
 * no backup (service/SavedStatesAgent).
 */
public record FilmFolder(@NonNull File film, @NonNull File making) {
	/** files: the app's; name: of the film. */
	public static FilmFolder in(@NonNull File files, @NonNull String name,
			long time) {
		var folder = new File(films(files), String.valueOf(time));
		return new FilmFolder(new File(folder, name),
				new File(folder, Process.myPid() + ".part"));
	}

	/** The folders of all films, as res/xml/share_paths.xml has it. */
	public static File films(@NonNull File files) {
		return new File(files, "film");
	}

	/** The film is whole. */
	boolean keep() {
		return making.renameTo(film);
	}

	/** Leave nothing of a film that is none. */
	void remove() {
		making.delete();
		making.getParentFile().delete();
	}
}
