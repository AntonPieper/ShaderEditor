package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * When the shaders of one folder were opened by the person, by path, in
 * app data beside its pictures, which follow renames as these do. Off
 * the main thread.
 */
final class OpenTimes implements PictureStore.Follower {
	static final String FILE = "times";
	// More than the drawer shows, so that some may go and others stand.
	static final int MOST = 20;

	// at: by the clock. order: rises with each opening, whatever the clock.
	record Time(long at, long order) {
	}

	private final File file;

	OpenTimes(File folder) {
		file = new File(folder, FILE);
	}

	// Of a cut file what stands before the cut. Throws when the file cannot
	// be read, so that nothing is written over it.
	Map<ProjectPath, Time> read() throws IOException {
		Map<ProjectPath, Time> times = new LinkedHashMap<>();
		byte[] bytes = StateFile.read(file);
		if (bytes == null) {
			return times;
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes))) {
			while (in.available() > 0) {
				ProjectParseResult<ProjectPath> path =
						ProjectPath.parse(in.readUTF());
				Time time = new Time(in.readLong(), in.readLong());
				if (path.isSuccess()) {
					times.put(path.value(), time);
				}
			}
		} catch (IOException e) {
			// Only times: what was read of them serves.
		}
		return times;
	}

	/** Keeps that path was opened; false when it is not kept. */
	boolean note(ProjectPath path, Time time) {
		Map<ProjectPath, Time> times;
		try {
			times = read();
		} catch (IOException e) {
			return false;
		}
		times.put(path, time);
		while (times.size() > MOST) {
			ProjectPath oldest = path;
			for (ProjectPath one : times.keySet()) {
				if (times.get(one).order < times.get(oldest).order) {
					oldest = one;
				}
			}
			times.remove(oldest);
		}
		return write(times);
	}

	@Override
	public boolean follow(Journal.Move move) {
		Map<ProjectPath, Time> times;
		try {
			times = read();
		} catch (IOException e) {
			return false;
		}
		Map<ProjectPath, Time> followed = new LinkedHashMap<>();
		for (Map.Entry<ProjectPath, Time> one : times.entrySet()) {
			ProjectPath now = move.moved(one.getKey());
			if (now != null) {
				followed.put(now, one.getValue());
			}
		}
		return followed.equals(times) || write(followed);
	}

	// What Undo of a deletion puts back: the file, or all in the folder.
	@Override
	public Runnable keep(ProjectPath path) {
		Journal.Move gone = new Journal.Move(path, null);
		Map<ProjectPath, Time> kept = new LinkedHashMap<>();
		try {
			for (Map.Entry<ProjectPath, Time> one : read().entrySet()) {
				if (gone.touches(one.getKey())) {
					kept.put(one.getKey(), one.getValue());
				}
			}
		} catch (IOException e) {
			// Nothing to put back.
		}
		return () -> {
			try {
				Map<ProjectPath, Time> times = read();
				times.putAll(kept);
				write(times);
			} catch (IOException e) {
				// Not written over.
			}
		};
	}

	private boolean write(Map<ProjectPath, Time> times) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			for (Map.Entry<ProjectPath, Time> one : times.entrySet()) {
				out.writeUTF(one.getKey().toString());
				out.writeLong(one.getValue().at);
				out.writeLong(one.getValue().order);
			}
		} catch (IOException e) {
			return false;
		}
		return StateFile.replace(file, bytes.toByteArray());
	}
}
