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
 * was nor as it is to be is somebody's and stays. On the projects' queue, each
 * call as one task.
 */
final class ZipWriting {
	/** Null for a session that is no more. */
	interface Stores {
		ProjectStore files(String key);

		PictureStore store(String key);
	}

	// The revisions, null for no file.
	private record One(ProjectPath path, String was, String now) {
		String at(boolean back) {
			return back ? was : now;
		}
	}

	private static final String PLAN = "plan";
	private static final String RECORD = "record";

	private final File dir;
	private final String key;
	private final ProjectPath folder;
	private final List<One> files = new ArrayList<>();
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
		try {
			writing.prepare(store, files, update, from, free);
			return writing;
		} catch (IOException e) {
			writing.discard();
			throw new LibraryAdding.Refused(StoreProblem.said(e));
		} catch (LibraryAdding.Refused | RuntimeException |
				OutOfMemoryError e) {
			writing.discard();
			throw e;
		}
	}

	private void prepare(PictureStore store, ProjectStore stored,
			ZipUpdate update, Unzip from, long free)
			throws IOException, LibraryAdding.Refused {
		Said no = store.enter();
		if (no == null && !update.both().isEmpty()) {
			// Not decided yet.
			no = changed(LibraryUpdate.below(folder,
					update.both().iterator().next()));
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
		for (Map.Entry<ProjectPath, Map<Control.Key, double[]>> shader :
				update.values().entrySet()) {
			has = ChosenValues.kept(has, shader.getKey(),
					update.controls().get(shader.getKey()),
					shader.getValue());
		}
		save(record(true), out -> DirectoryProjectFiles.copy(
				ZipRecord.file(store.folder(), folder), out));
		if (!from.record().in(folder).keep(dir)) {
			throw full();
		}
	}

	/** Write it. Returns why not, and then all is as it was. */
	Said write(ProjectStore stored, PictureStore store) {
		return run(stored, store, false);
	}

	/**
	 * Take it back, once it was written: files, values and record are as they
	 * were. Not where one of the files was changed since, as that would be
	 * lost; what else is in the folder stays, and so does a value chosen
	 * since. Returns why not, and then nothing is changed.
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
		return run(stored, store, true);
	}

	/** Nobody takes it back any more. */
	void discard() {
		// Without its plan the rest is nothing.
		if (StateFile.remove(new File(dir, PLAN))) {
			Library.remove(dir);
		}
	}

	/** Whether it is neither written nor put back: the next start goes on. */
	boolean isHalf() {
		return new File(dir, PLAN).exists();
	}

	/**
	 * End what a process left in dir, which goes once it is done. Returns why
	 * it cannot be done now, or null.
	 */
	static Said resume(File dir, Stores stores) {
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
				ProjectStore stored = stores.files(writing.key);
				PictureStore store = stores.store(writing.key);
				// Else the folder went, and all of this with it.
				if (stored != null && store != null &&
						stored.list(writing.folder) != null) {
					Said why = store.enter();
					why = why != null ? why
							: writing.go(stored, store, back, true);
					if (why != null) {
						return why;
					}
				}
			}
			writing.discard();
			return null;
		} catch (IOException e) {
			return StoreProblem.said(e);
		}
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
			return why != null || StateFile.replace(
					ZipRecord.file(store.folder(), folder), out ->
							DirectoryProjectFiles.copy(record(back), out))
					? why : full().said();
		} catch (IOException e) {
			return StoreProblem.said(e);
		} catch (RuntimeException e) {
			return Said.caught(e);
		} catch (OutOfMemoryError e) {
			return ProjectFiles.NO_MEMORY;
		}
	}

	private Said put(ProjectStore stored, int i, boolean back, boolean again)
			throws IOException {
		One one = files.get(i);
		String to = one.at(back);
		if (is(stored, one.path, to)) {
			return null;
		}
		String seen = stored.digest(one.path);
		if (seen == null && stored.exists(one.path)) {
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
				(revision != null || !stored.exists(path));
	}

	// Whether path has no more than the first of whole: a provider writes in
	// place, and a process may end within.
	private static boolean isPart(ProjectStore stored, ProjectPath path,
			File whole) throws IOException {
		if (!whole.exists()) {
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
		return was ? new File(dir, RECORD) : ZipRecord.file(dir, folder);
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
