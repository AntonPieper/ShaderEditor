package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * What an update of a library writes, or a merge, or one in the place of the
 * other, or the Undo of any of them (SPEC 8.1): each file as it was and as it
 * is to be. It lies whole in the app's storage before the first is written,
 * and goes last. So there is one way on, whoever was cut off where: write what
 * is not yet as it is to be. What is there and is neither of the two is
 * nobody's to judge: it goes into a folder of its own first, see
 * {@link #kept}. While it lies there nothing else is done to the copy. On the
 * projects' queue.
 */
public final class UpdateLog {
	/** What the manifest says of a folder in lib/; null for nothing. */
	record Line(String was, String now) {
	}

	// Null where no file is. kept: found there, and no Undo takes it.
	private record One(ProjectPath path, byte[] was, byte[] now,
			boolean kept) {
	}

	private final ProjectPath copy;
	// The folder whose files are replaced: the copy, or my library.
	private final ProjectPath target;
	private final boolean undo;
	// How a folder of old files is called, %s the one they are from.
	private final String old;
	// Whether all files are as they are to be, but for those kept since.
	private boolean written;
	private final List<One> files = new ArrayList<>();
	private final Map<String, Line> lines = new LinkedHashMap<>();
	// The folders that were there before: an Undo leaves them.
	private final Set<String> stood = new HashSet<>();
	// What waited for the copy, which an Undo brings back.
	private final Map<String, byte[]> waited = new TreeMap<>();
	// See HalfUpdate.merged; empty where nothing was merged.
	private byte[] merged = new byte[0];

	private UpdateLog(ProjectPath copy, ProjectPath target, boolean undo,
			String old) {
		this.copy = copy;
		this.target = target;
		this.undo = undo;
		this.old = old;
	}

	/** Whether something is to be finished before anything else is done. */
	public static boolean lies(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		return read(files, copy) != null;
	}

	/**
	 * From here on side of compared is done, by {@link #finish}; keep: the
	 * old files go into a folder of their own.
	 */
	public static void begin(ProjectStore files,
			LibraryUpdate.Compared compared, LibraryUpdate.Side side,
			boolean keep) throws LibraryAdding.Refused {
		ProjectPath copy = compared.copy();
		if (side.isOpen() || lies(files, copy)) {
			// Another window gave up what was decided, or is before this.
			throw LibraryUpdate.changed(copy);
		}
		UpdateLog log = new UpdateLog(copy, side.target(), false, side.pattern());
		Map<String, byte[]> was = new TreeMap<>();
		for (Map.Entry<ProjectPath, byte[]> file : side.stands().entrySet()) {
			if (!Arrays.equals(bytes(files, file.getKey()), file.getValue())) {
				throw LibraryUpdate.changed(file.getKey());
			}
			String path = file.getKey().toString().substring(
					side.target().toString().length());
			was.put(path.substring(1), file.getValue());
			if (keep) {
				log.files.add(new One(ProjectPath.of(side.keep() + path), null,
						file.getValue(), false));
			}
		}
		if (keep) {
			if (files.exists(side.keep())) {
				throw LibraryUpdate.changed(side.keep());
			}
			log.files.add(0, new One(LibraryUpdate.below(side.keep(),
					LibraryUpdate.ASIDE), null, new byte[0], false));
		}
		Map<String, byte[]> now = new TreeMap<>(was);
		// Those that go are last, but for one whose name, or that of a folder
		// it is in, comes again in other case, which a storage may take for
		// the same.
		for (int pass = 0; pass < 3; ++pass) {
			for (Map.Entry<ProjectPath, byte[]> file :
					side.written().entrySet()) {
				if (pass != (file.getValue() != null ? 1
						: comesAgain(side, file.getKey()) ? 0 : 2)) {
					continue;
				}
				ProjectPath path = file.getKey();
				byte[] is = bytes(files, path);
				boolean in = path.toString().startsWith(side.target() + "/");
				// Of a needed library whose adding was cut off, part of a
				// file may be there.
				if (is != null && !side.stands().containsKey(path) && (in ||
						!LibraryUpdate.begins(file.getValue(), is))) {
					throw LibraryUpdate.changed(path);
				}
				log.files.add(new One(path, is, file.getValue(), false));
				if (in) {
					now.put(path.toString().substring(
							side.target().toString().length() + 1),
							file.getValue());
				}
			}
		}
		now.values().removeAll(Collections.singleton(null));
		if (!compared.merges() && LibraryUpdate.isCut(files, side.from())) {
			// Both are the same then, whatever was cut off before.
			ProjectPath mark = LibraryUpdate.below(side.from(),
					LibraryUpdate.UPDATING);
			log.files.add(new One(mark, bytes(files, mark), null, false));
		}
		for (One one : log.files) {
			for (String folder = one.path.getFolder(); !folder.isEmpty() &&
					!log.stood.contains(folder); folder = ProjectPath.of(
					folder).getFolder()) {
				if (files.list(ProjectPath.of(folder))
						instanceof ProjectStore.Entries) {
					log.stood.add(folder);
				}
			}
		}
		log.lines.putAll(side.names());
		log.waited.putAll(HalfUpdate.all(files, copy));
		if (compared.merges()) {
			log.merged = compared.half().merged(was, now);
		}
		log.save(files);
	}

	/**
	 * Write the files of what lies for copy; the manifest's lines are next,
	 * then {@link #end}. Where the storage refuses one the first time, all is
	 * put back, by the same way, and it throws why.
	 */
	public static UpdateLog finish(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused, LibraryUpdate.Half {
		UpdateLog log = read(files, copy);
		if (log == null) {
			throw LibraryUpdate.changed(copy);
		}
		Said problem;
		try {
			log.write(files, true);
			return log;
		} catch (LibraryAdding.Refused e) {
			problem = e.said();
		} catch (OutOfMemoryError e) {
			problem = ProjectFiles.NO_MEMORY;
		}
		try {
			if (!log.undo && !log.written) {
				log = log.turned();
				log.save(files);
				// A part that is there now is of this.
				log.write(files, false);
				log.end(files);
				throw new LibraryAdding.Refused(problem);
			}
		} catch (LibraryAdding.Refused e) {
			if (e.said() == problem) {
				throw e;
			}
			problem = Said.of(Said.Kind.ALSO, problem, e.said());
		} catch (OutOfMemoryError e) {
			// It lies there still.
		}
		throw new LibraryUpdate.Half(problem);
	}

	/**
	 * From here on this, which is done, is undone, by {@link #finish}; or why
	 * not: a file was changed since, or something else waits.
	 */
	public void undo(ProjectStore files) throws LibraryAdding.Refused {
		UpdateLog lies = read(files, copy);
		if (lies != null ? !lies.undo && !lies.is(this)
				: HalfUpdate.waits(files, copy)) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.LATER_UPDATE,
					copy.toString()));
		} else if (lies != null && lies.undo) {
			// It goes on.
			return;
		}
		for (One one : own()) {
			if (!Arrays.equals(bytes(files, one.path), one.now)) {
				throw new LibraryAdding.Refused(Said.of(
						Said.Kind.CHANGED_AFTER, one.path.toString()));
			}
		}
		UpdateLog turned = turned();
		turned.merged = merged;
		turned.save(files);
	}

	// The same way back. What was merged before is not known any more.
	private UpdateLog turned() {
		UpdateLog log = new UpdateLog(copy, target, true, old);
		for (One one : files) {
			log.files.add(0, one.kept ? one
					: new One(one.path, one.now, one.was, false));
		}
		for (Map.Entry<String, Line> line : lines.entrySet()) {
			log.lines.put(line.getKey(), new Line(line.getValue().now(),
					line.getValue().was()));
		}
		log.stood.addAll(stood);
		log.waited.putAll(waited);
		return log;
	}

	/** Whether it undoes: then what waited waits again. */
	public boolean isUndo() {
		return undo;
	}

	/**
	 * The folders of what it found that it did not know: changed since it
	 * began, or the part of a file a kill left.
	 */
	public List<ProjectPath> kept() {
		List<ProjectPath> kept = new ArrayList<>();
		for (One one : files) {
			if (one.kept && one.path.getFileName().equals(
					LibraryUpdate.ASIDE)) {
				kept.add(ProjectPath.of(one.path.getFolder()));
			}
		}
		return kept;
	}

	/** The folder whose files it replaces. */
	public ProjectPath target() {
		return target;
	}

	/** Whether it does more than to end what waited. */
	public boolean changes() {
		return !files.isEmpty() || !lines.isEmpty();
	}

	/** The version the copy is of now, or 0 for none. */
	public int version() {
		Line line = lines.get("");
		return line != null ? LibraryAdding.version(line.now()) : 0;
	}

	/**
	 * What the manifest, which says says now, has to say, null for nothing;
	 * a line that somebody else wrote since stays.
	 */
	public Map<String, String> names(Map<String, String> says) {
		Map<String, String> names = new LinkedHashMap<>();
		for (Map.Entry<String, Line> line : lines.entrySet()) {
			String name = name(line.getKey());
			String is = LibraryAdding.entry(says, name);
			if (Objects.equals(is, line.getValue().was()) &&
					!Objects.equals(is, line.getValue().now())) {
				names.put(name, line.getValue().now());
			}
		}
		return names;
	}

	/** Whether names leaves a line out. */
	public boolean saysElse(Map<String, String> says) {
		for (Map.Entry<String, Line> line : lines.entrySet()) {
			String is = LibraryAdding.entry(says, name(line.getKey()));
			if (!Objects.equals(is, line.getValue().was()) &&
					!Objects.equals(is, line.getValue().now())) {
				return true;
			}
		}
		return false;
	}

	private String name(String line) {
		return line.isEmpty() ? copy.getFileName() : line;
	}

	/** The manifest says it, too: what waited goes, or is there again. */
	public void end(ProjectStore files) throws LibraryAdding.Refused {
		UpdateLog lies = read(files, copy);
		if (lies == null || !lies.is(this)) {
			// Another window ended it, and may have begun the next.
			return;
		}
		if (!undo) {
			// Also what was decided meanwhile.
			write(files, true);
		}
		HalfUpdate.ask(files, copy, updates -> {
			if (merged.length > 0 && !undo) {
				updates.write(copy, WaitingUpdates.MERGED, merged);
			} else if (merged.length > 0) {
				updates.forget(copy, WaitingUpdates.MERGED);
			}
			if (!undo) {
				updates.end(copy);
			} else if (!waited.isEmpty() && !updates.waits(copy)) {
				updates.restore(copy, waited);
			}
			updates.forget(copy, WaitingUpdates.WRITING);
			updates.forget(copy, WaitingUpdates.LOG);
			return null;
		});
	}

	// look: what is there may be of others.
	private void write(ProjectStore files, boolean look)
			throws LibraryAdding.Refused {
		if (!written && !target.equals(copy) && !(files.list(target)
				instanceof ProjectStore.Entries)) {
			// My library was moved: what it had is whole here alone.
			List<One> all = new ArrayList<>(this.files);
			this.files.clear();
			Map<ProjectPath, ProjectPath> into = new HashMap<>();
			for (One one : all) {
				byte[] its = undo ? one.now : one.was;
				if (one.kept) {
					this.files.add(one);
				} else if (its != null) {
					keep(files, one.path, its, into);
				}
			}
			lines.clear();
			written = true;
			save(files);
		}
		if (look) {
			keepUnknown(files);
		}
		boolean marks = !written && !this.files.isEmpty();
		ProjectPath mark = LibraryUpdate.below(target,
				LibraryUpdate.UPDATING);
		if (marks) {
			write(files, mark, new byte[0]);
		}
		for (One one : this.files) {
			// Of one that is gone the empty folder may be left.
			if (isDue(one) && (one.now == null || !Arrays.equals(
					bytes(files, one.path), one.now))) {
				write(files, one.path, one.now);
			}
		}
		if (marks) {
			write(files, mark, null);
		}
		if (!written) {
			written = true;
			save(files);
		}
	}

	private void write(ProjectStore files, ProjectPath path, byte[] bytes)
			throws LibraryAdding.Refused {
		LibraryUpdate.write(files, path, bytes, target,
				undo ? stood : Set.of());
	}

	// Once written, a file is the user's again.
	private boolean isDue(One one) {
		return !written || one.kept;
	}

	// What is there and in no file of this comes to its files.
	private void keepUnknown(ProjectStore files)
			throws LibraryAdding.Refused {
		int had = this.files.size();
		Map<ProjectPath, ProjectPath> into = new HashMap<>();
		for (One one : new ArrayList<>(this.files)) {
			byte[] is = isDue(one) ? bytes(files, one.path) : null;
			if (is != null && !Arrays.equals(is, one.was) && !isHere(is)) {
				keep(files, one.path, is, into);
			}
		}
		HalfUpdate half = undo ? null : HalfUpdate.read(files, copy);
		if (half != null) {
			for (Map.Entry<String, byte[]> text :
					half.since(files, waited).entrySet()) {
				if (!isHere(text.getValue())) {
					keep(files, LibraryUpdate.below(copy, text.getKey()),
							text.getValue(), into);
				}
			}
		}
		if (this.files.size() > had) {
			save(files);
		}
	}

	// An empty file has nothing to be kept.
	private boolean isHere(byte[] bytes) {
		for (One one : files) {
			if (Arrays.equals(bytes, one.now)) {
				return true;
			}
		}
		return bytes.length == 0;
	}

	// First of all, and beside the folder of the library that path is in.
	private void keep(ProjectStore files, ProjectPath path, byte[] bytes,
			Map<ProjectPath, ProjectPath> into) {
		ProjectPath of = target;
		if (!path.toString().startsWith(target + "/")) {
			// Of one that comes along, or of those kept before.
			of = path;
			while (!of.getFolder().equals(copy.getFolder()) &&
					!of.getFolder().equals(target.getFolder())) {
				of = ProjectPath.of(of.getFolder());
			}
		}
		String file = path.toString().substring(of.toString().length() + 1);
		ProjectPath to = into.get(of);
		Set<String> taken = new HashSet<>();
		for (One one : this.files) {
			taken.add(one.path.toString());
			taken.addAll(Arrays.asList(one.path.toString().split("/")));
		}
		if (to == null || taken.contains(to + "/" + file)) {
			to = LibraryUpdate.beside(files, of, taken, old);
			into.put(of, to);
			this.files.add(0, new One(LibraryUpdate.below(to,
					LibraryUpdate.ASIDE), null, new byte[0], true));
		}
		this.files.add(1, new One(LibraryUpdate.below(to, file), null, bytes,
				true));
	}

	private static boolean comesAgain(LibraryUpdate.Side side,
			ProjectPath gone) {
		String[] names = gone.toString().split("/");
		for (Map.Entry<ProjectPath, byte[]> file : side.written().entrySet()) {
			String[] others = file.getKey().toString().split("/");
			for (int i = 0; file.getValue() != null && i < names.length &&
					i < others.length && names[i].equalsIgnoreCase(others[i]);
					++i) {
				if (!names[i].equals(others[i])) {
					return true;
				}
			}
		}
		return false;
	}

	// Null where no file is, which one that cannot be read is not.
	private static byte[] bytes(ProjectStore files, ProjectPath path)
			throws LibraryAdding.Refused {
		ProjectFiles.Content content = LibraryUpdate.content(files, path);
		return content != null ? content.bytes() : null;
	}

	// Whether other is this one, however far it is.
	private boolean is(UpdateLog other) {
		if (undo != other.undo || !lines.equals(other.lines)) {
			return false;
		}
		List<One> all = own();
		List<One> others = other.own();
		boolean same = all.size() == others.size();
		for (int i = 0; same && i < all.size(); ++i) {
			same = all.get(i).path.equals(others.get(i).path) &&
					Arrays.equals(all.get(i).now, others.get(i).now);
		}
		return same;
	}

	private List<One> own() {
		List<One> own = new ArrayList<>();
		for (One one : files) {
			if (!one.kept) {
				own.add(one);
			}
		}
		return own;
	}

	private void save(ProjectStore files) throws LibraryAdding.Refused {
		HalfUpdate.ask(files, copy, updates -> {
			updates.write(copy, WaitingUpdates.LOG, this::writeTo);
			return null;
		});
	}

	// The copy, and the lib/ it is in, may be renamed before this goes on.
	private String place(ProjectPath path) {
		String all = path.toString();
		String lib = copy.getFolder() + "/";
		return (all + "/").startsWith(copy + "/")
				? "c" + all.substring(copy.toString().length())
				: all.startsWith(lib) ? "l" + all.substring(lib.length())
				: "p" + all;
	}

	private static ProjectPath path(ProjectPath copy, String place) {
		String rest = place.substring(1);
		return ProjectPath.of(place.charAt(0) == 'c' ? copy + rest
				: place.charAt(0) == 'l' && !copy.getFolder().isEmpty()
				? copy.getFolder() + "/" + rest : rest);
	}

	private void writeTo(OutputStream stream) throws IOException {
		DataOutputStream out = new DataOutputStream(stream);
		out.writeUTF(place(target));
		out.writeBoolean(undo);
		out.writeBoolean(written);
		out.writeUTF(old);
		out.writeInt(files.size());
		for (One one : files) {
			out.writeUTF(place(one.path));
			out.writeBoolean(one.kept);
			write(out, one.was);
			write(out, one.now);
		}
		out.writeInt(lines.size());
		for (Map.Entry<String, Line> line : lines.entrySet()) {
			out.writeUTF(line.getKey());
			for (String says : new String[]{line.getValue().was(),
					line.getValue().now()}) {
				out.writeBoolean(says != null);
				out.writeUTF(says != null ? says : "");
			}
		}
		out.writeInt(stood.size());
		for (String folder : stood) {
			out.writeUTF(place(ProjectPath.of(folder)));
		}
		out.writeInt(waited.size());
		for (Map.Entry<String, byte[]> one : waited.entrySet()) {
			out.writeUTF(one.getKey());
			write(out, one.getValue());
		}
		write(out, merged);
		out.flush();
	}

	private static void write(DataOutputStream out, byte[] bytes)
			throws IOException {
		out.writeInt(bytes != null ? bytes.length : -1);
		out.write(bytes != null ? bytes : new byte[0]);
	}

	private static UpdateLog read(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		if (files.updates() == null) {
			return null;
		}
		byte[] bytes = HalfUpdate.ask(files, copy, updates ->
				updates.read(copy, WaitingUpdates.LOG));
		if (bytes == null) {
			return missing(files, copy);
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes))) {
			ProjectPath target = path(copy, in.readUTF());
			boolean undo = in.readBoolean();
			boolean written = in.readBoolean();
			UpdateLog log = new UpdateLog(copy, target, undo, in.readUTF());
			log.written = written;
			for (int i = in.readInt(); i-- > 0; ) {
				ProjectPath path = path(copy, in.readUTF());
				boolean kept = in.readBoolean();
				log.files.add(new One(path, WaitingUpdates.one(in),
						WaitingUpdates.one(in), kept));
			}
			for (int i = in.readInt(); i-- > 0; ) {
				String[] line = {in.readUTF(), null, null};
				for (int j = 1; j < 3; ++j) {
					boolean says = in.readBoolean();
					String text = in.readUTF();
					line[j] = says ? text : null;
				}
				log.lines.put(line[0], new Line(line[1], line[2]));
			}
			for (int i = in.readInt(); i-- > 0; ) {
				log.stood.add(path(copy, in.readUTF()).toString());
			}
			for (int i = in.readInt(); i-- > 0; ) {
				log.waited.put(in.readUTF(), WaitingUpdates.one(in));
			}
			log.merged = WaitingUpdates.one(in);
			return log;
		} catch (IOException e) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.UPDATE_DAMAGED));
		}
	}

	// The copy says that it was cut off, and nothing here how. An app of
	// before kept what it was writing: that is put back, and what was decided
	// waits on, or it goes on where all was written. Without that no text that
	// was decided is known to be in the copy, which stays as it is.
	private static UpdateLog missing(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		HalfUpdate half = LibraryUpdate.isCut(files, copy)
				? HalfUpdate.read(files, copy) : null;
		if (half == null || !HalfUpdate.waits(files, copy)) {
			return null;
		}
		Map<String, byte[][]> writing = HalfUpdate.ask(files, copy,
				updates -> updates.writing(copy));
		boolean done = true;
		for (Map.Entry<String, byte[][]> file : writing.entrySet()) {
			done &= Arrays.equals(file.getValue()[1], bytes(files,
					LibraryUpdate.below(copy, file.getKey())));
		}
		UpdateLog log = new UpdateLog(copy, copy, false, "%s old");
		log.written = writing.isEmpty();
		for (Map.Entry<String, byte[][]> file : writing.entrySet()) {
			ProjectPath path = LibraryUpdate.below(copy, file.getKey());
			log.files.add(new One(path, file.getValue()[0],
					file.getValue()[1], false));
			log.stood.add(path.getFolder());
		}
		if (!writing.isEmpty()) {
			log.lines.put("", new Line(half.was, half.source.value()));
			log.waited.putAll(HalfUpdate.all(files, copy));
		}
		return done ? log : log.turned();
	}
}
