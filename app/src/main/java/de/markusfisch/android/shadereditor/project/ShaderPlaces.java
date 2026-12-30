package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * A folder for each shader of a project in app data, which follows the
 * shader's renames and goes with it.
 */
final class ShaderPlaces implements PictureStore.Follower {
	private static final String PATH = "path";
	// Beside the folder: places that went while files of them were pinned.
	private static final String ASIDE = "-pinned";

	/** Files of a place that stay, wherever the place goes. */
	static final class Pin {
		private File place;
		private final Set<String> files = new HashSet<>();

		private Pin(File place) {
			this.place = place;
		}

		File place() {
			synchronized (PINS) {
				return place;
			}
		}

		void hold(String file) {
			synchronized (PINS) {
				files.add(file);
			}
		}

		List<String> files() {
			synchronized (PINS) {
				return new ArrayList<>(files);
			}
		}
	}

	// Of the process, as each caller has a store of its own.
	private static final Set<Pin> PINS = new HashSet<>();

	private final File folder;
	// The store they follow in, or null for the follower itself.
	private final PictureStore store;

	ShaderPlaces(File folder, PictureStore store) {
		this.folder = folder;
		this.store = store;
	}

	File[] all() {
		File[] all = folder.listFiles();
		return all != null ? all : new File[0];
	}

	// The one of shader, made if it was not there; null when it cannot be.
	File make(ProjectPath shader) {
		File place = place(shader);
		return (place.isDirectory() || place.mkdirs()) &&
				(shader.equals(shader(place)) || name(place, shader))
				? place : null;
	}

	/** Follow a file or folder that was renamed or deleted. */
	@Override
	public boolean follow(Journal.Move move) {
		boolean followed = true;
		for (File place : all()) {
			ProjectPath shader = shader(place);
			if (shader == null || !move.touches(shader)) {
				continue;
			}
			ProjectPath now = move.moved(shader);
			File there = now != null ? place(now) : null;
			if (there == null) {
				drop(place);
			} else {
				// One already there was of a file this one replaced.
				followed &= there.equals(place) ||
						drop(there) && move(place, there);
				followed = followed && name(there, now);
			}
		}
		return followed;
	}

	static Pin pin(File place) {
		synchronized (PINS) {
			Pin pin = new Pin(place);
			PINS.add(pin);
			return pin;
		}
	}

	static Set<String> pinned(File place) {
		synchronized (PINS) {
			Set<String> files = new HashSet<>();
			for (Pin pin : PINS) {
				if (pin.place.equals(place)) {
					files.addAll(pin.files);
				}
			}
			return files;
		}
	}

	// Returns whether its place is one that went, for sweep().
	boolean release(Pin pin) {
		synchronized (PINS) {
			PINS.remove(pin);
		}
		return aside().equals(pin.place().getParentFile());
	}

	// Deletes the places that went and have no pin.
	void sweep() {
		File[] left = aside().listFiles();
		for (File place : left != null ? left : new File[0]) {
			if (pinned(place).isEmpty()) {
				delete(place);
			}
		}
	}

	private File aside() {
		return new File(folder.getPath() + ASIDE);
	}

	// Deletes place, or puts it aside while files of it are pinned.
	private boolean drop(File place) {
		return pinned(place).isEmpty() ? delete(place)
				: (aside().isDirectory() || aside().mkdirs()) &&
						move(place, new File(aside(),
								String.valueOf(System.nanoTime())));
	}

	private static boolean move(File from, File to) {
		synchronized (PINS) {
			if (!from.renameTo(to)) {
				return false;
			}
			for (Pin pin : PINS) {
				if (pin.place.equals(from)) {
					pin.place = to;
				}
			}
			return true;
		}
	}

	// Where it is kept while a rename has not been followed; null for a
	// path a file left.
	File stored(ProjectPath shader) {
		ProjectPath stored = store.following().stored(shader);
		return stored != null ? place(stored) : null;
	}

	// Named by a hash of the whole path, so that no path is a name here.
	private File place(ProjectPath shader) {
		return new File(folder, ProjectFiles.revision(bytes(shader))
				.substring("sha256:".length()));
	}

	private static boolean name(File place, ProjectPath shader) {
		// Never without a path: nothing would follow with it.
		return StateFile.replace(new File(place, PATH), bytes(shader));
	}

	static ProjectPath shader(File place) {
		try {
			byte[] bytes = StateFile.read(new File(place, PATH));
			var path = bytes != null ? ProjectPath.parse(new String(bytes,
					StandardCharsets.UTF_8)) : null;
			return path != null && path.isSuccess() ? path.value() : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static byte[] bytes(ProjectPath shader) {
		return shader.toString().getBytes(StandardCharsets.UTF_8);
	}

	static boolean delete(File place) {
		File[] files = place.listFiles();
		for (File file : files != null ? files : new File[0]) {
			file.delete();
		}
		return StateFile.remove(place);
	}
}
