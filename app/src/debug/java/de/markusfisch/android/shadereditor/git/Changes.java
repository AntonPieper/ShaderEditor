package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheBuilder;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.errors.ConfigInvalidException;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.NameConflictTreeWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.SystemReader;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What is changed in a repository against its last commit, and the commit
 * of it, without Android. Judged by the files alone, as a pull does: Git's
 * index is only a cache. For the queue of the projects.
 */
@RequiresApi(26)
final class Changes {
	enum Kind { CHANGED, NEW, DELETED, RENAMED }

	/**
	 * A file of the repository that is not as committed.
	 *
	 * @param from its path before, where it was renamed, or null
	 * @param id   what the folder has at path, or null where it is deleted
	 */
	record Change(String path, String from, Kind kind, ObjectId id,
			FileMode mode) {
	}

	/**
	 * @param unsaved those asked for that the folder has or had, in NFC;
	 *                an ignored one is not among them
	 * @param waiting the commits its remote does not have
	 * @param first   nothing is committed yet
	 * @param unpublished there are commits, and nothing went anywhere yet:
	 *                    there is no remote, or one not pushed to
	 */
	record Look(List<Change> files, Set<String> unsaved, int waiting,
			boolean first, boolean unpublished) {
	}

	record Author(String name, String mail) {
		boolean known() {
			return !name.isBlank() && !mail.isBlank();
		}
	}

	// What a file held when it was read, by its size and time.
	private record Seen(long length, Instant modified, ObjectId id) {
	}

	// In a repository's folder, the message of the next commit.
	private static final String DRAFT = "COMMIT_DRAFT";
	// The trees of the walk.
	private static final int HEAD = 0, DISK = 1, INDEX = 2;

	private Changes() {
	}

	/** The changes in folder; unsaved are paths in it, in NFC. */
	static Look look(File folder, Set<String> unsaved) throws Repo.Failure {
		try (Git git = repository(folder)) {
			Repository repository = git.getRepository();
			// The line under the path looks beside the queue.
			Merge.over(repository);
			ObjectId head = repository.resolve(Constants.HEAD);
			Set<String> here = new HashSet<>();
			return new Look(files(repository, head, unsaved, here,
					new HashMap<>(), Map.of(), null), here,
					waiting(repository, head), head == null,
					head != null && (repository.getRemoteNames().isEmpty() ||
							toBeJoined(repository)));
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	/**
	 * Commit chosen, of a {@link #look}, and nothing else. What is not as
	 * it was then any more is not committed: nothing is. The commit counts
	 * once the branch names it, which is one step and the last.
	 */
	static void commit(File folder, List<Change> chosen, String message,
			Author by) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = open(folder)) {
				Repository repository = git.getRepository();
				// Half the files are the other branch's.
				if (Branches.unfinished(folder)) {
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
				ObjectId head = repository.resolve(Constants.HEAD);
				Map<String, Change> wanted = new HashMap<>();
				for (Change change : chosen) {
					wanted.put(change.path(), change);
				}
				PersonIdent author = new PersonIdent(by.name(), by.mail());
				keepWhole(repository);
				Map<String, Seen> read = new HashMap<>();
				DirCache tree;
				ObjectId id;
				try (ObjectInserter into = repository.newObjectInserter();
						RevWalk commits = new RevWalk(repository)) {
					if (!new HashSet<>(files(repository, head, Set.of(),
							new HashSet<>(), read, wanted, into))
							.containsAll(chosen)) {
						throw new Repo.Failure(Repo.Problem.CHANGED, null);
					}
					tree = head != null
							? DirCache.read(commits.getObjectReader(),
									commits.parseTree(head))
							: DirCache.newInCore();
					DirCacheEditor editor = tree.editor();
					for (Change change : chosen) {
						edit(editor, change);
					}
					editor.finish();
					CommitBuilder commit = new CommitBuilder();
					commit.setTreeId(tree.writeTree(into));
					if (head != null) {
						commit.setParentId(head);
					}
					commit.setAuthor(author);
					commit.setCommitter(author);
					commit.setMessage(message.strip() + "\n");
					id = into.insert(commit);
					into.flush();
				}
				advance(repository, head, id, author, title(message));
				// Committed: what comes now only tidies up.
				new File(repository.getDirectory(), Repo.PULLING).delete();
				new File(repository.getDirectory(), DRAFT).delete();
				try {
					stamp(repository, tree, read);
				} catch (IOException | RuntimeException | OutOfMemoryError e) {
					// The next pull makes the index anew.
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	// Git's index is as the commit is, and knows the size and time of the
	// files as they were read, or each look would read them again.
	private static void stamp(Repository repository, DirCache tree,
			Map<String, Seen> read) throws IOException {
		DirCache index = repository.lockDirCache();
		try {
			DirCacheBuilder entries = index.builder();
			for (int i = 0; i < tree.getEntryCount(); ++i) {
				DirCacheEntry entry = tree.getEntry(i);
				Seen seen = read.get(entry.getPathString());
				if (seen != null && seen.id().equals(entry.getObjectId())) {
					entry.setLength(seen.length());
					entry.setLastModified(seen.modified());
				}
				entries.add(entry);
			}
			entries.commit();
		} finally {
			index.unlock();
		}
	}

	// Whether the branch here is the one a join is to push.
	private static boolean toBeJoined(Repository repository)
			throws IOException {
		List<String> joining = Repo.joining(repository.getDirectory());
		return joining != null && (joining.isEmpty() ||
				joining.get(0).equals(repository.getBranch()));
	}

	/** The first line of message. */
	static String title(String message) {
		return message.strip().split("\\R", 2)[0];
	}

	/** The repository in folder, where no merge is open. */
	static Git open(File folder) throws IOException, Repo.Failure {
		Git git = repository(folder);
		try {
			Merge.refuse(git.getRepository());
			return git;
		} catch (IOException | RuntimeException | Repo.Failure e) {
			git.close();
			throw e;
		}
	}

	/**
	 * What is written through repository from now on is on the disk before
	 * the branch names it, or an empty battery leaves a branch without its
	 * commit. Not saved, so nothing else is slower for it.
	 */
	static void keepWhole(Repository repository) {
		StoredConfig config = repository.getConfig();
		for (String files : List.of("fsyncObjectFiles", "fsyncRefFiles")) {
			config.setBoolean(ConfigConstants.CONFIG_CORE_SECTION, null, files,
					true);
		}
	}

	/** The repository in folder. */
	static Git repository(File folder) throws IOException, Repo.Failure {
		if (!new File(folder, Constants.DOT_GIT).isDirectory()) {
			throw new Repo.Failure(Repo.Problem.NO_REPOSITORY, null);
		}
		return Git.open(folder);
	}

	private static void edit(DirCacheEditor editor, Change change) {
		String gone = change.kind() == Kind.DELETED
				? change.path()
				: change.from();
		if (gone != null) {
			editor.add(new DirCacheEditor.DeletePath(gone));
		}
		if (change.id() != null) {
			editor.add(new DirCacheEditor.PathEdit(change.path()) {
				@Override
				public void apply(DirCacheEntry entry) {
					entry.setFileMode(change.mode());
					entry.setObjectId(change.id());
				}
			});
		}
	}

	static void advance(Repository repository, ObjectId head,
			ObjectId to, PersonIdent author, String title)
			throws IOException {
		RefUpdate update = repository.updateRef(Constants.HEAD);
		// Locks an ended process left: only a pull's merge and a commit
		// write these, both on the queue this runs on.
		for (String name : List.of(Constants.HEAD,
				update.getRef().getLeaf().getName())) {
			new File(repository.getDirectory(), name + ".lock").delete();
		}
		new File(repository.getDirectory(), "index.lock").delete();
		update.setNewObjectId(to);
		update.setExpectedOldObjectId(head != null
				? head
				: ObjectId.zeroId());
		update.setRefLogIdent(author);
		update.setRefLogMessage("commit: " + title, false);
		RefUpdate.Result result = update.update();
		if (result != RefUpdate.Result.NEW &&
				result != RefUpdate.Result.FAST_FORWARD) {
			throw new IOException("cannot write " + update.getName() + ": " +
					result);
		}
	}

	// The files that are not as in head; read gets what each held. Those of
	// wanted go into into, as
	// they are read here, so that no other content is committed than was
	// looked at.
	private static List<Change> files(Repository repository, ObjectId head,
			Set<String> unsaved, Set<String> here,
			Map<String, Seen> read, Map<String, Change> wanted,
			ObjectInserter into) throws IOException, Repo.Failure {
		List<Change> files = new ArrayList<>();
		Map<ObjectId, List<Change>> deleted = new HashMap<>();
		try (NameConflictTreeWalk walk = new NameConflictTreeWalk(repository);
				RevWalk commits = new RevWalk(repository)) {
			// As git add reads them, so that line endings are no change.
			walk.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
			if (head != null) {
				walk.addTree(commits.parseTree(head));
			} else {
				walk.addTree(new EmptyTreeIterator());
			}
			FileTreeIterator folder = new FileTreeIterator(repository);
			walk.addTree(folder);
			walk.addTree(new DirCacheIterator(index(repository)));
			folder.setDirCacheIterator(walk, INDEX);
			while (walk.next()) {
				FileMode was = walk.getFileMode(HEAD);
				FileMode is = walk.getFileMode(DISK);
				FileTreeIterator disk = walk.getTree(DISK,
						FileTreeIterator.class);
				// Another repository in this one is its own matter, and what
				// is ignored nobody's, unless it is committed already.
				if (was == FileMode.GITLINK || is == FileMode.GITLINK ||
						was == FileMode.MISSING && disk != null &&
								(disk.isEntryIgnored() ||
										isLeftover(walk.getNameString()))) {
					continue;
				}
				String path = walk.getPathString();
				boolean wasFile = isFile(was);
				if (wasFile || isFile(is)) {
					String name = Normalizer.normalize(path,
							Normalizer.Form.NFC);
					if (unsaved.contains(name)) {
						here.add(name);
					}
				}
				if (isFile(is)) {
					ObjectId id = walk.getObjectId(DISK);
					read.put(path, new Seen(disk.getEntryLength(),
							disk.getEntryLastModifiedInstant(), id));
					if (!wasFile || (was == FileMode.SYMLINK) !=
							(is == FileMode.SYMLINK) ||
							!id.equals(walk.getObjectId(HEAD))) {
						files.add(new Change(path, null,
								wasFile ? Kind.CHANGED : Kind.NEW, id,
								// The phone knows no executable files.
								is == FileMode.SYMLINK ? is
										: was == FileMode.EXECUTABLE_FILE ? was
										: FileMode.REGULAR_FILE));
						Change change = wanted.get(path);
						if (change != null && id.equals(change.id())) {
							insert(disk, id, into);
						}
					}
				} else if (wasFile) {
					Change change = new Change(path, null, Kind.DELETED, null,
							was);
					files.add(change);
					deleted.computeIfAbsent(walk.getObjectId(HEAD),
							of -> new ArrayList<>()).add(change);
				}
				if (walk.isSubtree()) {
					walk.enterSubtree();
				}
			}
		}
		return renamed(files, deleted);
	}

	// A file deleted and a new one with the same content are one renamed.
	private static List<Change> renamed(List<Change> files,
			Map<ObjectId, List<Change>> deleted) {
		Set<Change> gone = new HashSet<>();
		List<Change> found = new ArrayList<>();
		for (Change file : files) {
			List<Change> same = file.kind() == Kind.NEW
					? deleted.get(file.id())
					: null;
			if (same != null && !same.isEmpty()) {
				Change old = same.remove(0);
				gone.add(old);
				found.add(new Change(file.path(), old.path(), Kind.RENAMED,
						file.id(), file.mode() == FileMode.SYMLINK
								? file.mode()
								: old.mode()));
			} else {
				found.add(file);
			}
		}
		found.removeAll(gone);
		return found;
	}

	private static boolean isFile(FileMode mode) {
		return mode != FileMode.MISSING && mode != FileMode.TREE;
	}

	// What a save of this app cut short left behind, and what was deleted
	// but can still be had back.
	private static boolean isLeftover(String name) {
		return name.startsWith(".shadereditor-") && name.endsWith(".tmp") ||
				name.startsWith(".shadereditor-deleted-");
	}

	/**
	 * Git's index of repository, for a walk over its folder: without what
	 * it has below a file. That is deleted, and JGit 5.13 fails over it
	 * where Git converts line endings.
	 */
	static DirCache index(Repository repository) {
		DirCache index;
		try {
			index = repository.readDirCache();
		} catch (IOException e) {
			// Damaged, or a newer Git's: only everything is read.
			return DirCache.newInCore();
		}
		DirCacheBuilder kept = index.builder();
		// By a folder's path, whether nothing in its place is a file.
		Map<String, Boolean> folders = new HashMap<>();
		for (int i = 0; i < index.getEntryCount(); ++i) {
			DirCacheEntry entry = index.getEntry(i);
			if (isFree(repository.getWorkTree(), entry.getPathString(),
					folders)) {
				kept.add(entry);
			}
		}
		kept.finish();
		return index;
	}

	// Whether no file stands where path needs a folder.
	private static boolean isFree(File root, String path,
			Map<String, Boolean> folders) {
		int end = path.lastIndexOf('/');
		if (end < 0) {
			return true;
		}
		String folder = path.substring(0, end);
		Boolean free = folders.get(folder);
		if (free == null) {
			Path there = new File(root, folder).toPath();
			free = isFree(root, folder, folders) &&
					(Files.isDirectory(there, LinkOption.NOFOLLOW_LINKS) ||
							Files.notExists(there, LinkOption.NOFOLLOW_LINKS));
			folders.put(folder, free);
		}
		return free;
	}

	static void insert(FileTreeIterator disk, ObjectId id,
			ObjectInserter into) throws IOException, Repo.Failure {
		try (InputStream in = disk.openEntryStream()) {
			if (!into.insert(Constants.OBJ_BLOB, disk.getEntryContentLength(),
					in).equals(id)) {
				throw new Repo.Failure(Repo.Problem.CHANGED, null);
			}
		}
	}

	// The commits of head that no branch of a remote has.
	static int waiting(Repository repository, ObjectId head)
			throws IOException {
		return unpushed(repository, head).size();
	}

	/** Those commits; none without a remote. */
	static Set<ObjectId> unpushed(Repository repository, ObjectId head)
			throws IOException {
		Set<ObjectId> unpushed = new HashSet<>();
		if (head == null || repository.getRemoteNames().isEmpty()) {
			return unpushed;
		}
		try (RevWalk walk = new RevWalk(repository)) {
			walk.markStart(walk.parseCommit(head));
			for (Ref ref : repository.getRefDatabase().getRefsByPrefix(
					Constants.R_REMOTES)) {
				if (ref.getObjectId() != null) {
					walk.markUninteresting(walk.parseCommit(
							ref.getObjectId()));
				}
			}
			for (RevCommit commit; (commit = walk.next()) != null; ) {
				unpushed.add(commit.copy());
			}
		}
		return unpushed;
	}

	/** Who commits, as Git's own config of this app says; "" if unknown. */
	static Author author() throws Repo.Failure {
		try {
			StoredConfig config = SystemReader.getInstance().getUserConfig();
			String name = config.getString(ConfigConstants
					.CONFIG_USER_SECTION, null, ConfigConstants.CONFIG_KEY_NAME);
			String mail = config.getString(ConfigConstants
					.CONFIG_USER_SECTION, null, ConfigConstants.CONFIG_KEY_EMAIL);
			return new Author(name != null ? name : "",
					mail != null ? mail : "");
		} catch (IOException | ConfigInvalidException e) {
			throw Repo.local(e);
		}
	}

	/** Keep who commits, for every repository. */
	static void keep(Author author) throws Repo.Failure {
		try {
			StoredConfig config = SystemReader.getInstance().getUserConfig();
			// The lock of an ended process: only this writes there, on the
			// queue.
			if (config instanceof FileBasedConfig file) {
				new File(file.getFile().getPath() + ".lock").delete();
			}
			config.setString(ConfigConstants.CONFIG_USER_SECTION, null,
					ConfigConstants.CONFIG_KEY_NAME, author.name());
			config.setString(ConfigConstants.CONFIG_USER_SECTION, null,
					ConfigConstants.CONFIG_KEY_EMAIL, author.mail());
			config.save();
		} catch (IOException | ConfigInvalidException e) {
			throw Repo.local(e);
		}
	}

	/** The message begun for the next commit in folder. */
	static String draft(File folder) {
		try {
			return new String(Files.readAllBytes(draftOf(folder).toPath()),
					StandardCharsets.UTF_8);
		} catch (IOException e) {
			return "";
		}
	}

	/** Keep message until it is committed; it moves with its folder. */
	static void keepDraft(File folder, String message) {
		try {
			Files.write(draftOf(folder).toPath(),
					message.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			// The sheet has it still; the folder may be gone.
		}
	}

	private static File draftOf(File folder) {
		return new File(new File(folder, Constants.DOT_GIT), DRAFT);
	}
}
