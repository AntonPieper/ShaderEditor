package de.markusfisch.android.shadereditor.project;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What the move of the database shaders into the library has done so
 * far: lines of text, appended and synced, so that a run after one
 * that died goes on where it stopped. Only a line with its line end
 * was written whole. What follows the last line end is a write that
 * did not finish: it is not read, and it is cut off before the next
 * line is appended, so that it can never become a line.
 * <p>
 * Anyone may read it, off the main thread. Only the queue the
 * projects work on appends to it, and nothing is appended to a note
 * that is there and cannot be read.
 */
public final class MoveNote {
	private static final String DATABASE = "database";
	private static final String NAME = "name";
	private static final String MOVED = "moved";
	private static final String FILE = "file";
	private static final String TEXTURE = "texture";
	private static final String SELECTED = "selected";

	private final File file;
	private final Map<Long, String> names = new HashMap<>();
	private final Map<Long, String> moved = new HashMap<>();
	private final Map<String, String> files = new HashMap<>();
	private final Map<Long, String> textures = new HashMap<>();
	private long database;
	private boolean selected;
	// How many bytes of the file are whole lines, or -1 when the file
	// is there and cannot be read.
	private long whole;

	MoveNote(File file) {
		this.file = file;
		load();
	}

	/**
	 * Follows the renames of the library's files like its settings, so
	 * that a shader of the database is found where its file is now: a
	 * wallpaper that is still that shader keeps its mark.
	 */
	static PictureStore.Follower follower(File state) {
		return new PictureStore.Follower() {
			@Override
			public boolean follow(Journal.Move move) {
				return new MoveNote(file(state)).follow(move);
			}
		};
	}

	static File file(File state) {
		return new File(state, "moved");
	}

	private synchronized boolean follow(Journal.Move move) {
		if (unreadable()) {
			return false;
		}
		// Written at once: a folder can hold many shaders.
		StringBuilder lines = new StringBuilder();
		follow(move, MOVED, moved, lines);
		follow(move, TEXTURE, textures, lines);
		return lines.length() == 0 || write(lines.toString());
	}

	private static void follow(Journal.Move move, String kind,
			Map<Long, String> paths, StringBuilder lines) {
		for (Long id : paths.keySet()) {
			ProjectPath was = path(paths.get(id));
			ProjectPath now = was != null ? move.moved(was) : null;
			// One deleted stays noted, as it was moved all the same, but
			// with no path: a new file of its name is not that shader.
			if (was != null && !was.equals(now)) {
				lines.append(kind + "\t" + id + "\t" +
						(now != null ? now : "") + "\n");
			}
		}
	}

	/**
	 * Read the file again, as another writer may have left it. Return
	 * whether it could be read, or is not there.
	 */
	synchronized boolean load() {
		names.clear();
		moved.clear();
		files.clear();
		textures.clear();
		database = 0;
		selected = false;
		byte[] bytes;
		try {
			bytes = StateFile.read(file);
		} catch (IOException e) {
			whole = -1;
			return false;
		}
		int end = 0;
		for (int i = 0; bytes != null && i < bytes.length; ++i) {
			if (bytes[i] == '\n') {
				read(new String(bytes, end, i - end, StandardCharsets.UTF_8));
				end = i + 1;
			}
		}
		whole = end;
		return true;
	}

	private void read(String line) {
		String[] fields = line.split("\t", 3);
		if (fields.length != 3) {
			return;
		}
		try {
			if (fields[0].equals(DATABASE)) {
				begin(Long.parseLong(fields[1]));
			} else if (fields[0].equals(NAME)) {
				names.put(Long.parseLong(fields[1]), fields[2]);
			} else if (fields[0].equals(MOVED)) {
				moved.put(Long.parseLong(fields[1]), fields[2]);
			} else if (fields[0].equals(FILE)) {
				files.put(fields[2], fields[1]);
			} else if (fields[0].equals(TEXTURE)) {
				textures.put(Long.parseLong(fields[1]), fields[2]);
			} else if (fields[0].equals(SELECTED)) {
				selected = true;
			}
		} catch (NumberFormatException e) {
			// A line nothing wrote says nothing.
		}
	}

	/** Return whether the note is there and cannot be read. */
	public synchronized boolean unreadable() {
		return whole < 0;
	}

	/**
	 * Say that the rows noted from now on are of the database id, see
	 * {@link de.markusfisch.android.shadereditor.database.DataSource#id}.
	 * Where those noted so far are of another, whose place it took, none
	 * of its own counts as moved; the files stay, and so does what the
	 * library shows. Until this is said, rows are of the database 0, made
	 * before databases had a number. Return whether it is kept.
	 */
	public synchronized boolean of(long id) {
		if (unreadable()) {
			return false;
		} else if (id == database) {
			return true;
		}
		begin(id);
		return append(DATABASE + "\t" + id + "\t-");
	}

	private void begin(long id) {
		names.clear();
		moved.clear();
		textures.clear();
		database = id;
	}

	/** Whether the database shader id was moved, whatever became of it. */
	public synchronized boolean wasMoved(long id) {
		return moved.containsKey(id);
	}

	/**
	 * Return the file the database shader id was moved to, by its path
	 * now as far as renames were followed, or null when it is not moved
	 * or the file was deleted.
	 */
	public synchronized ProjectPath moved(long id) {
		return path(moved.get(id));
	}

	/** Whether the database texture id needs no file any more. */
	public synchronized boolean hasTexture(long id) {
		return textures.containsKey(id);
	}

	/** As {@link #moved}, for the database texture id. */
	synchronized ProjectPath texture(long id) {
		return path(textures.get(id));
	}

	private static ProjectPath path(String name) {
		ProjectParseResult<ProjectPath> path = name != null
				? ProjectPath.parse(name)
				: null;
		return path != null && path.isSuccess() ? path.value() : null;
	}

	/**
	 * Return the file name noted last for the database shader id, moved
	 * or not, or null when none is.
	 */
	synchronized String name(long id) {
		String name = moved.get(id);
		return name != null ? name : names.get(id);
	}

	/** Return every file name noted for a shader. */
	synchronized List<String> names() {
		List<String> all = new ArrayList<>(names.values());
		all.addAll(moved.values());
		return all;
	}

	/**
	 * Return the revision of the bytes the move wrote to path, a
	 * texture or a shader it generated, or null when it wrote none.
	 */
	synchronized String file(ProjectPath path) {
		return files.get(path.toString());
	}

	/** Return whether what the library shows first was settled. */
	synchronized boolean selected() {
		return selected;
	}

	/** Note that shader id gets the file name. Whether it is kept. */
	synchronized boolean noteName(long id, String name) {
		if (!append(NAME + "\t" + id + "\t" + name)) {
			return false;
		}
		names.put(id, name);
		return true;
	}

	/** Note that shader id is moved to name. Whether it is kept. */
	synchronized boolean noteMoved(long id, String name) {
		if (!append(MOVED + "\t" + id + "\t" + name)) {
			return false;
		}
		moved.put(id, name);
		return true;
	}

	/** Note that path was written at revision. Whether it is kept. */
	synchronized boolean noteFile(String revision, ProjectPath path) {
		if (!append(FILE + "\t" + revision + "\t" + path)) {
			return false;
		}
		files.put(path.toString(), revision);
		return true;
	}

	/**
	 * Note that the database texture id is the file path, null for one
	 * that needs none. Whether it is kept.
	 */
	synchronized boolean noteTexture(long id, ProjectPath path) {
		String name = path != null ? path.toString() : "";
		if (!append(TEXTURE + "\t" + id + "\t" + name)) {
			return false;
		}
		textures.put(id, name);
		return true;
	}

	/**
	 * Note that what the library shows first is settled, for the shader
	 * id or for none when 0. Whether it is kept.
	 */
	synchronized boolean noteSelected(long id) {
		if (!append(SELECTED + "\t" + id + "\t-")) {
			return false;
		}
		selected = true;
		return true;
	}

	private boolean append(String line) {
		return line.indexOf('\n') < 0 && write(line + "\n");
	}

	// Appends whole lines, each with its end.
	private boolean write(String lines) {
		File folder = file.getParentFile();
		if (whole < 0 || folder == null ||
				(!folder.isDirectory() && !folder.mkdirs())) {
			return false;
		}
		byte[] bytes = lines.getBytes(StandardCharsets.UTF_8);
		try {
			if (file.length() != whole) {
				// What a write that did not finish left goes first. A
				// death here leaves whole lines only.
				try (RandomAccessFile cut = new RandomAccessFile(file,
						"rw")) {
					cut.setLength(whole);
					cut.getFD().sync();
				}
			}
			try (FileOutputStream out = new FileOutputStream(file, true)) {
				out.write(bytes);
				out.getFD().sync();
			}
			whole += bytes.length;
			return true;
		} catch (IOException e) {
			// What was written of it has no line end, or is a whole
			// line that the next load reads; either way it is cut or
			// read, never joined to another.
			return false;
		}
	}
}
