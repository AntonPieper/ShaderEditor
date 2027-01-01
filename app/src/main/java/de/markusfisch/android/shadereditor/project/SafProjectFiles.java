package de.markusfisch.android.shadereditor.project;

import android.annotation.SuppressLint;
import android.provider.DocumentsContract;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.Deque;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.markusfisch.android.shadereditor.project.DocumentResolver.Document;

/**
 * A project root that is a folder granted through the Storage Access
 * Framework. Opening it reads nothing. A path resolves by matching names
 * exactly in Unicode NFC in the listings of the folders on the way; two
 * entries with one name fail. A listing is kept, so opening what was
 * listed is one call, until {@link #forgetListings()}, a rename or a
 * delete; a name it lacks and a document that is gone are looked up
 * again. A document renamed elsewhere can be found under its old name
 * until then, or, for a folder, until its parent is listed again.
 * Changes always look up their path again, and happen only where the
 * grant allows writing and the flags of the document, or of the folder
 * created in, offer it. Revisions are content digests, because provider
 * metadata need not change with the bytes. Checking a revision and
 * writing are not one step against other writers. Use it off the main
 * thread.
 */
public final class SafProjectFiles implements ProjectStore {
	// A file in a new folder until everything is in it. The name of each is
	// its own, so that a note finds no other folder by it.
	private static final String UNPACKING = ".shadereditor-unpacking-";

	private static final String EMPTY = ProjectFiles.revision(new byte[0]);

	static final String LOST_FOLDER =
			Said.of(Said.Kind.LOST_FOLDER).english();
	private static final Said LOST = Said.of(Said.Kind.LOST_FOLDER);

	// Nothing is offered without a writable grant.
	@SuppressLint("InlinedApi")
	public static Offers offers(Document document, boolean writable) {
		if (!writable) {
			return Offers.NONE;
		}
		int flags = document.flags();
		return new Offers(
				!document.folder() && has(flags,
						DocumentsContract.Document.FLAG_SUPPORTS_WRITE),
				document.folder() && has(flags,
						DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE),
				has(flags, DocumentsContract.Document.FLAG_SUPPORTS_RENAME),
				has(flags, DocumentsContract.Document.FLAG_SUPPORTS_MOVE),
				has(flags, DocumentsContract.Document.FLAG_SUPPORTS_DELETE));
	}

	// TWICE for a name that two children have.
	private record Listed(Document folder, Map<String, Document> children) {
	}

	private static final Document TWICE = new Document("", "", false, 0);

	// By the path of the folder, "" for the root.
	private final Map<String, Listed> listings = new HashMap<>();
	private final DocumentResolver resolver;
	private final String rootId;
	private final boolean writable;

	// With a grant that only reads.
	public SafProjectFiles(DocumentResolver resolver, String rootId) {
		this(resolver, rootId, false);
	}

	public SafProjectFiles(DocumentResolver resolver, String rootId,
			boolean writable) {
		this.resolver = resolver;
		this.rootId = rootId;
		this.writable = writable;
	}

	// Null when it can be used.
	public Said check() {
		try {
			return resolver.document(rootId).folder()
					? null
					: Said.of(Said.Kind.NOT_A_FOLDER);
		} catch (IOException | RuntimeException e) {
			return said(e, LOST);
		}
	}

	// The root when null; none when there is no such document. A listed
	// document needs no call, the root one.
	@Override
	public Offers offers(ProjectPath path) {
		try {
			Document document = path != null
					? known(StoreProblem.segments(path))
					: resolver.document(rootId);
			return document != null
					? offers(document, writable)
					: Offers.NONE;
		} catch (IOException | RuntimeException e) {
			return Offers.NONE;
		}
	}

	@Override
	public Read read(ProjectPath path) {
		return read(path, Long.MAX_VALUE);
	}

	static boolean isAt(DocumentResolver resolver, String id,
			String revision) throws IOException {
		return resolver.revision(id).equals(revision);
	}

	@Override
	public Read read(ProjectPath path, long limit) {
		// A kept listing may name a document that is gone.
		for (boolean retry = remembers(); ; retry = false) {
			try {
				Document file = known(StoreProblem.segments(path));
				if (file == null) {
					return null;
				} else if (file.folder()) {
					return new Failed(Said.of(Said.Kind.IS_A_FOLDER));
				}
				byte[] bytes = resolver.read(file.id(), limit);
				return bytes != null
						? new Content(bytes, ProjectFiles.revision(bytes))
						: new Failed(TOO_LARGE);
			} catch (IOException | RuntimeException e) {
				if (!retry) {
					return new Failed(said(e, LOST));
				}
				forgetListings();
			} catch (OutOfMemoryError e) {
				return new Failed(NO_MEMORY);
			}
		}
	}

	// The provider's document at path, null when there is none: for asking
	// the provider what this store does not, such as its thumbnail.
	public Document document(ProjectPath path) throws IOException {
		return known(StoreProblem.segments(path));
	}

	@Override
	public byte[] head(ProjectPath path, int count) {
		try {
			Document file = document(path);
			return file == null || file.folder()
					? null
					: resolver.head(file.id(), count);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	@Override
	public void copy(ProjectPath path, OutputStream out) throws IOException {
		Document file = document(path);
		if (file == null) {
			throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
					path.toString());
		}
		resolver.copy(file.id(), out);
	}

	@Override
	public String digest(ProjectPath path) {
		try {
			Document file = document(path);
			return file == null || file.folder()
					? null
					: resolver.revision(file.id());
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	@Override
	public Listing list(ProjectPath folder) {
		for (boolean retry = remembers(); ; retry = false) {
			try {
				return listOnce(folder != null
						? StoreProblem.segments(folder)
						: new String[0]);
			} catch (IOException | RuntimeException e) {
				if (!retry) {
					return new Unlisted(said(e, LOST));
				}
				forgetListings();
			}
		}
	}

	@Override
	public void forgetListings() {
		synchronized (listings) {
			listings.clear();
		}
	}

	private Listing listOnce(String[] segments) throws IOException {
		Document dir = known(segments);
		if (dir == null) {
			return null;
		} else if (!dir.folder()) {
			return new Unlisted(Said.of(Said.Kind.NOT_A_FOLDER));
		}
		List<Entry> entries = new ArrayList<>();
		for (Document child : listChildren(key(segments, segments.length),
				dir)) {
			if (!Asides.is(child.name())) {
				entries.add(new Entry(StoreProblem.nfc(child.name()),
						child.folder(),
						child.folder() ? UNKNOWN : child.size(),
						child.modified()));
			}
		}
		return new Entries(entries);
	}

	@Override
	public Change write(ProjectPath path, byte[] bytes,
			String expectedRevision) {
		return write(path, out -> out.write(bytes), expectedRevision);
	}

	// A source that throws may leave part of it, as a provider that does.
	@Override
	public Change write(ProjectPath path, Source source,
			String expectedRevision) {
		MessageDigest digest = ProjectFiles.sha256();
		Source bytes = out -> source.writeTo(
				new DigestOutputStream(out, digest));
		try {
			Document root = changeableRoot();
			String[] segments = StoreProblem.segments(path);
			Document file = find(root, segments);
			if (file != null) {
				if (file.folder()) {
					throw new StoreProblem(Refusal.FAILED, Said.Kind.IS_A_FOLDER);
				} else if (!offers(file, writable).write()) {
					throw new StoreProblem(Refusal.UNSUPPORTED,
							Said.Kind.STORAGE_CANNOT_CHANGE, path.toString());
				} else if (!isAt(resolver, file.id(), expectedRevision)) {
					throw new StoreProblem(Refusal.CONFLICT,
							expectedRevision == null
									? Said.Kind.FILE_EXISTS
									: Said.Kind.FILE_CHANGED);
				}
				write(resolver, file.id(), bytes, LOST);
			} else if (expectedRevision != null) {
				throw new StoreProblem(Refusal.CONFLICT,
						Said.Kind.FILE_DELETED);
			} else {
				int last = segments.length - 1;
				String id = create(folders(root, segments, last),
						segments[last], false).id();
				try {
					resolver.write(id, bytes);
				} catch (IOException | RuntimeException e) {
					if (!deleteQuietly(id)) {
						throw partial(e, LOST);
					}
					throw e;
				}
			}
			return new Done(ProjectFiles.revision(digest));
		} catch (IOException | RuntimeException e) {
			// They may be what was wrong: the next look sees what is there.
			forgetListings();
			return refused(e);
		}
	}

	@Override
	public Change createFolder(ProjectPath folder) {
		try {
			Document root = changeableRoot();
			String[] segments = StoreProblem.segments(folder);
			if (find(root, segments) != null) {
				throw new StoreProblem(Refusal.EXISTS, Said.Kind.IT_EXISTS);
			}
			folders(root, segments, segments.length);
			return new Done(null);
		} catch (IOException | RuntimeException e) {
			return refused(e);
		} finally {
			forgetListings();
		}
	}

	/**
	 * It is there from the start, as not every provider can rename. Its
	 * documents are made by their ids, without listing a folder again. A
	 * hidden file in it says that it is not whole yet.
	 */
	@Override
	public NewFolder newFolder(ProjectPath folder) {
		return new NewFolder() {
			// By its path in the new one, "" for that itself.
			private final Map<String, Document> folders = new HashMap<>();
			// Null where the provider takes no such name: then the folder
			// stays when the process ends, as nothing tells it from the
			// user's.
			private String markId;
			private final String mark = UNPACKING + UUID.randomUUID();
			// As deleteUnfinished takes it: only that may be deleted again.
			private final Map<String, String> made = new HashMap<>();

			@Override
			public Change begin() {
				try {
					Document root = changeableRoot();
					String[] segments = StoreProblem.segments(folder);
					int last = segments.length - 1;
					if (find(root, segments) != null) {
						throw new StoreProblem(Refusal.EXISTS,
								Said.Kind.NAME_EXISTS, folder.toString());
					}
					Document in = find(root, segments, last);
					if (in == null) {
						throw new StoreProblem(Refusal.ABSENT,
								Said.Kind.PARENT_GONE);
					}
					Document begun = create(in, segments[last], true);
					folders.put("", begun);
					try {
						markId = create(begun, mark, false).id();
					} catch (IOException | RuntimeException e) {
						// It is unpacked all the same.
					}
					return new Done(null);
				} catch (IOException | RuntimeException e) {
					return refused(e);
				} finally {
					forgetListings();
				}
			}

			@Override
			public ProjectPath at() {
				return folder;
			}

			@Override
			public String mark() {
				return mark;
			}

			@Override
			public Change write(ProjectPath inside, Source source,
					long modified) {
				try {
					String id = create(folder(inside.getFolder()),
							inside.getFileName(), false).id();
					String path = inside.toString();
					MessageDigest digest = ProjectFiles.sha256();
					try {
						resolver.write(id, out -> source.writeTo(
								new DigestOutputStream(out, digest)));
					} catch (IOException | RuntimeException e) {
						// At once, while it cannot be anybody else's.
						if (!deleteQuietly(id)) {
							made.put(path, ProjectFiles.revision(digest));
						}
						throw e;
					}
					made.put(path, ProjectFiles.revision(digest));
					return new Done(made.get(path));
				} catch (IOException | RuntimeException e) {
					return refused(e);
				}
			}

			@Override
			public Change createFolder(ProjectPath inside) {
				try {
					folder(inside.toString());
					return new Done(null);
				} catch (IOException | RuntimeException e) {
					return refused(e);
				}
			}

			private Document folder(String path) throws IOException {
				Document folder = folders.get(path);
				if (folder == null) {
					int slash = path.lastIndexOf('/');
					folder = create(folder(path.substring(0,
							Math.max(0, slash))),
							path.substring(slash + 1), true);
					folders.put(path, folder);
					made.put(path + "/", "");
				}
				return folder;
			}

			@Override
			public Change end() {
				if (markId != null) {
					// One that stays is hidden, and the folder whole.
					deleteQuietly(markId);
					markId = null;
				}
				forgetListings();
				return new Done(null);
			}

			@Override
			public Change undo() {
				return remove(folder, folders.get(""), mark, markId, made);
			}
		};
	}

	@Override
	public Change deleteUnfinished(ProjectPath at, String mark,
			Map<String, String> made) {
		try {
			Document folder = findLoaded(at);
			Document marked = folder != null && folder.folder()
					? child(resolver.loadedChildren(folder.id()), mark)
					: null;
			if (marked == null) {
				// Gone, or somebody else's.
				return new Done(null);
			}
			Map<String, String> all = new HashMap<>(made);
			for (String path : made.keySet()) {
				for (int i = path.indexOf('/'); i >= 0;
						i = path.indexOf('/', i + 1)) {
					all.put(path.substring(0, i + 1), "");
				}
			}
			return remove(at, folder, mark, marked.id(), all);
		} catch (IOException | RuntimeException e) {
			return refused(e);
		}
	}

	// Whether made has child, at path in the new folder, and nobody changed
	// it. A file is read for that: its size and time may stay the same.
	private boolean isOwn(Document child, String path,
			Map<String, String> made) throws IOException {
		String proof = made.get(child.folder() ? path + "/" : path);
		return proof != null && (child.folder() || resolver.revision(
				child.id()).equals(proof.isEmpty() ? EMPTY : proof));
	}

	/**
	 * Delete the new folder at, or, where somebody else put something into
	 * it, only what was made in it, and refuse with the name of one such.
	 * The mark goes last, and is put back where that fails, so that what
	 * could not be deleted is found again. markId is null without a mark.
	 */
	private Change remove(ProjectPath at, Document folder, String mark,
			String markId, Map<String, String> made) {
		try {
			if (markId != null && !isThere(markId) &&
					!holdsOwn(folder, mark, made)) {
				// Gone, and another has its name or even its id.
				return new Done(null);
			}
			String other = other(folder, "", mark, made);
			if (other == null) {
				resolver.delete(folder.id());
				return new Done(null);
			}
			clear(folder, "", mark, made);
			Document last = child(resolver.loadedChildren(folder.id()), mark);
			if (last != null) {
				deleteQuietly(last.id());
			}
			return new Refused(Refusal.FAILED,
					Said.of(Said.Kind.NAME_EXISTS, other));
		} catch (IOException | RuntimeException e) {
			try {
				if (findLoaded(at) == null) {
					// Whoever deleted it.
					return new Done(null);
				} else if (markId != null && child(resolver.loadedChildren(
						folder.id()), mark) == null) {
					create(folder, mark, false);
				}
			} catch (IOException | RuntimeException unmarked) {
				// What it was refused for is told.
			}
			return refused(e);
		} finally {
			forgetListings();
		}
	}

	// By its id, as a listing may not have it yet.
	private boolean isThere(String id) {
		try {
			resolver.document(id);
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private boolean holdsOwn(Document folder, String mark,
			Map<String, String> made) throws IOException {
		for (Document child : resolver.loadedChildren(folder.id())) {
			String name = StoreProblem.nfc(child.name());
			if (name.equals(mark) || isOwn(child, name, made)) {
				return true;
			}
		}
		return false;
	}

	// The name of something under folder that is not the app's, or null.
	private String other(Document folder, String path, String mark,
			Map<String, String> made) throws IOException {
		for (Document child : resolver.loadedChildren(folder.id())) {
			String inside = path + StoreProblem.nfc(child.name());
			if (inside.equals(mark)) {
				continue;
			} else if (!isOwn(child, inside, made)) {
				return child.name();
			} else if (child.folder()) {
				String other = other(child, inside + "/", mark, made);
				if (other != null) {
					return other;
				}
			}
		}
		return null;
	}

	// Delete what is the app's under folder; a folder only once it is empty.
	private void clear(Document folder, String path, String mark,
			Map<String, String> made) throws IOException {
		for (Document child : resolver.loadedChildren(folder.id())) {
			String inside = path + StoreProblem.nfc(child.name());
			if (inside.equals(mark) ||
					!isOwn(child, inside, made)) {
				continue;
			}
			if (child.folder()) {
				clear(child, inside + "/", mark, made);
				if (!resolver.loadedChildren(child.id()).isEmpty()) {
					continue;
				}
			}
			resolver.delete(child.id());
		}
	}

	@Override
	public Change rename(ProjectPath from, ProjectPath to) {
		try {
			Document root = changeableRoot();
			String[] source = StoreProblem.segments(from);
			String[] target = StoreProblem.segments(to);
			Document parent = find(root, source, source.length - 1);
			Document document = parent != null && parent.folder()
					? child(parent, source[source.length - 1])
					: null;
			if (document == null) {
				throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
						from.toString());
			} else if (from.equals(to)) {
				return new Done(null);
			} else if (to.toString().startsWith(from + "/")) {
				throw new StoreProblem(Refusal.FAILED,
						Said.Kind.INTO_ITSELF);
			} else if (find(root, target) != null) {
				throw new StoreProblem(Refusal.EXISTS, Said.Kind.NAME_EXISTS,
						to.toString());
			}
			String name = target[target.length - 1];
			boolean move = !folderOf(from).equals(folderOf(to));
			boolean rename = !StoreProblem.nfc(document.name()).equals(name);
			Offers offers = offers(document, writable);
			if ((move && !offers.move()) || (rename && !offers.rename())) {
				throw new StoreProblem(Refusal.UNSUPPORTED, move
						? Said.Kind.STORAGE_CANNOT_MOVE
						: Said.Kind.STORAGE_CANNOT_RENAME, from.toString());
			}
			// The folders made for this move, the deepest first.
			Deque<String> made = new ArrayDeque<>();
			Document into = null;
			String id = document.id();
			boolean moved = false;
			boolean renaming = false;
			try {
				if (move) {
					into = folders(root, target, target.length - 1, made);
					id = resolver.move(id, parent.id(), into.id());
					moved = true;
				}
				if (rename) {
					renaming = true;
					id = resolver.rename(id, name);
					expectName(resolver.document(id), name);
				}
			} catch (IOException | RuntimeException e) {
				// Refused, the file is where and as it was.
				if ((moved || renaming) && !putBack(id, document.name(),
						moved ? into : null, parent)) {
					throw partial(e, LOST);
				}
				for (String folder : made) {
					deleteEmpty(folder);
				}
				throw e;
			}
			return new Done(null);
		} catch (IOException | RuntimeException e) {
			return refused(e);
		} finally {
			forgetListings();
		}
	}

	private interface Check {
		// document is null where nothing is.
		boolean goes(Document document) throws IOException;
	}

	@Override
	public Change delete(ProjectPath path) {
		return delete(path, document -> true);
	}

	// Of the document that goes, as a kept listing may name another. A
	// provider deletes a folder with all that came into it.
	@Override
	public Change delete(ProjectPath path, String expectedRevision) {
		return expectedRevision == null ? new Refused(Refusal.UNSUPPORTED,
				Said.of(Said.Kind.STORAGE_CANNOT_DELETE, path.toString()))
				: delete(path, document -> document != null &&
						!document.folder() && isAt(resolver, document.id(),
						expectedRevision));
	}

	private Change delete(ProjectPath path, Check check) {
		try {
			Document document = find(changeableRoot(), StoreProblem.segments(path));
			if (!check.goes(document)) {
				throw new StoreProblem(Refusal.CONFLICT,
						Said.Kind.CHANGED_SINCE, path.toString());
			} else if (document == null) {
				throw new StoreProblem(Refusal.ABSENT, Said.Kind.NOTHING_THERE,
						path.toString());
			} else if (!offers(document, writable).delete()) {
				throw new StoreProblem(Refusal.UNSUPPORTED,
						Said.Kind.STORAGE_CANNOT_DELETE, path.toString());
			}
			try {
				resolver.delete(document.id());
			} catch (IOException | IllegalStateException e) {
				if (!document.folder()) {
					throw e;
				}
				// The provider does not say how far it came.
				throw new StoreProblem(Refusal.PARTIAL, Said.of(
						Said.Kind.PART_MAY_BE_GONE, said(e, LOST)));
			}
			return new Done(null);
		} catch (IOException | RuntimeException e) {
			return refused(e);
		} finally {
			forgetListings();
		}
	}

	// For the user; lostAccess when permission was lost.
	static Said said(Exception e, Said lostAccess) {
		String message = e.getMessage();
		if (e instanceof StoreProblem problem) {
			return problem.said();
		}
		Said system = Said.system(e);
		// Only a picked folder's access is asked for again.
		if (system != null && system.kind() == Said.Kind.NO_ACCESS) {
			return lostAccess;
		} else if (system != null) {
			return system;
		} else if (e instanceof FileNotFoundException) {
			return Said.of(Said.Kind.NO_LONGER_THERE);
		} else if (e instanceof IOException) {
			return message != null
					? ioError(message)
					: Said.of(Said.Kind.IO_ERROR);
		}
		return message != null
				? Said.of(Said.Kind.STORAGE_FAILED_SAYS, message)
				: Said.of(Said.Kind.STORAGE_FAILED);
	}

	// One of the app's own sentences is worded and says enough alone.
	private static Said ioError(String message) {
		Said own = Said.fixed(message);
		return own != null ? own
				: Said.of(Said.Kind.IO_ERROR_SAYS, message);
	}

	// When that fails, the document may hold part of them, which the
	// problem thrown tells.
	static void write(DocumentResolver resolver, String id, Source bytes,
			Said lostAccess) throws StoreProblem {
		try {
			resolver.write(id, bytes);
		} catch (IOException | RuntimeException e) {
			throw partial(e, lostAccess);
		}
	}

	static StoreProblem partial(Exception e, Said lostAccess) {
		return new StoreProblem(Refusal.PARTIAL, Said.of(
				Said.Kind.MAY_BE_INCOMPLETE, said(e, lostAccess)));
	}

	static Change refused(Exception e, Said lostAccess) {
		return StoreProblem.refused(e, said(e, lostAccess));
	}

	// Without asking the provider, for paths that only list.
	private Document start() {
		return new Document(rootId, "", true, 0);
	}

	// When the grant allows writing; each change asks the document it
	// changes, or the folder it creates in, for its flags.
	private Document changeableRoot() throws IOException {
		Document root = writable ? resolver.document(rootId) : null;
		if (root == null) {
			throw new StoreProblem(Refusal.UNSUPPORTED,
					Said.Kind.READ_ONLY_FOLDER);
		}
		return root;
	}

	private boolean remembers() {
		synchronized (listings) {
			return !listings.isEmpty();
		}
	}

	// Lists the folders on the way the kept listings do not tell about;
	// null when not found.
	private Document known(String[] segments) throws IOException {
		Document document = start();
		int i = 0;
		synchronized (listings) {
			for (int j = segments.length - 1; j > 0; --j) {
				Listed listed = listings.get(key(segments, j));
				if (listed != null) {
					document = listed.folder();
					i = j;
					break;
				}
			}
		}
		for (; i < segments.length; ++i) {
			if (!document.folder()) {
				return null;
			}
			String key = key(segments, i);
			Listed listed;
			synchronized (listings) {
				listed = listings.get(key);
			}
			Document child = listed != null
					? listed.children().get(segments[i])
					: null;
			if (child == null) {
				listChildren(key, document);
				synchronized (listings) {
					listed = listings.get(key);
				}
				child = listed != null
						? listed.children().get(segments[i])
						: null;
			}
			if (child == TWICE) {
				throw new StoreProblem(Refusal.FAILED,
						Said.Kind.TWO_NAMED, segments[i]);
			} else if (child == null) {
				return null;
			}
			document = child;
		}
		return document;
	}

	private List<Document> listChildren(String key, Document folder)
			throws IOException {
		List<Document> children = resolver.children(folder.id());
		Map<String, Document> byName = new HashMap<>();
		for (Document child : children) {
			String name = StoreProblem.nfc(child.name());
			byName.put(name, byName.containsKey(name) ? TWICE : child);
		}
		synchronized (listings) {
			listings.put(key, new Listed(folder, byName));
			forgetReplaced(key, byName);
		}
		return children;
	}

	// Below the folder at key, reached through a folder it no longer maps
	// to.
	private void forgetReplaced(String key, Map<String, Document> byName) {
		String prefix = key.isEmpty() ? "" : key + "/";
		List<String> replaced = new ArrayList<>();
		for (String below : listings.keySet()) {
			if (below.length() <= prefix.length() ||
					!below.startsWith(prefix)) {
				continue;
			}
			int end = below.indexOf('/', prefix.length());
			String name = below.substring(prefix.length(),
					end < 0 ? below.length() : end);
			Listed child = listings.get(prefix + name);
			Document now = byName.get(name);
			if (child == null || now == null || now == TWICE ||
					!now.id().equals(child.folder().id())) {
				replaced.add(below);
			}
		}
		for (String below : replaced) {
			listings.remove(below);
		}
	}

	private static String key(String[] segments, int count) {
		StringBuilder key = new StringBuilder();
		for (int i = 0; i < count; ++i) {
			if (i > 0) {
				key.append('/');
			}
			key.append(segments[i]);
		}
		return key.toString();
	}

	private Document find(Document root, String[] segments)
			throws IOException {
		return find(root, segments, segments.length);
	}

	private Document find(Document root, String[] segments, int count)
			throws IOException {
		Document document = root;
		for (int i = 0; i < count; ++i) {
			if (!document.folder() ||
					(document = child(document, segments[i])) == null) {
				return null;
			}
		}
		return document;
	}

	// Creating the missing ones.
	// Takes back a move out of "from" and a rename that did not both work.
	private boolean putBack(String id, String name, Document movedInto,
			Document from) {
		try {
			if (!resolver.document(id).name().equals(name)) {
				id = resolver.rename(id, name);
			}
			if (movedInto != null) {
				resolver.move(id, movedInto.id(), from.id());
			}
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private void deleteEmpty(String folderId) {
		try {
			if (resolver.children(folderId).isEmpty()) {
				resolver.delete(folderId);
			}
		} catch (IOException | RuntimeException e) {
			// An empty folder is left.
		}
	}

	private Document folders(Document root, String[] segments, int count)
			throws IOException {
		return folders(root, segments, count, new ArrayDeque<>());
	}

	// "made" gets the ids of the folders it had to create, the last first.
	private Document folders(Document root, String[] segments, int count,
			Deque<String> made) throws IOException {
		Document folder = root;
		for (int i = 0; i < count; ++i) {
			Document next = child(folder, segments[i]);
			if (next == null) {
				next = create(folder, segments[i], true);
				made.addFirst(next.id());
			} else if (!next.folder()) {
				throw new StoreProblem(Refusal.FAILED,
						Said.Kind.NAME_NOT_A_FOLDER, segments[i]);
			}
			folder = next;
		}
		return folder;
	}

	// As find, where nothing may be missed.
	private Document findLoaded(ProjectPath path) throws IOException {
		Document document = changeableRoot();
		for (String name : StoreProblem.segments(path)) {
			if (!document.folder() || (document = child(
					resolver.loadedChildren(document.id()), name)) == null) {
				return null;
			}
		}
		return document;
	}

	private Document child(Document folder, String name) throws IOException {
		return child(resolver.children(folder.id()), name);
	}

	private static Document child(List<Document> children, String name)
			throws StoreProblem {
		Document found = null;
		for (Document child : children) {
			if (StoreProblem.nfc(child.name()).equals(name)) {
				if (found != null) {
					throw new StoreProblem(Refusal.FAILED,
							Said.Kind.TWO_NAMED, name);
				}
				found = child;
			}
		}
		return found;
	}

	private Document create(Document folder, String name, boolean isFolder)
			throws IOException {
		if (!offers(folder, writable).create()) {
			throw new StoreProblem(Refusal.UNSUPPORTED,
					Said.Kind.STORAGE_CANNOT_CREATE, name);
		}
		String id = resolver.create(folder.id(), name, isFolder);
		try {
			Document created = resolver.document(id);
			expectName(created, name);
			return created;
		} catch (IOException | RuntimeException e) {
			// Nobody else knows of it yet, so it goes, or is told.
			if (!deleteQuietly(id)) {
				throw new StoreProblem(Refusal.PARTIAL, Said.of(
						Said.Kind.NOT_REMOVED_SAYS, name, said(e, LOST)));
			}
			throw e;
		}
	}

	// A provider may store a name it cannot keep apart from an existing
	// one, or does not accept, under another name.
	private static void expectName(Document document, String name)
			throws StoreProblem {
		if (!StoreProblem.nfc(document.name()).equals(name)) {
			throw new StoreProblem(Refusal.FAILED, Said.Kind.STORED_AS,
					name, document.name());
		}
	}

	// What it was for stands either way.
	private boolean deleteQuietly(String id) {
		try {
			resolver.delete(id);
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static boolean has(int flags, int flag) {
		return (flags & flag) != 0;
	}

	private static String folderOf(ProjectPath path) {
		String text = path.toString();
		return text.substring(0, Math.max(0, text.lastIndexOf('/')));
	}

	private static Change refused(Exception e) {
		return refused(e, LOST);
	}
}
