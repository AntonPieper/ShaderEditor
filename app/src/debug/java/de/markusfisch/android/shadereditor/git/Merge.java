package de.markusfisch.android.shadereditor.git;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.diff.RawText;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheBuilder;
import org.eclipse.jgit.dircache.DirCacheCheckout;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.internal.storage.file.FileSnapshot;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.ObjectLoader;
import org.eclipse.jgit.lib.ObjectReader;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.RepositoryState;
import org.eclipse.jgit.merge.MergeFormatter;
import org.eclipse.jgit.merge.MergeResult;
import org.eclipse.jgit.merge.RecursiveMerger;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.revwalk.filter.RevFilter;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk.OperationType;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.filter.AndTreeFilter;
import org.eclipse.jgit.treewalk.filter.PathFilter;
import org.eclipse.jgit.treewalk.filter.PathFilterGroup;
import org.eclipse.jgit.treewalk.filter.TreeFilter;
import org.eclipse.jgit.util.FS;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.project.ConflictWords;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceText;

/**
 * A merge of what was fetched into the branch, without Android. Its state is
 * Git's alone: MERGE_HEAD, MERGE_MSG and the index. What Git merges here is
 * the same each time it is asked, so nothing else has to be kept but
 * {@link #TYPED}. For the queue of the projects.
 * <p>
 * While files are written, index.lock is there. With MERGE_HEAD beside it, a
 * process ended meanwhile: {@link #look} begins the same merge again, and what
 * was done by hand stays.
 */
@RequiresApi(26)
final class Merge {
	/** A file as one side has it; cut without a line break at its end. */
	record Side(ObjectId id, FileMode mode, long size, long time,
			boolean cut) {
	}

	/** What a conflict is decided for; BY_HAND is neither side's file. */
	enum Choice { OPEN, PHONE, THERE, BY_HAND }

	/**
	 * A file both sides changed; a side that deleted it is null. Both are
	 * where Git merged it and it is not as Git left it any more.
	 *
	 * @param base   the file before both, or null where neither had it
	 * @param is     what the folder has, or null where it has no such file
	 * @param own   that is neither a side's nor what the merge wrote
	 * @param marks the conflicts in it as Git marks them, also half ones;
	 *              where it is settled only those of this merge, which no
	 *              text shows: Undo may have brought them back
	 * @param text  they are decided in its text, which the editor can open
	 * @param settled Git has it in conflict no more, whatever is in it
	 */
	record Conflict(String path, ObjectId base, Side phone, Side there,
			Choice choice, ObjectId is, boolean own, int marks, boolean text,
			boolean settled) {
		/** Whether it can be taken as it is, once the person says so. */
		boolean keepable() {
			return own && marks == 0 && choice == Choice.OPEN;
		}

		/** Whether the editor has something to decide in it. */
		boolean inEditor() {
			return text && marks > 0;
		}
	}

	/** The commit of one side; id is what ends the other side's lines. */
	record Tip(String id, String title, long time) {
	}

	/**
	 * @param merged the other files of the merge, as Git merged them
	 * @param author who commits, "" if unknown
	 */
	record Look(Tip phone, Tip there, List<Conflict> conflicts,
			List<String> merged, String message, Changes.Author author,
			@Nullable String branch, @Nullable String into) {
		/** The first file to be decided in the editor, or null. */
		Conflict next() {
			for (Conflict conflict : conflicts) {
				if (conflict.inEditor()) {
					return conflict;
				}
			}
			return null;
		}

		/** All its files, by their paths in the library. */
		Set<ProjectPath> files(String repository) {
			List<String> paths = new ArrayList<>(merged);
			for (Conflict conflict : conflicts) {
				paths.add(conflict.path());
			}
			Set<ProjectPath> files = new HashSet<>();
			for (String path : paths) {
				ProjectParseResult<ProjectPath> file = ProjectPath.parse(
						repository + "/" + path);
				if (file.isSuccess()) {
					files.add(file.value());
				}
			}
			return files;
		}

		boolean decided() {
			for (Conflict conflict : conflicts) {
				if (conflict.choice() == Choice.OPEN) {
					return false;
				}
			}
			return true;
		}
	}

	// What Git makes of two commits.
	private record Plan(File repository, ObjectId head, ObjectId there,
			// With all three versions of the files in conflict.
			DirCache index,
			// What the folder gets, and its tree.
			DirCache folder, ObjectId tree,
			// The files in conflict, true for those with marks.
			Map<String, Boolean> conflicts,
			// All files that are not as in head, the conflicts too.
			Set<String> paths) {
	}

	// Gives its index, which has the versions of the files in conflict.
	private static final class Merger extends RecursiveMerger {
		Merger(Repository repository) {
			super(repository, true);
		}

		DirCache index() {
			return dircache;
		}
	}

	// In a repository's folder, the files of the merge that somebody typed in
	// before it got to write them: without marks, but not decided.
	private static final String TYPED = "MERGE_TYPED";
	// And the branch being merged, where it is one of this phone.
	static final String BRANCH = "MERGE_BRANCH";

	// The last one: a look, a choice and a commit ask for the same.
	private static Plan last;

	// Git's own comment at the end of the message, before their names.
	private static final String CONFLICTS = "\n# Conflicts:\n#\t";

	private Merge() {
	}

	/** Whether both have commits the other has not. */
	static boolean needed(Repository repository, ObjectId head,
			ObjectId there) throws IOException {
		try (RevWalk walk = new RevWalk(repository)) {
			RevCommit from = walk.parseCommit(head);
			RevCommit to = walk.parseCommit(there);
			return !walk.isMergedInto(from, to) &&
					!walk.isMergedInto(to, from);
		}
	}

	/** Fails while a merge is open, or what else Git on a PC has begun. */
	static void refuse(Repository repository)
			throws IOException, Repo.Failure {
		if (over(repository)) {
			// Its process ended right after the commit.
			end(repository);
		}
	}

	/**
	 * Fails as refuse does and writes nothing, for a thread beside the
	 * queue; whether the merge that Git still has open is committed.
	 */
	static boolean over(Repository repository)
			throws IOException, Repo.Failure {
		ObjectId there = there(repository);
		if (there != null) {
			ObjectId head = repository.resolve(Constants.HEAD);
			if (!committed(repository, head, there)) {
				throw new Repo.Failure(Repo.Problem.MERGE_OPEN, null);
			}
			return true;
		}
		RepositoryState state = repository.getRepositoryState();
		if (state != RepositoryState.SAFE) {
			throw new Repo.Failure(Repo.Problem.OTHER,
					new IOException(state.getDescription()));
		}
		return false;
	}

	// The commit being merged, or null.
	private static ObjectId there(Repository repository) throws IOException {
		List<ObjectId> heads = repository.readMergeHeads();
		if (heads == null || heads.isEmpty()) {
			return null;
		}
		if (heads.size() > 1) {
			throw new IOException("a merge of several branches");
		}
		return heads.get(0);
	}

	private static boolean committed(Repository repository, ObjectId head,
			ObjectId there) throws IOException {
		try (RevWalk walk = new RevWalk(repository)) {
			RevCommit commit = head != null ? walk.parseCommit(head) : null;
			return commit != null && commit.getParentCount() == 2 &&
					commit.getParent(1).equals(there);
		}
	}

	// The merge is over, its files are as they shall be, and HEAD is.
	private static void end(Repository repository) {
		lock(repository).delete();
		try (ObjectReader reader = repository.newObjectReader();
				RevWalk walk = new RevWalk(reader)) {
			DirCache index = repository.lockDirCache();
			try {
				settle(repository, index, DirCache.read(reader, walk.parseTree(
						repository.resolve(Constants.HEAD))));
			} finally {
				index.unlock();
			}
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			// The next pull makes the index anew.
			forget(repository);
		}
	}

	// Git's index becomes head and the merge is gone. The new index is whole
	// beside the old one before: a process that ends here leaves the merge
	// as it was, or nothing of it.
	private static void settle(Repository repository, DirCache index,
			DirCache head) throws IOException {
		DirCacheBuilder builder = index.builder();
		for (int i = 0; i < head.getEntryCount(); ++i) {
			DirCacheEntry entry = head.getEntry(i);
			// Knows the size and time of what is as before.
			DirCacheEntry known = index.getEntry(entry.getPathString());
			builder.add(entry.getLength() == 0 && known != null &&
					known.getStage() == 0 &&
					known.getRawMode() == entry.getRawMode() &&
					known.getObjectId().equals(entry.getObjectId())
					? known
					: entry);
		}
		builder.finish();
		index.write();
		forget(repository);
		if (!index.commit()) {
			throw new IOException("cannot write the index");
		}
	}

	private static void forget(Repository repository) {
		// Without the first there is no merge.
		for (String name : List.of(Constants.MERGE_HEAD, Constants.MERGE_MSG,
				"MERGE_MODE", "AUTO_MERGE", TYPED, BRANCH)) {
			new File(repository.getDirectory(), name).delete();
		}
	}

	/**
	 * What a merge of there gives where Git can do it alone and knows who
	 * commits: a commit to go forward to. Else the merge is open then, with its files in the folder,
	 * and this is null. The index is as HEAD.
	 *
	 * @param unsaved paths with text that is not saved, in NFC
	 * @param inTheWay gets the files that are in its way; nothing is
	 *                 touched then
	 */
	static ObjectId begin(Repository repository, ObjectId there,
			String message, Set<String> unsaved, List<String> inTheWay)
			throws IOException, Repo.Failure {
		Changes.keepWhole(repository);
		ObjectId head = repository.resolve(Constants.HEAD);
		Plan plan = plan(repository, head, there);
		for (String path : plan.paths()) {
			if (unsaved.contains(Normalizer.normalize(path,
					Normalizer.Form.NFC))) {
				throw new Repo.Failure(Repo.Problem.UNSAVED,
						new IOException(path));
			}
		}
		if (plan.conflicts().isEmpty() && Changes.author().known()) {
			return commit(repository, plan.tree(), head, there, message);
		}
		inTheWay.addAll(Repo.inTheWay(repository, head, plan.tree(),
				new ArrayList<>()));
		if (inTheWay.isEmpty()) {
			lay(repository, plan, plan.conflicts().isEmpty()
					? message + "\n"
					: message + "\n" + CONFLICTS + String.join("\n#\t",
							plan.conflicts().keySet()) + "\n");
		}
		return null;
	}

	// Write the merge into the folder; with message null it is open already.
	private static void lay(Repository repository, Plan plan, String message)
			throws IOException, Repo.Failure {
		DirCache index = repository.lockDirCache();
		boolean open = message == null;
		boolean whole = false;
		try (ObjectReader reader = repository.newObjectReader();
				RevWalk walk = new RevWalk(repository)) {
			DirCache head = DirCache.read(reader, walk.parseTree(plan.head()));
			DirCache there = DirCache.read(reader,
					walk.parseTree(plan.there()));
			if (!open) {
				repository.writeMergeCommitMsg(message);
				// There whole or not at all: from here on the merge is open.
				Path begun = new File(repository.getDirectory(),
						Constants.MERGE_HEAD + ".lock").toPath();
				Files.write(begun, (plan.there().name() + "\n").getBytes(
						StandardCharsets.US_ASCII));
				Files.move(begun, begun.resolveSibling(Constants.MERGE_HEAD),
						StandardCopyOption.ATOMIC_MOVE);
				open = true;
			}
			Map<String, DirCacheEntry> disk = disk(repository, plan.paths(),
					null);
			Set<String> write = new TreeSet<>();
			Set<String> typed = new TreeSet<>();
			for (String path : plan.paths()) {
				DirCacheEntry is = disk.get(path);
				if (is == null || same(is, head.getEntry(path))) {
					write.add(path);
				} else if (!same(is, plan.folder().getEntry(path)) &&
						!same(is, there.getEntry(path))) {
					// Changed since a process ended here: somebody's.
					typed.add(path);
				}
			}
			Files.write(new File(repository.getDirectory(), TYPED).toPath(),
					typed);
			write(repository, write, plan.folder(), plan.tree(), reader);
			DirCacheBuilder builder = index.builder();
			for (int i = 0; i < plan.index().getEntryCount(); ++i) {
				DirCacheEntry entry = plan.index().getEntry(i);
				if (entry.getStage() == 0 &&
						typed.contains(entry.getPathString())) {
					continue;
				}
				// Knows the size and time of what is as before.
				DirCacheEntry known = index.getEntry(entry.getPathString());
				builder.add(entry.getStage() == 0 && known != null &&
						!plan.paths().contains(entry.getPathString())
						? known
						: entry);
			}
			// Git could merge these, but the merge is not in them.
			typed.removeAll(plan.conflicts().keySet());
			for (String path : typed) {
				unmerged(builder, head.getEntry(path), DirCacheEntry.STAGE_2);
				unmerged(builder, there.getEntry(path),
						DirCacheEntry.STAGE_3);
			}
			whole = builder.commit();
			if (!whole) {
				throw new IOException("cannot write the index");
			}
		} finally {
			index.unlock();
			if (open && !whole) {
				// To be made whole by the next look.
				lock(repository).createNewFile();
			}
		}
	}

	private static void unmerged(DirCacheBuilder builder, DirCacheEntry of,
			int stage) {
		if (of != null) {
			DirCacheEntry entry = new DirCacheEntry(of.getRawPath(), stage);
			entry.setFileMode(of.getFileMode());
			entry.setObjectId(of.getObjectId());
			builder.add(entry);
		}
	}

	private static File lock(Repository repository) {
		return new File(repository.getDirectory(), "index.lock");
	}

	/** The merge open in folder. */
	static Look look(File folder) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			Plan plan = open(repository);
			if (lock(repository).exists()) {
				free(repository, plan.paths(), plan.folder());
				lock(repository).delete();
				lay(repository, plan, null);
			}
			DirCache index = repository.readDirCache();
			Set<String> paths = paths(plan, index, head(repository, plan));
			return look(repository, plan, index, paths,
					disk(repository, paths, null));
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	private static DirCache head(Repository repository, Plan plan)
			throws IOException {
		try (ObjectReader reader = repository.newObjectReader();
				RevWalk walk = new RevWalk(reader)) {
			return DirCache.read(reader, walk.parseTree(plan.head()));
		}
	}

	// The merge with what disk has of all its paths.
	private static Look look(Repository repository, Plan plan, DirCache index,
			Set<String> all, Map<String, DirCacheEntry> disk)
			throws IOException, Repo.Failure {
		Set<String> unmerged = unmerged(index);
		File typed = new File(repository.getDirectory(), TYPED);
		Set<String> undecided = typed.exists()
				? new HashSet<>(Files.readAllLines(typed.toPath()))
				: Set.of();
		// Git on a PC follows renames and may have others.
		Set<String> paths = new TreeSet<>(plan.conflicts().keySet());
		paths.addAll(unmerged);
		List<Conflict> conflicts = new ArrayList<>();
		try (RevWalk walk = new RevWalk(repository)) {
			for (String path : paths) {
				Boolean text = plan.conflicts().get(path);
				DirCache of = text != null ? plan.index() : index;
				Side phone = side(walk, of, path, DirCacheEntry.STAGE_2,
						plan.head(), plan.there(), text);
				Side there = side(walk, of, path, DirCacheEntry.STAGE_3,
						plan.there(), plan.head(), text);
				DirCacheEntry is = disk.get(path);
				File file = new File(repository.getWorkTree(), path);
				boolean lines = is != null &&
						is.getFileMode() != FileMode.SYMLINK &&
						!Boolean.FALSE.equals(text);
				int marks = 0;
				boolean opens = lines &&
						file.length() <= Document.MAX_BYTES &&
						ProjectPath.parse(path).isSuccess();
				if (lines) {
					String name = unmerged.contains(path)
							? ""
							: plan.there().name();
					try {
						marks = marks(file, StandardCharsets.UTF_8, name);
					} catch (CharacterCodingException e) {
						marks = marks(file, StandardCharsets.ISO_8859_1,
								name);
						opens = false;
					}
				}
				boolean marked = marks > 0;
				// Text is decided once its marks are gone; what never had
				// any when its place in the index is.
				boolean open = marked || unmerged.contains(path) &&
						(is == null || !Boolean.TRUE.equals(text) ||
								undecided.contains(path));
				conflicts.add(new Conflict(path, base(of, path), phone, there,
						open ? Choice.OPEN
								: same(is, phone) ? Choice.PHONE
								: same(is, there) ? Choice.THERE
								: Choice.BY_HAND,
						id(is), is != null && !same(is, phone) &&
								!same(is, there) &&
								!same(is, plan.folder().getEntry(path)),
						marks, opens && (marked || text != null),
						!unmerged.contains(path)));
			}
		}
		List<String> merged = new ArrayList<>();
		for (String path : all) {
			if (paths.contains(path)) {
				continue;
			}
			DirCacheEntry laid = (plan.paths().contains(path)
					? plan.folder()
					: index).getEntry(path);
			DirCacheEntry is = disk.get(path);
			if (same(is, laid) || laid != null &&
					laid.getFileMode() == FileMode.GITLINK) {
				merged.add(path);
			} else {
				conflicts.add(new Conflict(path, null, null, null, Choice.BY_HAND,
						id(is), is != null, 0, false, true));
			}
		}
		File named = new File(repository.getDirectory(), BRANCH);
		String[] written = named.isFile()
				? new String(Files.readAllBytes(named.toPath()),
						StandardCharsets.UTF_8).split("\n", 2)
				: new String[0];
		String branch = written.length == 2 &&
				written[0].equals(plan.there().name())
				? written[1]
				: null;
		return new Look(tip(repository, plan.head()),
				tip(repository, plan.there()), conflicts, merged,
				message(repository), Changes.author(), branch,
				branch != null ? repository.getBranch() : null);
	}

	private static ObjectId id(DirCacheEntry file) {
		return file != null ? file.getObjectId() : null;
	}

	private static Set<String> unmerged(DirCache index) {
		Set<String> paths = new TreeSet<>();
		for (int i = 0; i < index.getEntryCount(); ++i) {
			if (index.getEntry(i).getStage() != 0) {
				paths.add(index.getEntry(i).getPathString());
			}
		}
		return paths;
	}

	private static Plan open(Repository repository)
			throws IOException, Repo.Failure {
		ObjectId there = there(repository);
		if (there == null) {
			refuse(repository);
			throw new IOException("no merge is open");
		}
		return plan(repository, repository.resolve(Constants.HEAD), there);
	}

	private static Tip tip(Repository repository, ObjectId id)
			throws IOException {
		RevCommit commit = repository.parseCommit(id);
		return new Tip(id.name(), commit.getShortMessage(),
				commit.getCommitTime() * 1000L);
	}

	private static Side side(RevWalk walk, DirCache index, String path,
			int stage, ObjectId of, ObjectId other, Boolean text)
			throws IOException, Repo.Failure {
		int at = index.findEntry(path);
		for (int i = Math.max(at, 0); i < index.getEntryCount() &&
				index.getEntry(i).getPathString().equals(path); ++i) {
			DirCacheEntry entry = index.getEntry(i);
			if (entry.getStage() != stage) {
				continue;
			}
			if (entry.getFileMode() == FileMode.GITLINK) {
				throw new Repo.Failure(Repo.Problem.SUBMODULE,
						new IOException(path));
			}
			// The last commit of this side alone that changed it.
			walk.reset();
			walk.setTreeFilter(AndTreeFilter.create(PathFilter.create(path),
					TreeFilter.ANY_DIFF));
			walk.markStart(walk.parseCommit(of));
			walk.markUninteresting(walk.parseCommit(other));
			RevCommit commit = walk.next();
			walk.reset();
			walk.setTreeFilter(TreeFilter.ALL);
			ObjectLoader file = walk.getObjectReader().open(
					entry.getObjectId(), Constants.OBJ_BLOB);
			return new Side(entry.getObjectId(), entry.getFileMode(),
					file.getSize(),
					commit != null ? commit.getCommitTime() * 1000L : 0,
					Boolean.TRUE.equals(text) && cut(file));
		}
		return null;
	}

	private static ObjectId base(DirCache index, String path) {
		int at = index.findEntry(path);
		return at >= 0 && index.getEntry(at).getStage() ==
				DirCacheEntry.STAGE_1 ? index.getEntry(at).getObjectId() : null;
	}

	/** What the file before both, here and there says; null for none. */
	static ConflictWords words(File folder, ObjectId... ids)
			throws IOException, Repo.Failure {
		String[] texts = new String[3];
		try (Git git = Changes.repository(folder);
				ObjectReader reader = git.getRepository().newObjectReader()) {
			for (int i = 0; i < ids.length; ++i) {
				if (ids[i] == null) {
					continue;
				}
				texts[i] = SourceText.decode(reader.open(ids[i])
						.getCachedBytes((int) Document.MAX_BYTES));
				if (texts[i] == null) {
					throw new IOException(ids[i].name());
				}
			}
		}
		return new ConflictWords(texts[0], texts[1] != null ? texts[1] : "",
				texts[2] != null ? texts[2] : "");
	}

	private static boolean cut(ObjectLoader file) throws IOException {
		if (file.getSize() == 0 || file.getSize() > Document.MAX_BYTES) {
			return false;
		}
		byte[] bytes = file.getCachedBytes();
		return bytes[bytes.length - 1] != '\n';
	}

	private static boolean same(DirCacheEntry file, Side side) {
		return file == null || side == null
				? file == null && side == null
				: file.getObjectId().equals(side.id()) &&
				(file.getFileMode() == FileMode.SYMLINK) ==
						(side.mode() == FileMode.SYMLINK);
	}

	static boolean same(DirCacheEntry file, DirCacheEntry other) {
		return file == null || other == null
				? file == other
				: file.getObjectId().equals(other.getObjectId()) &&
				(file.getFileMode() == FileMode.SYMLINK) ==
						(other.getFileMode() == FileMode.SYMLINK);
	}

	// The conflicts in text as Git marks them, those of Conflicts.of(, name);
	// half a one counts.
	private static int marks(File text, Charset charset, String name)
			throws IOException {
		boolean every = name.isEmpty();
		int begun = 0;
		int ended = 0;
		try (BufferedReader lines = Files.newBufferedReader(text.toPath(),
				charset)) {
			for (String line; (line = lines.readLine()) != null; ) {
				if (every && line.startsWith("<<<<<<< ")) {
					++begun;
				} else if (every ? line.startsWith(">>>>>>> ")
						: Conflicts.ends(line, name)) {
					++ended;
				}
			}
		}
		return Math.max(begun, ended);
	}

	// The files in conflict that index, as it was at, has, and the commit
	// being merged.
	private record Undecided(File index, FileSnapshot at, Set<String> paths,
			String there) {
	}

	private static volatile Undecided undecided;

	/**
	 * As ProjectStore.undecided, of path, in NFC, of the repository at
	 * folder: all where Git has it in conflict still, else those of this
	 * merge. The builds ask it of each file they read, on their thread.
	 */
	static String undecided(File folder, String path) {
		File git = new File(folder, Constants.DOT_GIT);
		File merged = new File(git, Constants.MERGE_HEAD);
		if (!merged.exists()) {
			return null;
		}
		File index = new File(git, "index");
		Undecided known = undecided;
		try {
			if (known == null || !known.index().equals(index) ||
					known.at().isModified(index)) {
				FileSnapshot at = FileSnapshot.save(index);
				Set<String> paths = new HashSet<>();
				for (String open : unmerged(DirCache.read(index,
						FS.DETECTED))) {
					paths.add(Normalizer.normalize(open,
							Normalizer.Form.NFC));
				}
				// Git writes it before the index.
				known = new Undecided(index, at, paths, Files.readAllLines(
						merged.toPath()).get(0));
				undecided = known;
			}
			return known.paths().contains(path) ? "" : known.there();
		} catch (IOException | RuntimeException e) {
			// Nothing says that it is settled.
			return "";
		}
	}

	/** As ProjectStore.isMerging, of path, in NFC: whether a look has it. */
	static boolean lists(File folder, String path) {
		String undecided = undecided(folder, path);
		if (undecided == null || undecided.isEmpty()) {
			return undecided != null;
		}
		try (Git git = Changes.repository(folder)) {
			for (String one : open(git.getRepository()).conflicts()
					.keySet()) {
				if (Normalizer.normalize(one, Normalizer.Form.NFC)
						.equals(path)) {
					return true;
				}
			}
			return false;
		} catch (IOException | RuntimeException | Repo.Failure e) {
			// Nothing says that it is not.
			return true;
		}
	}

	/**
	 * The file at path as the merge wrote it, with all its conflicts, which
	 * Git has again where the file was settled.
	 */
	static String reopen(File folder, String path) throws Repo.Failure {
		try (Git git = Changes.repository(folder);
				ObjectReader reader = git.getRepository().newObjectReader()) {
			Repository repository = git.getRepository();
			Plan plan = open(repository);
			DirCacheEntry entry = plan.folder().getEntry(path);
			String text = entry != null
					? SourceText.decode(reader.open(entry.getObjectId())
							.getBytes())
					: null;
			if (text == null) {
				throw new IOException(path);
			}
			if (!unmerged(repository.readDirCache()).contains(path)) {
				DirCache index = repository.lockDirCache();
				try {
					DirCacheBuilder builder = index.builder();
					for (DirCache from : List.of(index, plan.index())) {
						for (int i = 0; i < from.getEntryCount(); ++i) {
							DirCacheEntry of = from.getEntry(i);
							if (of.getPathString().equals(path) ==
									(from != index)) {
								builder.add(of);
							}
						}
					}
					if (!builder.commit()) {
						throw new IOException("cannot write the index");
					}
				} finally {
					index.unlock();
				}
			}
			return text;
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// The message without Git's own comment; a line of the person's may
	// begin with # too.
	private static String message(Repository repository) throws IOException {
		String kept = repository.readMergeCommitMsg();
		if (kept == null) {
			return "";
		}
		int comment = kept.lastIndexOf(CONFLICTS);
		return (comment < 0 ? kept : kept.substring(0, comment)).trim();
	}

	/** Keep message for the commit of the merge in folder. */
	static void keepMessage(File folder, String message) {
		File git = new File(folder, Constants.DOT_GIT);
		if (!new File(git, Constants.MERGE_HEAD).exists()) {
			return;
		}
		try {
			Files.write(new File(git, Constants.MERGE_MSG).toPath(),
					message.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			// The sheet has it still.
		}
	}

	/**
	 * Take the whole file of one side; it can be chosen again. Where the
	 * file is not as conflict has it any more, nothing is written.
	 */
	static void choose(File folder, Conflict conflict, boolean there)
			throws Repo.Failure {
		take(folder, conflict, there ? Choice.THERE : Choice.PHONE);
	}

	/** Take the file as it is, marks and all, as git add does. */
	static void keep(File folder, Conflict conflict) throws Repo.Failure {
		take(folder, conflict, Choice.BY_HAND);
	}

	private static void take(File folder, Conflict conflict, Choice choice)
			throws Repo.Failure {
		try (Git git = Changes.repository(folder);
				ObjectReader reader = git.getRepository().newObjectReader();
				ObjectInserter into =
						git.getRepository().newObjectInserter()) {
			Repository repository = git.getRepository();
			Plan plan = open(repository);
			String path = conflict.path();
			boolean keep = choice == Choice.BY_HAND;
			DirCacheEntry entry = disk(repository, Set.of(path),
					keep ? into : null).get(path);
			if (!Objects.equals(id(entry), conflict.is())) {
				throw new Repo.Failure(Repo.Problem.CHANGED, null);
			}
			into.flush();
			boolean there = choice == Choice.THERE;
			if (!keep) {
				Side side = there ? conflict.there() : conflict.phone();
				entry = side != null ? new DirCacheEntry(path) : null;
				if (side != null) {
					entry.setFileMode(side.mode());
					entry.setObjectId(side.id());
				}
			}
			DirCache chosen = DirCache.newInCore();
			DirCacheBuilder builder = chosen.builder();
			if (entry != null) {
				builder.add(entry);
			}
			builder.finish();
			free(repository, Set.of(path), chosen);
			DirCache index = repository.lockDirCache();
			try {
				DirCacheEditor editor = index.editor();
				editor.add(new DirCacheEditor.DeletePath(path));
				if (!keep) {
					write(repository, Set.of(path), chosen,
							there ? plan.there() : plan.head(), reader);
				}
				editor.finish();
				if (entry != null) {
					editor = index.editor();
					editor.add(new DirCacheEditor.PathEdit(path) {
						@Override
						public void apply(DirCacheEntry entry) {
							entry.copyMetaData(chosen.getEntry(0));
						}
					});
					editor.finish();
				}
				index.write();
				if (!index.commit()) {
					throw new IOException("cannot write the index");
				}
			} finally {
				index.unlock();
			}
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	/**
	 * End the merge without a commit: its files are as in the last one
	 * again, all others stay.
	 */
	static void abort(File folder) throws Repo.Failure {
		try (Git git = Changes.repository(folder);
				ObjectReader reader = git.getRepository().newObjectReader();
				RevWalk walk = new RevWalk(reader)) {
			Repository repository = git.getRepository();
			Plan plan = open(repository);
			DirCache head = DirCache.read(reader, walk.parseTree(plan.head()));
			Set<String> paths = ofMerge(repository, plan, head);
			free(repository, paths, head);
			DirCache index = repository.lockDirCache();
			boolean over = false;
			try {
				write(repository, paths, head, plan.head(), reader);
				settle(repository, index, head);
				over = true;
			} finally {
				index.unlock();
				if (!over) {
					lock(repository).createNewFile();
				}
			}
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// The files that the merge wrote. What Git on a PC has staged beside them
	// is not the merge's, unless it followed a rename: then it has no place
	// for the old name, and the change is in a file that is as staged.
	private static Set<String> ofMerge(Repository repository, Plan plan,
			DirCache head) throws IOException, Repo.Failure {
		DirCache index = repository.readDirCache();
		Set<String> paths = new TreeSet<>(plan.paths());
		paths.addAll(unmerged(index));
		for (String path : plan.conflicts().keySet()) {
			if (head.getEntry(path) == null && index.getEntry(path) == null) {
				Set<String> staged = new TreeSet<>();
				differing(head, index, staged);
				staged.removeAll(paths);
				disk(repository, staged, null).forEach((name, is) -> {
					if (same(is, index.getEntry(name))) {
						paths.add(name);
					}
				});
				break;
			}
		}
		return paths;
	}

	// Fails where a file stands in place of a folder that a file of to at
	// paths needs; nothing is written then.
	private static void free(Repository repository, Set<String> paths,
			DirCache to) throws Repo.Failure {
		for (String path : paths) {
			for (int end = to.getEntry(path) != null ? path.indexOf('/') : -1;
					end > 0; end = path.indexOf('/', end + 1)) {
				String folder = path.substring(0, end);
				Path there = new File(repository.getWorkTree(), folder)
						.toPath();
				if (!paths.contains(folder) &&
						Files.exists(there, LinkOption.NOFOLLOW_LINKS) &&
						!Files.isDirectory(there, LinkOption.NOFOLLOW_LINKS)) {
					throw new Repo.Failure(Repo.Problem.IN_PLACE_OF_FOLDER,
							new IOException(folder));
				}
			}
		}
	}

	// What the commit takes: what Git merges here, and what is staged.
	private static Set<String> paths(Plan plan, DirCache index,
			DirCache head) {
		Set<String> paths = new TreeSet<>(plan.paths());
		differing(index, head, paths);
		differing(head, index, paths);
		return paths;
	}

	private static void differing(DirCache index, DirCache other,
			Set<String> paths) {
		for (int i = 0; i < index.getEntryCount(); ++i) {
			DirCacheEntry entry = index.getEntry(i);
			DirCacheEntry there = other.getEntry(entry.getPathString());
			if (entry.getStage() != 0 || there == null ||
					!there.getObjectId().equals(entry.getObjectId()) ||
					!there.getFileMode().equals(entry.getFileMode())) {
				paths.add(entry.getPathString());
			}
		}
	}

	/**
	 * Commit the merge as its files are now; other files that are changed
	 * stay so. Where it is not as seen any more, nothing is committed.
	 * Its author is {@link Changes#author}, who has to be known.
	 *
	 * @param unsaved paths with text that is not saved, in NFC
	 * @return the commits that no remote has
	 */
	static int commit(File folder, Look seen, String message,
			Set<String> unsaved) throws Repo.Failure {
		try (Git git = Changes.repository(folder)) {
			Repository repository = git.getRepository();
			Changes.keepWhole(repository);
			Plan plan = open(repository);
			ObjectId tree;
			try (ObjectInserter into = repository.newObjectInserter()) {
				DirCache head = head(repository, plan);
				DirCache index = repository.readDirCache();
				Set<String> paths = paths(plan, index, head);
				// Read once: what is compared is what is committed.
				Map<String, DirCacheEntry> disk = disk(repository, paths,
						into);
				Look look = look(repository, plan, index, paths, disk);
				if (!look.decided() ||
						!look.conflicts().equals(seen.conflicts()) ||
						!look.merged().equals(seen.merged())) {
					throw new Repo.Failure(Repo.Problem.CHANGED, null);
				}
				for (String path : paths) {
					if (unsaved.contains(Normalizer.normalize(path,
							Normalizer.Form.NFC))) {
						throw new Repo.Failure(Repo.Problem.UNSAVED,
								new IOException(path));
					}
				}
				tree = tree(plan, head, paths, disk, into);
				into.flush();
			}
			ObjectId id = commit(repository, tree, plan.head(), plan.there(),
					message);
			Changes.advance(repository, plan.head(), id,
					author(), Changes.title(message));
			// Committed: what comes now only tidies up.
			end(repository);
			return Changes.waiting(repository, id);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			throw Repo.local(e);
		}
	}

	// The merge with the files at paths as disk has them.
	private static ObjectId tree(Plan plan, DirCache head, Set<String> paths,
			Map<String, DirCacheEntry> disk, ObjectInserter into)
			throws IOException {
		DirCache tree = DirCache.newInCore();
		DirCacheBuilder builder = tree.builder();
		for (int i = 0; i < plan.folder().getEntryCount(); ++i) {
			DirCacheEntry entry = plan.folder().getEntry(i);
			if (!paths.contains(entry.getPathString()) ||
					entry.getFileMode() == FileMode.GITLINK) {
				builder.add(entry);
			}
		}
		for (DirCacheEntry file : disk.values()) {
			String path = file.getPathString();
			// The phone knows no executable files.
			for (DirCacheEntry known : new DirCacheEntry[]{
					head.getEntry(path), plan.folder().getEntry(path)}) {
				if (known != null &&
						known.getFileMode() == FileMode.EXECUTABLE_FILE &&
						file.getFileMode() != FileMode.SYMLINK) {
					file.setFileMode(known.getFileMode());
				}
			}
			builder.add(file);
		}
		builder.finish();
		return tree.writeTree(into);
	}

	private static ObjectId commit(Repository repository, ObjectId tree,
			ObjectId head, ObjectId there, String message)
			throws IOException, Repo.Failure {
		PersonIdent author = author();
		CommitBuilder commit = new CommitBuilder();
		commit.setTreeId(tree);
		commit.setParentIds(head, there);
		commit.setAuthor(author);
		commit.setCommitter(author);
		commit.setMessage(message.trim() + "\n");
		try (ObjectInserter into = repository.newObjectInserter()) {
			ObjectId id = into.insert(commit);
			into.flush();
			return id;
		}
	}

	private static PersonIdent author() throws IOException, Repo.Failure {
		Changes.Author author = Changes.author();
		if (!author.known()) {
			throw new IOException("nobody is named who commits");
		}
		return new PersonIdent(author.name(), author.mail());
	}

	private static Plan plan(Repository repository, ObjectId head,
			ObjectId there) throws IOException, Repo.Failure {
		Plan before = last;
		if (before != null && before.head().equals(head) &&
				before.there().equals(there) &&
				before.repository().equals(repository.getDirectory())) {
			return before;
		}
		Merger merger = new Merger(repository);
		try (ObjectInserter into = merger.getObjectInserter();
				RevWalk walk = new RevWalk(repository)) {
			walk.setRevFilter(RevFilter.MERGE_BASE);
			walk.markStart(walk.parseCommit(head));
			walk.markStart(walk.parseCommit(there));
			// Unless Pull und Push of a new repository was asked for.
			if (walk.next() == null && !new File(repository.getDirectory(),
					Repo.JOINING).isFile()) {
				throw new Repo.Failure(Repo.Problem.UNRELATED, null);
			}
			merger.merge(head, there);
			DirCache index = merger.index();
			Map<String, Boolean> conflicts = new TreeMap<>();
			DirCache folder = DirCache.newInCore();
			DirCacheBuilder builder = folder.builder();
			for (int i = 0; i < index.getEntryCount(); ) {
				DirCacheEntry entry = index.getEntry(i);
				if (entry.getStage() == 0) {
					builder.add(entry);
					++i;
					continue;
				}
				String path = entry.getPathString();
				DirCacheEntry[] versions = new DirCacheEntry[4];
				for (; i < index.getEntryCount() && index.getEntry(i)
						.getPathString().equals(path); ++i) {
					versions[index.getEntry(i).getStage()] =
							index.getEntry(i);
				}
				builder.add(inFolder(merger, versions, there, into,
						conflicts));
			}
			builder.finish();
			ObjectId tree = folder.writeTree(into);
			into.flush();
			Set<String> paths = new TreeSet<>(conflicts.keySet());
			DirCache was = DirCache.read(walk.getObjectReader(),
					repository.parseCommit(head).getTree());
			differing(was, folder, paths);
			differing(folder, was, paths);
			last = new Plan(repository.getDirectory(), head, there, index,
					folder, tree, conflicts, paths);
			return last;
		}
	}

	// The file the folder gets for one in conflict, as Git leaves it: text
	// with both versions marked, else the phone's, or the only one.
	private static DirCacheEntry inFolder(Merger merger,
			DirCacheEntry[] versions, ObjectId there, ObjectInserter into,
			Map<String, Boolean> conflicts)
			throws IOException, Repo.Failure {
		DirCacheEntry phone = versions[DirCacheEntry.STAGE_2];
		DirCacheEntry other = versions[DirCacheEntry.STAGE_3];
		DirCacheEntry one = phone != null ? phone : other;
		String path = one.getPathString();
		for (DirCacheEntry version : versions) {
			if (version != null && version.getFileMode() == FileMode.GITLINK) {
				throw new Repo.Failure(Repo.Problem.SUBMODULE,
						new IOException(path));
			}
		}
		MergeResult<?> result = merger.getMergeResults().get(path);
		// A file here and a folder there has none.
		if (result == null && (phone == null || other == null)) {
			throw new Repo.Failure(Repo.Problem.FILE_AND_FOLDER,
					new IOException(path));
		}
		boolean text = phone != null && other != null && result != null &&
				!result.getSequences().isEmpty() &&
				phone.getFileMode() != FileMode.SYMLINK &&
				other.getFileMode() != FileMode.SYMLINK;
		DirCacheEntry entry = new DirCacheEntry(path);
		entry.setFileMode(one.getFileMode());
		entry.setObjectId(one.getObjectId());
		if (text) {
			ByteArrayOutputStream marked = new ByteArrayOutputStream();
			@SuppressWarnings("unchecked")
			MergeResult<RawText> lines = (MergeResult<RawText>) result;
			new MergeFormatter().formatMerge(marked, lines,
					List.of("BASE", Constants.HEAD, there.name()),
					StandardCharsets.UTF_8);
			entry.setObjectId(into.insert(Constants.OBJ_BLOB,
					withoutBom(marked.toByteArray())));
		}
		conflicts.put(path, text);
		return entry;
	}
	// A byte order mark behind Git's first marks would begin the text once
	// these are gone, by hand too, and no file is saved with it.
	private static byte[] withoutBom(byte[] marked) {
		String text = new String(marked, StandardCharsets.ISO_8859_1);
		int end = text.startsWith("<<<<<<< ") ? text.indexOf("\n>>>>>>> ") : 0;
		return (text.substring(0, end).replace("\n\u00EF\u00BB\u00BF", "\n") +
				text.substring(end)).getBytes(StandardCharsets.ISO_8859_1);
	}


	// The files at paths that the folder has, as git add reads them; their
	// content goes into into, unless that is null.
	static Map<String, DirCacheEntry> disk(Repository repository,
			Set<String> paths, ObjectInserter into)
			throws IOException, Repo.Failure {
		Map<String, DirCacheEntry> files = new HashMap<>();
		if (paths.isEmpty()) {
			return files;
		}
		try (TreeWalk walk = new TreeWalk(repository)) {
			walk.setOperationType(OperationType.CHECKIN_OP);
			FileTreeIterator folder = new FileTreeIterator(repository);
			walk.addTree(folder);
			// With it the folder knows the walk, and so its attributes.
			walk.addTree(new DirCacheIterator(Changes.index(repository)));
			folder.setDirCacheIterator(walk, 1);
			walk.setFilter(PathFilterGroup.createFromStrings(paths));
			while (walk.next()) {
				if (walk.isSubtree()) {
					walk.enterSubtree();
					continue;
				}
				String path = walk.getPathString();
				FileMode mode = walk.getFileMode(0);
				if (!paths.contains(path) || mode == FileMode.GITLINK ||
						mode == FileMode.MISSING) {
					continue;
				}
				DirCacheEntry entry = new DirCacheEntry(path);
				entry.setFileMode(mode == FileMode.SYMLINK
						? mode
						: FileMode.REGULAR_FILE);
				entry.setObjectId(walk.getObjectId(0));
				if (into != null) {
					Changes.insert(walk.getTree(0, FileTreeIterator.class),
							entry.getObjectId(), into);
				}
				files.put(path, entry);
			}
		}
		return files;
	}

	// Make the files at paths what to has there, whose attributes are those
	// of tree; each is there whole or not at all.
	static void write(Repository repository, Set<String> paths,
			DirCache to, ObjectId tree, ObjectReader reader)
			throws IOException {
		File top = repository.getWorkTree();
		List<DirCacheEntry> files = new ArrayList<>();
		for (String path : paths) {
			DirCacheEntry entry = to.getEntry(path);
			if (entry != null) {
				files.add(entry);
				continue;
			}
			File file = new File(top, path);
			// Not there also where its folder is a file by now.
			if (Files.isSymbolicLink(file.toPath()) ||
					file.exists() && !file.isDirectory()) {
				Files.delete(file.toPath());
			}
			// Folders go with their last file, as Git has none that are empty.
			for (File up = file.getParentFile(); !Objects.equals(up, top) &&
					up.isDirectory() && up.delete(); ) {
				up = up.getParentFile();
			}
		}
		try (RevWalk walk = new RevWalk(reader)) {
			for (DirCacheEntry entry : files) {
				if (entry.getFileMode() == FileMode.GITLINK) {
					continue;
				}
				String path = entry.getPathString();
				Files.createDirectories(new File(top, path).getParentFile()
						.toPath());
				DirCacheCheckout.CheckoutMetadata as = null;
				try (TreeWalk at = TreeWalk.forPath(repository, path,
						walk.parseTree(tree))) {
					if (at != null) {
						as = new DirCacheCheckout.CheckoutMetadata(
								at.getEolStreamType(
										OperationType.CHECKOUT_OP), null);
					}
				}
				DirCacheCheckout.checkoutEntry(repository, entry, reader,
						false, as);
			}
		}
	}
}
