package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import de.markusfisch.android.shadereditor.project.LibraryUpdate.State;

/**
 * Writes what a {@link ZipUpdate} says, whole or not at all, and takes it
 * back. Each file as it was and as it is to be, the values chosen and the
 * record of the ZIP lie in a folder of the app's first, copied as streams.
 * From the moment its plan is there the update goes on, whoever was cut off
 * where ({@link #resume}), and the plan goes last. Where the storage refuses
 * a file, all is put back by the same way. What is there and is neither as it
 * was nor as it is to be is somebody's and stays. Where asked to ({@link
 * #renew}), the wallpaper's copies of it follow last. On the projects' queue,
 * each call as one task.
 */
final class ZipWriting {
	/** Null for a session that is no more. */
	interface Stores {
		ProjectStore files(String key);

		PictureStore store(String key);
	}

	/** The wallpaper's copies of files of the library. */
	interface Wallpapers {
		WallpaperSnapshots of(Copies.On on);

		/** Install file as it is stored; returns why not, or null. */
		Said install(Copies.On on, ProjectPath file);

		/** Another copy is installed on on. */
		void changed(Copies.On on);

		/** What an earlier process began is done, but for a copy: why not. */
		void stays(Said why);
	}

	// A copy to be renewed, by the names of WallpaperSnapshots: the one that
	// was there, and the one made of it, null before.
	record Renewed(Copies.On on, String was, String now) {
	}

	// The revisions, null for no file.
	private record One(ProjectPath path, String was, String now) {
		String at(boolean back) {
			return back ? was : now;
		}
	}

	private static final String PLAN = "plan";
	// The records, with "was" or "now".
	private static final String RECORD = "record-";

	private final File dir;
	private final String key;
	private ProjectPath folder;
	private final List<One> files = new ArrayList<>();
	final List<Renewed> renewed = new ArrayList<>();
	private Wallpapers wallpapers;
	// Why a copy of the wallpaper stayed as it was at the last way, or null.
	Said notRenewed;
	// What was chosen, and what is then, see ChosenValues.held.
	private String had = "";
	private String has = "";

	private ZipWriting(File dir, String key, ProjectPath folder) {
		this.dir = dir;
		this.key = key;
		this.folder = folder;
	}

	/**
	 * Get all of update ready in dir, a new folder of the app's. Nothing else
	 * changes, also where it is refused.
	 *
	 * @param key  the session of files and store
	 * @param came the record update is of, and zip that of from
	 * @param free how many bytes dir has room for
	 */
	static ZipWriting of(File dir, String key, PictureStore store,
			ProjectStore files, ZipUpdate update, ZipRecord came, Unzip from,
			long free) throws LibraryAdding.Refused {
		ZipWriting writing = new ZipWriting(dir, key, came.folder());
		if (writing.isHalf()) {
			// Its copies are all there is of some files.
			throw new LibraryAdding.Refused(changed(came.folder()));
		}
		try {
			writing.prepare(store, files, update, came, from, free);
			return writing;
		} catch (IOException e) {
			writing.discard();
			throw new LibraryAdding.Refused(StoreProblem.said(e));
		} catch (RuntimeException e) {
			// As of a provider whose grant is gone.
			writing.discard();
			throw new LibraryAdding.Refused(Said.caught(e));
		} catch (LibraryAdding.Refused | OutOfMemoryError e) {
			writing.discard();
			throw e;
		}
	}

	private void prepare(PictureStore store, ProjectStore stored,
			ZipUpdate update, ZipRecord came, Unzip from, long free)
			throws IOException, LibraryAdding.Refused {
		Said no = store.enter();
		if (no == null && !update.merged().lost().isEmpty()) {
			no = changed(folder);
		}
		for (HalfUpdate.Clash clash : update.merged().clashes()) {
			if (no == null && clash.open() > 0) {
				// Not decided yet.
				no = changed(LibraryUpdate.below(folder, clash.file()));
			}
		}
		if (no != null) {
			throw new LibraryAdding.Refused(no);
		}
		long old = 0;
		long comes = 0;
		List<StateFile.Content> contents = new ArrayList<>();
		for (Map.Entry<String, State> file : update.files().entrySet()) {
			State state = file.getValue();
			if (state == State.KEPT) {
				continue;
			}
			ProjectPath path = LibraryUpdate.below(folder, file.getKey());
			File copy = copy(contents.size(), true);
			String was = state == State.NEW ? null
					: save(copy, out -> stored.copy(path, out));
			if (!Objects.equals(was, update.seen().get(file.getKey()))) {
				// Typed after it was reckoned.
				throw new LibraryAdding.Refused(changed(path));
			}
			old += copy.length();
			byte[] text = update.merged().files().get(file.getKey());
			if (text == null) {
				contents.add(null);
			} else if (ZipUpdate.isWhole(text)) {
				File staged = from.file(file.getKey());
				comes += staged.length();
				contents.add(out -> DirectoryProjectFiles.copy(staged, out));
			} else {
				comes += text.length;
				contents.add(out -> out.write(text));
			}
			files.add(new One(path, was, null));
		}
		// The new ones are there twice until it is done.
		if (free - old < 2 * comes) {
			throw new LibraryAdding.Refused(Said.of(Said.Kind.NEEDS_ROOM,
					(old + 2 * comes + 999_999) / 1_000_000));
		}
		for (int i = 0; i < contents.size(); ++i) {
			if (contents.get(i) != null) {
				One one = files.get(i);
				files.set(i, new One(one.path, one.was,
						save(copy(i, false), contents.get(i))));
			}
		}
		had = has = ChosenValues.held(store, folder);
		if (!had.equals(update.had())) {
			throw new LibraryAdding.Refused(changed(folder));
		}
		for (Map.Entry<ProjectPath, Map<Control.Key, double[]>> shader :
				update.values().entrySet()) {
			has = ChosenValues.kept(has, shader.getKey(),
					update.controls().get(shader.getKey()),
					shader.getValue());
		}
		if (!came.keepAs(record(true)) ||
				!from.record().in(folder).keepAs(record(false))) {
			throw full();
		}
	}

	/** Have the wallpaper's copies come along, which are of its files. */
	void renew(Wallpapers in, Copies copies) {
		wallpapers = in;
		for (Copies.On on : List.of(Copies.On.HOME, Copies.On.LOCK)) {
			String is = installed(in.of(on).current());
			if (is != null && (on == Copies.On.HOME ? copies.home()
					: copies.lock()) != null) {
				renewed.add(new Renewed(on, is, null));
			}
		}
	}

	/** Write it. Returns why not, and then all is as it was. */
	Said write(ProjectStore stored, PictureStore store) {
		return run(stored, store, false);
	}

	/**
	 * Take it back, once it was written: files, values, record and wallpaper
	 * are as they were, but for a wallpaper that was set since. Not where one
	 * of the files was changed since, as that would be lost; what else is in
	 * the folder stays, and so does a value chosen since. Returns why not, and
	 * then nothing is changed.
	 */
	Said undo(ProjectStore stored, PictureStore store) {
		Said no = store.enter();
		if (no != null) {
			return no;
		}
		for (One one : files) {
			if (!is(stored, one.path, one.now)) {
				return Said.of(Said.Kind.CHANGED_AFTER, one.path.toString());
			}
		}
		notRenewed = null;
		return run(stored, store, true);
	}

	/** Nobody takes it back any more. One that is half stays for resume. */
	void discard() {
		if (!isHalf()) {
			Library.remove(dir);
		}
	}

	/** Whether it is neither written nor put back: the next start goes on. */
	boolean isHalf() {
		return isHalf(dir);
	}

	static boolean isHalf(File dir) {
		return new File(dir, PLAN).exists();
	}

	/**
	 * End what a process left in dir, which goes once it is done. Returns why
	 * it cannot be done now, or null.
	 */
	static Said resume(File dir, Stores stores, Wallpapers wallpapers) {
		ZipWriting writing = new ZipWriting(dir, "", null);
		try {
			byte[] plan = StateFile.read(new File(dir, PLAN));
			if (plan != null) {
				DataInputStream in = new DataInputStream(
						new ByteArrayInputStream(plan));
				boolean back = in.readBoolean();
				writing = new ZipWriting(dir, in.readUTF(),
						ProjectPath.of(in.readUTF()));
				writing.had = text(in);
				writing.has = text(in);
				for (int i = in.readInt(); i > 0; --i) {
					writing.files.add(new One(ProjectPath.of(in.readUTF()),
							revision(in), revision(in)));
				}
				writing.wallpapers = wallpapers;
				for (int i = in.readInt(); i > 0; --i) {
					writing.renewed.add(new Renewed(Copies.On.valueOf(
							in.readUTF()), in.readUTF(), revision(in)));
				}
				ProjectStore stored = stores.files(writing.key);
				PictureStore store = stores.store(writing.key);
				if (stored != null && store != null) {
					Said why = store.enter();
					// Else the folder went, and all of this with it.
					if (why == null && writing.follow(store) &&
							stored.list(writing.folder) != null) {
						why = writing.go(stored, store, back, true);
					}
					if (why != null) {
						return why;
					} else if (writing.notRenewed != null) {
						wallpapers.stays(writing.notRenewed);
					}
				}
			}
			// Without its plan the rest is nothing.
			StateFile.remove(new File(dir, PLAN));
			writing.discard();
			return null;
		} catch (IOException e) {
			return StoreProblem.said(e);
		} catch (RuntimeException e) {
			return Said.caught(e);
		}
	}

	// To where the app moved the folder since, by the record that went with
	// it. False where it is gone: another may have its name.
	private boolean follow(PictureStore store) throws IOException {
		ProjectPath now = ZipRecord.now(store.folder(),
				ZipRecord.read(record(true)), ZipRecord.read(record(false)));
		if (now == null) {
			return false;
		}
		Journal.Move move = new Journal.Move(folder, now);
		for (int i = 0; i < files.size(); ++i) {
			One one = files.get(i);
			files.set(i, new One(move.moved(one.path), one.was, one.now));
		}
		had = ChosenValues.moved(had, move);
		has = ChosenValues.moved(has, move);
		folder = now;
		return true;
	}

	private Said run(ProjectStore stored, PictureStore store, boolean back) {
		if (stored.list(folder) == null) {
			// Deleted meanwhile: nothing makes it anew.
			return changed(folder);
		} else if (!plan(back)) {
			return full().said();
		}
		Said why = go(stored, store, back, false);
		if (why != null) {
			// The way it came, unless even that cannot be noted.
			Said stays = plan(!back) ? go(stored, store, !back, true)
					: full().said();
			if (stays != null) {
				return Said.of(Said.Kind.ALSO, why, stays);
			}
		}
		StateFile.remove(new File(dir, PLAN));
		return why;
	}

	// again: some of it may be done, and what is somebody's is left alone.
	private Said go(ProjectStore stored, PictureStore store, boolean back,
			boolean again) {
		try {
			Said why = ChosenValues.swap(store, back ? has : had,
					back ? had : has);
			// Those that go are first: one may come again in other case.
			for (int pass = 0; pass < 2; ++pass) {
				for (int i = 0; why == null && i < files.size(); ++i) {
					if ((files.get(i).at(back) == null) == (pass == 0)) {
						why = put(stored, i, back, again);
					}
				}
			}
			// Beside the one before, which another ZIP may be made from.
			ZipRecord record = ZipRecord.read(record(false));
			if (why == null && (record == null || !(back
					? StateFile.remove(record.in(folder).beside(store.folder()))
					: record.in(folder).keepBeside(store.folder(), false)))) {
				why = full().said();
			}
			if (why == null && !back && HalfUpdate.waits(stored, folder)) {
				HalfUpdate.abort(stored, folder);
			}
			if (why == null) {
				renew(back);
			}
			return why;
		} catch (LibraryAdding.Refused e) {
			return e.said();
		} catch (IOException e) {
			return StoreProblem.said(e);
		} catch (RuntimeException e) {
			return Said.caught(e);
		} catch (OutOfMemoryError e) {
			return ProjectFiles.NO_MEMORY;
		}
	}

	// The wallpaper, which changes in one step of its own. One that was set
	// since is neither the old nor the new; one that cannot be made stays as it
	// is, and the files are written all the same.
	private void renew(boolean back) {
		for (int i = 0; i < renewed.size(); ++i) {
			Renewed one = renewed.get(i);
			WallpaperSnapshots copies = wallpapers.of(one.on);
			WallpaperSnapshots.Snapshot is = copies.current();
			if (is == null && back && one.now != null) {
				// The GPU refused the lock screen's.
				if (!copies.putBack(one.was)) {
					continue;
				}
			} else if (is == null ||
					!installed(is).equals(back ? one.now : one.was)) {
				continue;
			} else if (!back) {
				Said no = wallpapers.install(one.on, is.origin());
				if (no != null) {
					notRenewed = no;
					continue;
				}
				renewed.set(i, new Renewed(one.on, one.was,
						installed(copies.current())));
			} else if (!copies.reject(is)) {
				if (one.now.equals(installed(copies.current()))) {
					notRenewed = Said.of(Said.Kind.SNAPSHOT_NOT_PUBLISHED);
				}
				continue;
			}
			wallpapers.changed(one.on);
		}
	}

	private static String installed(WallpaperSnapshots.Snapshot copy) {
		return copy != null ? copy.folder().getName() : null;
	}

	private Said put(ProjectStore stored, int i, boolean back, boolean again)
			throws IOException {
		One one = files.get(i);
		String to = one.at(back);
		if (is(stored, one.path, to)) {
			return null;
		}
		String seen = stored.digest(one.path);
		if (seen == null && stored.isFile(one.path)) {
			return Said.of(Said.Kind.NOT_READ, one.path.toString());
		} else if (!Objects.equals(seen, one.at(!back)) && (!again ||
				seen == null || !isPart(stored, one.path, copy(i, true)) &&
				!isPart(stored, one.path, copy(i, false)))) {
			return again ? null : changed(one.path);
		}
		ProjectStore.Change change = to == null
				? stored.delete(one.path, seen)
				: stored.write(one.path, (ProjectStore.Source) out ->
						DirectoryProjectFiles.copy(copy(i, back), out), seen);
		if (change instanceof ProjectStore.Refused refused) {
			return Said.of(Said.Kind.NOT_WRITTEN, one.path.toString(),
					refused.said());
		}
		// A folder goes with its last file, if the storage can tell.
		for (String in = one.path.getFolder(); to == null &&
				!in.equals(folder.toString()) && stored.delete(
				ProjectPath.of(in), null) instanceof ProjectStore.Done; ) {
			in = ProjectPath.of(in).getFolder();
		}
		return null;
	}

	private static boolean is(ProjectStore stored, ProjectPath path,
			String revision) {
		return Objects.equals(stored.digest(path), revision) &&
				(revision != null || !stored.isFile(path));
	}

	// Whether path has no more than the first of whole: a provider writes in
	// place, and a process may end within. Elsewhere it is somebody's.
	private static boolean isPart(ProjectStore stored, ProjectPath path,
			File whole) throws IOException {
		if (stored.replaces() || !whole.exists()) {
			return false;
		}
		boolean[] part = {true};
		try (DataInputStream in = new DataInputStream(
				new FileInputStream(whole))) {
			stored.copy(path, new OutputStream() {
				@Override
				public void write(int one) throws IOException {
					write(new byte[]{(byte) one}, 0, 1);
				}

				@Override
				public void write(byte[] bytes, int from, int count)
						throws IOException {
					byte[] same = new byte[Math.min(count, in.available())];
					in.readFully(same);
					part[0] &= Arrays.equals(same, Arrays.copyOfRange(bytes,
							from, from + count));
				}
			});
		}
		return part[0];
	}

	private boolean plan(boolean back) {
		return StateFile.replace(new File(dir, PLAN), to -> {
			DataOutputStream out = new DataOutputStream(to);
			out.writeBoolean(back);
			out.writeUTF(key);
			out.writeUTF(folder.toString());
			for (String text : new String[]{had, has}) {
				byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
				out.writeInt(bytes.length);
				out.write(bytes);
			}
			out.writeInt(files.size());
			for (One one : files) {
				out.writeUTF(one.path.toString());
				out.writeUTF(one.was != null ? one.was : "");
				out.writeUTF(one.now != null ? one.now : "");
			}
			out.writeInt(renewed.size());
			for (Renewed one : renewed) {
				out.writeUTF(one.on.name());
				out.writeUTF(one.was);
				out.writeUTF(one.now != null ? one.now : "");
			}
		});
	}

	private static String text(DataInputStream in) throws IOException {
		byte[] bytes = new byte[in.readInt()];
		in.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static String revision(DataInputStream in) throws IOException {
		String revision = in.readUTF();
		return revision.isEmpty() ? null : revision;
	}

	private File copy(int i, boolean was) {
		return new File(dir, (was ? "was" : "now") + i);
	}

	private File record(boolean was) {
		return new File(dir, RECORD + (was ? "was" : "now"));
	}

	// Returns the revision of what file holds now.
	private static String save(File file, StateFile.Content content)
			throws IOException {
		MessageDigest digest = ProjectFiles.sha256();
		if (!StateFile.replace(file, out -> content.write(
				new DigestOutputStream(out, digest)))) {
			throw full();
		}
		return ProjectFiles.revision(digest);
	}

	private static StoreProblem full() {
		return new StoreProblem(ProjectStore.Refusal.FAILED,
				Said.Kind.APP_STORAGE_NOT_WRITTEN);
	}

	private static Said changed(ProjectPath path) {
		return Said.of(Said.Kind.CHANGED_SINCE, path.toString());
	}
}
