package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * A project and the app's own storage in memory, which can be put back to
 * what they were, for tests of other packages. The app can be ended at any of
 * its writes, before that is done or once it is done in part: not every
 * storage writes a file as a whole.
 */
public final class ProjectInMemory {
	/** The process died: thrown by every write from then on. */
	public static final class Death extends Error {
	}

	/** All there is at a moment. */
	public record Moment(Map<String, byte[]> files,
			Map<File, byte[]> app) {
		/** What tells it from others: not what a temporary file is called. */
		public Set<String> tells() {
			Set<String> tells = new TreeSet<>();
			files.forEach((path, bytes) -> tells.add(path + " " +
					Arrays.hashCode(bytes)));
			app.forEach((path, bytes) -> {
				if (path.getPath().contains(WaitingUpdates.FOLDER) &&
						!path.getName().contains(".tmp")) {
					tells.add(path.getPath().substring(path.getPath().indexOf(
							WaitingUpdates.FOLDER)) + " " +
							Arrays.hashCode(bytes));
				}
			});
			return tells;
		}
	}

	private static final List<String> WRITES = List.of("write", "delete",
			"rename", "createFolder");
	private static final ProjectStore.Change REFUSED =
			new ProjectStore.Refused(ProjectStore.Refusal.FAILED, "no room");
	private static final File SESSIONS = new File("/sessions");

	public OpenProject project;
	/** By their paths; null for a folder. */
	public final TreeMap<String, byte[]> files = new TreeMap<>();
	private final MemoryDisk disk = new MemoryDisk();
	private final Steps steps = new Steps();
	// The write the app ends at, from 1, or 0, and whether it is done in part.
	private int at;
	private boolean part;
	private int count;
	private boolean dead;
	/** The paths that cannot be read, and that cannot be written, for now. */
	public final Set<String> unreadable = new TreeSet<>();
	public final Set<String> refused = new TreeSet<>();
	/** What another app does right before a file is changed, or null. */
	public Runnable before;

	/** files: paths and texts. */
	public ProjectInMemory(Map<String, String> files) {
		files.forEach(this::write);
		project = open();
	}

	private OpenProject open() {
		ProjectSessions sessions = sessions(disk);
		return OpenProject.open(sessions.open(new ProjectSessions.Locator(
						ProjectSessions.Kind.DIRECTORY, "/project")),
				cut(ProjectStore.class, new Folder()), null, null, sessions,
				steps.worker, steps.main, steps.timers, Long.MAX_VALUE, null);
	}

	private static ProjectSessions sessions(Disk disk) {
		ProjectSessions sessions = new ProjectSessions(SESSIONS);
		sessions.disk = disk;
		return sessions;
	}

	/** The files with what waits beside them, as the app has them. */
	public ProjectStore store() {
		return WaitingUpdates.in(cut(ProjectStore.class, new Folder()),
				sessions(cut(Disk.class, disk)).updates(project.id()));
	}

	/** End the app at a write to come, or, for 0, at none. */
	public void endAt(int write, boolean part) {
		at = write;
		this.part = part;
		count = 0;
		dead = false;
	}

	/** Whether an update lies there that is not finished. */
	public boolean lies() {
		return disk.all().keySet().stream().anyMatch(file ->
				file.getName().equals(WaitingUpdates.LOG) &&
						file.getPath().contains(WaitingUpdates.FOLDER));
	}

	/** The process died at once, and the app starts again. */
	public void kill() {
		endAt(0, false);
		unreadable.clear();
		refused.clear();
		before = null;
		steps.worker.clear();
		steps.main.clear();
		steps.later.clear();
		project = open();
	}

	public void settle() {
		steps.settle();
	}

	public Moment moment() {
		return new Moment(new TreeMap<>(files), disk.all());
	}

	public void restore(Moment moment) {
		files.clear();
		files.putAll(moment.files());
		disk.restore(moment.app());
		kill();
	}

	/** As another app does. */
	public void write(String path, String text) {
		put(path, text.getBytes(StandardCharsets.UTF_8));
	}

	private void put(String path, byte[] bytes) {
		for (int i = path.lastIndexOf('/'); i > 0;
				i = path.lastIndexOf('/', i - 1)) {
			files.put(path.substring(0, i), null);
		}
		files.put(path, bytes);
	}

	public String text(String path) {
		byte[] bytes = files.get(path);
		return bytes != null ? new String(bytes, StandardCharsets.UTF_8)
				: null;
	}

	public void rename(String from, String to) {
		for (String path : new ArrayList<>(files.keySet())) {
			if ((path + "/").startsWith(from + "/")) {
				files.put(to + path.substring(from.length()),
						files.remove(path));
			}
		}
	}

	private <T> T cut(Class<T> type, T on) {
		return type.cast(Proxy.newProxyInstance(
				ProjectInMemory.class.getClassLoader(), new Class<?>[]{type},
				(proxy, method, args) -> {
					if (WRITES.contains(method.getName())) {
						ends(on, method, args);
					}
					return invoke(on, method, args);
				}));
	}

	private void ends(Object on, Method method, Object[] args)
			throws Throwable {
		if (dead) {
			throw new Death();
		} else if (++count != at) {
			return;
		}
		dead = true;
		if (part && method.getName().equals("write")) {
			ByteArrayOutputStream whole = new ByteArrayOutputStream();
			if (args[1] instanceof ProjectStore.Source source) {
				source.writeTo(whole);
			} else {
				whole.write((byte[]) args[1]);
			}
			byte[] half = Arrays.copyOf(whole.toByteArray(),
					whole.size() / 2);
			args[1] = args[1] instanceof ProjectStore.Source
					? (ProjectStore.Source) out -> out.write(half) : half;
			invoke(on, method, args);
		} else if (part && on instanceof Folder &&
				method.getName().equals("delete")) {
			// What is in it, but not the folder.
			files.keySet().removeIf(path ->
					path.startsWith(args[0] + "/"));
		}
		throw new Death();
	}

	private static Object invoke(Object on, Method method, Object[] args)
			throws Throwable {
		try {
			return method.invoke(on, args);
		} catch (InvocationTargetException e) {
			throw e.getCause();
		}
	}

	private final class Folder implements ProjectStore {
		@Override
		public Read read(ProjectPath path) {
			if (unreadable.contains(path.toString())) {
				return new Failed(Said.of(Said.Kind.CANNOT_BE_READ));
			}
			byte[] bytes = files.get(path.toString());
			return bytes != null ? new Content(bytes,
					ProjectFiles.revision(bytes)) : exists(path)
					? new Failed(Said.of(Said.Kind.IS_A_FOLDER)) : null;
		}

		@Override
		public boolean exists(ProjectPath path) {
			return files.containsKey(path.toString());
		}

		@Override
		public Offers offers(ProjectPath path) {
			return new Offers(true, true, true, true, true);
		}

		@Override
		public Change write(ProjectPath path, byte[] bytes,
				String expected) {
			if (isRefused(path)) {
				return REFUSED;
			}
			Read is = read(path);
			if (expected == null ? exists(path)
					: !(is instanceof Content content &&
							content.revision().equals(expected))) {
				return new Refused(Refusal.CONFLICT, Said.of(
						Said.Kind.CHANGED_SINCE, path.toString()));
			}
			put(path.toString(), bytes);
			return new Done(ProjectFiles.revision(bytes));
		}

		@Override
		public Change write(ProjectPath path, Source source,
				String expected) {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			try {
				source.writeTo(bytes);
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			return write(path, bytes.toByteArray(), expected);
		}

		private boolean isRefused(ProjectPath path) {
			if (before != null) {
				before.run();
			}
			return refused.contains(path.toString());
		}

		// As write does, it looks once the others are done.
		@Override
		public Change delete(ProjectPath path, String expected) {
			if (isRefused(path)) {
				return REFUSED;
			}
			Runnable then = before;
			before = null;
			boolean is = expected != null
					? read(path) instanceof Content content &&
							content.revision().equals(expected)
					: list(path) instanceof Entries entries &&
							entries.entries().isEmpty();
			Change change = is ? delete(path) : new Refused(
					Refusal.CONFLICT, Said.of(Said.Kind.CHANGED_SINCE,
					path.toString()));
			before = then;
			return change;
		}

		@Override
		public Change delete(ProjectPath path) {
			if (isRefused(path)) {
				return REFUSED;
			}
			files.keySet().removeIf(file ->
					(file + "/").startsWith(path + "/"));
			return new Done(null);
		}

		@Override
		public Listing list(ProjectPath folder) {
			String in = folder == null ? "" : folder + "/";
			if (folder != null && !exists(folder)) {
				return null;
			} else if (folder != null &&
					files.get(folder.toString()) != null) {
				return new Unlisted(Said.of(Said.Kind.NOT_A_FOLDER));
			}
			List<Entry> entries = new ArrayList<>();
			files.forEach((path, bytes) -> {
				if (path.startsWith(in) &&
						path.indexOf('/', in.length()) < 0) {
					entries.add(new Entry(path.substring(in.length()),
							bytes == null, 0, 0));
				}
			});
			return new Entries(entries);
		}
	}
}
