package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Iterator;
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

	private final File file;

	OpenTimes(File folder) {
		file = new File(folder, FILE);
	}

	/** The times kept; none when there are none or they cannot be read. */
	Map<ProjectPath, Long> read() {
		Map<ProjectPath, Long> times = new LinkedHashMap<>();
		try {
			byte[] bytes = StateFile.read(file);
			if (bytes == null) {
				return times;
			}
			DataInputStream in = new DataInputStream(
					new ByteArrayInputStream(bytes));
			while (in.available() > 0) {
				ProjectParseResult<ProjectPath> path =
						ProjectPath.parse(in.readUTF());
				long time = in.readLong();
				if (path.isSuccess()) {
					times.put(path.value(), time);
				}
			}
		} catch (IOException e) {
			// Only times: what was read of them serves.
		}
		return times;
	}

	/** Keeps that path was opened at time; false when it is not kept. */
	boolean note(ProjectPath path, long time) {
		Map<ProjectPath, Long> times = read();
		// The clock was set back: what says later was opened before this.
		for (Map.Entry<ProjectPath, Long> one : times.entrySet()) {
			if (one.getValue() >= time) {
				one.setValue(time - 1);
			}
		}
		times.put(path, time);
		while (times.size() > MOST) {
			ProjectPath oldest = null;
			for (ProjectPath one : times.keySet()) {
				if (oldest == null || times.get(one) < times.get(oldest)) {
					oldest = one;
				}
			}
			times.remove(oldest);
		}
		return write(times);
	}

	@Override
	public boolean follow(Journal.Move move) {
		Map<ProjectPath, Long> times = read();
		Map<ProjectPath, Long> followed = new LinkedHashMap<>();
		for (Map.Entry<ProjectPath, Long> one : times.entrySet()) {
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
		Map<ProjectPath, Long> kept = read();
		for (Iterator<ProjectPath> it = kept.keySet().iterator();
				it.hasNext(); ) {
			if (!gone.touches(it.next())) {
				it.remove();
			}
		}
		return () -> {
			if (!kept.isEmpty()) {
				Map<ProjectPath, Long> times = read();
				times.putAll(kept);
				write(times);
			}
		};
	}

	private boolean write(Map<ProjectPath, Long> times) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			for (Map.Entry<ProjectPath, Long> one : times.entrySet()) {
				out.writeUTF(one.getKey().toString());
				out.writeLong(one.getValue());
			}
		} catch (IOException e) {
			return false;
		}
		return StateFile.replace(file, bytes.toByteArray());
	}
}
