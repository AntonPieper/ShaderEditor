package de.markusfisch.android.shadereditor.project;

import android.os.Process;

import java.io.File;

import de.markusfisch.android.shadereditor.film.FilmFolder;

/**
 * What a process that ended while a state was sent or taken in left: its
 * ZIP, what it unpacked, half a film and pages no state has. Swept once a process.
 */
public final class Leftovers {
	private static boolean swept;

	private Leftovers() {
	}

	/**
	 * Not on the main thread. cache: where the app shares and unpacks;
	 * noBackup: its folder that is in none.
	 */
	public static void sweep(Projects projects, File cache, File noBackup) {
		synchronized (Leftovers.class) {
			if (swept) {
				return;
			}
			swept = true;
		}
		Sharing.sweep(new File(cache, "share"), System.currentTimeMillis());
		Sharing.sweep(FilmFolder.halves(noBackup), System.currentTimeMillis());
		File[] unzipped = new File(cache, "unzip").listFiles();
		for (File each : unzipped != null ? unzipped : new File[0]) {
			// As Projects.unzip() names those of this one.
			if (!each.getName().startsWith(Process.myPid() + "-")) {
				Library.remove(each);
			}
		}
		for (var kind : ProjectSessions.Kind.values()) {
			for (String id : projects.sessions().ids(kind)) {
				KeptStore kept = projects.kept(id);
				if (kept != null) {
					kept.sweep();
				}
			}
		}
	}
}
