package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheCheckout;
import org.eclipse.jgit.errors.CheckoutConflictException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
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
import java.util.List;
import java.util.Set;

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

	/** Why a change did not happen; null path lists where nothing stood. */
	record Changed(List<String> inTheWay, List<String> unsaved,
			boolean wouldLose, List<String> written) {
		static final Changed NOTHING = new Changed(List.of(), List.of(),
				false, List.of());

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
		try (Git git = Changes.open(folder)) {
			Repository repository = git.getRepository();
			Changed pending = finishSwitch(git);
			if (!pending.done()) {
				return pending;
			}
			Changes.keepWhole(repository);
			ObjectId head = repository.resolve(Constants.HEAD);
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
			return Changed.NOTHING;
		} catch (IOException | GitAPIException | RuntimeException |
				OutOfMemoryError e) {
			throw Repo.local(e);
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
		try (Git git = Changes.open(folder)) {
			Repository repository = git.getRepository();
			Repo.finishPull(git);
			Changed pending = finishSwitch(git);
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
			String from = repository.getFullBranch();
			if (from != null && !from.startsWith(Constants.R_HEADS) &&
					head != null && onNoBranch(repository, head)) {
				return new Changed(List.of(), List.of(), true, List.of());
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
				return new Changed(List.of(), held, false, List.of());
			}
			if (fresh) {
				RefUpdate made = repository.updateRef(full);
				made.setNewObjectId(target);
				made.setExpectedOldObjectId(ObjectId.zeroId());
				made.setRefLogMessage("branch: made", false);
				if (made.update() != RefUpdate.Result.NEW) {
					throw new IOException("cannot make " + name);
				}
				Repo.follow(repository, name, name);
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

	/** Finish a change that was cut short. */
	static Changed finish(File folder) throws Repo.Failure {
		try (Git git = Changes.open(folder)) {
			return finishSwitch(git);
		} catch (IOException | GitAPIException | RuntimeException |
				OutOfMemoryError e) {
			throw Repo.local(e);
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
			return new String[]{lines.get(0), lines.get(1)};
		} catch (IOException e) {
			return null;
		}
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

	// The files go from head to target and HEAD to name.
	private static Changed advance(Git git, String name, ObjectId head,
			ObjectId target, List<String> differ)
			throws IOException, GitAPIException, Repo.Failure {
		Repository repository = git.getRepository();
		File marker = new File(repository.getDirectory(), SWITCHING);
		String full = Constants.R_HEADS + name;
		String from = repository.getBranch();
		if (head == null) {
			// Nothing is committed: nothing to write.
			link(repository, full);
			return Changed.NOTHING;
		}
		Repo.clean(git);
		List<File> again = new ArrayList<>();
		List<String> inTheWay = Repo.inTheWay(repository, head, target,
				again);
		if (!inTheWay.isEmpty()) {
			return new Changed(inTheWay, List.of(), false, List.of());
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
						walk.parseCommit(head).getTree(), index,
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
			return new Changed(Arrays.asList(e.getConflictingFiles()),
					List.of(), false, List.of());
		}
		link(repository, full);
		marker.delete();
		List<String> lines = new ArrayList<>();
		lines.add(from);
		lines.add(name);
		lines.addAll(only);
		Files.write(new File(repository.getDirectory(), LEFT).toPath(),
				lines, StandardCharsets.UTF_8);
		return new Changed(List.of(), List.of(), false, differ);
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
		if (one == null) {
			return differ;
		}
		try (TreeWalk walk = new TreeWalk(repository);
				RevWalk commits = new RevWalk(repository)) {
			walk.addTree(commits.parseCommit(one).getTree());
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
			walk.addTree(commits.parseCommit(one).getTree());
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
