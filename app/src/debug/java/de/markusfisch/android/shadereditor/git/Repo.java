package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.dircache.InvalidPathException;
import org.eclipse.jgit.errors.CorruptObjectException;
import org.eclipse.jgit.errors.DirCacheNameConflictException;
import org.eclipse.jgit.errors.NoRemoteRepositoryException;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.TrackingRefUpdate;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.net.ssl.SSLException;

/**
 * Clone and pull over JGit, without Android. Network calls block; what
 * changes a folder somebody sees ({@link #place}, {@link #merge}) is for
 * the queue of the projects.
 */
@RequiresApi(26)
public final class Repo {
	public enum Step { CONNECTING, RECEIVING, RESOLVING, CHECKING_OUT }

	public enum Problem {
		NO_REPOSITORY, UNREACHABLE, BROKEN, NO_STORAGE, CANCELLED, OTHER
	}

	/** Told what runs, from the thread it runs on; asked whether to stop. */
	public interface Progress {
		void step(Step step, int done, int total);

		boolean cancelled();
	}

	public static final class Failure extends Exception {
		public final Problem problem;

		Failure(Problem problem, Throwable cause) {
			super(reason(cause), cause);
			this.problem = problem;
		}
	}

	/** What a pull did. Nothing was touched where changed is not empty. */
	public record Pulled(int files, List<String> changed) {
	}

	/** Where clones are made, hidden, until they are whole. */
	static final String STAGING = ".cloning";
	// In a repository's folder, the commit a pull has yet to reach.
	private static final String PULLING = "PULLING";
	// By a repository's folder, held while it is fetched into.
	private static final Map<File, Object> FETCHING = new ConcurrentHashMap<>();

	private static final int TIMEOUT_SECONDS = 30;
	// The clones of this process, which are not left over.
	private static final Set<File> CLONING =
			Collections.synchronizedSet(new HashSet<>());

	private Repo() {
	}

	/**
	 * A folder to clone into in library, hidden until {@link #place}; what
	 * an ended process left is cleared first.
	 */
	public static File stage(File library) throws Failure {
		File staging = new File(library, STAGING);
		File[] left = staging.listFiles();
		for (File file : left != null ? left : new File[0]) {
			if (!CLONING.contains(file)) {
				delete(file);
			}
		}
		try {
			staging.mkdirs();
			File into = Files.createTempDirectory(staging.toPath(), "c")
					.toFile();
			CLONING.add(into);
			return into;
		} catch (IOException e) {
			throw new Failure(full(e) ? Problem.NO_STORAGE : Problem.OTHER, e);
		}
	}

	/** Remove what was staged. */
	public static void discard(File staged) {
		delete(staged);
		CLONING.remove(staged);
		staged.getParentFile().delete();
	}

	/** Give what was staged its name; false when the name is taken. */
	public static boolean place(File staged, File folder) throws IOException {
		if (folder.exists()) {
			return false;
		}
		Files.move(staged.toPath(), folder.toPath(),
				StandardCopyOption.ATOMIC_MOVE);
		CLONING.remove(staged);
		staged.getParentFile().delete();
		return true;
	}

	/** Clone url into the empty folder into; a failure leaves it to discard. */
	public static void clone(String url, File into, Progress progress)
			throws Failure {
		Monitor monitor = new Monitor(progress);
		progress.step(Step.CONNECTING, 0, 0);
		try (Git git = Git.cloneRepository().setURI(url).setDirectory(into)
				.setProgressMonitor(monitor).setTimeout(TIMEOUT_SECONDS)
				.call()) {
			// The checkout does not stop by itself.
			if (progress.cancelled()) {
				throw new Failure(Problem.CANCELLED, null);
			}
		} catch (GitAPIException | RuntimeException | OutOfMemoryError e) {
			// Out of memory: an object larger than this device can hold.
			throw failure(e, monitor);
		}
	}

	/** Fetch what the remote of the repository at folder has. */
	public static void fetch(File folder, Progress progress) throws Failure {
		Monitor monitor = new Monitor(progress);
		// A cancelled Pull's fetch may still run: after it, never beside.
		synchronized (FETCHING.computeIfAbsent(folder, f -> new Object())) {
			try (Git git = Git.open(folder)) {
				unlock(git.getRepository().getDirectory(), false);
				for (TrackingRefUpdate update : git.fetch()
						.setRemoveDeletedRefs(true)
						.setProgressMonitor(monitor)
						.setTimeout(TIMEOUT_SECONDS).call()
						.getTrackingRefUpdates()) {
					switch (update.getResult()) {
						case NEW, FAST_FORWARD, FORCED, NO_CHANGE, RENAMED -> {
						}
						default -> throw new Failure(Problem.OTHER,
								new IOException("cannot write " +
										update.getLocalName()));
					}
				}
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw failure(e, monitor);
			}
		}
	}

	// The locks an ended process left. Nobody else writes here, and no
	// fetch or merge of this one runs: a merge is not cancelled, so no Pull
	// comes after it before it ends.
	private static void unlock(File folder, boolean refs) {
		File[] files = folder.listFiles();
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().endsWith(".lock")) {
				file.delete();
			} else if (refs || file.getName().equals("refs")) {
				unlock(file, true);
			}
		}
	}

	/**
	 * Fast-forward to what was fetched; where a file that it changes is
	 * changed here, nothing is touched and the files are named. A pull that
	 * was cut short, at whatever moment, is finished first.
	 */
	public static Pulled merge(File folder) throws Failure {
		try (Git git = Git.open(folder)) {
			Repository repository = git.getRepository();
			ObjectId head = repository.resolve(Constants.HEAD);
			ObjectId cut = pulling(repository);
			List<String> changed = cut != null
					? advance(git, cut)
					: List.of();
			if (changed.isEmpty()) {
				Ref upstream = upstream(repository,
						repository.resolve(Constants.HEAD));
				if (upstream != null) {
					changed = advance(git, upstream.getObjectId());
				} else if (head != null) {
					throw new IOException(
							"the branch is not on the server any more");
				}
			}
			ObjectId now = repository.resolve(Constants.HEAD);
			return new Pulled(!changed.isEmpty() || Objects.equals(head, now)
					? 0
					: changed(repository, head, now), changed);
		} catch (IOException | GitAPIException | RuntimeException |
				OutOfMemoryError e) {
			throw new Failure(full(e) ? Problem.NO_STORAGE : Problem.OTHER, e);
		}
	}

	// The commit whose files a pull was writing when it was cut short.
	private static ObjectId pulling(Repository repository) throws IOException {
		File file = new File(repository.getDirectory(), PULLING);
		if (!file.isFile()) {
			return null;
		}
		String id = new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.US_ASCII);
		return ObjectId.isId(id) &&
				repository.getObjectDatabase().has(ObjectId.fromString(id))
				? ObjectId.fromString(id)
				: null;
	}

	// Fast-forward to target; the files in the way, then nothing is touched.
	private static List<String> advance(Git git, ObjectId target)
			throws IOException, GitAPIException {
		Repository repository = git.getRepository();
		File marker = new File(repository.getDirectory(), PULLING);
		ObjectId head = repository.resolve(Constants.HEAD);
		Map<String, DiffEntry> changes = new HashMap<>();
		try (RevWalk walk = new RevWalk(repository);
				DiffFormatter diff = new DiffFormatter(
						DisabledOutputStream.INSTANCE)) {
			RevCommit to = walk.parseCommit(target);
			RevCommit from = head != null ? walk.parseCommit(head) : null;
			if (from != null) {
				if (walk.isMergedInto(to, from)) {
					marker.delete();
					return List.of();
				}
				if (!walk.isMergedInto(from, to)) {
					throw new IOException(
							"the history there is another one now");
				}
			}
			diff.setRepository(repository);
			for (DiffEntry change : diff.scan(
					from != null ? from.getTree() : null, to.getTree())) {
				changes.put(change.getChangeType() == DiffEntry.ChangeType.DELETE
						? change.getOldPath()
						: change.getNewPath(), change);
			}
		}
		Map<String, DiffEntry> done = new HashMap<>();
		List<String> inTheWay = inTheWay(repository, changes, done);
		if (!inTheWay.isEmpty()) {
			return sorted(inTheWay);
		}
		// What is as the pull would leave it is nobody's own change: a pull
		// cut short wrote it, or one did here what was done there.
		stage(repository, done);
		boolean cut = target.equals(pulling(repository));
		Files.write(marker.toPath(),
				target.name().getBytes(StandardCharsets.US_ASCII));
		List<String> changed;
		try {
			MergeResult result = git.merge().include(target)
					.setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
					.call();
			MergeResult.MergeStatus status = result.getMergeStatus();
			if (status == MergeResult.MergeStatus.CHECKOUT_CONFLICT) {
				changed = sorted(result.getCheckoutConflicts());
			} else if (status == MergeResult.MergeStatus.FAST_FORWARD) {
				changed = List.of();
			} else {
				throw new IOException("merge: " + status);
			}
		} catch (CheckoutConflictException e) {
			changed = sorted(e.getConflictingPaths());
		}
		// A pull refused before it wrote anything is not one to finish.
		if (changed.isEmpty() || !cut) {
			marker.delete();
		}
		return changed;
	}

	// The files changed here that the pull would change, and what stands where
	// it writes and Git does not track, ignored or not, which Git would
	// partly write over. Into done go those the folder has as the pull would
	// leave them.
	private static List<String> inTheWay(Repository repository,
			Map<String, DiffEntry> changes, Map<String, DiffEntry> done)
			throws IOException {
		Set<String> written = new HashSet<>();
		Set<String> folders = new HashSet<>();
		changes.forEach((path, change) -> {
			if (change.getChangeType() == DiffEntry.ChangeType.DELETE) {
				// Gone from the folder too, unless the walk finds it.
				done.put(path, change);
				return;
			}
			written.add(path);
			for (String at = parent(path); !at.isEmpty(); at = parent(at)) {
				folders.add(at);
			}
		});
		List<String> inTheWay = new ArrayList<>();
		try (TreeWalk walk = new TreeWalk(repository)) {
			// As git add reads them, so that line endings are no change.
			walk.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
			walk.addTree(new DirCacheIterator(repository.readDirCache()));
			FileTreeIterator disk = new FileTreeIterator(repository);
			walk.addTree(disk);
			disk.setDirCacheIterator(walk, 0);
			walk.setRecursive(true);
			while (walk.next()) {
				if (walk.getFileMode(1) == FileMode.MISSING) {
					continue;
				}
				String path = walk.getPathString();
				boolean tracked = walk.getFileMode(0) != FileMode.MISSING;
				DiffEntry change = changes.get(path);
				if (change != null &&
						change.getChangeType() != DiffEntry.ChangeType.DELETE &&
						walk.getObjectId(1).equals(
								change.getNewId().toObjectId()) &&
						(walk.getFileMode(1) == FileMode.SYMLINK) ==
								(change.getNewMode() == FileMode.SYMLINK)) {
					done.put(path, change);
					continue;
				}
				done.remove(path);
				boolean stands = false;
				if (!tracked) {
					stands = folders.contains(path);
					for (String at = path; !at.isEmpty(); at = parent(at)) {
						stands |= written.contains(at);
					}
				}
				if (stands || tracked && change != null &&
						!walk.getObjectId(1).equals(walk.getObjectId(0))) {
					inTheWay.add(path);
				}
			}
		}
		return inTheWay;
	}

	private static String parent(String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	// Into the index, as git add and git rm --cached would.
	private static void stage(Repository repository,
			Map<String, DiffEntry> done) throws IOException {
		if (done.isEmpty()) {
			return;
		}
		DirCache index = repository.lockDirCache();
		try {
			DirCacheEditor editor = index.editor();
			done.forEach((path, change) -> editor.add(
					change.getChangeType() == DiffEntry.ChangeType.DELETE
							? new DirCacheEditor.DeletePath(path)
							: new DirCacheEditor.PathEdit(path) {
						@Override
						public void apply(DirCacheEntry entry) {
							entry.setFileMode(change.getNewMode());
							entry.setObjectId(change.getNewId().toObjectId());
						}
					}));
			if (!editor.commit()) {
				throw new IOException("cannot write the index");
			}
		} finally {
			index.unlock();
		}
	}

	// What the branch follows; of a clone of an empty repository, whose
	// branch may be named otherwise than the server's first one, that one.
	private static Ref upstream(Repository repository, ObjectId head)
			throws IOException {
		String tracked = new BranchConfig(repository.getConfig(),
				repository.getBranch()).getTrackingBranch();
		Ref ref = tracked != null ? repository.exactRef(tracked) : null;
		if (ref == null && head == null) {
			List<Ref> there = repository.getRefDatabase().getRefsByPrefix(
					Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/");
			for (Ref other : there) {
				String name = other.getName().substring(
						other.getName().lastIndexOf('/') + 1);
				if (ref == null || name.equals("main") ||
						name.equals("master")) {
					ref = other;
				}
			}
			if (ref != null) {
				follow(repository, ref.getName().substring(
						(Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME +
								"/").length()));
			}
		}
		return ref;
	}

	private static void follow(Repository repository, String branch)
			throws IOException {
		repository.updateRef(Constants.HEAD).link(Constants.R_HEADS + branch);
		StoredConfig config = repository.getConfig();
		config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch,
				ConfigConstants.CONFIG_KEY_REMOTE,
				Constants.DEFAULT_REMOTE_NAME);
		config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch,
				ConfigConstants.CONFIG_KEY_MERGE, Constants.R_HEADS + branch);
		config.save();
	}

	private static int changed(Repository repository, ObjectId from,
			ObjectId to) throws IOException {
		try (RevWalk walk = new RevWalk(repository);
				DiffFormatter diff = new DiffFormatter(
						DisabledOutputStream.INSTANCE)) {
			diff.setRepository(repository);
			diff.setDetectRenames(true);
			return diff.scan(from == null ? null
							: walk.parseCommit(from).getTree(),
					walk.parseCommit(to).getTree()).size();
		}
	}

	private static List<String> sorted(List<String> paths) {
		List<String> sorted = new ArrayList<>(paths);
		Collections.sort(sorted);
		return sorted;
	}

	/**
	 * The folder of the repository that path, a folder of library, is in,
	 * relative to library; null when it is in none.
	 */
	public static String of(File library, String path) {
		for (String at = path; !at.isEmpty();
				at = at.substring(0, Math.max(0, at.lastIndexOf('/')))) {
			if (new File(new File(library, at), Constants.DOT_GIT)
					.isDirectory()) {
				return at;
			}
		}
		return null;
	}

	/** Where the repository at folder came from, or null. */
	public static String remote(File folder) {
		try (Repository repository = new RepositoryBuilder()
				.setGitDir(new File(folder, Constants.DOT_GIT))
				.setMustExist(true).build()) {
			return repository.getConfig().getString(
					ConfigConstants.CONFIG_REMOTE_SECTION,
					Constants.DEFAULT_REMOTE_NAME,
					ConfigConstants.CONFIG_KEY_URL);
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	private static Failure failure(Throwable e, Monitor monitor) {
		if (monitor.progress.cancelled()) {
			return new Failure(Problem.CANCELLED, e);
		}
		if (full(e)) {
			return new Failure(Problem.NO_STORAGE, e);
		}
		// What this device cannot do is no matter of the connection.
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof OutOfMemoryError ||
					cause instanceof InvalidPathException ||
					cause instanceof CorruptObjectException ||
					cause instanceof DirCacheNameConflictException) {
				return new Failure(Problem.OTHER, e);
			}
		}
		// The server answered and sent objects: it broke on the way.
		if (monitor.receiving) {
			return new Failure(Problem.BROKEN, e);
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof UnknownHostException ||
					cause instanceof ConnectException ||
					cause instanceof NoRouteToHostException ||
					cause instanceof SocketTimeoutException ||
					cause instanceof SSLException) {
				return new Failure(Problem.UNREACHABLE, e);
			}
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			String message = String.valueOf(cause.getMessage());
			// What JGit says for 404, 401, 403 and a page that is no
			// repository.
			if (cause instanceof NoRemoteRepositoryException ||
					message.contains("Authentication is required") ||
					message.contains("not authorized") ||
					message.contains("not permitted") ||
					message.contains("invalid advertisement") ||
					message.contains("Content-Type") ||
					message.contains("expected ")) {
				return new Failure(Problem.NO_REPOSITORY, e);
			}
			// The connection ended before any object came.
			if (cause instanceof SocketException ||
					cause instanceof EOFException) {
				return new Failure(Problem.BROKEN, e);
			}
		}
		return new Failure(Problem.OTHER, e);
	}

	private static boolean full(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			String message = String.valueOf(cause.getMessage());
			if (message.contains("ENOSPC") ||
					message.contains("No space left")) {
				return true;
			}
		}
		return false;
	}

	// The innermost reason, which says more than "exception caught".
	private static String reason(Throwable e) {
		if (e == null) {
			return "";
		}
		while (e.getCause() != null && e.getCause() != e) {
			e = e.getCause();
		}
		return e.getMessage() != null
				? e.getMessage()
				: e.getClass().getSimpleName();
	}

	static void delete(File file) {
		if (!Files.isSymbolicLink(file.toPath())) {
			File[] inside = file.listFiles();
			for (File child : inside != null ? inside : new File[0]) {
				delete(child);
			}
		}
		file.delete();
	}

	// JGit's tasks by their titles, as git says them.
	private static final class Monitor implements ProgressMonitor {
		private final Progress progress;
		private boolean receiving;
		private Step step;
		private int done;
		private int total;

		Monitor(Progress progress) {
			this.progress = progress;
		}

		@Override
		public void start(int totalTasks) {
		}

		@Override
		public void beginTask(String title, int totalWork) {
			step = title.startsWith("Receiving") ? Step.RECEIVING
					: title.startsWith("Resolving") ? Step.RESOLVING
					: title.startsWith("Checking out") ? Step.CHECKING_OUT
					: null;
			// Checking out, all of it has come.
			receiving = step == Step.CHECKING_OUT
					? false
					: receiving || step != null;
			done = 0;
			total = totalWork;
			tell();
		}

		@Override
		public void update(int completed) {
			done += completed;
			tell();
		}

		private void tell() {
			if (step != null) {
				progress.step(step, done, total);
			}
		}

		@Override
		public void endTask() {
			step = null;
		}

		@Override
		public boolean isCancelled() {
			return progress.cancelled();
		}
	}
}
