package de.markusfisch.android.shadereditor.project;

import android.content.Context;
import android.os.Process;

import java.io.File;

import de.markusfisch.android.shadereditor.film.FilmFolder;

/**
 * What a process that ended while a state was sent or taken in left: its
 * ZIP, what it unpacked or imported, a photo on its way in, half a film,
 * pages no state has and photos no shader has any more. Swept once a process.
 */
public final class Leftovers {
	private static boolean swept;

	private Leftovers() {
	}

	/**
	 * Where a ZIP being unpacked or imported lies until it is in: unlike
	 * the cache, Android does not empty it when storage runs short. What is
	 * in it starts with the number of its process.
	 */
	public static File staging(Context context) {
		return new File(context.getNoBackupFilesDir(), "staging");
	}

	/** Not on the main thread. */
	public static void sweep(Projects projects, Context context) {
		synchronized (Leftovers.class) {
			if (swept) {
				return;
			}
			swept = true;
		}
		File cache = context.getCacheDir();
		Sharing.sweep(new File(cache, "share"), System.currentTimeMillis());
		Sharing.sweep(FilmFolder.films(context.getFilesDir()),
				System.currentTimeMillis());
		for (File folder : new File[]{staging(context),
				new File(cache, Photo.CACHE)}) {
			File[] left = folder.listFiles();
			for (File each : left != null ? left : new File[0]) {
				// As Projects, LibraryBackup and Photo name those of this one.
				if (!each.getName().startsWith(Process.myPid() + "-")) {
					Library.remove(each);
				}
			}
		}
		for (var kind : ProjectSessions.Kind.values()) {
			for (String id : projects.sessions().ids(kind)) {
				projects.sweepPhotos(id);
				KeptStore kept = projects.kept(id);
				if (kept != null) {
					kept.sweep();
				}
			}
		}
	}
}
