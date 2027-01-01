package de.markusfisch.android.shadereditor.git;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.FetchCommand;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.MergeCommand;
import org.eclipse.jgit.api.ResetCommand;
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
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryBuilder;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.transport.FetchResult;
import org.eclipse.jgit.transport.PushResult;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.RemoteConfig;
import org.eclipse.jgit.transport.RemoteRefUpdate;
import org.eclipse.jgit.transport.TagOpt;
import org.eclipse.jgit.transport.TrackingRefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.NameConflictTreeWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import javax.net.ssl.SSLException;

/**
 * Clone, pull and push over JGit, without Android. Network calls block; what
 * changes a folder somebody sees ({@link #place}, {@link #merge}) is for
 * the queue of the projects. They stand in one class on purpose: they share
 * failures and progress, and several would only be longer.
 */
@RequiresApi(26)
public final class Repo {
	public enum Step { CONNECTING, RECEIVING, RESOLVING, CHECKING_OUT }

	public enum Problem {
		NO_REPOSITORY, UNREACHABLE, BROKEN, NO_STORAGE, CANCELLED, MERGE_OPEN,
		CHANGED,
		// Text of a file the merge changes is not saved; its message is which.
		UNSAVED,
		// A path that is a file on one side and a folder on the other, a
		// submodule both moved, and a file that stands where the merge has a
		// folder; the message is which.
		FILE_AND_FOLDER, SUBMODULE, IN_PLACE_OF_FOLDER,
		// No commit is in both histories.
		UNRELATED,
		// The remote has commits that are not here; in PARTED this phone has
		// some too that are not there. The message is who the remote is.
		BEHIND, PARTED,
		// The branch was never pushed: there is nothing to pull.
		NOT_PUSHED,
		// These four come with the ssh that is asked about.
		KEY_NEW, KEY_UNKNOWN, HOST_UNKNOWN, HOST_CHANGED,
		// Its message is the host.
		HOST_ED25519,
		// These five come with the https that is asked about: the host wants
		// a sign-in, does not take what was typed or what it took before,
		// lets it read only, or not at this repository.
		SIGN_IN, REFUSED, EXPIRED, MAY_NOT_WRITE, NOT_FOR_REPOSITORY,
		// Android 17 has yet to let the app reach the local network.
		LOCAL_NETWORK,
		// The host asks for a sign-in that is not here, as Kerberos; its
		// message is the host.
		OTHER_SIGN_IN,
		OTHER
	}

	/** Told what runs, from the thread it runs on; asked whether to stop. */
	public interface Progress {
		void step(Step step, int done, int total);

		boolean cancelled();
	}

	public static final class Failure extends Exception {
		public final Problem problem;
		// Not null where the key or the host is the problem.
		final Ssh ssh;
		// Not null where a sign-in over https is.
		final Https https;

		Failure(Problem problem, Throwable cause) {
			this(problem, cause, (Ssh) null);
		}

		Failure(Problem problem, Throwable cause, Ssh ssh) {
			super(reason(cause), cause);
			this.problem = problem;
			this.ssh = ssh;
			https = null;
		}

		Failure(Problem problem, Throwable cause, Https https) {
			super(reason(cause), cause);
			this.problem = problem;
			ssh = null;
			this.https = https;
		}
	}

	/**
	 * What a pull did. Nothing was touched where changed is not empty.
	 *
	 * @param merged a commit was made that joins both sides
	 * @param open   a merge is open now, with something to decide
	 */
	public record Pulled(int files, List<String> changed, boolean merged,
			boolean open) {
		Pulled(int files, List<String> changed) {
			this(files, changed, false, false);
		}
	}

	/**
	 * What a push did: whether branch moved there, and how many commits went
	 * that no other branch had.
	 */
	public record Pushed(boolean moved, int commits, String branch) {
	}

	/**
	 * What a host holds on branch that the repository to be pushed there
	 * does not: the names at the top of it. url is the address it was asked
	 * at, over ssh where the key was chosen.
	 */
	public record Held(String url, String branch, List<String> files) {
	}

	/** Where clones are made, hidden, until they are whole. */
	static final String STAGING = ".cloning";
	// In a repository's folder, the commit a pull has yet to reach.
	static final String PULLING = "PULLING";
	// And that its histories and the remote's may share nothing: the branch
	// joined, and under it the name the host gave it where nobody chose one.
	static final String JOINING = "JOINING";
	// Where a look at an address keeps what is there, for a moment.
	private static final String R_LOOK = Constants.R_REFS + "look/";
	// The trees of a pull's walk.
	private static final int HEAD = 0, TARGET = 1, DISK = 2, INDEX = 3;
	// By a repository's folder, held while it is fetched into or pushed.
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
			throw local(e);
		}
	}

	/** Remove what was staged. */
	public static void discard(File staged) {
		delete(staged);
		CLONING.remove(staged);
		staged.getParentFile().delete();
	}

	// What a clone wrote is nobody's work: without a time it stands behind
	// what was worked on, wherever shaders go by their last change, until
	// it is changed. Links are not followed.
	private static void undate(Path folder) throws IOException {
		Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult preVisitDirectory(Path directory,
					BasicFileAttributes attributes) {
				return directory.endsWith(Constants.DOT_GIT)
						? FileVisitResult.SKIP_SUBTREE
						: FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult visitFile(Path file,
					BasicFileAttributes attributes) throws IOException {
				if (attributes.isRegularFile()) {
					Files.setLastModifiedTime(file, FileTime.fromMillis(0));
				}
				return FileVisitResult.CONTINUE;
			}
		});
	}

	// Git's index learns the time the files have now, or each look for
	// changes would read all of them.
	private static void restamp(Repository repository) throws IOException {
		DirCache index = repository.lockDirCache();
		try {
			for (int i = 0; i < index.getEntryCount(); ++i) {
				DirCacheEntry entry = index.getEntry(i);
				File file = new File(repository.getWorkTree(),
						entry.getPathString());
				if ((entry.getRawMode() & FileMode.TYPE_MASK) ==
						FileMode.TYPE_FILE) {
					entry.setLastModified(Instant.EPOCH);
					entry.setLength(file.length());
				}
			}
			index.write();
			index.commit();
		} finally {
			index.unlock();
		}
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
		clone(url, into, progress, null, null);
	}

	/**
	 * As above, with a sign-in over https: with given where it is for this
	 * host, else with what logins keeps for it.
	 */
	static void clone(String url, File into, Progress progress,
			Logins logins, Login given) throws Failure {
		Monitor monitor = new Monitor(progress);
		progress.step(Step.CONNECTING, 0, 0);
		LocalNetwork.guard(url);
		Ssh ssh = Ssh.of(url);
		Https https = Https.of(url, logins, given);
		try (Git git = Git.cloneRepository().setURI(url).setDirectory(into)
				.setProgressMonitor(monitor).setTimeout(TIMEOUT_SECONDS)
				.setTransportConfigCallback(https != null ? https : ssh)
				.setCredentialsProvider(https)
				.call()) {
			taken(https);
			// The checkout does not stop by itself.
			if (progress.cancelled()) {
				throw new Failure(Problem.CANCELLED, null);
			}
			// JGit tidies up within a pull, not beside it and after.
			StoredConfig config = git.getRepository().getConfig();
			config.setBoolean(ConfigConstants.CONFIG_GC_SECTION, null,
					ConfigConstants.CONFIG_KEY_AUTODETACH, false);
			// Nothing here is run: a file that differs only in its
			// executable bit is not changed.
			config.setBoolean(ConfigConstants.CONFIG_CORE_SECTION, null,
					ConfigConstants.CONFIG_KEY_FILEMODE, false);
			config.save();
			undate(into.toPath());
			restamp(git.getRepository());
		} catch (IOException | GitAPIException | RuntimeException |
				OutOfMemoryError e) {
			// Out of memory: an object larger than this device can hold.
			throw said(failure(e, monitor, ssh, https), ssh);
		}
	}

	/** Fetch what the remote of the repository at folder has. */
	public static void fetch(File folder, Progress progress) throws Failure {
		fetch(folder, progress, null, null, false);
	}

	/**
	 * As above, with a sign-in over https, as for a clone; with key, over ssh,
	 * and from then on where the host takes it.
	 */
	static void fetch(File folder, Progress progress, Logins logins,
			Login given, boolean key) throws Failure {
		Monitor monitor = new Monitor(progress);
		// A cancelled Pull's fetch may still run: after it, never beside.
		synchronized (FETCHING.computeIfAbsent(folder, f -> new Object())) {
			takeOut(folder, logins);
			Ssh ssh = null;
			Https https = null;
			try (Closeable runs = network(folder);
					Git git = Git.open(folder)) {
				Merge.refuse(git.getRepository());
				unlock(git.getRepository().getDirectory(), false);
				String url = remote(folder);
				if (key) {
					url = overSsh(url);
				}
				LocalNetwork.guard(url);
				ssh = Ssh.of(url);
				https = Https.of(url, logins, given);
				try {
					FetchCommand fetch = git.fetch();
					if (key) {
						// The same branches, from another address.
						fetch.setRemote(url).setRefSpecs(new RemoteConfig(
								git.getRepository().getConfig(),
								Constants.DEFAULT_REMOTE_NAME)
								.getFetchRefSpecs());
					}
					FetchResult fetched = fetch
							.setRemoveDeletedRefs(true)
							.setProgressMonitor(monitor)
							.setTimeout(TIMEOUT_SECONDS)
							.setTransportConfigCallback(https != null ? https : ssh)
							.setCredentialsProvider(https).call();
					taken(https);
					if (key) {
						keep(git.getRepository(), "url", url);
					}
					for (TrackingRefUpdate update : fetched
							.getTrackingRefUpdates()) {
						switch (update.getResult()) {
							case NEW, FAST_FORWARD, FORCED, NO_CHANGE,
									RENAMED -> {
							}
							default -> throw new Failure(Problem.OTHER,
									new IOException("cannot write " +
											update.getLocalName()));
						}
					}
				} finally {
					staysDeleted(folder);
				}
			} catch (IOException | GitAPIException | URISyntaxException |
					RuntimeException | OutOfMemoryError e) {
				throw said(failure(e, monitor, ssh, https), ssh);
			}
		}
	}

	/**
	 * Before the first push of the repository at folder, which has no
	 * remote, to url: what is there that a push would leave beside it, or
	 * null where it may go. No ref of it and no address stays here; the
	 * objects that came stay unused in .git, for the join to take, and
	 * until Git tidies up.
	 */
	static Held look(File folder, String url, Progress progress,
			Logins logins, Login given, boolean key) throws Failure {
		Monitor monitor = new Monitor(progress);
		synchronized (FETCHING.computeIfAbsent(folder, f -> new Object())) {
			Ssh ssh = null;
			Https https = null;
			try (Closeable runs = network(folder);
					Git git = Git.open(folder)) {
				Repository repository = git.getRepository();
				Merge.refuse(repository);
				unlock(repository.getDirectory(), false);
				if (key) {
					url = overSsh(url);
				}
				LocalNetwork.guard(url);
				ssh = Ssh.of(url);
				https = Https.of(url, logins, given);
				// What is there first, so that only the one branch that
				// is looked into comes.
				Map<String, Ref> there = Git.lsRemoteRepository()
						.setRemote(url)
						.setTimeout(TIMEOUT_SECONDS)
						.setTransportConfigCallback(
								https != null ? https : ssh)
						.setCredentialsProvider(https).callAsMap();
				taken(https);
				if (progress.cancelled()) {
					throw new Failure(Problem.CANCELLED, null);
				}
				String branch = passedBy(repository, there);
				if (branch == null) {
					return null;
				}
				forgetLook(repository);
				try {
					git.fetch().setRemote(url)
							.setRefSpecs(new RefSpec("+" + Constants.R_HEADS +
									branch + ":" + R_LOOK + branch))
							.setTagOpt(TagOpt.NO_TAGS)
							.setProgressMonitor(monitor)
							.setTimeout(TIMEOUT_SECONDS)
							.setTransportConfigCallback(
									https != null ? https : ssh)
							.setCredentialsProvider(https).call();
					return held(repository, url, branch);
				} finally {
					forgetLook(repository);
					staysDeleted(folder);
				}
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw said(failure(e, monitor, ssh, https), ssh);
			}
		}
	}

	private static void forgetLook(Repository repository) throws IOException {
		for (Ref ref : repository.getRefDatabase().getRefsByPrefix(R_LOOK)) {
			RefUpdate update = repository.updateRef(ref.getName());
			update.setForceUpdate(true);
			update.delete();
		}
	}

	// Where the push of the branch here would go: what Git on a PC may have
	// said.
	private static String goes(Repository repository) throws IOException {
		String merges = repository.getConfig().getString(
				ConfigConstants.CONFIG_BRANCH_SECTION,
				repository.getBranch(), ConfigConstants.CONFIG_KEY_MERGE);
		return merges != null
				? Repository.shortenRefName(merges)
				: repository.getBranch();
	}

	/** The lines of {@link #JOINING}, or null where nothing is joined. */
	@Nullable
	static List<String> joining(File directory) throws IOException {
		File file = new File(directory, JOINING);
		return file.isFile()
				? Arrays.asList(new String(Files.readAllBytes(file.toPath()),
						StandardCharsets.UTF_8).split("\n"))
						.stream().filter(line -> !line.isEmpty())
						.collect(Collectors.toList())
				: null;
	}

	// The branch of the host that the push would pass by: the one of the name
	// here, and where nobody chose that, as of Git's own default or of one a
	// join gave, the one the host shows first. null where there is none.
	private static String passedBy(Repository repository,
			Map<String, Ref> there) throws IOException {
		String mine = goes(repository);
		List<String> names = new ArrayList<>();
		for (String name : there.keySet()) {
			if (name.startsWith(Constants.R_HEADS)) {
				names.add(name.substring(Constants.R_HEADS.length()));
			}
		}
		if (names.contains(mine)) {
			return mine;
		}
		List<String> joining = joining(repository.getDirectory());
		boolean joined = joining != null && joining.size() > 1 &&
				mine.equals(joining.get(1));
		boolean given = mine.equals(repository.getBranch()) &&
				(mine.equals("main") || mine.equals("master"));
		if (names.isEmpty() || !joined && !given) {
			return null;
		}
		Collections.sort(names);
		Ref head = there.get(Constants.HEAD);
		if (head != null && head.isSymbolic()) {
			String shown = Repository.shortenRefName(head.getTarget()
					.getName());
			if (names.contains(shown)) {
				return shown;
			}
		}
		for (String name : List.of("main", "master")) {
			if (names.contains(name)) {
				return name;
			}
		}
		for (String name : names) {
			if (head != null && head.getObjectId() != null &&
					head.getObjectId().equals(there.get(
							Constants.R_HEADS + name).getObjectId())) {
				return name;
			}
		}
		return names.get(0);
	}

	// What the fetched branch holds that the push would leave beside it.
	private static Held held(Repository repository, String url, String branch)
			throws IOException {
		ObjectId theirs = repository.resolve(R_LOOK + branch);
		ObjectId head = repository.resolve(Constants.HEAD);
		try (RevWalk walk = new RevWalk(repository);
				TreeWalk files = new TreeWalk(repository)) {
			RevCommit commit = walk.parseCommit(theirs);
			if (head != null && branch.equals(goes(repository)) &&
					walk.isMergedInto(commit, walk.parseCommit(head))) {
				return null;
			}
			files.addTree(walk.parseCommit(theirs).getTree());
			List<String> top = new ArrayList<>();
			while (files.next()) {
				top.add(files.getPathString());
			}
			return new Held(url, branch, top);
		}
	}

	// url is where the repository is fetched from and pushed to from now on.
	static void addRemote(Repository repository, String url)
			throws IOException, URISyntaxException {
		synchronized (writing(repository.getDirectory())) {
			StoredConfig config = repository.getConfig();
			// One that nothing went to yet is replaced.
			config.unsetSection(ConfigConstants.CONFIG_REMOTE_SECTION,
					Constants.DEFAULT_REMOTE_NAME);
			RemoteConfig remote = new RemoteConfig(config,
					Constants.DEFAULT_REMOTE_NAME);
			remote.addURI(new URIish(url));
			remote.addFetchRefSpec(new RefSpec("+" + Constants.R_HEADS + "*:" +
					Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/*"));
			remote.update(config);
			config.save();
		}
	}

	// Where folder was deleted while it was fetched, JGit makes it anew for
	// what the remote has. Only that goes again, and only where the
	// repository that was opened is no more: without HEAD, and with nothing
	// in objects.
	private static void staysDeleted(File folder) {
		File git = new File(folder, Constants.DOT_GIT);
		if (new File(git, Constants.HEAD).exists()) {
			return;
		}
		File objects = new File(git, Constants.OBJECTS);
		// Neither goes while something is in it.
		new File(objects, "pack").delete();
		objects.delete();
		if (!objects.exists()) {
			for (String made : List.of(Constants.FETCH_HEAD,
					Constants.LOGS, "refs")) {
				delete(new File(git, made));
			}
			git.delete();
			folder.delete();
		}
	}

	/**
	 * Push the branch of the repository at folder to its remote, never by
	 * force.
	 */
	public static Pushed push(File folder, Progress progress) throws Failure {
		return push(folder, progress, null, null, false);
	}

	/** As above, signing in as for a fetch. */
	static Pushed push(File folder, Progress progress, Logins logins,
			Login given, boolean key) throws Failure {
		return push(folder, progress, logins, given, key, null);
	}

	/**
	 * As above; with first, the address of a repository that has none, which
	 * it keeps once the push went there.
	 */
	static Pushed push(File folder, Progress progress, Logins logins,
			Login given, boolean key, String first) throws Failure {
		Monitor monitor = new Monitor(progress);
		Ssh ssh = null;
		Https https = null;
		synchronized (FETCHING.computeIfAbsent(folder, f -> new Object())) {
			takeOut(folder, logins);
			try (Closeable runs = network(folder);
					Git git = Git.open(folder)) {
				Repository repository = git.getRepository();
				Merge.refuse(repository);
				String full;
				String branch;
				ObjectId head;
				// Of one moment, not from between two branches.
				synchronized (writing(repository.getDirectory())) {
					full = repository.getFullBranch();
					if (full == null || !full.startsWith(Constants.R_HEADS)) {
						throw new IOException("HEAD is on no branch");
					}
					branch = repository.getBranch();
					head = repository.resolve(Constants.HEAD);
				}
				if (head == null) {
					return new Pushed(false, 0, branch);
				}
				unlock(repository.getDirectory(), false);
				String url = first != null ? first : pushAddress(repository);
				if (key) {
					url = overSsh(url);
				}
				LocalNetwork.guard(url);
				ssh = Ssh.of(url);
				https = Https.of(url, logins, given);
				String merges = repository.getConfig().getString(
						ConfigConstants.CONFIG_BRANCH_SECTION, branch,
						ConfigConstants.CONFIG_KEY_MERGE);
				String to = merges != null ? merges : full;
				int commits = Changes.waiting(repository, head);
				boolean moved = false;
				// To the address, not to the remote by its name: then JGit
				// would note itself what is there now, and make the folders
				// for it anew where this one was deleted meanwhile.
				for (PushResult result : git.push().setRemote(url)
						.setRefSpecs(new RefSpec(head.name() + ":" + to))
						.setProgressMonitor(monitor)
						.setTimeout(TIMEOUT_SECONDS)
						.setTransportConfigCallback(
								https != null ? https : ssh)
						.setCredentialsProvider(https).call()) {
					taken(https);
					if (key && first == null) {
						keep(repository, "pushurl", url);
					}
					for (RemoteRefUpdate update : result.getRemoteUpdates()) {
						switch (update.getStatus()) {
							case OK -> moved = true;
							case UP_TO_DATE -> {
							}
							case REJECTED_NONFASTFORWARD -> throw new Failure(
									hasOwn(repository, head)
											? Problem.PARTED
											: Problem.BEHIND,
									new IOException(first != null
											? forge(url)
											: there(repository)));
							default -> throw new Failure(Problem.OTHER,
									new IOException(update.getMessage() != null
											? update.getMessage()
											: update.getStatus().name()));
						}
					}
				}
				if (new File(repository.getDirectory(), Constants.HEAD)
						.isFile()) {
					if (first != null) {
						addRemote(repository, url);
					}
					note(repository, to, head);
					if (merges == null || first != null) {
						// The first push, or that of a repository cloned
						// empty.
						follow(repository, branch,
								Repository.shortenRefName(to));
					}
					List<String> joining = joining(repository.getDirectory());
					// Of another branch the join is still to come.
					if (joining != null && (joining.isEmpty() ||
							joining.get(0).equals(branch))) {
						new File(repository.getDirectory(), JOINING).delete();
					}
				}
				return new Pushed(moved, moved ? commits : 0, branch);
			} catch (IOException | GitAPIException | URISyntaxException |
					RuntimeException | OutOfMemoryError e) {
				Failure failure = failure(e, monitor, ssh, https);
				throw failure.problem == Problem.NO_REPOSITORY && ssh != null
						? refused(failure, monitor, ssh)
						: failure;
			}
		}
	}

	// Over ssh JGit may end before the host's words are there: asked again.
	private static Failure said(Failure failure, Ssh ssh) {
		if (ssh != null && failure.problem == Problem.NO_REPOSITORY) {
			try {
				String words = ssh.refusal("git-upload-pack",
						TIMEOUT_SECONDS);
				if (Ssh.objects(words)) {
					return new Failure(Problem.OTHER, new IOException(words));
				}
			} catch (IOException | RuntimeException e) {
				// What JGit found holds.
			}
		}
		return failure;
	}

	// Why the host took no push. To JGit every refusal is a repository that is
	// not there, and so is a connection lost at that moment.
	private static Failure refused(Failure failure, Monitor monitor,
			Ssh ssh) {
		try {
			String words = ssh.refusal("git-receive-pack",
					TIMEOUT_SECONDS);
			if (Ssh.objects(words)) {
				return new Failure(Problem.OTHER, new IOException(words));
			}
			Git.lsRemoteRepository().setRemote(ssh.address.url())
					.setTimeout(TIMEOUT_SECONDS)
					.setTransportConfigCallback(ssh).call();
			return words.isEmpty()
					? new Failure(Problem.BROKEN, failure)
					: new Failure(Problem.OTHER, new IOException(words));
		} catch (IOException | GitAPIException | RuntimeException e) {
			Failure now = failure(e, monitor, ssh, null);
			return now.problem == Problem.NO_REPOSITORY ? failure : now;
		}
	}

	// Whether this phone has commits its remote had not when it was last
	// asked.
	private static boolean hasOwn(Repository repository, ObjectId head)
			throws IOException {
		Ref upstream = upstream(repository, head);
		if (upstream == null) {
			return true;
		}
		try (RevWalk walk = new RevWalk(repository)) {
			return !walk.isMergedInto(walk.parseCommit(head),
					walk.parseCommit(upstream.getObjectId()));
		}
	}

	// The host of the remote, by the name people know it by.
	private static String there(Repository repository) {
		String url = remote(repository.getWorkTree());
		return url != null ? forge(url) : Constants.DEFAULT_REMOTE_NAME;
	}

	private static String forge(String url) {
		try {
			return Address.of(url).forge();
		} catch (Address.Refused e) {
			return Constants.DEFAULT_REMOTE_NAME;
		}
	}

	// The remote's branch is at id now. Where that cannot be written, the
	// next fetch or push does it.
	private static void note(Repository repository, String branch,
			ObjectId id) throws IOException, URISyntaxException {
		for (RefSpec spec : new RemoteConfig(repository.getConfig(),
				Constants.DEFAULT_REMOTE_NAME).getFetchRefSpecs()) {
			if (spec.matchSource(branch) && spec.getDestination() != null) {
				RefUpdate update = repository.updateRef(
						spec.expandFromSource(branch).getDestination());
				update.setNewObjectId(id);
				update.setForceUpdate(true);
				update.setRefLogMessage("push", false);
				update.update();
			}
		}
	}

	// Where the repository is pushed to: Git's pushurl where there is one,
	// else where it is fetched from.
	private static String pushAddress(Repository repository)
			throws IOException, URISyntaxException {
		RemoteConfig remote = new RemoteConfig(repository.getConfig(),
				Constants.DEFAULT_REMOTE_NAME);
		List<URIish> there = !remote.getPushURIs().isEmpty()
				? remote.getPushURIs()
				: remote.getURIs();
		if (there.isEmpty()) {
			throw new IOException("no remote");
		}
		return there.get(0).toString();
	}

	// From now on the key signs in instead of https: written once the host
	// has taken it, so that Cancel leaves everything as it was.
	private static void keep(Repository repository, String key, String url)
			throws IOException {
		synchronized (writing(repository.getDirectory())) {
			// Not for a folder that was deleted meanwhile: saving would make it.
			if (!new File(repository.getDirectory(), Constants.HEAD).isFile()) {
				return;
			}
			StoredConfig config = repository.getConfig();
			config.setString(ConfigConstants.CONFIG_REMOTE_SECTION,
					Constants.DEFAULT_REMOTE_NAME, key, url);
			config.save();
		}
	}

	// The same repository over ssh.
	private static String overSsh(String url) throws IOException {
		try {
			return Address.of(url).overSsh().url();
		} catch (Address.Refused e) {
			throw new IOException("no address for a key");
		}
	}

	// Whether the app signs in for an address: where not, what it holds in
	// the config stays there for JGit.
	private static boolean overHttps(String url) {
		try {
			return !Address.of(url).ssh();
		} catch (Address.Refused e) {
			return false;
		}
	}

	// A password or token an address in the config holds, as an older build
	// or a PC wrote it, moves to the store and out of the config. One that is
	// kept for the host already stays the one; and where it cannot be kept,
	// the config is left, as it may be the only copy.
	private static void takeOut(File folder, Logins logins) {
		if (logins == null) {
			return;
		}
		// It saves the config.
		synchronized (writing(new File(folder, Constants.DOT_GIT))) {
			try (Repository repository = new RepositoryBuilder()
					.setGitDir(new File(folder, Constants.DOT_GIT))
					.setMustExist(true).build()) {
				StoredConfig config = repository.getConfig();
				boolean changed = false;
				for (String key : List.of("url", "pushurl")) {
					String[] urls = config.getStringList(
							ConfigConstants.CONFIG_REMOTE_SECTION,
							Constants.DEFAULT_REMOTE_NAME, key);
					boolean some = false;
					for (int i = 0; i < urls.length; ++i) {
						Address.Taken taken = Address.takeOut(urls[i]);
						Login login = taken.login();
						if (login == null || login.secret == null ||
								!overHttps(urls[i])) {
							continue;
						}
						if (logins.of(login.origin) == null) {
							logins.keep(login);
						}
						if (logins.of(login.origin) != null) {
							urls[i] = taken.text();
							some = true;
						}
					}
					if (some) {
						config.setStringList(ConfigConstants.CONFIG_REMOTE_SECTION,
								Constants.DEFAULT_REMOTE_NAME, key,
								Arrays.asList(urls));
						changed = true;
					}
				}
				if (changed) {
					config.save();
				}
			} catch (IOException | RuntimeException e) {
				// Not a repository: the caller says so.
			}
		}
	}

	private static void taken(Https https) {
		if (https != null) {
			https.taken();
		}
	}

	private static final Map<File, Object> WRITING = new ConcurrentHashMap<>();

	/**
	 * Held by whatever in this process takes a lock of the repository whose
	 * .git is at directory, beside the network or on the projects' queue: a
	 * lock found while holding it is an ended process's. JGit, whose lock is
	 * deleted under it, deletes the file it was writing, HEAD with it.
	 */
	static Object writing(File directory) {
		return WRITING.computeIfAbsent(canonical(directory), f -> new Object());
	}

	// One by every path: the app's folder is behind a link.
	private static File canonical(File directory) {
		try {
			return directory.getCanonicalFile();
		} catch (IOException e) {
			return directory.getAbsoluteFile();
		}
	}

	// The .git of the repositories the network runs for now, which locks the
	// packed branches too, beside the queue.
	private static final Set<File> NETWORK = ConcurrentHashMap.newKeySet();

	// Said before unlock, which waits for writing: who holds that and does
	// not find it here is alone.
	private static Closeable network(File folder) {
		File directory = canonical(new File(folder, Constants.DOT_GIT));
		NETWORK.add(directory);
		return () -> NETWORK.remove(directory);
	}

	/**
	 * The locks an ended process left of what this queue writes. Under
	 * {@link #writing}, and with no merge open.
	 */
	static void unlockOwn(File directory) {
		if (!NETWORK.contains(canonical(directory))) {
			new File(directory, Constants.PACKED_REFS + ".lock").delete();
		}
		for (String name : List.of("index", Constants.HEAD, "config")) {
			new File(directory, name + ".lock").delete();
		}
		unlockIn(new File(directory, "refs/heads"), true);
	}

	// The locks an ended process left. No fetch of this one runs beside it.
	static void unlock(File directory, boolean refs) {
		synchronized (writing(directory)) {
			unlockIn(directory, refs);
		}
	}

	private static void unlockIn(File folder, boolean refs) {
		File[] files = folder.listFiles();
		for (File file : files != null ? files : new File[0]) {
			if (file.getName().endsWith(".lock")) {
				file.delete();
			} else if (refs || file.getName().equals("refs")) {
				unlockIn(file, true);
			}
		}
	}

	// What bring did: with stopped, nothing was brought in.
	record Brought(List<String> changed, boolean merged, Pulled stopped) {
	}

	/** git merge of there, which message names. */
	static Brought bring(Git git, ObjectId there, String message,
			Set<String> unsaved)
			throws IOException, GitAPIException, Failure {
		Repository repository = git.getRepository();
		ObjectId mine = repository.resolve(Constants.HEAD);
		ObjectId to = there;
		boolean merged = false;
		List<String> changed = new ArrayList<>();
		if (mine != null && Merge.needed(repository, mine, to)) {
			clean(git);
			to = Merge.begin(repository, to, message, unsaved, changed);
			merged = to != null;
		}
		if (to == null) {
			return new Brought(changed, false,
					new Pulled(0, changed, false, changed.isEmpty()));
		}
		return new Brought(advance(git, to), merged, null);
	}

	/**
	 * Bring what was fetched into the branch; where a file that it changes
	 * is changed here, nothing is touched and the files are named. A pull that
	 * was cut short, at whatever moment, is finished first. While a merge is
	 * open, nothing is pulled.
	 *
	 * @param unsaved paths with text that is not saved, in NFC: no merge
	 *                begins that changes one
	 */
	public static Pulled merge(File folder, Set<String> unsaved)
			throws Failure {
		synchronized (writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Git.open(folder)) {
				Repository repository = git.getRepository();
				Merge.refuse(repository);
				boolean merged = false;
				ObjectId head = repository.resolve(Constants.HEAD);
				ObjectId cut = pulling(repository);
				List<String> changed = cut != null
						? advance(git, cut)
						: List.of();
				if (changed.isEmpty()) {
					Ref upstream = upstream(repository,
							repository.resolve(Constants.HEAD));
					if (upstream != null) {
						Brought brought = bring(git, upstream.getObjectId(),
								"Merge branch '" + repository
										.shortenRemoteBranchName(
												upstream.getName()) + "' of " +
										Address.shown(repository.getConfig()
												.getString(ConfigConstants
														.CONFIG_REMOTE_SECTION,
														Constants
														.DEFAULT_REMOTE_NAME,
														"url")),
								unsaved);
						if (brought.stopped() != null) {
							return brought.stopped();
						}
						merged = brought.merged();
						changed = brought.changed();
					} else if (head != null) {
						if (new BranchConfig(repository.getConfig(),
								repository.getBranch())
								.getTrackingBranch() == null) {
							throw new Failure(Problem.NOT_PUSHED,
									new IOException(there(repository)));
						}
						throw new IOException(
								"the branch is not on the server any more");
					}
				}
				ObjectId now = repository.resolve(Constants.HEAD);
				return new Pulled(!changed.isEmpty() || Objects.equals(head, now)
						? 0
						: diff(repository, head, now).size(), changed,
						merged && changed.isEmpty(), false);
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw local(e);
			}
		}
	}

	/**
	 * Finish a pull that was cut short, whose files would look changed
	 * here; whether files were written. One's own in its way stay.
	 */
	static boolean finish(File folder) throws Failure {
		synchronized (writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				unlockOwn(git.getRepository().getDirectory());
				ObjectId cut = pulling(git.getRepository());
				return cut != null && advance(git, cut).isEmpty();
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw local(e);
			}
		}
	}

	/** As {@link #finish}, of a repository that is open. */
	static List<String> finishPull(Git git)
			throws IOException, GitAPIException, Failure {
		ObjectId cut = pulling(git.getRepository());
		return cut != null ? advance(git, cut) : List.of();
	}

	/** Why something without the network failed. */
	static Failure local(Throwable e) {
		return new Failure(full(e) ? Problem.NO_STORAGE : Problem.OTHER, e);
	}

	// The commit whose files a pull was writing when it was cut short. Where
	// the branch has gone on by a commit since, that ended the pull.
	private static ObjectId pulling(Repository repository) throws IOException {
		File file = new File(repository.getDirectory(), PULLING);
		if (!file.isFile()) {
			return null;
		}
		String id = new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.US_ASCII);
		if (!ObjectId.isId(id) ||
				!repository.getObjectDatabase().has(ObjectId.fromString(id))) {
			return null;
		}
		ObjectId target = ObjectId.fromString(id);
		ObjectId head = repository.resolve(Constants.HEAD);
		try (RevWalk walk = new RevWalk(repository)) {
			if (head != null && !walk.isMergedInto(walk.parseCommit(head),
					walk.parseCommit(target))) {
				file.delete();
				return null;
			}
		}
		return target;
	}

	// Fast-forward to target; the files in the way, then nothing is touched.
	private static List<String> advance(Git git, ObjectId target)
			throws IOException, GitAPIException, Failure {
		Repository repository = git.getRepository();
		File marker = new File(repository.getDirectory(), PULLING);
		ObjectId head = repository.resolve(Constants.HEAD);
		if (head != null) {
			try (RevWalk walk = new RevWalk(repository)) {
				RevCommit to = walk.parseCommit(target);
				RevCommit from = walk.parseCommit(head);
				if (walk.isMergedInto(to, from)) {
					marker.delete();
					return List.of();
				}
				if (!walk.isMergedInto(from, to)) {
					throw new Failure(Problem.PARTED,
							new IOException(there(repository)));
				}
			}
		}
		clean(git);
		List<File> again = new ArrayList<>();
		List<String> inTheWay = inTheWay(repository, head, target, again);
		if (!inTheWay.isEmpty()) {
			return inTheWay;
		}
		boolean cut = target.equals(pulling(repository));
		if (!cut) {
			Files.write(marker.toPath(),
					target.name().getBytes(StandardCharsets.US_ASCII));
		}
		for (File file : again) {
			file.delete();
		}
		List<String> changed = List.of();
		try {
			// Also where the config says to squash.
			git.merge().include(target)
					.setFastForward(MergeCommand.FastForwardMode.FF_ONLY)
					.setSquash(false)
					.call();
		} catch (CheckoutConflictException e) {
			changed = e.getConflictingPaths();
		}
		// A pull refused before it wrote anything is not one to finish.
		if (changed.isEmpty() || !cut) {
			marker.delete();
		}
		return changed;
	}

	// The index as HEAD has it.
	static void clean(Git git)
			throws IOException, GitAPIException {
		Repository repository = git.getRepository();
		// The index is only Git's cache of the folder: what a pull cut short
		// or refused, or git add on a PC left in it, is not kept.
		try {
			repository.readDirCache();
		} catch (IOException e) {
			// Damaged, or a newer Git's: made anew from HEAD.
			Files.delete(repository.getIndexFile().toPath());
		}
		git.reset().setMode(ResetCommand.ResetType.MIXED).disableRefLog(true)
				.call();
	}

	// The files that are neither as HEAD has them nor as target does, where
	// the two differ: somebody's own. What is as target has it already, a
	// pull cut short wrote, or one did here what was done there: that is
	// staged, or Git would take it for changed. Where a folder became a file,
	// that file goes into again, to be written anew: Git, clearing the folder
	// away, would delete it.
	static List<String> inTheWay(Repository repository, ObjectId head,
			ObjectId target, List<File> again) throws IOException {
		List<String> inTheWay = new ArrayList<>();
		DirCache index = repository.lockDirCache();
		try (NameConflictTreeWalk walk = new NameConflictTreeWalk(repository);
				RevWalk commits = new RevWalk(repository)) {
			// As git add reads them, so that line endings are no change.
			walk.setOperationType(TreeWalk.OperationType.CHECKIN_OP);
			if (head != null) {
				walk.addTree(commits.parseTree(head));
			} else {
				walk.addTree(new EmptyTreeIterator());
			}
			walk.addTree(commits.parseTree(target));
			FileTreeIterator disk = new FileTreeIterator(repository);
			walk.addTree(disk);
			// Knows the size and time of what was read before.
			walk.addTree(new DirCacheIterator(Changes.index(repository)));
			disk.setDirCacheIterator(walk, INDEX);
			DirCacheEditor done = index.editor();
			while (walk.next()) {
				// One's own in a folder that becomes a file is in the way,
				// though neither has it.
				if (walk.getRawMode(HEAD) == walk.getRawMode(TARGET) &&
						walk.idEqual(HEAD, TARGET) &&
						(walk.getFileMode(HEAD) != FileMode.MISSING ||
								!walk.isDirectoryFileConflict())) {
					continue;
				}
				FileMode here = walk.getFileMode(DISK);
				if (here == FileMode.MISSING || here == FileMode.TREE) {
					// No file, so nobody's.
				} else if (same(walk, TARGET) &&
						walk.getFileMode(HEAD) == FileMode.TREE) {
					again.add(new File(repository.getWorkTree(),
							walk.getPathString()));
				} else if (same(walk, TARGET)) {
					FileMode mode = walk.getFileMode(TARGET);
					ObjectId id = walk.getObjectId(TARGET);
					done.add(new DirCacheEditor.PathEdit(
							walk.getPathString()) {
						@Override
						public void apply(DirCacheEntry entry) {
							entry.setFileMode(mode);
							entry.setObjectId(id);
							// Its size and time are of the old content.
							entry.smudgeRacilyClean();
						}
					});
				} else if (!same(walk, HEAD)) {
					inTheWay.add(walk.getPathString());
					continue;
				}
				if (walk.isSubtree()) {
					walk.enterSubtree();
				}
			}
			if (inTheWay.isEmpty() && !done.commit()) {
				throw new IOException("cannot write the index");
			}
		} finally {
			index.unlock();
		}
		return inTheWay;
	}

	// Whether the folder has the file at walk as tree has it.
	private static boolean same(TreeWalk walk, int tree) {
		FileMode mode = walk.getFileMode(tree);
		return mode != FileMode.MISSING && mode != FileMode.TREE &&
				(mode == FileMode.SYMLINK) ==
						(walk.getFileMode(DISK) == FileMode.SYMLINK) &&
				walk.getObjectId(tree).equals(walk.getObjectId(DISK));
	}

	private static String parent(String path) {
		return path.substring(0, Math.max(0, path.lastIndexOf('/')));
	}

	// What the branch follows; of a clone of an empty repository, whose
	// branch may be named otherwise than the server's first one, that one.
	private static Ref upstream(Repository repository, ObjectId head)
			throws IOException {
		String tracked = new BranchConfig(repository.getConfig(),
				repository.getBranch()).getTrackingBranch();
		// Without one named, as in a clone of an empty repository, the one of
		// its name.
		Ref ref = repository.exactRef(tracked != null ? tracked
				: Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME + "/" +
						repository.getBranch());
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
				checkOut(repository, ref.getName().substring(
						(Constants.R_REMOTES + Constants.DEFAULT_REMOTE_NAME +
								"/").length()));
			}
		}
		return ref;
	}

	private static void checkOut(Repository repository, String branch)
			throws IOException {
		repository.updateRef(Constants.HEAD).link(Constants.R_HEADS + branch);
		follow(repository, branch, branch);
	}

	// The branch here goes where there is pushed and pulled.
	static void follow(Repository repository, String branch, String there)
			throws IOException {
		synchronized (writing(repository.getDirectory())) {
			StoredConfig config = repository.getConfig();
			config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch,
					ConfigConstants.CONFIG_KEY_REMOTE,
					Constants.DEFAULT_REMOTE_NAME);
			config.setString(ConfigConstants.CONFIG_BRANCH_SECTION, branch,
					ConfigConstants.CONFIG_KEY_MERGE, Constants.R_HEADS + there);
			config.save();
		}
	}

	private static List<DiffEntry> diff(Repository repository, ObjectId from,
			ObjectId to) throws IOException {
		try (DiffFormatter diff = new DiffFormatter(
				DisabledOutputStream.INSTANCE)) {
			diff.setRepository(repository);
			diff.setDetectRenames(true);
			return diff.scan(from, to);
		}
	}

	/**
	 * The folder of the repository that path, a folder of library, is in,
	 * relative to library; null when it is in none.
	 */
	public static String of(File library, String path) {
		for (String at = path; !at.isEmpty(); at = parent(at)) {
			if (new File(new File(library, at), Constants.DOT_GIT)
					.isDirectory()) {
				return at;
			}
		}
		return null;
	}

	/**
	 * The branch checked out at folder, the commit's short name where none
	 * is, "" where it cannot be read.
	 */
	static String branch(File folder) {
		try (Repository repository = new RepositoryBuilder()
				.setGitDir(new File(folder, Constants.DOT_GIT))
				.setMustExist(true).build()) {
			String branch = repository.getBranch();
			if (branch == null) {
				return "";
			}
			return ObjectId.isId(branch) ? branch.substring(0, 7) : branch;
		} catch (IOException | RuntimeException e) {
			return "";
		}
	}

	/** Where the repository at folder is fetched from, or null. */
	public static String remote(File folder) {
		try (Repository repository = new RepositoryBuilder()
				.setGitDir(new File(folder, Constants.DOT_GIT))
				.setMustExist(true).build()) {
			// As JGit reads it, which takes the first of several.
			List<URIish> there = new RemoteConfig(repository.getConfig(),
					Constants.DEFAULT_REMOTE_NAME).getURIs();
			return there.isEmpty() ? null : there.get(0).toString();
		} catch (IOException | URISyntaxException | RuntimeException e) {
			return null;
		}
	}

	private static Failure failure(Throwable e, Monitor monitor, Ssh ssh,
			Https https) {
		if (monitor.progress.cancelled()) {
			return new Failure(Problem.CANCELLED, e);
		}
		Failure signIn = https != null ? signIn(e, https) : null;
		if (signIn != null) {
			// Signed in and then refused, or objects came: it was taken.
			if (signIn.problem == Problem.MAY_NOT_WRITE ||
					signIn.problem == Problem.NOT_FOR_REPOSITORY) {
				https.taken();
			}
			return signIn;
		}
		if (monitor.transferring) {
			taken(https);
		}
		Problem access = ssh != null ? ssh.problem(e) : null;
		if (access == Problem.HOST_ED25519) {
			// Nothing to ask: no answer lets the key be checked.
			return new Failure(access, new IOException(ssh.address.host()));
		} else if (access != null) {
			return new Failure(access, e, access == Problem.BROKEN ? null : ssh);
		}
		if (full(e)) {
			return new Failure(Problem.NO_STORAGE, e);
		}
		// What this device cannot do is no matter of the connection.
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof OutOfMemoryError ||
					cause instanceof InvalidPathException ||
					cause instanceof CorruptObjectException ||
					cause instanceof DirCacheNameConflictException ||
					// Nor what the server could not store.
					String.valueOf(cause.getMessage())
							.contains("on the remote end")) {
				return new Failure(Problem.OTHER, e);
			}
		}
		// Objects came or went: it broke on the way.
		if (monitor.transferring) {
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
			// JGit's, after the address: the host offers only what is not
			// here (Https takes Negotiate out).
			if (message.endsWith(": authentication not supported")) {
				return new Failure(Problem.OTHER_SIGN_IN, new IOException(
						https != null ? https.address.host()
								// From a config; without a name or token.
								: message.substring(0, message.lastIndexOf(':'))
										.replaceFirst("//[^/]*@", "//")));
			}
			// What JGit says for 404, 401, 403 and a page that is no
			// repository; and over ssh, signed in, where the host ends the
			// command before JGit looks at it.
			if (cause instanceof NoRemoteRepositoryException ||
					message.endsWith(": connection failed") ||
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

	// What the sign-in over https is at fault for in e, or null.
	private static Failure signIn(Throwable e, Https https) {
		// What another host answers says nothing about this one.
		if (https.elsewhere) {
			// Sent on before anything was asked: as without a sign-in.
			return new Failure(https.sent
					? Problem.OTHER
					: Problem.NO_REPOSITORY, e);
		}
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			String message = String.valueOf(cause.getMessage());
			if (message.contains("not authorized") ||
					message.contains("Authentication is required")) {
				return new Failure(!https.sent ? Problem.SIGN_IN
						: https.typed ? Problem.REFUSED
						: Problem.EXPIRED, e, https);
			}
			if (https.sent && message.contains("not permitted")) {
				return new Failure(message.contains("git-receive-pack")
						? Problem.MAY_NOT_WRITE
						: Problem.NOT_FOR_REPOSITORY, e, https);
			}
			if (https.sent && cause instanceof NoRemoteRepositoryException) {
				return new Failure(Problem.NOT_FOR_REPOSITORY, e, https);
			}
		}
		return null;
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
		private boolean transferring;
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
			transferring = step != Step.CHECKING_OUT && (transferring ||
					step != null || title.startsWith("Writing"));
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
