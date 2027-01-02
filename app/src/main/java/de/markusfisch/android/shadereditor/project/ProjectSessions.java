package de.markusfisch.android.shadereditor.project;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Short ids of opened projects, kept in an app-private folder: each id
 * has a folder with the locator of its store, the journal of its unsaved
 * text, the file chosen to run, the file shown last and how it is listed
 * among the recent projects, so screens pass the id instead of project
 * content and tell about a project without opening it. Removing or
 * discarding a session never touches the project's files, nor a file of
 * its journal: that folder is only ever removed empty, so unsaved text
 * is not deleted from here, whatever a listing told. Every file goes
 * through {@link Disk}. Use it off the main thread.
 */
public final class ProjectSessions {
	public enum Kind {
		DIRECTORY,
		TREE,
		DOCUMENT,
		DATABASE,
		// The examples that come with the app, by folder of its assets.
		EXAMPLES,
		// A shader of Community, by what CommunityShaders keeps of it.
		COMMUNITY;

		/**
		 * Whether what the place holds comes from elsewhere and is read
		 * only: its shaders are looked at before they are one's own, so
		 * a tap on one shows its picture first.
		 */
		public boolean fromElsewhere() {
			return this == EXAMPLES || this == COMMUNITY;
		}
	}

	/**
	 * opened: milliseconds since the epoch. unsaved: its journal holds the
	 * unsaved text of a file, readable or not. A journal folder that cannot
	 * be read now counts as holding some: that it cannot be looked at is not
	 * that nothing is there.
	 */
	public record Recent(String id, Locator locator, String name,
			String location, long opened, boolean unsaved) {
		// A folder of the app's own storage by its name now, never by the
		// name it had when opened.
		public String shownName() {
			if (locator.kind() == Kind.DIRECTORY) {
				String folder = new File(locator.value()).getName();
				if (!folder.isEmpty()) {
					return folder;
				}
			}
			return name;
		}
	}

	public record Locator(Kind kind, String value) {
		public Locator {
			if (kind == null || value == null) {
				throw new IllegalArgumentException("incomplete locator");
			}
		}
	}

	private static final int MAGIC = 0x5345534c;
	private static final int MAX_BYTES = 256 * 1024;
	private static final String LOCATOR = "locator";
	private static final String DRAFTS = "drafts";
	private static final String UPDATES = "updates";
	private static final String HISTORY = "history";
	private static final String RUNNING = "running";
	private static final String LANGUAGES = "languages";
	private static final String SHOWN = "shown";
	private static final String OPENED = "opened";
	private static final String RECENT = "recent";
	private static final String PREVIEWS = "previews";
	private static final String FOLLOWING = "following";
	private static final String LAST = "last";
	private static final String DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz";
	private static final int LENGTH = 8;
	private static final Pattern ID = Pattern.compile(
			"[0-9a-z]{" + LENGTH + "}");

	private final SecureRandom random = new SecureRandom();
	private final File root;
	// What the journals and histories read and write through; a test fails
	// its operations.
	Disk disk = Disk.REAL;

	public ProjectSessions(File root) {
		this.root = root;
	}

	// Starts one when there is none; null when it cannot be kept.
	public synchronized String open(Locator locator) {
		String id = find(locator);
		if (id != null) {
			return id;
		}
		do {
			id = newId();
		} while (disk.exists(new File(root, id)));
		return relocate(id, locator) ? id : null;
	}

	// What the session is over is at locator now. Returns whether it is kept.
	public synchronized boolean relocate(String id, Locator locator) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(locator.kind().name());
			out.writeUTF(locator.value());
		} catch (IOException e) {
			return false;
		}
		return replace(new File(root, id), LOCATOR, bytes.toByteArray());
	}

	// Listed or not, in no particular order.
	public synchronized List<String> ids(Kind kind) {
		List<String> ids = new ArrayList<>();
		String[] names = disk.names(root);
		if (names != null) {
			for (String name : names) {
				Locator locator = locator(name);
				if (locator != null && locator.kind() == kind) {
					ids.add(name);
				}
			}
		}
		return ids;
	}

	public synchronized String find(Locator locator) {
		String[] names = disk.names(root);
		if (names != null) {
			for (String name : names) {
				if (locator.equals(locator(name))) {
					return name;
				}
			}
		}
		return null;
	}

	public Locator locator(String id) {
		File file = file(id, LOCATOR);
		if (file == null || !disk.isFile(file)) {
			return null;
		}
		try (InputStream in = disk.open(file)) {
			byte[] data = new byte[small(file)];
			new DataInputStream(in).readFully(data);
			DataInputStream locator = new DataInputStream(
					new ByteArrayInputStream(data));
			if (locator.readInt() != MAGIC) {
				return null;
			}
			Kind kind = Kind.valueOf(locator.readUTF());
			String value = locator.readUTF();
			return locator.read() < 0 ? new Locator(kind, value) : null;
		} catch (IOException | IllegalArgumentException e) {
			return null;
		}
	}

	Journal journal(String id) {
		return locator(id) != null
				? new Journal(file(id, DRAFTS), disk)
				: null;
	}

	// Where app data about its files lies beside its journal; null for an id
	// that names no session.
	File folder(String id) {
		return file(id, null);
	}

	// Of the libraries of its files; null for an id that names no session.
	WaitingUpdates updates(String id) {
		File folder = file(id, UPDATES);
		return folder != null ? new WaitingUpdates(folder, disk) : null;
	}

	Histories histories(String id) {
		return locator(id) != null
				? new Histories(file(id, HISTORY), disk)
				: null;
	}

	// Returns whether it is kept.
	public boolean remember(String id, String name, String location,
			long opened) {
		File dir = file(id, null);
		if (dir == null || locator(id) == null) {
			return false;
		}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(name);
			out.writeUTF(location);
			out.writeLong(opened);
		} catch (IOException e) {
			return false;
		}
		if (!replace(dir, RECENT, bytes.toByteArray())) {
			return false;
		}
		named(new Recent(id, locator(id), name, location, opened, false));
		return true;
	}

	// Returns whether it is kept.
	public boolean touch(String id, long opened) {
		Recent recent = recent(id);
		return recent != null &&
				remember(id, recent.name(), recent.location(), opened);
	}

	// The one opened last first.
	public List<Recent> recent() {
		List<Recent> recent = new ArrayList<>();
		String[] names = disk.names(root);
		if (names != null) {
			for (String name : names) {
				Recent session = recent(name);
				if (session != null) {
					recent.add(session);
				}
			}
		}
		Collections.sort(recent, (a, b) -> a.opened() != b.opened()
				? Long.compare(b.opened(), a.opened())
				: a.id().compareTo(b.id()));
		return recent;
	}

	// By session folder, as last read or written here: asked at a tap, on
	// the main thread, of what a list showed.
	private static final Map<File, String> NAMES = new ConcurrentHashMap<>();

	// Null for a session that no list was read of.
	public String shownName(String id) {
		File folder = file(id, null);
		return folder != null ? NAMES.get(folder) : null;
	}

	private void named(Recent session) {
		NAMES.put(file(session.id(), null), session.shownName());
	}

	// Null when it is not listed.
	public Recent recent(String id) {
		File file = file(id, RECENT);
		Locator locator = locator(id);
		if (file == null || locator == null || !disk.isFile(file)) {
			return null;
		}
		try (InputStream in = disk.open(file)) {
			byte[] data = new byte[small(file)];
			new DataInputStream(in).readFully(data);
			DataInputStream recent = new DataInputStream(
					new ByteArrayInputStream(data));
			if (recent.readInt() != MAGIC) {
				return null;
			}
			Recent session = new Recent(id, locator, recent.readUTF(),
					recent.readUTF(), recent.readLong(), holdsText(id));
			if (recent.read() >= 0) {
				return null;
			}
			named(session);
			return session;
		} catch (IOException e) {
			return null;
		}
	}

	// Also of a session that is not listed: its journal holds unsaved text,
	// readable or not, or cannot be looked at now.
	public boolean holdsText(String id) {
		Journal.Scan journals = new Journal(file(id, DRAFTS), disk).scan();
		return !journals.headers().isEmpty() || journals.damaged() > 0 ||
				!journals.complete();
	}

	/** Whether values were chosen for the controls of its shaders. */
	public boolean holdsChoices(String id) {
		File file = file(id, ChosenValues.FILE);
		return file != null && disk.isFile(file);
	}

	public ProjectPath running(String id) {
		return readPath(file(id, RUNNING));
	}

	public boolean setRunning(String id, ProjectPath path) {
		return writePath(id, RUNNING, path);
	}

	public ProjectPath shown(String id) {
		return readPath(file(id, SHOWN));
	}

	// None when null.
	public boolean setShown(String id, ProjectPath path) {
		return writePath(id, SHOWN, path);
	}

	// The files opened and their places, as OpenedFiles writes them, or
	// null.
	byte[] opened(String id) {
		return small(id, OPENED);
	}

	// What was said about files in place of their endings, or null.
	byte[] languages(String id) {
		return small(id, LANGUAGES);
	}

	boolean setLanguages(String id, byte[] bytes) {
		return put(id, LANGUAGES, bytes);
	}

	private byte[] small(String id, String name) {
		File file = file(id, name);
		if (file == null || !disk.isFile(file)) {
			return null;
		}
		try (InputStream in = disk.open(file)) {
			byte[] data = new byte[small(file)];
			new DataInputStream(in).readFully(data);
			return data;
		} catch (IOException e) {
			return null;
		}
	}

	boolean setOpened(String id, byte[] bytes) {
		return put(id, OPENED, bytes);
	}

	private boolean put(String id, String name, byte[] bytes) {
		File dir = file(id, null);
		return dir != null && locator(id) != null &&
				replace(dir, name, bytes);
	}

	// From its journal, without reading their text.
	public Set<ProjectPath> unsaved(String id) {
		Journal journal = journal(id);
		return journal != null
				? new LinkedHashSet<>(journal.headers().keySet())
				: Set.of();
	}

	// Its folder cannot be listed, or a journal in it cannot be read: it may
	// hold unsaved text of files unsaved() does not name.
	public boolean unread(String id) {
		Journal journal = journal(id);
		return journal != null && !journal.scan().complete();
	}

	// Null when none was or it is gone.
	public String last() {
		File file = new File(root, LAST);
		if (!disk.isFile(file)) {
			return null;
		}
		try (DataInputStream in = new DataInputStream(
				disk.open(file))) {
			String id = in.readInt() == MAGIC ? in.readUTF() : null;
			return locator(id) != null ? id : null;
		} catch (IOException e) {
			return null;
		}
	}

	// Null when no session is.
	public boolean setLast(String id) {
		File file = new File(root, LAST);
		if (id == null) {
			return disk.delete(file);
		}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(id);
		} catch (IOException e) {
			return false;
		}
		return locator(id) != null &&
				replace(root, LAST, bytes.toByteArray());
	}

	/**
	 * A session without unsaved text or an update that waits, that no project
	 * is open on, is forgotten; any other keeps its locator and journal,
	 * unlisted, until the text is saved or discarded, and opening its project
	 * again finds it by its locator.
	 */
	public synchronized boolean remove(String id) {
		File dir = file(id, null);
		if (dir == null || !disk.exists(dir)) {
			return true;
		}
		if (id.equals(last()) && !setLast(null)) {
			return false;
		}
		if (!disk.delete(new File(dir, RECENT))) {
			return false;
		}
		// Its pictures go with it: they show it among the recent ones. So
		// does what was chosen for its controls.
		try {
			File resolved = resolved(id);
			delete(new File(resolved, PREVIEWS));
			delete(new File(resolved, ChosenValues.FILE));
			delete(new File(resolved, ChosenValues.PHOTOS));
			delete(new File(resolved, KeptStore.FOLDER));
			delete(new File(resolved, FOLLOWING));
			delete(new File(resolved, OpenTimes.FILE));
		} catch (IOException e) {
			// They stay; it is no longer listed all the same.
		}
		// A project open on the session may write its journal yet.
		Journal.ifAbandoned(disk, new File(dir, DRAFTS), () -> discard(id));
		return true;
	}

	/**
	 * Remove session id with its unsaved text, which somebody said to
	 * delete: only for a project of files that are elsewhere.
	 */
	public synchronized boolean forget(String id) {
		if (file(id, null) == null) {
			return true;
		}
		File drafts;
		try {
			drafts = new File(resolved(id), DRAFTS);
		} catch (IOException e) {
			return false;
		}
		File[] held = isLink(drafts) ? null : disk.list(drafts);
		if (held != null) {
			for (File file : held) {
				delete(file);
			}
		}
		updates(id).deleteAll();
		return remove(id);
	}

	/**
	 * Forget session id, which has no unsaved text, nor an update that waits:
	 * else it stays. The folder of its journal is removed only empty, and
	 * before anything else: when it holds a file, also one no listing shows,
	 * it stays, and with it everything that opens the session again.
	 */
	public synchronized boolean discard(String id) {
		if (file(id, null) == null) {
			return true;
		}
		File dir;
		try {
			dir = resolved(id);
		} catch (IOException e) {
			return false;
		}
		if (!disk.exists(dir)) {
			return true;
		} else if (!isLink(dir) && updates(id).waitsIn(null)) {
			return false;
		} else if (!isLink(dir) && !disk.delete(new File(dir, DRAFTS))) {
			// It holds a file: unsaved text, for all that is known.
			return false;
		}
		return delete(dir);
	}

	private ProjectPath readPath(File file) {
		if (file == null || !disk.isFile(file)) {
			return null;
		}
		try (InputStream in = disk.open(file)) {
			byte[] data = new byte[small(file)];
			new DataInputStream(in).readFully(data);
			DataInputStream path = new DataInputStream(
					new ByteArrayInputStream(data));
			if (path.readInt() != MAGIC) {
				return null;
			}
			ProjectParseResult<ProjectPath> parsed = ProjectPath.parse(
					path.readUTF());
			return parsed.isSuccess() && path.read() < 0
					? parsed.value()
					: null;
		} catch (IOException e) {
			return null;
		}
	}

	// Deletes it when null.
	private boolean writePath(String id, String name, ProjectPath path) {
		File dir = file(id, null);
		if (dir == null || locator(id) == null) {
			return false;
		} else if (path == null) {
			return disk.delete(new File(dir, name));
		}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (DataOutputStream out = new DataOutputStream(bytes)) {
			out.writeInt(MAGIC);
			out.writeUTF(path.toString());
		} catch (IOException e) {
			return false;
		}
		return replace(dir, name, bytes.toByteArray());
	}

	// In one rename.
	private boolean replace(File dir, String name, byte[] bytes) {
		return Journal.replace(disk, dir, name, out -> out.write(bytes),
				null);
	}

	// It holds a few names: anything longer is not what was written here
	// and is not read.
	private int small(File file) throws IOException {
		long length = disk.length(file);
		if (length > MAX_BYTES) {
			throw new IOException("too large");
		}
		return (int) length;
	}

	private String newId() {
		char[] id = new char[LENGTH];
		for (int i = 0; i < LENGTH; ++i) {
			id[i] = DIGITS.charAt(random.nextInt(DIGITS.length()));
		}
		return new String(id);
	}

	// The folder itself when name is null.
	private File file(String id, String name) {
		if (id == null || !ID.matcher(id).matches()) {
			return null;
		}
		File dir = new File(root, id);
		return name != null ? new File(dir, name) : dir;
	}

	// Under the resolved root, so a link inside is told apart and not
	// followed.
	private File resolved(String id) throws IOException {
		return new File(disk.canonical(root), id);
	}

	// What a session remembers and shows, never its journal, whose folder is
	// gone before this is asked.
	private boolean delete(File file) {
		File[] children = isLink(file) ? null : disk.list(file);
		if (children != null) {
			for (File child : children) {
				delete(child);
			}
		}
		return disk.delete(file);
	}

	private boolean isLink(File file) {
		try {
			return !disk.exists(file) ||
					!new File(disk.canonical(file)).equals(file);
		} catch (IOException e) {
			return true;
		}
	}
}
