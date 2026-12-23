package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The files opened in a project: where each was scrolled to, and per
 * shader that ran the others opened in it, in the order opened, at most
 * {@link #MOST} with the shader itself, beyond which the one not looked
 * at longest leaves. The caret is kept with the undo history, see
 * {@link Histories}. A rename takes both along, a deletion drops them.
 * It is written for the next start with {@link #encode}. Main thread
 * only.
 */
final class OpenedFiles {
	static final int MOST = 8;
	// Files whose scroll is kept.
	private static final int MOST_KEPT = 200;
	// Of what encode writes.
	private static final int MAGIC = 0x53454f32;
	// Of what it wrote before a place said whether the caret was in sight.
	private static final int MAGIC_BEFORE = 0x53454f31;

	// What a deleted file had: at its index in the rows of others, own the
	// row it had as a shader.
	record Kept(int[] scroll, Map<ProjectPath, Integer> at,
			List<ProjectPath> own) {
	}

	// What CodeView.scroll() returned or null, the file looked at last at
	// the end.
	private final Map<ProjectPath, int[]> files = new LinkedHashMap<>();
	private final Map<ProjectPath, List<ProjectPath>> rows = new HashMap<>();
	private ProjectPath last;
	// Counts the changes.
	private int version;

	int version() {
		return version;
	}

	void keep(ProjectPath file, int[] scroll) {
		int[] was = files.put(file, scroll.clone());
		if (!Arrays.equals(was, scroll)) {
			++version;
		}
		trim();
	}

	// The scroll left, or null.
	int[] scroll(ProjectPath file) {
		return files.get(file);
	}

	// file is in the editor while shader runs, or while nothing does for
	// null; whether anything changed.
	boolean look(ProjectPath shader, ProjectPath file) {
		List<ProjectPath> row = null;
		if (shader != null) {
			row = rows.get(shader);
			if (row == null) {
				row = new ArrayList<>();
				rows.put(shader, row);
			}
		}
		boolean listed = row == null || file.equals(shader) ||
				row.contains(file);
		if (listed && file.equals(last)) {
			return false;
		}
		int[] scroll = files.remove(file);
		files.put(last = file, scroll);
		trim();
		if (!listed) {
			row.add(file);
			if (row.size() >= MOST) {
				row.remove(oldest(row));
			}
		}
		++version;
		return true;
	}

	// The shader first, then the others in the order opened.
	List<ProjectPath> row(ProjectPath shader) {
		List<ProjectPath> row = new ArrayList<>();
		row.add(shader);
		List<ProjectPath> others = rows.get(shader);
		if (others != null) {
			for (ProjectPath path : others) {
				if (!path.equals(shader)) {
					row.add(path);
				}
			}
		}
		return row;
	}

	// The file looked at last before file, of the row of shader, or of all
	// while nothing runs; null when there is none.
	ProjectPath before(ProjectPath shader, ProjectPath file) {
		List<ProjectPath> row = shader != null ? row(shader) : null;
		ProjectPath before = null;
		for (ProjectPath path : files.keySet()) {
			if (!path.equals(file) && (row == null || row.contains(path))) {
				before = path;
			}
		}
		return before;
	}

	private ProjectPath oldest(List<ProjectPath> row) {
		for (ProjectPath path : files.keySet()) {
			if (row.contains(path)) {
				return path;
			}
		}
		return row.get(0);
	}

	private void trim() {
		if (files.size() > MOST_KEPT) {
			files.remove(files.keySet().iterator().next());
		}
	}

	// Of all that follow takes in a deletion, in the order looked at.
	Map<ProjectPath, Kept> kept(Journal.Move move) {
		Set<ProjectPath> all = new LinkedHashSet<>(files.keySet());
		all.addAll(rows.keySet());
		for (List<ProjectPath> row : rows.values()) {
			all.addAll(row);
		}
		Map<ProjectPath, Kept> kept = new LinkedHashMap<>();
		for (ProjectPath file : all) {
			if (move.touches(file)) {
				kept.put(file, kept(file));
			}
		}
		return kept;
	}

	private Kept kept(ProjectPath file) {
		Map<ProjectPath, Integer> at = new HashMap<>();
		for (Map.Entry<ProjectPath, List<ProjectPath>> row : rows.entrySet()) {
			int index = row.getValue().indexOf(file);
			if (index >= 0) {
				at.put(row.getKey(), index);
			}
		}
		List<ProjectPath> own = rows.get(file);
		return new Kept(files.get(file), at,
				own != null ? new ArrayList<>(own) : null);
	}

	// The deleted files are there again.
	void putBack(Map<ProjectPath, Kept> deleted) {
		// First in the order looked at: the file before stays the one it was.
		Map<ProjectPath, int[]> later = new LinkedHashMap<>(files);
		files.clear();
		deleted.forEach((file, kept) -> {
			files.put(file, kept.scroll());
			if (kept.own() != null) {
				rows.put(file, new ArrayList<>(kept.own()));
			}
		});
		files.putAll(later);
		for (int i = 0; i < MOST; ++i) {
			int index = i;
			deleted.forEach((file, kept) -> kept.at().forEach((shader, at) -> {
				List<ProjectPath> row = rows.get(shader);
				if (at == index && row != null && !row.contains(file) &&
						row.size() < MOST - 1) {
					row.add(Math.min(at, row.size()), file);
				}
			}));
		}
		last = null;
		++version;
	}

	// It cannot be opened: it leaves every row.
	void forget(ProjectPath file) {
		// A shader keeps its own row: it may be read another time.
		for (List<ProjectPath> row : rows.values()) {
			row.remove(file);
		}
		files.remove(file);
		last = null;
		++version;
	}

	// Renamed or deleted; whether anything was touched.
	boolean follow(Journal.Move move) {
		boolean changed = follow(files, move) | follow(rows, move);
		for (List<ProjectPath> row : rows.values()) {
			for (int i = row.size() - 1; i >= 0; --i) {
				if (move.touches(row.get(i))) {
					ProjectPath to = move.moved(row.get(i));
					if (to == null) {
						row.remove(i);
					} else {
						row.set(i, to);
					}
					changed = true;
				}
			}
		}
		if (changed) {
			last = null;
			++version;
		}
		return changed;
	}

	// For the next start.
	byte[] encode() {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeInt(files.size());
			for (Map.Entry<ProjectPath, int[]> file : files.entrySet()) {
				int[] scroll = file.getValue();
				out.writeUTF(file.getKey().toString());
				out.writeInt(scroll != null ? scroll[0] : 0);
				out.writeInt(scroll != null ? scroll[1] : -1);
				out.writeInt(scroll != null ? scroll[2] : 0);
			}
			for (Map.Entry<ProjectPath, List<ProjectPath>> row :
					rows.entrySet()) {
				out.writeUTF(row.getKey().toString());
				out.writeInt(row.getValue().size());
				for (ProjectPath path : row.getValue()) {
					out.writeUTF(path.toString());
				}
			}
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		return bytes.toByteArray();
	}

	// What encode wrote; of anything else, or null, nothing.
	static OpenedFiles read(byte[] bytes) {
		OpenedFiles opened = new OpenedFiles();
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes != null ? bytes
						: new byte[0]))) {
			int magic = in.readInt();
			if (magic != MAGIC && magic != MAGIC_BEFORE) {
				return opened;
			}
			for (int i = in.readInt(); i > 0; --i) {
				ProjectPath path = ProjectPath.of(in.readUTF());
				int[] scroll = {in.readInt(), in.readInt(),
						magic == MAGIC ? in.readInt() : 0};
				opened.files.put(path, scroll[1] < 0 ? null : scroll);
			}
			while (in.available() > 0) {
				List<ProjectPath> row = new ArrayList<>();
				opened.rows.put(ProjectPath.of(in.readUTF()), row);
				for (int i = in.readInt(); i > 0; --i) {
					row.add(ProjectPath.of(in.readUTF()));
				}
			}
			return opened;
		} catch (IOException e) {
			// Cut off: none of it can be trusted.
			return new OpenedFiles();
		}
	}

	// In the same order.
	private static <T> boolean follow(Map<ProjectPath, T> map,
			Journal.Move move) {
		Map<ProjectPath, T> before = new LinkedHashMap<>(map);
		map.clear();
		for (Map.Entry<ProjectPath, T> entry : before.entrySet()) {
			ProjectPath path = entry.getKey();
			ProjectPath to = move.touches(path) ? move.moved(path) : path;
			if (to != null) {
				map.put(to, entry.getValue());
			}
		}
		return !map.keySet().equals(before.keySet());
	}
}
