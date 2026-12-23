package de.markusfisch.android.shadereditor.git;

import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.MergeResult;
import org.eclipse.jgit.api.errors.CheckoutConflictException;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.dircache.InvalidPathException;
import org.eclipse.jgit.errors.CorruptObjectException;
import org.eclipse.jgit.errors.NoRemoteRepositoryException;
import org.eclipse.jgit.lib.BranchConfig;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ProgressMonitor;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
		try (Git git = Git.open(folder)) {
			git.fetch().setRemoveDeletedRefs(true)
					.setProgressMonitor(monitor).setTimeout(TIMEOUT_SECONDS)
					.call();
		} catch (IOException | GitAPIException | RuntimeException e) {
			throw failure(e, monitor);
		}
	}

	/**
	 * Fast-forward to what was fetched; where a file that it changes is
	 * changed here, nothing is touched and the files are named.
	 */
	public static Pulled merge(File folder) throws Failure {
		try (Git git = Git.open(folder)) {
			Repository repository = git.getRepository();
			// Left by a process that ended: nobody else writes here.
			new File(repository.getDirectory(), "index.lock").delete();
			ObjectId head = repository.resolve(Constants.HEAD);
			Ref upstream = upstream(repository, head);
			if (upstream == null) {
				if (head == null) {
					return new Pulled(0, List.of());
				}
				throw new Failure(Problem.OTHER, new IOException(
						"the branch is not on the server any more"));
			}
			MergeResult result = git.merge().include(upstream)
					.setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
					.call();
			switch (result.getMergeStatus()) {
				case ALREADY_UP_TO_DATE:
					return new Pulled(0, List.of());
				case FAST_FORWARD:
				case FAST_FORWARD_SQUASHED:
					return new Pulled(changed(repository, head,
							upstream.getObjectId()), List.of());
				case CHECKOUT_CONFLICT:
					return new Pulled(0, sorted(result.getCheckoutConflicts()));
				case FAILED:
					return new Pulled(0, sorted(new ArrayList<>(
							result.getFailingPaths().keySet())));
				default:
					throw new Failure(Problem.OTHER, new IOException(
							"the history there is another one now"));
			}
		} catch (CheckoutConflictException e) {
			return new Pulled(0, sorted(e.getConflictingPaths()));
		} catch (IOException | GitAPIException | RuntimeException e) {
			throw new Failure(full(e) ? Problem.NO_STORAGE : Problem.OTHER, e);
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
					cause instanceof CorruptObjectException) {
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
