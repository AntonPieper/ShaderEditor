package de.markusfisch.android.shadereditor.git;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.DiffEntry;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.errors.MissingObjectException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.CanonicalTreeParser;
import org.eclipse.jgit.treewalk.EmptyTreeIterator;
import org.eclipse.jgit.util.io.DisabledOutputStream;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The commits of the branch, and what each changed. Without Android. */
@RequiresApi(26)
final class History {
	/**
	 * @param time   when it was committed, in ms
	 * @param pushed whether a branch of a remote has it
	 */
	record Entry(@NonNull ObjectId id, @NonNull String title,
			@NonNull String author, long time, boolean pushed) {
	}

	/**
	 * Some commits, newest first.
	 *
	 * @param head    where the list began, or null without a commit
	 * @param end     no more come after them
	 * @param shallow they end because older ones are not on this device
	 */
	record Page(@NonNull List<Entry> entries, @Nullable ObjectId head,
			@NonNull String branch, boolean end, boolean shallow) {
	}

	/**
	 * What a commit changed, against its first parent.
	 *
	 * @param older whether that parent is not on this device
	 */
	record Files(@NonNull List<Changes.Change> files, boolean older) {
	}

	private History() {
	}

	/**
	 * count commits after the first skip of them, from from, or from HEAD
	 * where that is null.
	 */
	static Page page(File folder, @Nullable ObjectId from, int skip,
			int count) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			String branch = repository.getBranch();
			ObjectId head = from != null ? from
					: repository.resolve(Constants.HEAD);
			List<Entry> entries = new ArrayList<>();
			if (head == null) {
				return new Page(entries, null, branch, true, false);
			}
			Set<ObjectId> waiting = waiting(repository, head);
			boolean end = true;
			RevCommit last = null;
			try (RevWalk walk = new RevWalk(repository)) {
				walk.markStart(walk.parseCommit(head));
				try {
					int at = 0;
					for (RevCommit commit; (commit = walk.next()) != null; ) {
						last = commit;
						if (at++ < skip) {
							continue;
						}
						if (entries.size() == count) {
							end = false;
							break;
						}
						entries.add(new Entry(commit.copy(),
								commit.getShortMessage(),
								commit.getAuthorIdent().getName(),
								commit.getCommitTime() * 1000L,
								!waiting.contains(commit)));
					}
				} catch (MissingObjectException e) {
					// A parent that a shallow clone left out.
				}
			}
			boolean shallow = end && last != null &&
					isCut(repository, last);
			return new Page(entries, head, branch, end, shallow);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// The commits that no branch of a remote has; none without a remote.
	private static Set<ObjectId> waiting(Repository repository,
			ObjectId head) throws IOException {
		Set<ObjectId> waiting = new HashSet<>();
		if (repository.getRemoteNames().isEmpty()) {
			return waiting;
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
				waiting.add(commit.copy());
			}
		} catch (MissingObjectException e) {
			// As far as they are known.
		}
		return waiting;
	}

	static Files files(File folder, ObjectId id) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			List<Changes.Change> files = new ArrayList<>();
			try (RevWalk walk = new RevWalk(repository);
					ObjectReader reader = repository.newObjectReader();
					DiffFormatter diff = new DiffFormatter(
							DisabledOutputStream.INSTANCE)) {
				RevCommit commit = walk.parseCommit(id);
				RevCommit parent = parent(walk, commit);
				if (parent == null && (commit.getParentCount() > 0 ||
						isCut(repository, commit))) {
					return new Files(files, true);
				}
				diff.setRepository(repository);
				diff.setDetectRenames(true);
				for (DiffEntry entry : diff.scan(parent != null
						? new CanonicalTreeParser(null, reader,
								parent.getTree())
						: new EmptyTreeIterator(),
						new CanonicalTreeParser(null, reader,
								commit.getTree()))) {
					files.add(change(entry));
				}
			}
			return new Files(files, false);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// Whether a shallow clone left out the parents of id.
	private static boolean isCut(Repository repository, ObjectId id)
			throws IOException {
		try (ObjectReader reader = repository.newObjectReader()) {
			return reader.getShallowCommits().contains(id);
		}
	}

	// The first parent, parsed, or null where there is none here.
	@Nullable
	private static RevCommit parent(RevWalk walk, RevCommit commit)
			throws IOException {
		if (commit.getParentCount() == 0) {
			return null;
		}
		try {
			return walk.parseCommit(commit.getParent(0));
		} catch (MissingObjectException e) {
			return null;
		}
	}

	private static Changes.Change change(DiffEntry entry) {
		boolean gone = entry.getChangeType() == DiffEntry.ChangeType.DELETE;
		Changes.Kind kind = switch (entry.getChangeType()) {
			case ADD, COPY -> Changes.Kind.NEW;
			case DELETE -> Changes.Kind.DELETED;
			case RENAME -> Changes.Kind.RENAMED;
			case MODIFY -> Changes.Kind.CHANGED;
		};
		return new Changes.Change(gone ? entry.getOldPath()
				: entry.getNewPath(),
				kind == Changes.Kind.RENAMED ? entry.getOldPath() : null,
				kind,
				gone ? null : entry.getNewId().toObjectId(),
				gone ? entry.getOldMode() : entry.getNewMode());
	}

	/** A file of the commit id as it is shown; nothing can be taken back. */
	static Discard.Shown read(File folder, ObjectId id,
			Changes.Change change) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			try (RevWalk walk = new RevWalk(repository);
					ObjectReader reader = repository.newObjectReader()) {
				RevCommit commit = walk.parseCommit(id);
				RevCommit parent = parent(walk, commit);
				boolean link = change.mode() == FileMode.SYMLINK ||
						change.mode() == FileMode.GITLINK;
				boolean large = false;
				byte[] before = null;
				byte[] after = null;
				ObjectId old = parent != null &&
						change.kind() != Changes.Kind.NEW
						? Discard.blob(reader, parent, change.from() != null
								? change.from() : change.path())
						: null;
				if (!link) {
					for (ObjectId blob : new ObjectId[]{old, change.id()}) {
						if (blob == null) {
							continue;
						}
						ObjectLoader loader = reader.open(blob);
						if (loader.getSize() > FileDiff.LIMIT) {
							large = true;
						} else if (blob == old) {
							before = loader.getCachedBytes(FileDiff.LIMIT);
						} else {
							after = loader.getCachedBytes(FileDiff.LIMIT);
						}
					}
				}
				return new Discard.Shown(change, commit.getShortMessage(),
						id.copy(), null, before, after, large, link, false);
			}
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}
}
