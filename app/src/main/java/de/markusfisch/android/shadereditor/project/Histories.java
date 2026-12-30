package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Document.Change;
import de.markusfisch.android.shadereditor.editor.Document.History;
import de.markusfisch.android.shadereditor.editor.Document.Selection;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * The undo history of the files of a session, one file each, so undo
 * survives a document leaving memory and the process. A history is kept
 * for exactly one text, named by the SHA-256 of its characters, each
 * encoded by itself, so no two texts share a name: read for another
 * text, damaged, or larger than a document may be, it is ignored and
 * deleted. Nothing depends on it; losing it loses undo and the
 * selection, never text or whether it is saved. A document's history
 * keeps at most a thousand steps and four million characters; a
 * session's together at most {@link #MAX_BYTES}, the oldest going
 * first. Beside them, in the same room, stands the stored text that unsaved
 * text was made of, see {@link #base}: without it a merge with what another
 * app stored asks about every difference. Worker only, but for that.
 */
final class Histories {
	// As many as a document keeps beyond its newest step; the history of a
	// document with more is not kept.
	static final int MAX_CHARS = 4_000_000;

	static final long MAX_BYTES = 2 * Document.MAX_BYTES;

	// "SEH2"
	private static final int MAGIC = 0x53454832;
	private static final String SUFFIX = ".history";
	private static final String READ = ".read";

	// merged: what its texts were merged with, see Journal.Header; now, of
	// which only what the merge did counts, and other: see FileRecord.Side.
	record Kept(History history, String merged, FileRecord.Side now,
			FileRecord.Side other) {
		Kept(History history, String merged) {
			this(history, merged, null, null);
		}
	}

	// A text as storage had it at revision; null for one that is kept.
	record Read(String revision, Text text) {
	}

	private final File dir;
	private final Disk disk;

	Histories(File dir) {
		this(dir, Disk.REAL);
	}

	Histories(File dir, Disk disk) {
		this.dir = dir;
		this.disk = disk;
	}

	/**
	 * The SHA-256 of the characters, each encoded by itself as the journal
	 * does, lines ended by a line feed. Unlike a file's bytes,
	 * where every lone surrogate is the same '?', it differs for texts that
	 * differ.
	 */
	static String hash(Text text) {
		MessageDigest digest = ProjectFiles.sha256();
		for (int i = 0, lines = text.lineCount(); i < lines; ++i) {
			digest.update(Journal.encode(text.line(i)));
			digest.update((byte) '\n');
		}
		return ProjectFiles.revision(digest);
	}

	boolean has(ProjectPath path) {
		return disk.isFile(file(path));
	}

	// Returns whether it was written.
	boolean write(ProjectPath path, String hash, Kept kept) {
		History history = kept.history();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeUTF(path.toString());
			out.writeUTF(hash);
			out.writeInt(history.revision());
			out.writeInt(history.state());
			writeSelection(out, history.selection());
			writeSteps(out, history.undo());
			writeSteps(out, history.redo());
			Journal.writeRevision(out, kept.merged());
			out.writeBoolean(history.behind());
			// The newest step that parts it, from the oldest undo on; that of an
			// earlier merge is gone.
			int parts = -1;
			List<History.Step> all = new ArrayList<>(history.undo());
			all.addAll(history.redo());
			for (int i = 0; i < all.size(); ++i) {
				parts = all.get(i).parts() ? i : parts;
			}
			out.writeInt(parts);
			writeSide(out, kept.now());
			writeSide(out, kept.other());
		} catch (IOException e) {
			return false;
		}
		boolean written = write(name(path), bytes.toByteArray());
		// The bound holds while a project stays open, not only when one opens;
		// the one just written is the newest and stays.
		trim();
		return written;
	}

	// Null unless kept for the text of hash; one that is not, or cannot be
	// read, is deleted.
	Kept read(ProjectPath path, String hash) {
		Kept kept = find(path, hash);
		if (kept == null) {
			remove(path);
		}
		return kept;
	}

	// As read, but deletes nothing.
	Kept find(ProjectPath path, String hash) {
		File file = file(path);
		if (!disk.isFile(file) || disk.length(file) > Document.MAX_BYTES) {
			return null;
		}
		try {
			return parse(path, hash, file);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	void remove(ProjectPath path) {
		disk.delete(file(path));
	}

	/**
	 * Keep texts, each as storage had path at its revision, and no other of
	 * path. One is written once: it never changes.
	 */
	void keep(ProjectPath path, List<Read> texts) {
		List<String> names = new ArrayList<>();
		for (Read read : texts) {
			String name = name(path, read.revision());
			names.add(name);
			if (read.text() == null || disk.isFile(new File(dir, name))) {
				continue;
			}
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try (DataOutputStream out = new DataOutputStream(bytes)) {
				out.writeUTF(path.toString());
				out.writeUTF(read.revision());
				writeText(out, read.text());
			} catch (IOException e) {
				continue;
			}
			write(name, bytes.toByteArray());
		}
		for (File file : list()) {
			if (file.getName().startsWith(Journal.digest(path)) &&
					file.getName().endsWith(READ) &&
					!names.contains(file.getName())) {
				disk.delete(file);
			}
		}
		trim();
	}

	/**
	 * The text path had in storage at revision; null where it is not kept,
	 * damaged, or of another revision. On any thread: a file is written
	 * whole or not at all.
	 */
	Text base(ProjectPath path, String revision) {
		if (revision == null) {
			return null;
		}
		byte[] body = body(new File(dir, name(path, revision)));
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(body != null ? body : new byte[0]))) {
			if (!path.toString().equals(in.readUTF()) ||
					!revision.equals(in.readUTF())) {
				return null;
			}
			Text text = readText(in);
			return in.available() == 0 ? text : null;
		} catch (IOException e) {
			return null;
		}
	}

	// Each one at or under the source is kept for the new path, or deleted.
	// One that cannot be followed is deleted too, also for want of memory;
	// that loses undo. Of the others no more than their path is read.
	void follow(Journal.Move move) {
		for (File file : list()) {
			ProjectPath path = path(file);
			if (path == null || !move.touches(path)) {
				continue;
			}
			ProjectPath moved = move.moved(path);
			if (moved != null) {
				try {
					follow(file, moved);
				} catch (IOException | OutOfMemoryError e) {
					// Undo of that file is lost.
				}
			}
			disk.delete(file);
		}
	}

	private void follow(File file, ProjectPath moved) throws IOException {
		byte[] body = disk.length(file) <= Document.MAX_BYTES
				? body(file)
				: null;
		if (body == null) {
			return;
		}
		DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(body));
		in.readUTF();
		int rest = body.length - in.available();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeUTF(moved.toString());
		out.write(body, rest, body.length - rest);
		String name = file.getName();
		write(Journal.digest(moved) + name.substring(name.indexOf('.')),
				bytes.toByteArray());
	}

	// The one it is of, or null: before anything else of it is read.
	private ProjectPath path(File file) {
		try (DataInputStream in = new DataInputStream(disk.open(file))) {
			boolean ours = in.readInt() == MAGIC;
			in.readInt();
			ProjectParseResult<ProjectPath> path = ours
					? ProjectPath.parse(in.readUTF())
					: null;
			return path != null && path.isSuccess() ? path.value() : null;
		} catch (IOException e) {
			return null;
		}
	}

	// None when the folder cannot be listed. What a write cut short left
	// goes: none is under way, as this and every write is on the worker.
	private File[] list() {
		File[] files = disk.list(dir);
		List<File> listed = new ArrayList<>();
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().endsWith(SUFFIX) ||
					file.getName().endsWith(READ)) {
				listed.add(file);
			} else if (file.getName().startsWith(Journal.TEMP_PREFIX) &&
					file.getName().endsWith(Journal.TEMP)) {
				disk.delete(file);
			}
		}
		return listed.toArray(new File[0]);
	}

	// Null when it is not one: the magic, one block and nothing after.
	private byte[] body(File file) {
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(disk.read(file,
						Document.MAX_BYTES)))) {
			byte[] body = in.readInt() == MAGIC
					? Journal.readBlock(in, Long.MAX_VALUE)
					: null;
			return in.read() < 0 ? body : null;
		} catch (IOException e) {
			return null;
		}
	}

	private boolean write(String name, byte[] body) {
		return Journal.replace(disk, dir, name, out -> {
			DataOutputStream data = new DataOutputStream(out);
			data.writeInt(MAGIC);
			Journal.writeBlock(data, body);
			data.flush();
		}, null);
	}

	// The oldest go while all take more than MAX_BYTES: those of files
	// deleted or renamed elsewhere are never read again and would stay.
	void trim() {
		File[] files = list();
		Arrays.sort(files, (a, b) -> Long.compare(disk.lastModified(b),
				disk.lastModified(a)));
		long total = 0;
		for (File file : files) {
			total += disk.length(file);
			if (total > MAX_BYTES) {
				disk.delete(file);
			}
		}
	}

	private File file(ProjectPath path) {
		return new File(dir, name(path));
	}

	private Kept parse(ProjectPath path, String hash, File file)
			throws IOException {
		byte[] body = body(file);
		if (body == null) {
			return null;
		}
		DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(body));
		if (!path.toString().equals(in.readUTF()) ||
				!in.readUTF().equals(hash)) {
			return null;
		}
		int revision = in.readInt();
		int state = in.readInt();
		Selection selection = readSelection(in);
		List<History.Step> undo = readSteps(in);
		List<History.Step> redo = readSteps(in);
		// One written before merges ends here.
		String merged = in.available() > 0 ? Journal.readRevision(in) : null;
		// One written before a merge could be undone ends here.
		boolean more = in.available() > 0;
		boolean behind = more && in.readBoolean();
		int parts = more ? in.readInt() : -1;
		if (parts > -1) {
			List<History.Step> of = parts < undo.size() ? undo : redo;
			int at = parts < undo.size() ? parts : parts - undo.size();
			History.Step step = of.get(at);
			of.set(at, new History.Step(step.changes(),
					step.selectionBefore(), step.selectionAfter(),
					step.stateBefore(), step.stateAfter(), step.grown(), true));
		}
		Kept kept = new Kept(new History(undo, redo, revision, state,
				selection, behind), merged, more ? readSide(in) : null,
				more ? readSide(in) : null);
		return in.available() == 0 ? kept : null;
	}

	private static void writeSide(DataOutputStream out,
			FileRecord.Side side) throws IOException {
		out.writeBoolean(side != null);
		if (side != null) {
			Journal.writeRevision(out, side.base());
			Journal.writeRevision(out, side.merged());
			out.writeBoolean(side.kept());
			Journal.writeRevision(out, side.read());
			out.writeInt(side.taken());
			out.writeBoolean(side.again());
		}
	}

	private static FileRecord.Side readSide(DataInputStream in)
			throws IOException {
		return in.readBoolean() ? new FileRecord.Side(
				Journal.readRevision(in), Journal.readRevision(in),
				in.readBoolean(), Journal.readRevision(in), null, in.readInt(),
				in.readBoolean()) : null;
	}

	private static void writeSteps(DataOutputStream out,
			List<History.Step> steps) throws IOException {
		out.writeInt(steps.size());
		for (History.Step step : steps) {
			writeSelection(out, step.selectionBefore());
			writeSelection(out, step.selectionAfter());
			out.writeInt(step.stateBefore());
			out.writeInt(step.stateAfter());
			out.writeInt(step.changes().size());
			for (Change change : step.changes()) {
				out.writeInt(change.start());
				writeText(out, change.removed());
				writeText(out, change.inserted());
			}
		}
	}

	private static List<History.Step> readSteps(DataInputStream in)
			throws IOException {
		int count = in.readInt();
		if (count < 0 || count > in.available()) {
			throw new IOException("not a count of steps");
		}
		List<History.Step> steps = new ArrayList<>(count);
		for (int i = 0; i < count; ++i) {
			Selection before = readSelection(in);
			Selection after = readSelection(in);
			int stateBefore = in.readInt();
			int stateAfter = in.readInt();
			int changes = in.readInt();
			if (changes < 0 || changes > in.available()) {
				throw new IOException("not a count of changes");
			}
			List<Change> list = new ArrayList<>(changes);
			for (int j = 0; j < changes; ++j) {
				list.add(new Change(in.readInt(), readText(in),
						readText(in)));
			}
			steps.add(new History.Step(list, before, after, stateBefore,
					stateAfter, Document.grown(list)));
		}
		return steps;
	}

	private static void writeSelection(DataOutputStream out,
			Selection selection) throws IOException {
		out.writeInt(selection.anchor());
		out.writeInt(selection.head());
	}

	private static Selection readSelection(DataInputStream in)
			throws IOException {
		return new Selection(in.readInt(), in.readInt());
	}

	private static void writeText(DataOutputStream out, Text text)
			throws IOException {
		byte[] bytes = Journal.encode(text.toString());
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	private static Text readText(DataInputStream in) throws IOException {
		int length = in.readInt();
		if (length < 0 || length > in.available()) {
			throw new IOException("not a length of text");
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return Text.of(Journal.decode(bytes));
	}

	private static String name(ProjectPath path, String revision) {
		return Journal.digest(path) + "." + StoredMerge.name(revision)
				.substring(Conflicts.STORED.length()) + READ;
	}

	private static String name(ProjectPath path) {
		return Journal.digest(path) + SUFFIX;
	}
}
