package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheCheckout;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.PathFilter;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.Set;

/**
 * A file as it is beside its last commit, taking its changes back, and
 * taking that back. What is taken is kept on the disk until it is back or
 * the message that offers it is gone, so also a process that was ended has
 * it. Only that file is written. For the queue of the projects.
 */
@RequiresApi(26)
final class Discard {
	/**
	 * A changed file as it is shown.
	 *
	 * @param title   the first line of the last commit, or null without one
	 * @param head    that commit, or null
	 * @param on      what the folder holds, as {@link #id} says it, or null
	 *                where there is no file
	 * @param before  null where the commit has none or it is too large
	 * @param after   as Git would add it, with the line ends it commits
	 * @param link    a symbolic link: no lines, and nothing is taken back
	 * @param may     whether its changes can be taken back
	 */
	record Shown(@NonNull Changes.Change change, @Nullable String title,
			@Nullable ObjectId head, @Nullable ObjectId on,
			@Nullable byte[] before, @Nullable byte[] after,
			boolean tooLarge, boolean link, boolean may) {
	}

	/**
	 * What was taken back, as kept in a folder of the app.
	 *
	 * @param repository the folder in the library
	 * @param from       the file before a rename, or null
	 * @param kind       the change taken back
	 */
	record Kept(String repository, String path, @Nullable String from,
			Changes.Kind kind) {
	}

	private static final String META = "meta";
	private static final String CONTENT = "content";
	// What the discard left at the path and at the one before a rename.
	private static final String LEFT = "left";
	// The folder of the record before, beside the store, until the one that
	// takes its place has done something.
	private static final String BEFORE = ".before";
	// Names what isLeftover leaves out of the changes.
	private static final String TEMPORARY = ".shadereditor-";

	private Discard() {
	}

	// The change at its path is looked for anew: since it was listed it may
	// have been committed, written again or deleted.
	static Shown read(File folder, Changes.Change listed)
			throws Repo.Failure {
		Changes.Change change = now(folder, listed.path());
		try (Git git = Changes.open(folder)) {
			Repository repository = git.getRepository();
			ObjectId head = repository.resolve(Constants.HEAD);
			String title = null;
			if (head != null) {
				try (RevWalk walk = new RevWalk(repository)) {
					title = Changes.title(walk.parseCommit(head)
							.getFullMessage());
				}
			}
			File file = new File(folder, change.path());
			boolean link = change.mode() == FileMode.SYMLINK ||
					Files.isSymbolicLink(file.toPath());
			boolean large = false;
			byte[] before = null;
			byte[] after = null;
			String old = change.from() != null ? change.from() : change.path();
			if (!link) {
				try (ObjectReader reader = repository.newObjectReader();
						RevWalk walk = new RevWalk(repository)) {
					ObjectId blob = head != null &&
							change.kind() != Changes.Kind.NEW
							? blob(reader, walk.parseCommit(head), old)
							: null;
					if (blob != null) {
						ObjectLoader loader = reader.open(blob);
						if (loader.getSize() > FileDiff.LIMIT) {
							large = true;
						} else {
							before = loader.getCachedBytes(FileDiff.LIMIT);
						}
					}
				}
				if (change.kind() != Changes.Kind.DELETED) {
					if (file.length() > FileDiff.LIMIT) {
						large = true;
					} else {
						after = added(repository, head, change.path());
					}
				}
			}
			return new Shown(change, title, head, id(file), before, after,
					large, link, head != null && !link &&
					free(folder, change) && !unmerged(repository, change));
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	/**
	 * Take the changes of shown back: the file is as the last commit has it
	 * after that. Where it, or the commit, is not what was shown any more,
	 * nothing is done.
	 */
	static Kept discard(File library, String repositoryPath, Shown shown,
			File store) throws Repo.Failure {
		File folder = new File(library, repositoryPath);
		Changes.Change change = shown.change();
		if (!change.equals(now(folder, change.path()))) {
			throw new Repo.Failure(Repo.Problem.CHANGED, null);
		}
		try (Git git = Changes.open(folder)) {
			Repository repository = git.getRepository();
			File file = new File(folder, change.path());
			ObjectId head = repository.resolve(Constants.HEAD);
			if (head == null || !head.equals(shown.head()) ||
					!Objects.equals(id(file), shown.on()) ||
					change.from() != null && exists(new File(folder,
							change.from())) ||
					!free(folder, change) || unmerged(repository, change)) {
				throw new Repo.Failure(Repo.Problem.CHANGED, null);
			}
			Kept kept = new Kept(repositoryPath, change.path(), change.from(),
					change.kind());
			// The record before stays where this one does nothing.
			settle(library, store);
			aside(store);
			// Until then the file is as it is, whoever writes it.
			boolean touched = false;
			try {
				keep(store, kept, shown.on() != null ? file : null);
				// What is kept is what was shown, and still there.
				if (shown.on() != null && (!shown.on().equals(
						id(new File(store, CONTENT))) ||
						!shown.on().equals(id(file)))) {
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
				touched = true;
				switch (change.kind()) {
					case CHANGED, DELETED -> checkout(repository, head,
							change.path());
					case NEW -> Files.delete(file.toPath());
					case RENAMED -> {
						checkout(repository, head, change.from());
						Files.delete(file.toPath());
					}
				}
				try {
					write((name(id(file)) + "\0" + (change.from() != null
							? name(id(new File(folder, change.from())))
							: "")).getBytes(StandardCharsets.UTF_8),
							new File(store, LEFT));
				} catch (IOException e) {
					// The changes are taken back all the same; Undo goes
					// by the list of changes then.
				}
			} finally {
				// Also a checkout may write what was there, as of a file
				// that stays listed; done in part, this record is what
				// brings the file back.
				if (!touched || Objects.equals(id(file), shown.on()) &&
						(change.from() == null || !exists(new File(folder,
								change.from())))) {
					back(store);
				} else {
					drop(before(store));
				}
			}
			return kept;
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	private static Changes.Change now(File folder, String path)
			throws Repo.Failure {
		for (Changes.Change change : Changes.look(folder, Set.of()).files()) {
			if (change.path().equals(path)) {
				return change;
			}
		}
		throw new Repo.Failure(Repo.Problem.CHANGED, null);
	}

	/** What is kept in store, or null. */
	@Nullable
	static Kept kept(File store) {
		recover(store);
		try {
			String[] lines = new String(Files.readAllBytes(
					new File(store, META).toPath()), StandardCharsets.UTF_8)
					.split("\0", -1);
			return lines.length < 4 ? null : new Kept(lines[0], lines[1],
					lines[2].isEmpty() ? null : lines[2],
					Changes.Kind.valueOf(lines[3]));
		} catch (IOException | IllegalArgumentException e) {
			return null;
		}
	}

	/** Whether the folder holds what was taken back again, or still. */
	static boolean isBack(File library, Kept kept, File store)
			throws Repo.Failure {
		File file = new File(new File(library, kept.repository()),
				kept.path());
		try {
			ObjectId was = id(new File(store, CONTENT));
			return Objects.equals(id(file), was) && (kept.from() == null ||
					!exists(new File(new File(library, kept.repository()),
							kept.from())));
		} catch (IOException e) {
			throw Repo.local(e);
		}
	}

	/**
	 * Put what was taken back where it was, and forget it. Where the file
	 * is not as the last commit has it, it was changed meanwhile: nothing is
	 * done, and it stays kept.
	 */
	static void undo(File library, Kept kept, File store)
			throws Repo.Failure {
		File folder = new File(library, kept.repository());
		settle(library, store);
		// Forgotten meanwhile: without it, no content would read as deleted.
		if (!kept.equals(kept(store))) {
			throw new Repo.Failure(Repo.Problem.CHANGED, null);
		}
		if (isBack(library, kept, store)) {
			forget(store);
			return;
		}
		if (!isAsLeft(folder, kept, store)) {
			// As the last commit has it: not among the changes.
			for (Changes.Change change : Changes.look(folder, Set.of())
					.files()) {
				if (change.path().equals(kept.path()) ||
						change.path().equals(kept.from()) ||
						change.from() != null &&
								(change.from().equals(kept.path()) ||
										change.from().equals(kept.from()))) {
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
			}
		}
		File file = new File(folder, kept.path());
		File content = new File(store, CONTENT);
		try (Git git = Changes.open(folder)) {
			// An ignored file is in no list of changes.
			ObjectId head = git.getRepository().resolve(Constants.HEAD);
			if (kept.kind() == Changes.Kind.NEW && exists(file) ||
					file.isDirectory()) {
				throw new Repo.Failure(Repo.Problem.CHANGED, null);
			}
			if (content.exists()) {
				write(content, file);
			} else {
				Files.deleteIfExists(file.toPath());
			}
			if (kept.from() != null && head != null) {
				Files.deleteIfExists(new File(folder, kept.from()).toPath());
			}
			forget(store);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// Whether the folder holds what the discard left, which Git may list
	// as changed all the same, as a file committed with other line ends.
	private static boolean isAsLeft(File folder, Kept kept, File store)
			throws Repo.Failure {
		try {
			String[] left = new String(Files.readAllBytes(
					new File(store, LEFT).toPath()), StandardCharsets.UTF_8)
					.split("\0", -1);
			return left.length == 2 &&
					left[0].equals(name(id(new File(folder, kept.path())))) &&
					(kept.from() == null || left[1].equals(
							name(id(new File(folder, kept.from())))));
		} catch (NoSuchFileException e) {
			// Ended before it was written.
			return false;
		} catch (IOException e) {
			throw Repo.local(e);
		}
	}

	private static String name(@Nullable ObjectId id) {
		return id != null ? id.name() : "";
	}

	static void forget(File store) {
		new File(store, META).delete();
		new File(store, CONTENT).delete();
		new File(store, LEFT).delete();
	}

	private static File before(File store) {
		return new File(store.getPath() + BEFORE);
	}

	// The folder as a whole, so that a process ended at any time leaves one
	// record or the other.
	static void aside(File store) {
		recover(store);
		drop(before(store));
		if (new File(store, META).exists()) {
			store.renameTo(before(store));
		} else {
			drop(store);
		}
	}

	private static void back(File store) {
		drop(store);
		before(store).renameTo(store);
	}

	// Ended before the new record was whole: the file was not touched yet.
	private static void recover(File store) {
		if (!new File(store, META).exists() &&
				new File(before(store), META).exists()) {
			back(store);
		}
	}

	/**
	 * Keep one of two whole records, as a process ended beside the change
	 * leaves them: the one before where the newer one took nothing.
	 */
	static void settle(File library, File store) {
		Kept newer = kept(store);
		if (newer == null || !new File(before(store), META).exists()) {
			return;
		}
		try {
			if (isBack(library, newer, store)) {
				back(store);
			} else {
				drop(before(store));
			}
		} catch (Repo.Failure e) {
			// Unknown, so both stay.
		}
	}

	// What says there is a record goes first.
	private static void drop(File store) {
		forget(store);
		File[] rest = store.listFiles();
		if (rest != null) {
			for (File file : rest) {
				file.delete();
			}
		}
		store.delete();
	}

	// The content first, and what says it is there last.
	private static void keep(File store, Kept kept, @Nullable File file)
			throws IOException {
		store.mkdirs();
		if (file != null) {
			Files.copy(file.toPath(), new File(store, CONTENT).toPath(),
					StandardCopyOption.REPLACE_EXISTING);
		}
		// Apart by what no path holds; a name may hold a line break.
		write((kept.repository() + "\0" + kept.path() + "\0" +
				(kept.from() != null ? kept.from() : "") + "\0" +
				kept.kind().name()).getBytes(StandardCharsets.UTF_8),
				new File(store, META));
	}

	private static void write(File from, File to) throws IOException {
		File temporary = temporary(to);
		try {
			Files.copy(from.toPath(), temporary.toPath(),
					StandardCopyOption.REPLACE_EXISTING);
			move(temporary, to);
		} finally {
			temporary.delete();
		}
	}

	private static void write(byte[] bytes, File to) throws IOException {
		File temporary = temporary(to);
		try {
			Files.write(temporary.toPath(), bytes);
			move(temporary, to);
		} finally {
			temporary.delete();
		}
	}

	private static File temporary(File to) throws IOException {
		File folder = to.getParentFile();
		folder.mkdirs();
		return File.createTempFile(TEMPORARY, ".tmp", folder);
	}

	private static void move(File from, File to) throws IOException {
		Files.move(from.toPath(), to.toPath(),
				StandardCopyOption.ATOMIC_MOVE);
	}

	// What the folder holds at file, as Git would name its bytes.
	@Nullable
	static ObjectId id(File file) throws IOException {
		if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
			return null;
		}
		try (ObjectInserter.Formatter format = new ObjectInserter.Formatter();
				InputStream in = Files.newInputStream(file.toPath())) {
			return format.idFor(Constants.OBJ_BLOB, file.length(), in);
		} catch (NoSuchFileException e) {
			return null;
		}
	}

	private static boolean exists(File file) {
		return Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS);
	}

	// Whether writing there takes nothing else: no folder stands where the
	// file does, nor a file where one of its folders does.
	private static boolean free(File folder, Changes.Change change) {
		for (String path : new String[]{change.path(), change.from()}) {
			if (path == null) {
				continue;
			}
			File file = new File(folder, path);
			if (file.isDirectory()) {
				return false;
			}
			for (File parent = file.getParentFile(); !parent.equals(folder);
					parent = parent.getParentFile()) {
				if (exists(parent) && !Files.isDirectory(parent.toPath(),
						LinkOption.NOFOLLOW_LINKS)) {
					return false;
				}
			}
		}
		return true;
	}

	// Left of a merge made elsewhere: both sides would go.
	private static boolean unmerged(Repository repository,
			Changes.Change change) throws IOException {
		DirCache index;
		try {
			index = repository.readDirCache();
		} catch (IOException e) {
			// Unknown, so nothing is taken.
			return true;
		}
		for (int i = 0; i < index.getEntryCount(); ++i) {
			DirCacheEntry entry = index.getEntry(i);
			if (entry.getStage() != DirCacheEntry.STAGE_0 &&
					(entry.getPathString().equals(change.path()) ||
							entry.getPathString().equals(change.from()))) {
				return true;
			}
		}
		return false;
	}

	@Nullable
	static ObjectId blob(ObjectReader reader, RevCommit commit, String path)
			throws IOException {
		try (TreeWalk walk = TreeWalk.forPath(reader, path,
				commit.getTree())) {
			return walk != null && walk.getFileMode(0) != FileMode.TREE &&
					walk.getFileMode(0) != FileMode.GITLINK
					? walk.getObjectId(0)
					: null;
		}
	}

	// The file as git add would read it.
	private static byte[] added(Repository repository,
			@Nullable ObjectId head, String path) throws IOException {
		try (TreeWalk walk = new TreeWalk(repository)) {
			walk.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
			FileTreeIterator disk = new FileTreeIterator(repository);
			walk.addTree(disk);
			walk.addTree(new DirCacheIterator(Changes.index(repository)));
			disk.setDirCacheIterator(walk, 1);
			walk.setFilter(PathFilter.create(path));
			while (walk.next()) {
				if (walk.isSubtree()) {
					walk.enterSubtree();
				} else if (walk.getPathString().equals(path)) {
					ByteArrayOutputStream bytes = new ByteArrayOutputStream();
					byte[] buffer = new byte[8192];
					try (InputStream in = walk.getTree(0,
							FileTreeIterator.class).openEntryStream()) {
						for (int read; (read = in.read(buffer)) > 0; ) {
							bytes.write(buffer, 0, read);
						}
					}
					return bytes.toByteArray();
				}
			}
			throw new NoSuchFileException(path);
		}
	}

	// The file as the commit has it, written as a clone writes it.
	private static void checkout(Repository repository, ObjectId head,
			String path) throws IOException, Repo.Failure {
		try (ObjectReader reader = repository.newObjectReader();
				RevWalk commits = new RevWalk(repository);
				TreeWalk walk = new TreeWalk(repository, reader)) {
			// Of the repository, so it knows the attributes.
			walk.setOperationType(TreeWalk.OperationType.CHECKOUT_OP);
			walk.addTree(commits.parseCommit(head).getTree());
			walk.setFilter(PathFilter.create(path));
			walk.setRecursive(true);
			if (!walk.next() || !walk.getPathString().equals(path)) {
				throw new Repo.Failure(Repo.Problem.CHANGED, null);
			}
			DirCacheEntry entry = new DirCacheEntry(path);
			entry.setFileMode(walk.getFileMode(0));
			entry.setObjectId(walk.getObjectId(0));
			new File(repository.getWorkTree(), path).getParentFile().mkdirs();
			DirCacheCheckout.checkoutEntry(repository, entry, reader, false,
					new DirCacheCheckout.CheckoutMetadata(
							walk.getEolStreamType(
									TreeWalk.OperationType.CHECKOUT_OP),
							walk.getFilterCommand(
									Constants.ATTR_FILTER_TYPE_SMUDGE)));
		}
	}
}
