package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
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
 * {@link #kept}. No file is changed but as it was just seen, and what cannot
 * be seen stops it. While it lies there nothing else is done to the copy. On
 * the projects' queue.
 */
public final class UpdateLog {
	/** What the manifest says of a folder in lib/; null for nothing. */
	record Line(String was, String now) {
	}

	// Null where no file is. from: where it was found, of one that nobody
	// knew and that is kept, which no Undo takes; else null.
	private record One(ProjectPath path, byte[] was, byte[] now,
			ProjectPath from) {
		boolean kept() {
			return from != null;
		}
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
						file.getValue(), null));
			}
		}
		if (keep) {
			if (files.exists(side.keep())) {
				throw LibraryUpdate.changed(side.keep());
			}
			log.files.add(0, new One(LibraryUpdate.below(side.keep(),
					LibraryUpdate.ASIDE), null, new byte[0], null));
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
				// Not read again: what is there by now nobody looked at.
				byte[] is = side.stands().containsKey(path)
						? side.stands().get(path) : bytes(files, path);
				boolean in = path.toString().startsWith(side.target() + "/");
				// Of a needed library whose adding was cut off, part of a
				// file may be there.
				if (is != null && !side.stands().containsKey(path) && (in ||
						!LibraryUpdate.begins(file.getValue(), is))) {
					throw LibraryUpdate.changed(path);
				}
				log.files.add(new One(path, is, file.getValue(), null));
				if (in) {
					now.put(path.toString().substring(
							side.target().toString().length() + 1),
							file.getValue());
				}
			}
		}
		now.values().removeAll(Collections.singleton(null));
		if (!compared.merges() && LibraryUpdate.isMarked(files, side.from())) {
			// Both are the same then, whatever was cut off before.
			ProjectPath mark = LibraryUpdate.below(side.from(),
					LibraryUpdate.UPDATING);
			log.files.add(new One(mark, bytes(files, mark), null, null));
		}
		for (One one : log.files) {
			for (String folder = one.path.getFolder(); !folder.isEmpty() &&
					!log.stood.contains(folder); folder = ProjectPath.of(
					folder).getFolder()) {
				if (LibraryUpdate.list(files, ProjectPath.of(folder)) != null) {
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
	 * put back, by the same way, and it throws why. Where something cannot be
	 * seen it stops, and goes on with the next look.
	 */
	public static UpdateLog finish(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused, LibraryUpdate.Half {
		UpdateLog log = read(files, copy);
		if (log == null) {
			throw LibraryUpdate.changed(copy);
		}
		Said problem;
		try {
			log.write(files);
			return log;
		} catch (LibraryAdding.Refused e) {
			problem = e.said();
		} catch (OutOfMemoryError e) {
			problem = ProjectFiles.NO_MEMORY;
		}
		if (log.undo || log.written ||
				problem.kind() != Said.Kind.NOT_WRITTEN &&
						problem != ProjectFiles.NO_MEMORY) {
			throw new LibraryUpdate.Half(problem);
		}
		try {
			log = log.back(files);
			log.save(files);
			log.write(files);
			log.end(files);
		} catch (LibraryAdding.Refused e) {
			throw new LibraryUpdate.Half(Said.of(Said.Kind.ALSO, problem,
					e.said()));
		} catch (OutOfMemoryError e) {
			// It lies there still.
			throw new LibraryUpdate.Half(problem);
		}
		throw new LibraryAdding.Refused(log.withKept(problem));
	}

	// This turned round before all was written. What somebody else wrote stays
	// where it is, but for what may be a part of what this wrote.
	private UpdateLog back(ProjectStore files) throws LibraryAdding.Refused {
		UpdateLog log = turned();
		for (One one : log.own()) {
			byte[] is = bytes(files, one.path);
			if (is != null && !Arrays.equals(is, one.was) &&
					!Arrays.equals(is, one.now) && (one.was == null ||
					!LibraryUpdate.begins(one.was, is))) {
				log.files.remove(one);
			}
		}
		return log;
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
			log.files.add(0, one.kept() ? one
					: new One(one.path, one.now, one.was, null));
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
			if (one.kept() && one.path.getFileName().equals(
					LibraryUpdate.ASIDE)) {
				kept.add(ProjectPath.of(one.path.getFolder()));
			}
		}
		return kept;
	}

	/** The folder of the files it replaced, or null. */
	public ProjectPath replaced() {
		One first = undo || own().isEmpty() ? null : own().get(0);
		return first != null && first.path.getFileName().equals(
				LibraryUpdate.ASIDE) ? ProjectPath.of(first.path.getFolder())
				: null;
	}

	/** why, with where the old files are and what it did not know. */
	public Said withKept(Said why) {
		if (replaced() != null) {
			why = Said.of(Said.Kind.ALSO, why, Said.of(Said.Kind.OLD_IN,
					replaced().toString()));
		}
		for (ProjectPath folder : kept()) {
			why = Said.of(Said.Kind.ALSO, why, Said.of(Said.Kind.KEPT_IN,
					folder.toString()));
		}
		return why;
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
			write(files);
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

	// What waits may be damaged by now, and what lies here may be the only
	// whole copy of a file: this has the new version as it was, and it is put
	// back before anybody reads it. What was decided since stays.
	private void mend(ProjectStore files) throws LibraryAdding.Refused {
		byte[] zip = waited.get(WaitingUpdates.ZIP);
		if (zip != null && HalfUpdate.waits(files, copy)) {
			HalfUpdate.ask(files, copy, updates -> {
				if (!Arrays.equals(zip, updates.read(copy,
						WaitingUpdates.ZIP))) {
					updates.write(copy, WaitingUpdates.ZIP, zip);
				}
				return null;
			});
			return;
		}
		try {
			HalfUpdate.read(files, copy);
		} catch (LibraryAdding.Refused e) {
			if (e.said().kind() != Said.Kind.UPDATE_DAMAGED) {
				throw e;
			}
			// Nothing says what was decided.
			HalfUpdate.ask(files, copy, updates -> {
				updates.end(copy);
				return null;
			});
		}
	}

	private void write(ProjectStore files) throws LibraryAdding.Refused {
		mend(files);
		if (!written && !target.equals(copy) &&
				LibraryUpdate.list(files, target) == null) {
			// My library was moved: what it had is whole here alone.
			List<One> all = new ArrayList<>(this.files);
			this.files.clear();
			Map<ProjectPath, ProjectPath> into = new HashMap<>();
			for (One one : all) {
				byte[] its = undo ? one.now : one.was;
				if (one.kept()) {
					this.files.add(one);
				} else if (its != null) {
					keep(files, one.path, its, into);
				}
			}
			lines.clear();
			written = true;
			save(files);
		}
		int looks = 0;
		while (!write(files, look(files))) {
			// Another app writes there, too; the next time then.
			if (++looks > 9) {
				throw LibraryUpdate.changed(target);
			}
		}
		if (!written) {
			written = true;
			save(files);
		}
	}

	// Whether all that is due was as seen says; else it is to be looked again.
	private boolean write(ProjectStore files, Map<ProjectPath, String> seen)
			throws LibraryAdding.Refused {
		ProjectPath mark = LibraryUpdate.below(target,
				LibraryUpdate.UPDATING);
		boolean marks = !written && (!this.files.isEmpty() ||
				LibraryUpdate.isMarked(files, target));
		if (marks && !change(files, mark, new byte[0],
				revision(LibraryUpdate.content(files, mark)))) {
			return false;
		}
		for (One one : this.files) {
			if (seen.containsKey(one.path) && !change(files, one.path,
					one.now, seen.get(one.path))) {
				return false;
			}
		}
		return !marks || change(files, mark, null,
				revision(LibraryUpdate.content(files, mark)));
	}

	private static String revision(ProjectFiles.Content content) {
		return content != null ? content.revision() : null;
	}

	/**
	 * The one place that changes a file: to bytes, null for none, if it is
	 * at the revision seen, null for none; else false. With the last file
	 * its folder goes, but for those there were: a storage may take an empty
	 * one for that of a new file in other case.
	 */
	private boolean change(ProjectStore files, ProjectPath path, byte[] bytes,
			String seen) throws LibraryAdding.Refused {
		ProjectStore.Change change = bytes != null
				? files.write(path, bytes, seen)
				: seen != null ? files.delete(path, seen) : null;
		String folder = path.getFolder();
		while (bytes == null && !(change instanceof ProjectStore.Refused) &&
				!folder.isEmpty() && !folder.equals(target.toString()) &&
				!folder.equals(target.getFolder()) &&
				!(undo && stood.contains(folder))) {
			ProjectPath of = ProjectPath.of(folder);
			if (files.list(of) instanceof ProjectStore.Entries entries &&
					entries.entries().isEmpty() && files.offers(of).delete()) {
				ProjectStore.Change gone = files.delete(of, null);
				boolean stays = gone instanceof ProjectStore.Refused refused &&
						refused.refusal() == ProjectStore.Refusal.UNSUPPORTED;
				if (stays ? !comesAs(files, of)
						: gone instanceof ProjectStore.Refused refused &&
						refused.refusal() == ProjectStore.Refusal.CONFLICT) {
					// Something is in it, listed or not, or may be.
					break;
				}
				change = stays ? change : gone;
			} else if (files.list(of) != null && !comesAs(files, of)) {
				break;
			}
			// A kill may have left the one above.
			folder = of.getFolder();
		}
		if (change instanceof ProjectStore.Refused refused &&
				refused.refusal() != ProjectStore.Refusal.CONFLICT) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NOT_WRITTEN,
					path.toString(), refused.said()));
		}
		return !(change instanceof ProjectStore.Refused);
	}

	// Whether folder, which holds no file and cannot go, comes again in other
	// case, which a storage may take for the same: then it is called that,
	// with all in it. By another name first, as that may be the same, too.
	private boolean comesAs(ProjectStore files, ProjectPath folder) {
		String is = folder.toString();
		String to = null;
		for (One one : this.files) {
			String path = one.now != null ? one.path.toString() : "";
			if (path.startsWith(is + "/")) {
				return false;
			} else if (path.regionMatches(true, 0, is + "/", 0,
					is.length() + 1)) {
				to = ProjectPath.of(path.substring(0, is.length()))
						.getFileName();
			}
		}
		if (to == null || to.equals(folder.getFileName())) {
			return to != null;
		}
		ProjectPath now = LibraryUpdate.below(
				ProjectPath.of(folder.getFolder()), to);
		ProjectPath between = ProjectPath.of(now + "~");
		return !files.exists(now) && isBare(files, folder) &&
				files.rename(folder, between) instanceof ProjectStore.Done &&
				files.rename(between, now) instanceof ProjectStore.Done;
	}

	private static boolean isBare(ProjectStore files, ProjectPath folder) {
		if (!(files.list(folder) instanceof ProjectStore.Entries entries)) {
			return false;
		}
		for (ProjectStore.Entry entry : entries.entries()) {
			if (!entry.folder() || !isBare(files, LibraryUpdate.below(folder,
					entry.name()))) {
				return false;
			}
		}
		return true;
	}

	// What is there of all that is not yet as it is to be: the revisions, null
	// where no file is. What nobody knows comes to the files of this first.
	private Map<ProjectPath, String> look(ProjectStore files)
			throws LibraryAdding.Refused {
		Map<ProjectPath, String> seen = new HashMap<>();
		List<One> all = new ArrayList<>(this.files);
		Map<ProjectPath, ProjectPath> into = new HashMap<>();
		for (One one : all) {
			if (written && !one.kept()) {
				// Once written, a file is the user's again.
				continue;
			}
			ProjectFiles.Content content = LibraryUpdate.content(files,
					one.path);
			byte[] is = content != null ? content.bytes() : null;
			if (is != null && Arrays.equals(is, one.now)) {
				continue;
			} else if (one.kept() && is != null && is.length > 0) {
				// Somebody's: never written over.
				if (one.now.length > 0) {
					this.files.remove(one);
					keep(files, one.from, one.now, into);
				}
				continue;
			} else if (is != null && !Arrays.equals(is, one.was)) {
				keep(files, one.path, is, into);
			}
			seen.put(one.path, revision(content));
		}
		HalfUpdate half = undo ? null : HalfUpdate.read(files, copy);
		if (half != null) {
			for (Map.Entry<String, byte[]> text :
					half.since(files, waited).entrySet()) {
				keep(files, LibraryUpdate.below(copy, text.getKey()),
						text.getValue(), into);
			}
		}
		if (!all.equals(this.files)) {
			for (One one : this.files) {
				if (!all.contains(one)) {
					seen.put(one.path, null);
				}
			}
			save(files);
		}
		return seen;
	}

	// The library that path is in: the target, or one that comes along.
	private ProjectPath library(ProjectPath path) {
		ProjectPath of = path;
		while (!of.equals(target) && !of.getFolder().equals(
				copy.getFolder()) && !of.getFolder().equals(
				target.getFolder())) {
			of = ProjectPath.of(of.getFolder());
		}
		return of;
	}

	// First of all, and beside its library, unless it is empty, there already
	// for this path, or what an app wrote into its mark.
	private void keep(ProjectStore files, ProjectPath path, byte[] bytes,
			Map<ProjectPath, ProjectPath> into)
			throws LibraryAdding.Refused {
		if (path.getFileName().equals(LibraryUpdate.UPDATING)) {
			// That in my library is in none that library() knows.
			return;
		}
		ProjectPath of = library(path);
		String file = path.toString().substring(of.toString().length() + 1);
		Set<String> taken = new HashSet<>();
		boolean there = bytes.length == 0;
		for (One one : this.files) {
			there |= (one.path.equals(path) || path.equals(one.from)) &&
					Arrays.equals(bytes, one.now);
			taken.add(one.path.toString());
			taken.addAll(Arrays.asList(one.path.toString().split("/")));
		}
		if (there) {
			return;
		}
		ProjectPath to = into.get(of);
		if (to == null || taken.contains(to + "/" + file)) {
			to = LibraryUpdate.beside(files, of, taken, old);
			into.put(of, to);
			this.files.add(0, new One(LibraryUpdate.below(to,
					LibraryUpdate.ASIDE), null, new byte[0], of));
		}
		this.files.add(1, new One(LibraryUpdate.below(to, file), null, bytes,
				path));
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
			if (!one.kept()) {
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

	// The last is the hash of all before: see read.
	private void writeTo(OutputStream stream) throws IOException {
		MessageDigest hash = ProjectFiles.sha256();
		DataOutputStream out = new DataOutputStream(
				new DigestOutputStream(stream, hash));
		out.writeUTF(place(target));
		out.writeBoolean(undo);
		out.writeBoolean(written);
		out.writeUTF(old);
		out.writeInt(files.size());
		for (One one : files) {
			out.writeUTF(place(one.path));
			out.writeBoolean(one.kept());
			out.writeUTF(place(one.kept() ? one.from : one.path));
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
		stream.write(hash.digest());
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
		// Nothing of it is believed before all of it is what was written.
		int end = Math.max(0, bytes.length - 32);
		MessageDigest hash = ProjectFiles.sha256();
		hash.update(bytes, 0, end);
		if (!Arrays.equals(hash.digest(), Arrays.copyOfRange(bytes, end,
				bytes.length))) {
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.UPDATE_DAMAGED));
		}
		try (DataInputStream in = new DataInputStream(
				new ByteArrayInputStream(bytes, 0, end))) {
			ProjectPath target = path(copy, in.readUTF());
			boolean undo = in.readBoolean();
			boolean written = in.readBoolean();
			UpdateLog log = new UpdateLog(copy, target, undo, in.readUTF());
			log.written = written;
			for (int i = in.readInt(); i-- > 0; ) {
				ProjectPath path = path(copy, in.readUTF());
				boolean kept = in.readBoolean();
				ProjectPath from = path(copy, in.readUTF());
				log.files.add(new One(path, WaitingUpdates.one(in),
						WaitingUpdates.one(in), kept ? from : null));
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
		} catch (IOException | RuntimeException e) {
			// Also a path that is none.
			throw new LibraryAdding.Refused(
					Said.of(Said.Kind.UPDATE_DAMAGED));
		}
	}

	// The copy says that it was cut off, and nothing here how. An app of
	// before kept what it was writing: that is put back, and what was decided
	// waits on, or it goes on where all was written. It also waits on where
	// nothing was to be written, or each file is whole. Without that no text
	// that was decided is known to be in the copy, which stays as it is.
	private static UpdateLog missing(ProjectStore files, ProjectPath copy)
			throws LibraryAdding.Refused {
		HalfUpdate half = LibraryUpdate.isMarked(files, copy)
				? HalfUpdate.read(files, copy) : null;
		if (half == null || !HalfUpdate.waits(files, copy)) {
			return null;
		}
		Map<String, byte[][]> writing = HalfUpdate.ask(files, copy,
				updates -> updates.writing(copy));
		if ((writing != null ? writing.isEmpty()
				: !LibraryUpdate.isCut(files, copy)) &&
				half.was.equals(LibraryUpdate.was(files, copy))) {
			return null;
		} else if (writing == null) {
			writing = Map.of();
		}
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
					file.getValue()[1], null));
			log.stood.add(path.getFolder());
		}
		if (!writing.isEmpty()) {
			log.lines.put("", new Line(half.was, half.source.value()));
			log.waited.putAll(HalfUpdate.all(files, copy));
		}
		return done ? log : log.turned();
	}
}
