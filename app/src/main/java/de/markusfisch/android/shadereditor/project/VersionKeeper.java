package de.markusfisch.android.shadereditor.project;

import androidx.core.util.Supplier;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * Finds the two moments a shader of one folder gets a {@link Versions
 * version}: before the first change of a day, as the day before left it, and
 * when it becomes the wallpaper. The one who changes it waits only until the
 * one file about to be written is read, once a day; all else is done on
 * keeper, which reads that file as it was then. Nothing that goes wrong here
 * is told or stops a save.
 */
final class VersionKeeper {
	interface Clock {
		long now();
	}

	private final PictureStore store;
	private final Versions versions;
	private final Builtins builtins;
	private final Executor keeper;
	private final Clock clock;
	// What was changed on the day today, as told since the app runs.
	private final Set<String> seen = new HashSet<>();
	private long today;
	// For each look that is not done the files written since it was asked
	// for, as they were before; null for one that was not there. Under the
	// lock of this.
	private final Set<Map<ProjectPath, ProjectFiles.Read>> looks =
			Collections.newSetFromMap(new IdentityHashMap<>());

	VersionKeeper(PictureStore store, Versions versions, Builtins builtins,
			Executor keeper, Clock clock) {
		this.store = store;
		this.versions = versions;
		this.builtins = builtins;
		this.keeper = keeper;
		this.clock = clock;
	}

	/**
	 * In files, path is about to be written, or for null a value of shader
	 * to be chosen. shader: what runs and reads path, else path.
	 */
	void changes(Supplier<ProjectStore> files, ProjectPath path, ProjectPath shader) {
		look(files, path, shader, false);
	}

	/** shader of files became the wallpaper. */
	void installed(Supplier<ProjectStore> files, ProjectPath shader) {
		look(files, null, shader, true);
	}

	private void look(Supplier<ProjectStore> from, ProjectPath path,
			ProjectPath shader, boolean wallpaper) {
		long time = clock.now();
		// Of the place the phone is in now.
		var now = new Versions.Saved(time, (time +
				TimeZone.getDefault().getOffset(time)) / 86_400_000);
		boolean job;
		boolean read;
		synchronized (this) {
			if (today != now.day()) {
				today = now.day();
				seen.clear();
			}
			job = wallpaper || seen.add(path != null ? path.toString()
					: "\n" + shader);
			read = path != null && (job || !looks.isEmpty());
		}
		Map<ProjectPath, ProjectFiles.Read> before = new HashMap<>();
		PictureStore.Open open = store.open(shader);
		try {
			ProjectStore files = job || read ? from.get() : null;
			if (read) {
				ProjectFiles.Read was = files.read(path, Document.MAX_BYTES);
				synchronized (this) {
					before.put(path, was);
					for (Map<ProjectPath, ProjectFiles.Read> look : looks) {
						if (!look.containsKey(path)) {
							look.put(path, was);
						}
					}
				}
			}
			if (!job) {
				keeper.execute(() -> versions.save(open, now));
				return;
			}
			// Both may be others as soon as this returns.
			String values = ChosenValues.held(store, shader);
			Previews.Picture picture = Previews.of(store).get(shader);
			synchronized (this) {
				looks.add(before);
			}
			keeper.execute(() -> {
				try {
					keep(files, before, open, shader, values, picture,
							wallpaper, now);
					if (path != null) {
						keepReaders(files, before, path, shader, now);
					}
				} catch (IOException | RuntimeException | OutOfMemoryError e) {
					// This one is not kept.
				} finally {
					ended(before);
				}
				if (!wallpaper) {
					versions.save(open, now);
				}
			});
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			// Nothing is kept.
		}
	}

	private synchronized void ended(
			Map<ProjectPath, ProjectFiles.Read> before) {
		looks.remove(before);
	}

	// The others that read path are changed with it.
	private void keepReaders(ProjectStore files,
			Map<ProjectPath, ProjectFiles.Read> before, ProjectPath path,
			ProjectPath shader, Versions.Saved now) throws IOException {
		for (ProjectPath other : versions.readers(path)) {
			if (!other.equals(shader)) {
				PictureStore.Open open = store.open(other);
				keep(files, before, open, other,
						ChosenValues.held(store, other),
						Previews.of(store).get(other), false, now);
				versions.save(open, now);
			}
		}
	}

	private void keep(ProjectStore files,
			Map<ProjectPath, ProjectFiles.Read> before, PictureStore.Open open,
			ProjectPath shader, String values, Previews.Picture picture,
			boolean wallpaper, Versions.Saved now) throws IOException {
		Versions.Saved saved = versions.saved(shader);
		if (!wallpaper && saved != null && saved.day() == now.day()) {
			return;
		}
		Preparation made;
		Map<ProjectPath, ProjectFiles.Read> was;
		do {
			synchronized (this) {
				was = new HashMap<>(before);
			}
			Set<ProjectPath> gone = new HashSet<>();
			for (Map.Entry<ProjectPath, ProjectFiles.Read> one :
					was.entrySet()) {
				if (one.getValue() == null) {
					gone.add(one.getKey());
				}
			}
			made = Preparation.prepare(new FilesOver(was.keySet(), gone,
					was::get, files), shader, ProjectLimits.DEFAULT, builtins);
			// One written meanwhile may have been read as it is now.
		} while (isBehind(was, before));
		ProjectFiles.Content own = made.author().get(shader);
		Text text = own != null ? OpenProject.textOf(own) : null;
		if (text != null && OpenProject.opensRunning(shader, text)) {
			versions.keep(open, made, values, picture, wallpaper,
					wallpaper || saved == null ? now.time() : saved.time());
		}
	}

	private synchronized boolean isBehind(
			Map<ProjectPath, ProjectFiles.Read> was,
			Map<ProjectPath, ProjectFiles.Read> before) {
		return before.size() > was.size();
	}
}
