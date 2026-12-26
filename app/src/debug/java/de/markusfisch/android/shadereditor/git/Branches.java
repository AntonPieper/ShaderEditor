package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheCheckout;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.errors.CheckoutConflictException;
import org.eclipse.jgit.lib.ConfigConstants;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevObject;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.TreeFilter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * The branches of a repository, without Android: see, make, change. A change
 * is Git's: what is not committed comes along, unless it is in the way, and
 * then nothing is touched. It follows Pull: the files are judged by
 * themselves, and a change cut short is finished by the next. For the queue
 * of the projects.
 */
@RequiresApi(26)
final class Branches {
	// In a repository's folder, the branch a change has yet to reach.
	private static final String SWITCHING = "SWITCHING";
	// And the branch left last, with the files only it had, one a line.
	private static final String LEFT = "LEFT";

	/**
	 * @param name    "nacht"; of one that only the host has, without its
	 *                remote
	 * @param remote  whether only the host has it
	 * @param waiting the commits no branch of the host has
	 */
	record Branch(String name, boolean remote, String author, long time,
			int waiting) {
	}

	/**
	 * @param open    the branch that is checked out, or null where none is
	 * @param commit  the commit checked out, or null before the first
	 */
	record All(String open, ObjectId commit, List<Branch> local,
			List<Branch> remote) {
	}

	/**
	 * Why a change did not happen; all empty where it did.
	 *
	 * @param commit whether Commit lists all that is in the way
	 */
	record Changed(List<String> inTheWay, List<String> unsaved,
			boolean wouldLose, List<String> written, boolean commit) {
		static final Changed NOTHING = new Changed(List.of(), List.of(),
				false, List.of(), false);

		boolean done() {
			return inTheWay.isEmpty() && unsaved.isEmpty() && !wouldLose;
		}
	}

	private Branches() {
	}

	static All list(File folder) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			String full = repository.getFullBranch();
			String open = full != null && full.startsWith(Constants.R_HEADS)
					? full.substring(Constants.R_HEADS.length())
					: null;
			List<Branch> local = new ArrayList<>();
			for (Ref ref : repository.getRefDatabase().getRefsByPrefix(
					Constants.R_HEADS)) {
				local.add(branch(repository, ref,
						ref.getName().substring(Constants.R_HEADS.length()),
						false));
			}
			// An unborn branch is one all the same.
			if (open != null && repository.exactRef(full) == null) {
				local.add(new Branch(open, false, "", 0, 0));
			}
			List<Branch> remote = new ArrayList<>();
			String prefix = Constants.R_REMOTES +
					Constants.DEFAULT_REMOTE_NAME + "/";
			for (Ref ref : repository.getRefDatabase().getRefsByPrefix(
					prefix)) {
				String name = ref.getName().substring(prefix.length());
				if (!name.equals(Constants.HEAD) && repository.exactRef(
						Constants.R_HEADS + name) == null) {
					remote.add(branch(repository, ref, name, true));
				}
			}
			local.sort((a, b) -> a.name().compareTo(b.name()));
			remote.sort((a, b) -> a.name().compareTo(b.name()));
			return new All(open, repository.resolve(Constants.HEAD), local,
					remote);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	private static Branch branch(Repository repository, Ref ref, String name,
			boolean remote) throws IOException {
		try (RevWalk walk = new RevWalk(repository)) {
			RevCommit tip = walk.parseCommit(ref.getObjectId());
			PersonIdent author = tip.getAuthorIdent();
			return new Branch(name, remote, author.getName(),
					author.getWhen().getTime(), remote ? 0
							: Changes.unpushed(repository, tip).size());
		}
	}

	/** The name a new branch gets for what was typed. */
	@NonNull
	static String nameOf(@NonNull String typed) {
		return typed.trim().replaceAll("\\s+", "-");
	}

	/**
	 * Whether name can be a new branch: null, or the name in its way, ""
	 * where it is no name of a branch at all.
	 */
	@Nullable
	static String refused(String name, All all) {
		if (name.isEmpty() || name.equals(Constants.HEAD) ||
				name.startsWith("-") || !Repository.isValidRefName(
				Constants.R_HEADS + name)) {
			return "";
		}
		List<Branch> every = new ArrayList<>(all.local());
		every.addAll(all.remote());
		for (Branch other : every) {
			// A branch is a file, so none is also a folder of others.
			if (other.name().equalsIgnoreCase(name) ||
					other.name().startsWith(name + "/") ||
					name.startsWith(other.name() + "/")) {
				return other.name();
			}
		}
		return null;
	}

	/**
	 * git switch -c: a branch at the commit checked out, and on it. The
	 * folder stays as it is, so what is not committed comes along. Not before
	 * a change cut short is finished.
	 */
	static Changed create(File folder, String name) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				Changed pending = finishBoth(git);
				ObjectId head = repository.resolve(Constants.HEAD);
				// A new branch is what keeps commits that are on none.
				if (pending.wouldLose()) {
					takeBack(repository, head, repository.exactRef(
							Constants.R_HEADS + pending(folder)).getObjectId());
				} else if (!pending.done()) {
					return pending;
				}
				Changes.keepWhole(repository);
				String full = Constants.R_HEADS + name;
				if (head != null) {
					RefUpdate made = repository.updateRef(full);
					made.setNewObjectId(head);
					made.setExpectedOldObjectId(ObjectId.zeroId());
					made.setRefLogMessage("branch: made", false);
					RefUpdate.Result result = made.update();
					if (result != RefUpdate.Result.NEW) {
						throw new IOException("cannot make " + name + ": " +
								result);
					}
				}
				link(repository, full);
				new File(repository.getDirectory(), LEFT).delete();
				// The new branch is what was chosen over a change that
				// could not be finished.
				new File(repository.getDirectory(), SWITCHING).delete();
				return Changed.NOTHING;
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/**
	 * git switch name; one that only the host has is made of it first. Not
	 * where a file that differs between both is not as committed, or
	 * ignored, or has text that is not saved (unsaved, paths in the
	 * repository, NFC), nor from no branch where commits would be left on
	 * none.
	 */
	static Changed change(File folder, String name, Set<String> unsaved)
			throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				Changed pending = finishBoth(git);
				if (!pending.done()) {
					return pending;
				}
				Changes.keepWhole(repository);
				String full = Constants.R_HEADS + name;
				Ref to = repository.exactRef(full);
				boolean fresh = false;
				if (to == null) {
					to = repository.exactRef(Constants.R_REMOTES +
							Constants.DEFAULT_REMOTE_NAME + "/" + name);
					fresh = true;
				}
				if (to == null) {
					throw new IOException("no branch " + name);
				}
				ObjectId head = repository.resolve(Constants.HEAD);
				if (leftOnNoBranch(repository, head)) {
					return new Changed(List.of(), List.of(), true, List.of(),
							false);
				}
				ObjectId target = to.getObjectId();
				List<String> differ = differ(repository, head, target);
				List<String> held = new ArrayList<>();
				for (String path : differ) {
					if (unsaved.contains(Normalizer.normalize(path,
							Normalizer.Form.NFC))) {
						held.add(path);
					}
				}
				if (!held.isEmpty()) {
					return new Changed(List.of(), held, false, List.of(), false);
				}
				if (fresh) {
					RefUpdate made = repository.updateRef(full);
					made.setNewObjectId(target);
					made.setExpectedOldObjectId(ObjectId.zeroId());
					made.setRefLogMessage("branch: made", false);
					if (made.update() != RefUpdate.Result.NEW) {
						throw new IOException("cannot make " + name);
					}
					// Through one that does not save keepWhole with it.
					try (Git plain = Changes.open(folder)) {
						Repo.follow(plain.getRepository(), name, name);
					}
				}
				Changed changed = advance(git, name, head, target, differ);
				if (!changed.done() && fresh) {
					// Nothing of it was written.
					RefUpdate gone = repository.updateRef(full);
					gone.setForceUpdate(true);
					gone.delete();
				}
				return changed;
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/** Finish a change that was cut short. */
	static Changed finish(File folder) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repo.unlockOwn(git.getRepository().getDirectory());
				return finishSwitch(git);
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/** The branch a change cut short has yet to reach, or null. */
	@Nullable
	static String pending(File folder) {
		try {
			return new String(Files.readAllBytes(new File(new File(folder,
					Constants.DOT_GIT), SWITCHING).toPath()),
					StandardCharsets.UTF_8);
		} catch (IOException e) {
			return null;
		}
	}

	// A pull cut short belongs to the branch it began on, so it comes first.
	private static Changed finishBoth(Git git)
			throws IOException, GitAPIException, Repo.Failure {
		Repository repository = git.getRepository();
		Repo.unlockOwn(repository.getDirectory());
		List<String> inTheWay = Repo.finishPull(git);
		return inTheWay.isEmpty()
				? finishSwitch(git)
				: stopped(repository.getWorkTree(), inTheWay);
	}

	private static Changed stopped(File folder, List<String> inTheWay) {
		boolean listed;
		try {
			// A change cut short refuses Commit.
			listed = !unfinished(folder) && Changes.look(folder, Set.of()).files().stream()
					.map(Changes.Change::path).collect(Collectors.toSet())
					.containsAll(inTheWay);
		} catch (Repo.Failure e) {
			listed = false;
		}
		return new Changed(inTheWay, List.of(), false, List.of(), listed);
	}

	// Whether leaving would leave commits on no branch.
	private static boolean leftOnNoBranch(Repository repository,
			ObjectId head) throws IOException {
		String from = repository.getFullBranch();
		return head != null && from != null &&
				!from.startsWith(Constants.R_HEADS) &&
				onNoBranch(repository, head);
	}

	/**
	 * @param written the files a merge wrote
	 * @param open    whether it is open now, its conflicts to be decided
	 * @param nothing whether all of the branch was here already
	 */
	record Merged(Changed changed, boolean open, boolean nothing) {
	}

	/**
	 * git merge name, into the branch checked out, which has to be into; as
	 * Pull brings in what was fetched.
	 */
	static Merged merge(File folder, String name, String into,
			Set<String> unsaved) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				Changed pending = finishBoth(git);
				if (!pending.done()) {
					return new Merged(pending, false, false);
				}
				Ref there = repository.exactRef(Constants.R_HEADS + name);
				ObjectId head = repository.resolve(Constants.HEAD);
				if (there == null || head == null || !(Constants.R_HEADS +
						into).equals(repository.getFullBranch())) {
					// Also where a change cut short is finished only now.
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
				try (RevWalk walk = new RevWalk(repository)) {
					if (walk.isMergedInto(
							walk.parseCommit(there.getObjectId()),
							walk.parseCommit(head))) {
						return new Merged(Changed.NOTHING, false, true);
					}
				}
				// As Git words it.
				String message = "Merge branch '" + name + "'" +
						(into.equals("main") || into.equals("master")
								? "" : " into " + into);
				// Going forward writes no merge commit, so the text is
				// looked at here.
				List<String> typed = new ArrayList<>();
				for (String path : differ(repository,
						base(repository, head, there.getObjectId()),
						there.getObjectId())) {
					if (unsaved.contains(Normalizer.normalize(path,
							Normalizer.Form.NFC))) {
						typed.add(path);
					}
				}
				if (!typed.isEmpty()) {
					return new Merged(new Changed(List.of(), typed, false,
							List.of(), false), false, false);
				}
				// With the commit it names: one left over names no other.
				File named = new File(repository.getDirectory(), Merge.BRANCH);
				Files.write(named.toPath(),
						(there.getObjectId().name() + "\n" + name)
								.getBytes(StandardCharsets.UTF_8));
				Repo.Brought brought = null;
				try {
					brought = Repo.bring(git, there.getObjectId(), message,
							unsaved);
				} finally {
					// One that failed while it was open keeps its name.
					if (!new File(repository.getDirectory(),
							Constants.MERGE_HEAD).exists()) {
						named.delete();
					}
				}
				if (brought.stopped() != null && brought.stopped().open()) {
					return new Merged(Changed.NOTHING, true, false);
				}
				if (!brought.changed().isEmpty()) {
					return new Merged(stopped(repository.getWorkTree(),
							brought.changed()), false, false);
				}
				return new Merged(new Changed(List.of(), List.of(), false,
						differ(repository, head,
								repository.resolve(Constants.HEAD)), false),
						false, false);
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	// What both sides come from, or null for none.
	private static ObjectId base(Repository repository, ObjectId one,
			ObjectId other) throws IOException {
		try (RevWalk walk = new RevWalk(repository)) {
			walk.setRevFilter(RevFilter.MERGE_BASE);
			walk.markStart(walk.parseCommit(one));
			walk.markStart(walk.parseCommit(other));
			RevCommit base = walk.next();
			return base != null ? base.copy() : null;
		}
	}

	/** A branch deleted, as Undo brings it back. */
	record Deleted(String name, ObjectId tip, Map<String, String[]> config) {
	}

	/** The commits that only the branch name has: they go with it. */
	static int only(File folder, String name) throws Repo.Failure {
		// Not while a merge is open: then it cannot be deleted.
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				String full = Constants.R_HEADS + name;
				try (RevWalk walk = new RevWalk(repository)) {
					walk.markStart(walk.parseCommit(
							repository.exactRef(full).getObjectId()));
					for (Ref ref : repository.getRefDatabase().getRefs()) {
						// HEAD on a branch holds only what the branch does.
						if (ref.getName().equals(full) || ref.isSymbolic() ||
								ref.getObjectId() == null) {
							continue;
						}
						RevObject held = walk.peel(walk.parseAny(
								ref.getObjectId()));
						if (held instanceof RevCommit commit) {
							walk.markUninteresting(commit);
						}
					}
					int count = 0;
					for (RevCommit ignored : walk) {
						count++;
					}
					return count;
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/** git branch -D name, not of the one checked out. */
	static Deleted delete(File folder, String name) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.open(folder)) {
				Repository repository = git.getRepository();
				finishBoth(git);
				String full = Constants.R_HEADS + name;
				Ref ref = repository.exactRef(full);
				// A change to it that is cut short has written files of it.
				if (ref == null || name.equals(pending(folder)) ||
						full.equals(repository.getFullBranch())) {
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
				StoredConfig config = repository.getConfig();
				Map<String, String[]> kept = new LinkedHashMap<>();
				for (String key : config.getNames(
						ConfigConstants.CONFIG_BRANCH_SECTION, name)) {
					kept.put(key, config.getStringList(
							ConfigConstants.CONFIG_BRANCH_SECTION, name, key));
				}
				Deleted deleted = new Deleted(name, ref.getObjectId(), kept);
				RefUpdate gone = repository.updateRef(full);
				gone.setForceUpdate(true);
				gone.setExpectedOldObjectId(ref.getObjectId());
				RefUpdate.Result result = gone.delete();
				if (result != RefUpdate.Result.FORCED) {
					throw new IOException("cannot delete " + name + ": " +
							result);
				}
				config.unsetSection(ConfigConstants.CONFIG_BRANCH_SECTION,
						name);
				try {
					config.save();
				} catch (IOException e) {
					// The branch is gone, so its Undo has to be offered;
					// a section left behind does no harm.
				}
				return deleted;
			} catch (IOException | GitAPIException | RuntimeException |
					OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/** Undo of {@link #delete}; not where the name is taken since. */
	static void restore(File folder, Deleted deleted) throws Repo.Failure {
		synchronized (Repo.writing(new File(folder, Constants.DOT_GIT))) {
			try (Git git = Changes.repository(folder)) {
				Repository repository = git.getRepository();
				// An open merge is finished by what its lock says.
				if (!new File(repository.getDirectory(), Constants.MERGE_HEAD)
						.exists()) {
					Repo.unlockOwn(repository.getDirectory());
				}
				RefUpdate made = repository.updateRef(
						Constants.R_HEADS + deleted.name());
				made.setNewObjectId(deleted.tip());
				made.setExpectedOldObjectId(ObjectId.zeroId());
				made.setRefLogMessage("branch: restored", false);
				RefUpdate.Result result = made.update();
				if (result != RefUpdate.Result.NEW) {
					throw new IOException("cannot restore " + deleted.name() +
							": " + result);
				}
				StoredConfig config = repository.getConfig();
				deleted.config().forEach((key, values) -> config.setStringList(
						ConfigConstants.CONFIG_BRANCH_SECTION, deleted.name(),
						key, Arrays.asList(values)));
				try {
					config.save();
				} catch (IOException e) {
					// The branch is back.
				}
			} catch (IOException | RuntimeException | OutOfMemoryError e) {
				throw Repo.local(e);
			}
		}
	}

	/** Whether a change of branches was cut short. */
	static boolean unfinished(File folder) {
		return new File(new File(folder, Constants.DOT_GIT), SWITCHING)
				.isFile();
	}

	/**
	 * The branch left for the one checked out, where only it has path, and
	 * the one checked out; null otherwise.
	 */
	@Nullable
	static String[] left(File folder, String path) {
		File git = new File(folder, Constants.DOT_GIT);
		try {
			List<String> lines = Files.readAllLines(new File(git, LEFT)
					.toPath(), StandardCharsets.UTF_8);
			if (lines.size() < 2 || !lines.subList(2, lines.size())
					.contains(path)) {
				return null;
			}
			return new File(git, Constants.R_HEADS + lines.get(0)).isFile() ||
					packed(git, lines.get(0))
					? new String[]{lines.get(0), lines.get(1)}
					: null;
		} catch (IOException e) {
			return null;
		}
	}

	private static boolean packed(File git, String branch)
			throws IOException {
		File packed = new File(git, Constants.PACKED_REFS);
		return packed.isFile() && Files.readAllLines(packed.toPath(),
				StandardCharsets.UTF_8).stream().anyMatch(line ->
				line.endsWith(" " + Constants.R_HEADS + branch));
	}

	private static Changed finishSwitch(Git git)
			throws IOException, GitAPIException, Repo.Failure {
		Repository repository = git.getRepository();
		File marker = new File(repository.getDirectory(), SWITCHING);
		if (!marker.isFile()) {
			return Changed.NOTHING;
		}
		String name = new String(Files.readAllBytes(marker.toPath()),
				StandardCharsets.UTF_8);
		Ref to = repository.exactRef(Constants.R_HEADS + name);
		ObjectId head = repository.resolve(Constants.HEAD);
		if (to == null || (Constants.R_HEADS + name).equals(
				repository.getFullBranch())) {
			marker.delete();
			return Changed.NOTHING;
		}
		return advance(git, name, head, to.getObjectId(),
				differ(repository, head, to.getObjectId()));
	}

	// What a change from head to target that was cut short has written is as
	// in head again; one's own stays.
	private static void takeBack(Repository repository, ObjectId head,
			ObjectId target) throws IOException, Repo.Failure {
		try (ObjectReader reader = repository.newObjectReader();
				RevWalk walk = new RevWalk(reader)) {
			ObjectId tree = walk.parseTree(head).copy();
			DirCache had = DirCache.read(reader, tree);
			DirCache to = DirCache.read(reader, walk.parseTree(target));
			Set<String> paths = new TreeSet<>(differ(repository, head,
					target));
			Map<String, DirCacheEntry> disk = Merge.disk(repository, paths,
					null);
			paths.removeIf(path -> !Merge.same(disk.get(path),
					to.getEntry(path)));
			Merge.write(repository, paths, had, tree, reader);
		}
	}

	// The files go from head to target and HEAD to name.
	private static Changed advance(Git git, String name, ObjectId head,
			ObjectId target, List<String> differ)
			throws IOException, GitAPIException, Repo.Failure {
		Repository repository = git.getRepository();
		File marker = new File(repository.getDirectory(), SWITCHING);
		String full = Constants.R_HEADS + name;
		String from = repository.getBranch();
		if (leftOnNoBranch(repository, head)) {
			return new Changed(List.of(), List.of(), true, List.of(), false);
		}
		Repo.clean(git);
		List<File> again = new ArrayList<>();
		List<String> inTheWay = Repo.inTheWay(repository, head, target,
				again);
		if (!inTheWay.isEmpty()) {
			return stopped(repository.getWorkTree(), inTheWay);
		}
		boolean resumed = marker.isFile();
		Files.write(marker.toPath(),
				name.getBytes(StandardCharsets.UTF_8));
		for (File file : again) {
			file.delete();
		}
		List<String> only = only(repository, head, target);
		try (RevWalk walk = new RevWalk(repository)) {
			DirCache index = repository.lockDirCache();
			try {
				DirCacheCheckout checkout = new DirCacheCheckout(repository,
						head != null ? walk.parseCommit(head).getTree() : null,
						index,
						walk.parseCommit(target).getTree());
				checkout.setFailOnConflict(true);
				checkout.checkout();
			} finally {
				index.unlock();
			}
		} catch (CheckoutConflictException e) {
			// Refused before it wrote anything: not one to finish.
			if (!resumed) {
				marker.delete();
			}
			return stopped(repository.getWorkTree(),
					Arrays.asList(e.getConflictingFiles()));
		}
		link(repository, full);
		marker.delete();
		File left = new File(repository.getDirectory(), LEFT);
		// Changed all the same where this note cannot be written; from no
		// branch there is nothing to go back to.
		if (ObjectId.isId(from)) {
			left.delete();
		} else {
			List<String> lines = new ArrayList<>();
			lines.add(from);
			lines.add(name);
			lines.addAll(only);
			try {
				Files.write(left.toPath(), lines, StandardCharsets.UTF_8);
			} catch (IOException e) {
				left.delete();
			}
		}
		return new Changed(List.of(), List.of(), false, differ, false);
	}

	private static void link(Repository repository, String full)
			throws IOException {
		RefUpdate.Result result = repository.updateRef(Constants.HEAD)
				.link(full);
		if (result != RefUpdate.Result.NEW &&
				result != RefUpdate.Result.FORCED &&
				result != RefUpdate.Result.NO_CHANGE) {
			throw new IOException("cannot write HEAD: " + result);
		}
	}

	// Commits that no branch here or there would hold any more.
	private static boolean onNoBranch(Repository repository, ObjectId head)
			throws IOException {
		try (RevWalk walk = new RevWalk(repository)) {
			RevCommit commit = walk.parseCommit(head);
			for (Ref ref : repository.getRefDatabase().getRefsByPrefix(
					Constants.R_REFS)) {
				if (ref.getObjectId() != null && walk.isMergedInto(commit,
						walk.parseCommit(ref.getObjectId()))) {
					return false;
				}
			}
		}
		return true;
	}

	// The paths whose file is not the same in both.
	private static List<String> differ(Repository repository, ObjectId one,
			ObjectId other) throws IOException {
		List<String> differ = new ArrayList<>();
		try (TreeWalk walk = new TreeWalk(repository);
				RevWalk commits = new RevWalk(repository)) {
			if (one != null) {
				walk.addTree(commits.parseCommit(one).getTree());
			} else {
				walk.addTree(new EmptyTreeIterator());
			}
			walk.addTree(commits.parseCommit(other).getTree());
			walk.setRecursive(true);
			walk.setFilter(TreeFilter.ANY_DIFF);
			while (walk.next()) {
				differ.add(walk.getPathString());
			}
		}
		return differ;
	}

	// The paths only one has, which other has not.
	private static List<String> only(Repository repository, ObjectId one,
			ObjectId other) throws IOException {
		List<String> only = new ArrayList<>();
		try (TreeWalk walk = new TreeWalk(repository);
				RevWalk commits = new RevWalk(repository)) {
			if (one != null) {
				walk.addTree(commits.parseCommit(one).getTree());
			} else {
				walk.addTree(new EmptyTreeIterator());
			}
			walk.addTree(commits.parseCommit(other).getTree());
			walk.setRecursive(true);
			walk.setFilter(TreeFilter.ANY_DIFF);
			while (walk.next()) {
				if (walk.getRawMode(1) == 0) {
					only.add(walk.getPathString());
				}
			}
		}
		Collections.sort(only);
		return only;
	}
}
