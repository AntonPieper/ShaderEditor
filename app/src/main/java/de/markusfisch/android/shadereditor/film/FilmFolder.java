package de.markusfisch.android.shadereditor.film;

import android.os.Process;

import androidx.annotation.NonNull;

import java.io.File;

/**
 * Where a film lies: once it is whole, in a folder of its own among what is
 * shared (project/Sharing), which goes after a day. While it is made it lies
 * outside of the cache, as Android empties that when the storage is low,
 * also under who writes; there it goes at the next start if the process
 * ended (project/Leftovers).
 */
public record FilmFolder(@NonNull File film, @NonNull File making) {
	/**
	 * kept: the app's folder that is in no backup; cache: the app's; name:
	 * of the shader, without an ending.
	 */
	public static FilmFolder in(@NonNull File kept, @NonNull File cache,
			@NonNull String name, long time) {
		var folder = String.valueOf(time);
		return new FilmFolder(new File(new File(new File(cache, "share"),
				folder), name + ".mp4"),
				new File(new File(halves(kept), folder),
						Process.myPid() + ".part"));
	}

	/** The folders of the films that are being made. */
	public static File halves(@NonNull File kept) {
		return new File(kept, "film");
	}

	/** Put the film that is whole among what is shared. */
	boolean keep() {
		film.getParentFile().mkdirs();
		boolean kept = making.renameTo(film);
		remove();
		return kept;
	}

	/** Leave nothing of a film that is none. */
	void remove() {
		making.delete();
		making.getParentFile().delete();
	}
}
