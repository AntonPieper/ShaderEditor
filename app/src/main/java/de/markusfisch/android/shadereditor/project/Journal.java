package de.markusfisch.android.shadereditor.project;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.CRC32;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;

/**
 * The unsaved text of the files of a session, one self-contained file
 * each, so it is recovered without the stored files: a header with the
 * base the text came from and the consent to overwrite, a snapshot of
 * the text, and change records appended after it without a sync. Each
 * part has its own checksum; what follows the last good record is not
 * read as text, and the next write is the whole text in a new file that
 * takes the name: no file is ever cut. A damaged header or snapshot is
 * reported and the file left as it is. Text a reload replaced is kept
 * beside it in files of the same form, put aside by one rename, so the
 * file has no journal and every later write is a journal like any
 * other. Only the journal that {@link #own owns} the folder writes and
 * deletes there, so a project that is closed or replaced changes
 * nothing; any journal reads. Worker only, one call at a time.
 *
 * One rule holds for every file here, and {@link #delete}, {@link #move}
 * and {@link #replace} are the only places that remove, rename or write
 * over one: nothing is deleted because an operation failed. A file goes
 * only for a reason of {@link Gone}. A file that cannot be read now is
 * kept and read again later; only bytes that were read and are wrong
 * are damaged, and those stay as well until the user gives them up. A
 * read that gave fewer bytes than the file has is no read. No rename
 * ever lands on a file that is there. A note of a rename or a deletion
 * names its files by name and header identity, and touches no other
 * when it is replayed: what was written under a name since is another
 * text.
 */
final class Journal {
	/**
	 * base: the stored revision the text was last equal to, null for none.
	 * keptOver: the stored revision the user chose to overwrite, null for a
	 * file that was absent. replaced is read from journals of an older form
	 * that held text a reload replaced in the journal's place. id, see
	 * {@link #identity}: every write that continues the same unsaved text
	 * keeps it, also after a rename, and unsaved text that starts anew gets
	 * another. 0 is a journal written before there was one. merged: the
	 * stored revision the text was last merged with, whose marks it may
	 * have, null for none. read: the stored revision whose text the unsaved
	 * one was made of, see {@link Histories#base}, null where it is not known;
	 * behind: whether Undo went back over that merge.
	 */
	record Header(ProjectPath path, String base, boolean kept,
			String keptOver, boolean replaced, long id, String merged,
			String read, boolean behind) {
		Header(ProjectPath path, String base, boolean kept,
				String keptOver, boolean replaced, long id, String merged) {
			this(path, base, kept, keptOver, replaced, id, merged, null, false);
		}

		Header(ProjectPath path, String base, boolean kept,
				String keptOver, boolean replaced, long id) {
			this(path, base, kept, keptOver, replaced, id, null);
		}

		Header(ProjectPath path, String base, boolean kept,
				String keptOver) {
			this(path, base, kept, keptOver, false, 0);
		}

		Header(ProjectPath path, String base, boolean kept,
				String keptOver, boolean replaced) {
			this(path, base, kept, keptOver, replaced, 0);
		}
	}

	static long identity() {
		long id = java.util.UUID.randomUUID().getLeastSignificantBits();
		return id != 0 ? id : 1;
	}

	/**
	 * A rename to to, or a deletion when to is null, that the journals have
	 * yet to follow. It is kept in the folder before storage is touched, so
	 * that a project opened after the process died finishes or drops it, by
	 * what storage holds then.
	 */
	record Move(ProjectPath from, ProjectPath to) {
		boolean touches(ProjectPath path) {
			return path.equals(from) ||
					path.toString().startsWith(from + "/");
		}

		// Null when it is deleted.
		ProjectPath moved(ProjectPath path) {
			if (!touches(path)) {
				return path;
			}
			ProjectParseResult<ProjectPath> moved = to == null
					? null
					: ProjectPath.parse(to + path.toString().substring(
							from.toString().length()));
			return moved != null && moved.isSuccess()
					? moved.value()
					: null;
		}
	}

	/**
	 * A file a note of a move was made for: its name and header identity
	 * then, 0 when it had no whole one. followed: its text was written under
	 * the new name of a rename, made durable and read back, and only this
	 * file is left to go.
	 */
	record Noted(String name, long id, boolean followed) {
		Noted(String name, long id) {
			this(name, id, false);
		}
	}

	/**
	 * A move and the files it is for: the journals and replaced texts at and
	 * under its source when it was noted. Replaying it touches only these,
	 * each only while it has the identity noted: text written under one of
	 * the names since, as text typed after a deletion, is not what the user
	 * renamed or gave up.
	 */
	record Note(Move move, List<Noted> files) {
	}

	record Change(int start, int removed, String inserted) {
	}

	/**
	 * text is null and problem tells why when the header or the snapshot is
	 * damaged or holds more than a document may: no more than that is taken
	 * into memory. tooLarge: the records after the snapshot made the text
	 * larger than {@link Document#MAX_BYTES}; it is recovered all the same.
	 * damaged: reading it again gives nothing else; a null text without it
	 * means the device had no memory to read a journal that may be whole.
	 */
	record Recovered(Header header, Text text, int revision, Said problem,
			boolean tooLarge, boolean damaged) {
	}

	/**
	 * Text a reload replaced, kept beside the journal of its file under
	 * number; a later one has a higher number. The number is unique in the
	 * folder and stays with the text through renames: it is part of the
	 * file name, so what is kept is told from the files alone. merged: as
	 * in its header.
	 */
	record Replaced(int number, Text text, String merged) {
	}

	// Why a file of the folder may go; there is no other reason.
	private enum Gone {
		// Another file holds its text, or a newer text of the same document:
		// written, made durable, and read back whole.
		SUCCEEDED,
		/** The user asked: a confirmed discard, or deleting the file. */
		ASKED,
		/** Its file has no unsaved text: storage holds what it has. */
		SAVED,
		/** Neither undo nor redo of its document lead to it. */
		UNREACHABLE,
		// Its text was written under its file's name after a rename, made
		// durable and read back, and the note says so. What became of that one
		// since is its file's affair.
		FOLLOWED,
		// Never a file of the folder: an unfinished write, a note of a move, or
		// a draft of the form before journals.
		NO_TEXT
	}

	enum Appended {
		/** The records are in the journal, not yet synced. */
		DONE,
		/** The journal does not continue there: write a snapshot. */
		SNAPSHOT,
		FAILED
	}

	// "SEJ1"
	private static final int MAGIC = 0x53454a31;
	private static final String SUFFIX = ".journal";
	private static final String REPLACED = ".replaced";
	static final String TEMP_PREFIX = ".journal-";
	static final String TEMP = ".tmp";
	private static final String MOVE = "moving";
	private static final String ASIDES = "asides";
	// What the format before this one called a journal.
	private static final String DRAFT = ".draft";
	// Records are rewritten into a snapshot once they exceed the snapshot's
	// size, but not before MIN_RECORDS and at the latest at MAX_RECORDS.
	private static final long MIN_RECORDS = 16 * 1024;
	private static final long MAX_RECORDS = 128 * 1024;
	// The most bytes a header and a snapshot are read as, checked before any
	// are taken into memory: a path and two revisions, and a document's
	// text, whose characters take at most twice the bytes here that they
	// take in a file.
	private static final int MAX_HEAD = 256 * 1024;
	private static final long MAX_TEXT = 2 * Document.MAX_BYTES;
	// The most bytes a journal file is read as: more is no journal.
	private static final long MAX_FILE = 12L + MAX_HEAD + 8 + MAX_TEXT +
			MAX_RECORDS + 1024;

	// As last read or written.
	private record Tail(int revision, long length, long snapshot,
			long records, long id) {
	}

	private static final Map<String, Journal> OWNERS = new HashMap<>();

	private final Map<ProjectPath, Tail> tails = new HashMap<>();
	// The identity of the journal of each path this one wrote or read whole:
	// such a journal is the earlier state of that text without being read
	// again.
	private final Map<ProjectPath, Long> ids = new HashMap<>();
	private final File dir;
	private final Disk disk;
	// The folder itself, however its path is spelled.
	private final String key;

	Journal(File dir) {
		this(dir, Disk.REAL);
	}

	Journal(File dir, Disk disk) {
		this.dir = dir;
		this.disk = disk;
		key = key(disk, dir);
	}

	private static String key(Disk disk, File dir) {
		try {
			return disk.canonical(dir);
		} catch (IOException e) {
			return dir.getAbsolutePath();
		}
	}

	// In place of the one that did; returns this.
	Journal own() {
		synchronized (OWNERS) {
			OWNERS.put(key, this);
		}
		return this;
	}

	// So the next command changes nothing.
	void release() {
		synchronized (OWNERS) {
			if (owns()) {
				OWNERS.remove(key);
			}
		}
	}

	// Run abandon when no journal owns dir and it holds no file, while none
	// can come to own it.
	static void ifAbandoned(File dir, Runnable abandon) {
		ifAbandoned(Disk.REAL, dir, abandon);
	}

	// A folder that is there and cannot be listed now is not empty.
	static void ifAbandoned(Disk disk, File dir, Runnable abandon) {
		synchronized (OWNERS) {
			File[] kept = disk.list(dir);
			if (!OWNERS.containsKey(key(disk, dir)) && (kept != null
					? kept.length == 0
					: !disk.exists(dir))) {
				abandon.run();
			}
		}
	}

	Asides asides() {
		return new Asides(new File(dir, ASIDES));
	}

	private boolean owns() {
		synchronized (OWNERS) {
			return OWNERS.get(key) == this;
		}
	}

	/**
	 * Replace the journal of header's path with text at revision, synced.
	 * Only a journal of the same identity is written over: an earlier state
	 * of this text. One of another identity, one without a header, and one
	 * that cannot be read now is another text for all that is known, and is
	 * put aside first, like text a reload replaced.
	 */
	boolean snapshot(Header header, int revision, Text text) {
		if (!owns()) {
			return false;
		}
		ProjectPath path = header.path();
		tails.remove(path);
		Long known = ids.get(path);
		if ((known == null || known != header.id()) &&
				!earlier(path, header.id()) && !setAside(path)) {
			return false;
		}
		Tail tail = write(name(path), header, revision, text);
		if (tail != null) {
			tails.put(path, tail);
			ids.put(path, header.id());
		}
		return tail != null;
	}

	private boolean earlier(ProjectPath path, long id) {
		File file = file(path);
		if (!disk.exists(file)) {
			return true;
		}
		try {
			Header there = head(file);
			return there != null && there.id() == id;
		} catch (IOException e) {
			return false;
		}
	}

	// Null when it was not written.
	private Tail write(String name, Header header, int revision,
			Text text) {
		byte[] head = header(header, revision);
		long[] length = {0};
		CRC32 crc = new CRC32();
		encode(text, bytes -> {
			length[0] += bytes.length;
			crc.update(bytes, 0, bytes.length);
		});
		return replace(disk, dir, name, out -> {
			DataOutputStream data = new DataOutputStream(out);
			data.writeInt(MAGIC);
			writeBlock(data, head);
			// As writeBlock does, a line at a time.
			data.writeInt((int) length[0]);
			encode(text, data::write);
			data.writeInt((int) crc.getValue());
			data.flush();
		}, this::whole) ? new Tail(revision, 12L + head.length + 8 + length[0],
				length[0], 0, header.id()) : null;
	}

	private interface Bytes<E extends Exception> {
		void take(byte[] bytes) throws E;
	}

	private static <E extends Exception> void encode(Text text,
			Bytes<E> out) throws E {
		byte[] feed = {'\n'};
		for (int i = 0, lines = text.lineCount(); i < lines; ++i) {
			if (i > 0) {
				out.take(feed);
			}
			out.take(encode(text.line(i)));
		}
	}

	/**
	 * Append the changes from revision from to to, without a sync.
	 * {@link Appended#SNAPSHOT} when the journal is not at from, cannot be
	 * read, or its records should be rewritten into a snapshot.
	 */
	Appended append(ProjectPath path, int from, int to,
			List<Change> changes) {
		if (!owns()) {
			return Appended.FAILED;
		}
		Tail tail = tails.get(path);
		if (tail == null) {
			Recovered recovered = read(path);
			tail = recovered != null && recovered.text() != null
					? tails.get(path)
					: null;
		}
		if (tail == null || tail.revision() != from) {
			return Appended.SNAPSHOT;
		}
		byte[] record = record(from, to, changes);
		long records = tail.records() + record.length + 8;
		if (records > Math.max(MIN_RECORDS,
				Math.min(tail.snapshot(), MAX_RECORDS))) {
			return Appended.SNAPSHOT;
		}
		File file = file(path);
		// Not as long as what was read or written whole: shorter, gone, or with
		// bytes of no record after the last one. Nothing is appended after
		// those, and nothing is cut: the whole text is written anew.
		if (disk.length(file) != tail.length()) {
			tails.remove(path);
			return Appended.SNAPSHOT;
		}
		try {
			disk.write(file, out -> {
				DataOutputStream data = new DataOutputStream(out);
				writeBlock(data, record);
				data.flush();
			}, true);
		} catch (IOException e) {
			tails.remove(path);
			return Appended.FAILED;
		}
		tails.put(path, new Tail(to, tail.length() + record.length + 8,
				tail.snapshot(), records, tail.id()));
		return Appended.DONE;
	}

	boolean setHeader(Header header) {
		Recovered recovered = read(header.path());
		return recovered != null && recovered.text() != null &&
				snapshot(new Header(header.path(), header.base(),
						header.kept(), header.keptOver(), header.replaced(),
						header.id(), recovered.header().merged(),
						recovered.header().read(),
						recovered.header().behind()),
						recovered.revision(), recovered.text());
	}

	/**
	 * Put the journal of path aside before a reload replaces its text: made
	 * durable, then renamed, so the file has no journal and the text is kept
	 * until {@link #forget} or {@link #putBack}. Only a journal that holds
	 * its text at revision; with -1, as it is. Returns the number the text
	 * is kept under, or -1 when the journal is as it was.
	 */
	int putAside(ProjectPath path, int revision) {
		if (!owns()) {
			return -1;
		}
		Recovered recovered = read(path);
		File[] all = list(name -> name.endsWith(REPLACED));
		if (recovered == null || recovered.text() == null || all == null ||
				revision >= 0 && recovered.revision() != revision) {
			return -1;
		}
		tails.remove(path);
		int number = next(all);
		File file = file(path);
		try {
			disk.sync(file);
		} catch (IOException e) {
			return -1;
		}
		if (!move(file, replacedFile(path, number))) {
			return -1;
		}
		ids.remove(path);
		return number;
	}

	/**
	 * Put the journal of path aside whatever it holds: it could not be read
	 * when its file was opened, and text typed into the stored text is about
	 * to take its place. Kept like text a reload replaced, so undo leads to
	 * it once it can be read. Returns whether path has no journal now.
	 */
	boolean setAside(ProjectPath path) {
		if (!owns()) {
			return false;
		}
		tails.remove(path);
		File file = file(path);
		if (!disk.exists(file)) {
			return true;
		}
		File[] all = list(name -> name.endsWith(REPLACED));
		if (all == null || !move(file, replacedFile(path, next(all)))) {
			return false;
		}
		ids.remove(path);
		return true;
	}

	// One more than any text kept in the folder, of any file.
	private static int next(File[] all) {
		int number = 1;
		for (File kept : all) {
			number = Math.max(number, number(kept) + 1);
		}
		return number;
	}

	/**
	 * Take back {@link #putAside}: it is the journal again, unless one was
	 * written since, which is newer; then it goes. When it can be neither,
	 * it stays as text undo leads to.
	 */
	void putBack(ProjectPath path, int number) {
		if (!owns()) {
			return;
		}
		File kept = replacedFile(path, number);
		File file = file(path);
		tails.remove(path);
		ids.remove(path);
		if (!disk.isFile(kept)) {
			return;
		} else if (disk.exists(file)) {
			delete(kept, Gone.SUCCEEDED, file);
		} else {
			move(kept, file);
		}
	}

	/**
	 * Make the newest replaced text of path its journal, when it has none:
	 * the stored file is gone, so there is no text for undo to lead back
	 * from. Returns whether path has a journal now.
	 */
	boolean promote(ProjectPath path) {
		File file = file(path);
		File[] kept = owns() ? replacedFiles(path) : null;
		if (disk.exists(file) || kept == null || kept.length < 1) {
			return disk.exists(file);
		}
		tails.remove(path);
		ids.remove(path);
		return move(kept[kept.length - 1], file);
	}

	// Oldest first. One that cannot be read now, or is damaged, is left out
	// and stays as it is.
	List<Replaced> replaced(ProjectPath path) {
		List<Replaced> replaced = new ArrayList<>();
		File[] files = replacedFiles(path);
		for (File file : files != null ? files : new File[0]) {
			Recovered recovered;
			try {
				recovered = parse(path, file).recovered();
			} catch (OutOfMemoryError e) {
				continue;
			}
			if (recovered.text() != null) {
				replaced.add(new Replaced(number(file), recovered.text(),
						recovered.header().merged()));
			}
		}
		return replaced;
	}

	// As far as the folder can be read now; complete: all of it could.
	record Kept(Set<ProjectPath> paths, boolean complete) {
	}

	Kept kept() {
		Set<ProjectPath> paths = new LinkedHashSet<>();
		File[] files = list(name -> name.endsWith(REPLACED));
		boolean complete = files != null;
		for (File file : files != null ? files : new File[0]) {
			try {
				Header header = head(file);
				if (header != null && named(file, header.path())) {
					paths.add(header.path());
				}
			} catch (IOException e) {
				complete = false;
			}
		}
		return new Kept(paths, complete);
	}

	// Nothing leads back to it anymore.
	void forget(ProjectPath path, int number) {
		if (owns()) {
			delete(replacedFile(path, number), Gone.UNREACHABLE, null);
		}
	}

	// Oldest first; null when the folder cannot be listed now.
	private File[] replacedFiles(ProjectPath path) {
		String prefix = digest(path) + ".";
		File[] files = list(name -> name.startsWith(prefix) &&
				name.endsWith(REPLACED) && number(name) > 0);
		if (files != null) {
			Arrays.sort(files,
					(a, b) -> Integer.compare(number(a), number(b)));
		}
		return files;
	}

	private File replacedFile(ProjectPath path, int number) {
		return new File(dir, digest(path) + "." + number + REPLACED);
	}

	private static int number(File file) {
		return number(file.getName());
	}

	// From digest.number.replaced, else 0.
	private static int number(String name) {
		int end = name.length() - REPLACED.length();
		int start = name.lastIndexOf('.', end - 1) + 1;
		try {
			return start > 0 && start < end
					? Integer.parseInt(name.substring(start, end))
					: 0;
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	// The one place a file of the folder is deleted: for why, and after
	// another only when that successor is there and whole.
	private boolean delete(File file, Gone why, File successor) {
		if (why == Gone.SUCCEEDED && (successor == null ||
				!disk.isFile(successor) || !whole(successor))) {
			return false;
		}
		return disk.delete(file);
	}

	// The one place a file of the folder is renamed: never onto one that is
	// there.
	private boolean move(File from, File to) {
		return !disk.exists(to) && disk.rename(from, to);
	}

	private boolean whole(File file) {
		try (DataInputStream in = new DataInputStream(
				new BufferedInputStream(disk.open(file)))) {
			return readMagic(in) && isBlock(in, MAX_HEAD) &&
					isBlock(in, MAX_TEXT);
		} catch (IOException e) {
			return false;
		}
	}

	// Whether readBlock reads one, without keeping it.
	private static boolean isBlock(DataInputStream in, long max)
			throws IOException {
		int left = in.readInt();
		if (left < 0 || left > max) {
			return false;
		}
		CRC32 crc = new CRC32();
		byte[] buffer = new byte[8192];
		for (int n; left > 0; left -= n) {
			n = in.read(buffer, 0, Math.min(left, buffer.length));
			if (n < 0) {
				return false;
			}
			crc.update(buffer, 0, n);
		}
		return in.readInt() == (int) crc.getValue();
	}

	/**
	 * move with the files it is for, as they are now: every journal and
	 * replaced text at or under its source, and what has the source's name
	 * and no header to tell. Null when the folder or one of its files cannot
	 * be read now: then nobody knows what the move is for.
	 */
	Note noted(Move move) {
		File[] files = list(name -> name.endsWith(SUFFIX) ||
				name.endsWith(REPLACED));
		if (files == null) {
			return null;
		}
		List<Noted> noted = new ArrayList<>();
		for (File file : files) {
			Header header;
			try {
				header = head(file);
			} catch (IOException e) {
				return null;
			}
			if (header != null
					? move.touches(header.path()) &&
							named(file, header.path())
					: named(file, move.from())) {
				noted.add(new Noted(file.getName(),
						header != null ? header.id() : 0));
			}
		}
		return new Note(move, noted);
	}

	private static boolean named(File file, ProjectPath path) {
		String name = file.getName();
		return name.equals(name(path)) || name.endsWith(REPLACED) &&
				number(name) > 0 && name.startsWith(digest(path) + ".");
	}

	// Null keeps that no move is under way.
	boolean setNote(Note note) {
		if (!owns()) {
			return false;
		}
		if (note == null) {
			return delete(new File(dir, MOVE), Gone.NO_TEXT, null);
		}
		Move move = note.move();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(move.from().toString());
			out.writeBoolean(move.to() != null);
			out.writeUTF(move.to() != null ? move.to().toString() : "");
			out.writeInt(note.files().size());
			for (Noted noted : note.files()) {
				out.writeUTF(noted.name());
				out.writeLong(noted.id());
				out.writeBoolean(noted.followed());
			}
		} catch (IOException e) {
			return false;
		}
		byte[] written = bytes.toByteArray();
		return replace(disk, dir, MOVE, out -> out.write(written), null);
	}

	// Also one that cannot be read.
	boolean moving() {
		return disk.exists(new File(dir, MOVE));
	}

	// Then that journal is what the rename or the deletion was for, whoever
	// finds it under the name.
	boolean names(Note note, ProjectPath path, long id) {
		String name = name(path);
		for (Noted noted : note.files()) {
			if (noted.id() == id && noted.name().equals(name)) {
				return true;
			}
		}
		return false;
	}

	// Also null for one that cannot be read now. A note of the form before
	// notes named their files is for every file at and under its path.
	Note note() {
		File file = new File(dir, MOVE);
		if (!disk.isFile(file) || disk.length(file) > MAX_HEAD) {
			return null;
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(Disk.whole(disk, file,
						MAX_HEAD)))) {
			if (in.readInt() != MAGIC) {
				return null;
			}
			ProjectParseResult<ProjectPath> from = ProjectPath.parse(
					in.readUTF());
			boolean moved = in.readBoolean();
			ProjectParseResult<ProjectPath> to = ProjectPath.parse(
					in.readUTF());
			if (!from.isSuccess() || moved && !to.isSuccess()) {
				return null;
			}
			Move move = new Move(from.value(), moved ? to.value() : null);
			if (in.available() == 0) {
				// Of the form before notes named their files: those at and under the
				// path now. Null while they cannot be told.
				return noted(move);
			}
			List<Noted> files = new ArrayList<>();
			for (int i = in.readInt(); i-- > 0; ) {
				files.add(new Noted(in.readUTF(), in.readLong(),
						in.readBoolean()));
			}
			return new Note(move, files);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/**
	 * Let the files note names follow its move, which storage made: each
	 * journal and replaced text is kept for the new path with its text,
	 * header and number, or deleted with its file. Only the files named,
	 * each only while it has the identity noted. Where the new path has one
	 * already, this one goes only when that holds exactly its text; else
	 * both stay. Returns the files that have yet to follow. One that cannot
	 * be read or written now is left for the next call; one whose text is
	 * under the new name and only could not be deleted is left as followed,
	 * so it is never written there twice.
	 */
	Note follow(Note note) {
		if (!owns()) {
			return note;
		}
		Move move = note.move();
		List<Noted> left = new ArrayList<>();
		for (Noted noted : note.files()) {
			try {
				File file = new File(dir, noted.name());
				Header header = head(file);
				if (!disk.exists(file) ||
						(header != null ? header.id() : 0) != noted.id()) {
					// Not there, or another text now. The one noted may have been put aside
					// by the text that took its name.
					file = aside(noted);
					if (file == null) {
						continue;
					}
					header = head(file);
				}
				// One without a header is known by its name alone, which tells it only
				// for the source itself.
				ProjectPath path = header != null
						? header.path()
						: move.from();
				if (noted.followed()) {
					if (!delete(file, Gone.FOLLOWED, null)) {
						left.add(noted);
					}
				} else if (move.touches(path) && named(file, path)) {
					// A journal stays one under the new name, also when put aside since.
					Followed followed = follow(file, header, path,
							move.moved(path),
							noted.name().endsWith(SUFFIX));
					if (followed != Followed.DONE) {
						left.add(new Noted(noted.name(), noted.id(),
								followed == Followed.WRITTEN));
					}
				}
			} catch (IOException | OutOfMemoryError e) {
				// It may be one to follow: asked again later.
				left.add(noted);
			}
		}
		return new Note(move, left);
	}

	// Told by its identity; null when there is none. It throws when that
	// cannot be told now.
	private File aside(Noted noted) throws IOException {
		int dot = noted.name().indexOf('.');
		if (noted.id() == 0 || dot < 0) {
			return null;
		}
		String prefix = noted.name().substring(0, dot + 1);
		File[] files = list(name -> name.startsWith(prefix) &&
				name.endsWith(REPLACED) && !name.equals(noted.name()));
		if (files == null) {
			throw new IOException("the folder cannot be listed");
		}
		for (File file : files) {
			Header header = head(file);
			if (header != null && header.id() == noted.id()) {
				return file;
			}
		}
		return null;
	}

	private enum Followed {
		DONE,
		LEFT,
		// Its text is under the new name; it could not be deleted.
		WRITTEN
	}

	// file, the journal of path or a replaced text of it, becomes that of
	// to, a journal there when journal, or goes with its file when to is
	// null. header is null for one that has no whole one.
	private Followed follow(File file, Header header, ProjectPath path,
			ProjectPath to, boolean journal) {
		tails.remove(path);
		if (file.getName().endsWith(SUFFIX)) {
			ids.remove(path);
		}
		if (to == null) {
			return delete(file, Gone.ASKED, null)
					? Followed.DONE
					: Followed.LEFT;
		}
		tails.remove(to);
		File target = journal ? file(to) : replacedFile(to, number(file));
		Recovered mine = header != null
				? parse(path, file).recovered()
				: null;
		boolean unread = mine != null && mine.text() == null &&
				!mine.damaged();
		if (disk.exists(target)) {
			// That one is there proves nothing: only when it holds this very text,
			// read now, is it this one's successor. Else both stay.
			if (mine == null || mine.text() == null) {
				return unread ? Followed.LEFT : Followed.DONE;
			}
			Recovered there = parse(to, target).recovered();
			if (there.text() == null) {
				return there.damaged() ? Followed.DONE : Followed.LEFT;
			} else if (!mine.text().toString().equals(
					there.text().toString())) {
				return Followed.DONE;
			}
		} else if (unread) {
			// It stays, to follow when it can be read.
			return Followed.LEFT;
		} else if (mine == null || mine.text() == null) {
			// Damaged, it is told under the new name as it is.
			return move(file, target) ? Followed.DONE : Followed.LEFT;
		} else if (write(target.getName(), new Header(to, header.base(),
				header.kept(), header.keptOver(), header.replaced(),
				header.id(), header.merged(), header.read(),
				header.behind()), mine.revision(),
				mine.text()) == null) {
			return Followed.LEFT;
		} else if (journal) {
			ids.put(to, header.id());
		}
		return delete(file, Gone.SUCCEEDED, target)
				? Followed.DONE
				: Followed.WRITTEN;
	}

	// Without reading its text; null when none can be read.
	Header header(ProjectPath path) {
		return header(file(path));
	}

	private Header header(File file) {
		try {
			return head(file);
		} catch (IOException e) {
			return null;
		}
	}

	// Null when it is not there or holds no whole one; throws when file
	// cannot be read now.
	private Header head(File file) throws IOException {
		if (!disk.isFile(file)) {
			return null;
		}
		byte[] bytes = Disk.whole(disk, file, MAX_HEAD + 16);
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes))) {
			byte[] head = readMagic(in) ? readBlock(in, MAX_HEAD) : null;
			return head != null ? header(new DataInputStream(
					new ByteArrayInputStream(head))) : null;
		} catch (IOException | RuntimeException e) {
			return null;
		} catch (OutOfMemoryError e) {
			throw new IOException("it does not fit into memory", e);
		}
	}

	Recovered read(ProjectPath path) {
		File file = file(path);
		if (!disk.isFile(file)) {
			return null;
		}
		Parsed parsed;
		try {
			parsed = parse(path, file);
		} catch (OutOfMemoryError e) {
			// It may be whole: to be read again, never given up.
			parsed = new Parsed(problem(path,
					Said.of(Said.Kind.TOO_LARGE_FOR_DEVICE), false), null);
		}
		if (parsed.tail() != null) {
			tails.put(path, parsed.tail());
			ids.put(path, parsed.tail().id());
		} else {
			tails.remove(path);
		}
		return parsed.recovered();
	}

	private record Parsed(Recovered recovered, Tail tail) {
	}

	// As the journal of path, or as text of it that was put aside.
	private Parsed parse(ProjectPath path, File file) {
		byte[] all;
		try {
			all = Disk.whole(disk, file, MAX_FILE);
		} catch (IOException e) {
			// Whatever it holds, it is as it was: to be read again. Fewer bytes
			// than it has are no read either.
			return new Parsed(problem(path,
					Said.of(Said.Kind.NOT_READ_NOW), false), null);
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(all))) {
			byte[] head = readMagic(in) ? readBlock(in, MAX_HEAD) : null;
			if (head == null) {
				return damaged(path, Said.of(Said.Kind.HEADER_DAMAGED));
			}
			Header header;
			int revision;
			try (DataInputStream fields = new DataInputStream(
					new ByteArrayInputStream(head))) {
				header = header(fields);
				fields.reset();
				revision = revision(fields);
			}
			if (!path.equals(header.path())) {
				return damaged(path, Said.of(Said.Kind.BELONGS_TO,
						header.path().toString()));
			}
			byte[] bytes = readBlock(in, MAX_TEXT);
			if (bytes == null) {
				return damaged(path, Said.of(Said.Kind.TEXT_DAMAGED));
			} else if (fileBytes(bytes) > Document.MAX_BYTES) {
				return damaged(path, Said.of(Said.Kind.TEXT_TOO_LARGE));
			}
			Text text = Text.of(decode(bytes));
			long length = 12L + head.length + 8 + bytes.length;
			long records = 0;
			// No more records than are ever appended, all together.
			for (byte[] record; (record = readBlock(in,
					MAX_RECORDS - records - 8)) != null; ) {
				Replayed replayed = replay(record, revision, text);
				if (replayed == null) {
					break;
				}
				revision = replayed.revision;
				text = replayed.text;
				length += record.length + 8;
				records += record.length + 8;
			}
			return new Parsed(new Recovered(header, text, revision, null,
					TextBytes.length(text) > Document.MAX_BYTES, false),
					new Tail(revision, length, bytes.length, records,
							header.id()));
		} catch (IOException | RuntimeException e) {
			return damaged(path, Said.of(Said.Kind.NOT_A_JOURNAL));
		}
	}

	/**
	 * The header of every journal with a readable one, and how many have
	 * none, so no file is known for them until the file they are named
	 * after is opened. complete: the folder and every journal could be read
	 * now, so none is missing for that alone.
	 */
	record Scan(Map<ProjectPath, Header> headers, int damaged,
			boolean complete) {
	}

	Map<ProjectPath, Header> headers() {
		return scan().headers();
	}

	// The texts are not read.
	Scan scan() {
		Map<ProjectPath, Header> headers = new LinkedHashMap<>();
		int damaged = 0;
		File[] files = list(name -> name.endsWith(SUFFIX));
		boolean complete = files != null;
		for (File file : files != null ? files : new File[0]) {
			int known = headers.size();
			// Not a journal anyone can read stays as it is.
			Header header = null;
			try {
				header = head(file);
			} catch (IOException e) {
				complete = false;
			}
			if (header != null && Asides.holds(header.path())) {
				// Of a file that was deleted and may come back.
				continue;
			}
			if (header != null &&
					file.getName().equals(name(header.path()))) {
				headers.put(header.path(), header);
			}
			damaged += headers.size() == known ? 1 : 0;
		}
		return new Scan(headers, damaged, complete);
	}

	// Its file has no unsaved text; returns whether none is kept now.
	boolean remove(ProjectPath path) {
		if (!owns()) {
			return false;
		}
		tails.remove(path);
		ids.remove(path);
		return delete(file(path), Gone.SAVED, null);
	}

	// Only if still damaged; one written since stays, and so does one the
	// device only had no memory to read.
	boolean dismiss(ProjectPath path) {
		if (!owns()) {
			return false;
		}
		Recovered recovered = read(path);
		tails.remove(path);
		ids.remove(path);
		return recovered == null || recovered.text() != null ||
				recovered.damaged() &&
						delete(file(path), Gone.ASKED, null);
	}

	// As when the app goes to the background; returns whether all are.
	boolean sync() {
		File[] files = list(name -> name.endsWith(SUFFIX));
		boolean synced = files != null;
		for (File file : files != null ? files : new File[0]) {
			try {
				disk.sync(file);
			} catch (IOException e) {
				synced = false;
			}
		}
		return synced;
	}

	// What earlier versions and crashes left: the drafts of the format
	// before and unfinished snapshots.
	void removeLeftovers() {
		File[] files = !owns() ? null : list(name -> name.endsWith(DRAFT) ||
				name.startsWith(TEMP_PREFIX) && name.endsWith(TEMP));
		for (File file : files != null ? files : new File[0]) {
			delete(file, Gone.NO_TEXT, null);
		}
	}

	private interface Named {
		boolean is(String name);
	}

	// Null when the folder is there and cannot be listed now.
	private File[] list(Named named) {
		File[] files = disk.list(dir);
		if (files == null && disk.exists(dir)) {
			return null;
		}
		List<File> listed = new ArrayList<>();
		for (File file : files != null ? files : new File[0]) {
			if (named.is(file.getName())) {
				listed.add(file);
			}
		}
		return listed.toArray(new File[0]);
	}

	File file(ProjectPath path) {
		return new File(dir, name(path));
	}

	interface Check {
		boolean whole(File file);
	}

	/**
	 * Replace the file name in dir with what source writes, creating dir:
	 * written to a file of its own, made durable, read back by check when
	 * there is one, and only then given the name. When any of that fails,
	 * what had the name has it still.
	 */
	static boolean replace(Disk disk, File dir, String name,
			ProjectStore.Source source, Check check) {
		File temp = null;
		try {
			temp = disk.temp(dir, TEMP_PREFIX, TEMP);
			disk.write(temp, source, false);
			disk.sync(temp);
			if ((check == null || check.whole(temp)) &&
					disk.rename(temp, new File(dir, name))) {
				temp = null;
				return true;
			}
			return false;
		} catch (IOException e) {
			return false;
		} finally {
			if (temp != null) {
				// Never a file of the folder: an unfinished write.
				disk.delete(temp);
			}
		}
	}

	private static Parsed damaged(ProjectPath path, Said problem) {
		return new Parsed(problem(path, problem, true), null);
	}

	private static Recovered problem(ProjectPath path, Said problem,
			boolean damaged) {
		return new Recovered(null, null, -1,
				Said.of(Said.Kind.NOT_RECOVERED, path.toString(), problem),
				false, damaged);
	}

	private record Replayed(int revision, Text text) {
	}

	// Null when it does not continue the journal at revision or does not
	// fit text.
	private static Replayed replay(byte[] record, int revision, Text text) {
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(record))) {
			if (in.readInt() != revision) {
				return null;
			}
			int to = in.readInt();
			for (int i = in.readInt(); i-- > 0; ) {
				int start = in.readInt();
				int removed = in.readInt();
				int length = in.readInt();
				if (start < 0 || removed < 0 || length < 0 ||
						length > in.available() ||
						(long) start + removed > text.length()) {
					return null;
				}
				byte[] inserted = new byte[length];
				in.readFully(inserted);
				text = text.replace(start, start + removed,
						Text.of(decode(inserted)));
			}
			return in.available() == 0 ? new Replayed(to, text) : null;
		} catch (IOException e) {
			return null;
		}
	}

	private static byte[] header(Header header, int revision) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeUTF(header.path().toString());
			writeRevision(out, header.base());
			out.writeBoolean(header.kept());
			writeRevision(out, header.keptOver());
			out.writeInt(revision);
			out.writeBoolean(header.replaced());
			out.writeLong(header.id());
			writeRevision(out, header.merged());
			writeRevision(out, header.read());
			out.writeBoolean(header.behind());
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return bytes.toByteArray();
	}

	// One written before the mark of a reload was kept ends after the
	// revision, one written before journals had an identity after the mark,
	// one from before merges after the identity, and one written before the
	// text last read was kept after the merge.
	private static Header header(DataInputStream in) throws IOException {
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(
				in.readUTF());
		if (!path.isSuccess()) {
			throw new IOException("not a path");
		}
		String base = readRevision(in);
		boolean kept = in.readBoolean();
		String keptOver = readRevision(in);
		in.readInt();
		boolean replaced = in.available() > 0 && in.readBoolean();
		return new Header(path.value(), base, kept, keptOver, replaced,
				in.available() >= 8 ? in.readLong() : 0,
				in.available() > 0 ? readRevision(in) : null,
				in.available() > 0 ? readRevision(in) : null,
				in.available() > 0 && in.readBoolean());
	}

	private static int revision(DataInputStream in) throws IOException {
		in.readUTF();
		readRevision(in);
		in.readBoolean();
		readRevision(in);
		return in.readInt();
	}

	private static byte[] record(int from, int to, List<Change> changes) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(from);
			out.writeInt(to);
			out.writeInt(changes.size());
			for (Change change : changes) {
				byte[] inserted = encode(change.inserted());
				out.writeInt(change.start());
				out.writeInt(change.removed());
				out.writeInt(inserted.length);
				out.write(inserted);
			}
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		return bytes.toByteArray();
	}

	static void writeRevision(DataOutputStream out, String revision)
			throws IOException {
		out.writeBoolean(revision != null);
		out.writeUTF(revision != null ? revision : "");
	}

	static String readRevision(DataInputStream in)
			throws IOException {
		boolean present = in.readBoolean();
		String revision = in.readUTF();
		return present ? revision : null;
	}

	private static boolean readMagic(DataInputStream in) throws IOException {
		try {
			return in.readInt() == MAGIC;
		} catch (EOFException e) {
			return false;
		}
	}

	// A block is its length, its bytes and their CRC-32.
	static void writeBlock(DataOutputStream out, byte[] bytes)
			throws IOException {
		out.writeInt(bytes.length);
		out.write(bytes);
		out.writeInt((int) crc(bytes));
	}

	// Null at the end, at a torn block, one of more than max bytes or one
	// whose checksum does not match.
	static byte[] readBlock(DataInputStream in, long max)
			throws IOException {
		try {
			int length = in.readInt();
			// More than the file has left is a damaged length.
			if (length < 0 || length > max || length > in.available()) {
				return null;
			}
			byte[] bytes = Room.whole(length, () -> new byte[length]);
			in.readFully(bytes);
			return in.readInt() == (int) crc(bytes) ? bytes : null;
		} catch (EOFException e) {
			return null;
		}
	}

	private static long crc(byte[] bytes) {
		CRC32 crc = new CRC32();
		crc.update(bytes, 0, bytes.length);
		return crc.getValue();
	}

	// Each char on its own, as modified UTF-8 does, so lone surrogates and
	// NUL come back as they were.
	static byte[] encode(String s) {
		int plain = 0;
		while (plain < s.length() && s.charAt(plain) >= 0x01 &&
				s.charAt(plain) <= 0x7f) {
			++plain;
		}
		if (plain == s.length()) {
			return s.getBytes(StandardCharsets.US_ASCII);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream(s.length());
		for (int i = 0, n = s.length(); i < n; ++i) {
			char c = s.charAt(i);
			if (c >= 0x01 && c <= 0x7f) {
				out.write(c);
			} else if (c <= 0x7ff) {
				out.write(0xc0 | (c >> 6));
				out.write(0x80 | (c & 0x3f));
			} else {
				out.write(0xe0 | (c >> 12));
				out.write(0x80 | ((c >> 6) & 0x3f));
				out.write(0x80 | (c & 0x3f));
			}
		}
		return out.toByteArray();
	}

	// As Document.bytes counts them, without decoding.
	private static long fileBytes(byte[] bytes) {
		long count = 0;
		for (int i = 0, n = bytes.length; i < n; ) {
			int b = bytes[i] & 0xff;
			if (b < 0x80) {
				i += 1;
				count += 1;
			} else if ((b & 0xe0) == 0xc0) {
				i += 2;
				count += 2;
			} else {
				// A surrogate is half of four bytes.
				count += b == 0xed && i + 1 < n &&
						(bytes[i + 1] & 0xe0) == 0xa0 ? 2 : 3;
				i += 3;
			}
		}
		return count;
	}

	static String decode(byte[] bytes) throws IOException {
		StringBuilder sb = Room.whole(6L * bytes.length,
				() -> new StringBuilder(bytes.length));
		for (int i = 0, n = bytes.length; i < n; ) {
			int b = bytes[i++] & 0xff;
			if (b < 0x80) {
				sb.append((char) b);
			} else if ((b & 0xe0) == 0xc0 && i < n) {
				sb.append((char) (((b & 0x1f) << 6) | (bytes[i++] & 0x3f)));
			} else if ((b & 0xf0) == 0xe0 && i + 1 < n) {
				sb.append((char) (((b & 0x0f) << 12) |
						((bytes[i++] & 0x3f) << 6) | (bytes[i++] & 0x3f)));
			} else {
				throw new IOException("not modified UTF-8");
			}
		}
		return sb.toString();
	}

	private static String name(ProjectPath path) {
		return digest(path) + SUFFIX;
	}

	static String digest(ProjectPath path) {
		String digest = ProjectFiles.revision(
				path.toString().getBytes(StandardCharsets.UTF_8));
		return digest.substring(digest.indexOf(':') + 1);
	}
}
