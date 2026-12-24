package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.Status;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;

public class MergeTest {
	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};
	private static final byte[] SUN = {0, 1, 2}, STAR = {0, 3}, RAIN = {0, 4};

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	// Where the author of the other side works, and the folder of the app.
	private File work;
	private File here;
	private File served;
	private Git author;

	@Before
	public void cloneOnce() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		Changes.keep(new Changes.Author("anna", "anna@example.org"));
		served = temporary.newFolder("sky.git");
		Git.init().setBare(true).setDirectory(served).call().close();
		work = temporary.newFolder("work");
		author = Git.cloneRepository().setURI(served.toURI().toString())
				.setDirectory(work).call();
		put(work, "sun.frag", "one\ntwo\nthree\n");
		put(work, "gone here.frag", "a\n");
		put(work, "gone there.frag", "b\n");
		put(work, "lib/calm.glsl", "calm\n");
		Files.write(new File(work, "paper.png").toPath(), SUN);
		publish();
		here = new File(temporary.getRoot(), "here");
		Repo.clone(served.toURI().toString(), here, QUIET);
	}

	@After
	public void close() {
		author.close();
	}

	@Test
	public void whatGitCanMergeItMerges() throws Exception {
		put(work, "sun.frag", "one\ntwo\nthree there\n");
		put(work, "new/there.frag", "there\n");
		assertTrue(new File(work, "lib/calm.glsl").delete());
		ObjectId there = publish();
		put(here, "sun.frag", "one here\ntwo\nthree\n");
		ObjectId mine = commit();
		put(here, "other.frag", "not committed");

		assertEquals(new Repo.Pulled(3, List.of(), true, false), pull());
		assertEquals("one here\ntwo\nthree there\n", read("sun.frag"));
		assertFalse(new File(here, "lib").exists());
		RevCommit merge = head(here);
		assertArrayEquals(new ObjectId[]{mine, there}, merge.getParents());
		assertTrue(merge.getFullMessage(), merge.getFullMessage().matches(
				"Merge branch '\\w+' of .*sky\n"));
		assertEquals("anna", merge.getAuthorIdent().getName());
		assertEquals(Set.of("other.frag"), status().getUntracked());
		assertTrue(status().getUncommittedChanges().isEmpty());
		assertEquals(2, Repo.push(here, QUIET).commits());
		assertEquals(merge, head(served));
	}

	@Test
	public void everyKindOfConflictIsDecidedAndCommitted() throws Exception {
		conflicts();
		put(here, "other.frag", "not committed");
		assertEquals(new Repo.Pulled(0, List.of(), false, true), pull());

		Merge.Look look = Merge.look(here);
		assertEquals("here", look.phone().title());
		assertEquals("there", look.there().title());
		assertEquals(List.of("both.frag", "gone here.frag", "gone there.frag",
				"paper.png", "sun.frag"), look.conflicts().stream()
				.map(Merge.Conflict::path).toList());
		assertEquals(List.of("lib/calm.glsl", "new.frag"), look.merged());
		assertTrue(look.message(), look.message().startsWith("Merge branch '"));
		assertFalse(look.message().contains("Conflicts"));
		for (Merge.Conflict conflict : look.conflicts()) {
			assertEquals(conflict.path(), Merge.Choice.OPEN,
					conflict.choice());
		}
		assertNull(look.conflicts().get(1).phone());
		assertNull(look.conflicts().get(2).there());
		assertEquals(RAIN.length, look.conflicts().get(3).there().size());
		assertTrue(look.conflicts().get(3).there().time() > 0);
		// As Git leaves it, for whoever goes on with it on a PC.
		assertEquals("one\n<<<<<<< HEAD\ntwo here\n=======\ntwo there\n" +
				">>>>>>> " + head(work).name() + "\nthree\n",
				read("sun.frag"));
		assertEquals(5, status().getConflicting().size());
		problem(Repo.Problem.CHANGED, () -> Merge.commit(here, look, "x",
				Set.of()));

		choose("sun.frag", true);
		assertEquals("one\ntwo there\nthree\n", read("sun.frag"));
		choose("sun.frag", false);
		choose("both.frag", true);
		choose("gone here.frag", false);
		choose("gone there.frag", true);
		assertFalse(new File(here, "gone there.frag").exists());
		choose("gone there.frag", false);
		assertEquals("b here\n", read("gone there.frag"));
		choose("paper.png", true);
		Merge.Look decided = Merge.look(here);
		assertTrue(decided.decided());
		assertEquals(List.of(Merge.Choice.THERE, Merge.Choice.PHONE,
				Merge.Choice.PHONE, Merge.Choice.THERE, Merge.Choice.PHONE),
				decided.conflicts().stream().map(Merge.Conflict::choice)
						.toList());

		ObjectId mine = head(here);
		Merge.keepMessage(here, "Sun and rain");
		assertEquals("Sun and rain", Merge.look(here).message());
		assertEquals(2, Merge.commit(here, decided, "Sun and rain",
				Set.of()));
		RevCommit merge = head(here);
		assertArrayEquals(new ObjectId[]{mine, head(work)},
				merge.getParents());
		assertEquals("Sun and rain\n", merge.getFullMessage());
		assertEquals("one\ntwo here\nthree\n", read("sun.frag"));
		assertFalse(new File(here, "gone here.frag").exists());
		assertArrayEquals(RAIN, Files.readAllBytes(
				new File(here, "paper.png").toPath()));
		assertEquals("calm there\n", read("lib/calm.glsl"));
		assertTrue(status().getUncommittedChanges().isEmpty());
		assertEquals(Set.of("other.frag"), status().getUntracked());
		assertTrue(Changes.look(here, Set.of()).files().size() == 1);
		assertEquals(2, Repo.push(here, QUIET).commits());
		assertEquals(merge, head(served));
	}

	@Test
	public void abortTouchesOnlyTheFilesOfTheMerge() throws Exception {
		conflicts();
		put(here, "other.frag", "not committed");
		// Changed here only, so in nobody's way.
		put(here, "mine.frag", "changed again");
		pull();
		choose("sun.frag", true);
		choose("gone there.frag", true);
		put(here, "gone here.frag", "typed");
		ObjectId mine = head(here);
		Merge.abort(here);
		assertEquals(mine, head(here));
		assertEquals("one\ntwo here\nthree\n", read("sun.frag"));
		assertEquals("b here\n", read("gone there.frag"));
		assertEquals("calm\n", read("lib/calm.glsl"));
		assertFalse(new File(here, "gone here.frag").exists());
		assertFalse(new File(here, "new.frag").exists());
		assertArrayEquals(STAR, Files.readAllBytes(
				new File(here, "paper.png").toPath()));
		assertEquals("not committed", read("other.frag"));
		assertEquals(Set.of("mine.frag"), status().getModified());
		assertEquals(Set.of("other.frag"), status().getUntracked());
		// And it can begin again.
		assertTrue(pull().open());
	}

	@Test
	public void whatIsInItsWayStopsItBeforeItBegins() throws Exception {
		conflicts();
		put(here, "sun.frag", "not committed");
		put(here, "new.frag", "never committed");
		assertEquals(new Repo.Pulled(0, List.of("new.frag", "sun.frag"),
				false, false), pull());
		nothingHasBegun();
		assertEquals("not committed", read("sun.frag"));
		assertEquals("never committed", read("new.frag"));
		assertTrue(new File(here, "new.frag").delete());
		put(here, "sun.frag", "one\ntwo here\nthree\n");

		Repo.Failure unsaved = problem(Repo.Problem.UNSAVED,
				() -> Repo.merge(here, Set.of("mine.frag", "sun.frag")));
		assertEquals("sun.frag", unsaved.getMessage());
		nothingHasBegun();
		assertTrue(Repo.merge(here, Set.of("mine.frag")).open());
	}

	@Test
	public void aMergeCutWhileItBeginsIsMadeWhole() throws Exception {
		conflicts();
		File index = new File(here, ".git/index");
		pull();
		Merge.abort(here);
		byte[] before = Files.readAllBytes(index.toPath());
		pull();
		// Neither the index nor some files were written yet, and one was
		// typed in since.
		Files.write(index.toPath(), before);
		assertTrue(new File(here, ".git/index.lock").createNewFile());
		put(here, "sun.frag", "one\ntwo here\nthree\n");
		put(here, "lib/calm.glsl", "calm\n");
		assertTrue(new File(here, "new.frag").delete());
		put(here, "both.frag", "typed\n");
		put(here, "lib/._calm.glsl123.tmp", "half");

		// The line under the path says it, and nothing forgets it.
		problem(Repo.Problem.MERGE_OPEN, () -> Changes.look(here, Set.of()));
		problem(Repo.Problem.MERGE_OPEN, () -> Repo.fetch(here, QUIET));
		problem(Repo.Problem.MERGE_OPEN, () -> Repo.push(here, QUIET));
		Merge.Look look = Merge.look(here);
		assertEquals(5, status().getConflicting().size());
		assertFalse(new File(here, ".git/index.lock").exists());
		assertTrue(read("sun.frag").contains("<<<<<<< HEAD"));
		assertEquals("calm there\n", read("lib/calm.glsl"));
		assertFalse(new File(here, "lib/._calm.glsl123.tmp").exists());
		assertEquals("there\n", read("new.frag"));
		assertEquals("typed\n", read("both.frag"));
		assertEquals(Merge.Choice.BY_HAND, look.conflicts().get(0).choice());
		assertEquals(Merge.Choice.OPEN, look.conflicts().get(4).choice());
	}

	// Between the index of a merge and its MERGE_HEAD nothing has begun.
	@Test
	public void aLockAloneIsNoMerge() throws Exception {
		conflicts();
		assertTrue(new File(here, ".git/index.lock").createNewFile());
		Files.writeString(new File(here, ".git/MERGE_MSG").toPath(), "x");
		assertTrue(pull().open());
	}

	// Deleted by the person at any moment of the fetch, it stays deleted.
	@Test
	public void aFolderDeletedWhileItIsFetchedDoesNotComeBack()
			throws Exception {
		int[] calls = {0};
		int deleted = 0;
		for (int at = 1; calls[0] >= at - 1; ++at) {
			File gone = new File(temporary.getRoot(), "gone" + at);
			// Without a pack: Windows deletes none that is open.
			try (Git git = Git.init().setDirectory(gone).call()) {
				git.remoteAdd().setName("origin").setUri(new URIish(
						served.toURI().toString())).call();
			}
			int when = at;
			boolean[] whole = {false};
			calls[0] = 0;
			try {
				Repo.fetch(gone, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
					}

					@Override
					public boolean cancelled() {
						if (++calls[0] == when) {
							Repo.delete(gone);
							whole[0] = !gone.exists();
						}
						return false;
					}
				});
			} catch (Repo.Failure e) {
				// There is no repository any more.
			}
			if (whole[0]) {
				++deleted;
				assertFalse("call " + at, gone.exists());
			}
		}
		assertTrue(deleted > 0);
	}

	// Git calls a folder without HEAD no repository; it is the person's.
	@Test
	public void aDamagedRepositoryIsLeftAsItIs() throws Exception {
		assertTrue(new File(here, ".git/HEAD").delete());
		problem(Repo.Problem.OTHER, () -> Repo.fetch(here, QUIET));
		assertTrue(new File(here, ".git/config").exists());
		assertTrue(new File(here, ".git/objects").exists());
		assertTrue(new File(here, "sun.frag").exists());
	}

	@Test
	public void aCommitCutBeforeItTidiedUpIsDone() throws Exception {
		conflicts();
		pull();
		byte[] open = Files.readAllBytes(
				new File(here, ".git/index").toPath());
		for (String path : List.of("sun.frag", "both.frag", "gone here.frag",
				"gone there.frag", "paper.png")) {
			choose(path, true);
		}
		Merge.commit(here, Merge.look(here), "Both", Set.of());
		RevCommit merge = head(here);
		put(here, ".git/MERGE_HEAD", head(work).name() + "\n");
		Files.write(new File(here, ".git/index").toPath(), open);
		assertEquals(List.of(), Changes.look(here, Set.of()).files().stream()
				.filter(file -> !file.path().equals("other.frag")).toList());
		// A look writes nothing; what comes first on the queue does.
		assertTrue(new File(here, ".git/MERGE_HEAD").exists());
		Repo.finish(here);
		assertFalse(new File(here, ".git/MERGE_HEAD").exists());
		assertEquals(merge, head(here));
		assertTrue(status().isClean());
	}

	@Test
	public void whatIsEditedMeanwhileIsCommitted() throws Exception {
		conflicts();
		pull();
		put(here, "sun.frag", "both by hand\n");
		// Merged by Git, but it needed a hand too, and one is not wanted.
		put(here, "lib/calm.glsl", "calm by hand\n");
		assertTrue(new File(here, "new.frag").delete());
		put(here, "other.frag", "another matter");
		for (String path : List.of("both.frag", "gone here.frag",
				"gone there.frag", "paper.png")) {
			choose(path, false);
		}
		Merge.Look look = Merge.look(here);
		assertEquals(Merge.Choice.BY_HAND, look.conflicts().get(4).choice());
		assertEquals("lib/calm.glsl", problem(Repo.Problem.UNSAVED,
				() -> Merge.commit(here, look, "x", Set.of("lib/calm.glsl",
						"other.frag"))).getMessage());
		Merge.commit(here, look, "By hand", Set.of("other.frag"));
		assertEquals("both by hand\n", read("sun.frag"));
		assertTrue(status().getUncommittedChanges().isEmpty());
		assertEquals(Set.of("other.frag"), status().getUntracked());
		assertFalse(new File(here, "new.frag").exists());
	}

	// A file that .gitignore names is one of the merge all the same.
	@Test
	public void anIgnoredFileThatWasCommittedThereComesAlong()
			throws Exception {
		put(work, ".gitignore", "*.glsl\n");
		put(work, "sun.frag", "one\ntwo there\nthree\n");
		publish();
		put(work, "forced.glsl", "forced\n");
		try (Git git = Git.open(work)) {
			DirCache index =
					git.getRepository().lockDirCache();
			DirCacheEditor editor = index.editor();
			ObjectId id;
			try (ObjectInserter into =
					git.getRepository().newObjectInserter()) {
				id = into.insert(Constants.OBJ_BLOB, "forced\n".getBytes(
						StandardCharsets.UTF_8));
				into.flush();
			}
			editor.add(new DirCacheEditor.PathEdit(
					"forced.glsl") {
				@Override
				public void apply(
						DirCacheEntry entry) {
					entry.setFileMode(
							FileMode.EXECUTABLE_FILE);
					entry.setObjectId(id);
				}
			});
			editor.commit();
			git.commit().setMessage("there").setSign(false)
					.setAuthor("a", "a@example.org")
					.setCommitter("a", "a@example.org").call();
			git.push().call();
		}
		put(here, "sun.frag", "one\ntwo here\nthree\n");
		commit();
		assertTrue(pull().open());
		assertEquals("forced\n", read("forced.glsl"));
		choose("sun.frag", false);
		Merge.commit(here, Merge.look(here), "Forced", Set.of());
		assertEquals(FileMode.EXECUTABLE_FILE,
				mode("forced.glsl"));
	}

	@Test
	public void lineEndingsStayAsTheRepositorySays() throws Exception {
		put(work, ".gitattributes", "*.frag text eol=crlf\n");
		publish();
		pull();
		conflicts();
		pull();
		assertTrue(read("sun.frag"), read("sun.frag").startsWith(
				"one\r\n<<<<<<< HEAD\r\ntwo here\r\n"));
		choose("sun.frag", true);
		assertEquals("one\r\ntwo there\r\nthree\r\n", read("sun.frag"));
		assertEquals(Merge.Choice.THERE, Merge.look(here).conflicts().get(4)
				.choice());
	}

	@Test
	public void whatCannotBeMergedHereIsLeftAlone() throws Exception {
		put(work, "x", "a file\n");
		publish();
		put(here, "x/y.frag", "in a folder\n");
		commit();
		Repo.Failure failure = problem(Repo.Problem.OTHER, this::pull);
		assertTrue(failure.getMessage(),
				failure.getMessage().startsWith("x is a file"));
		nothingHasBegun();
		assertEquals("in a folder\n", read("x/y.frag"));
	}

	private interface Quiet {
		void run() throws Exception;
	}

	private static Repo.Failure problem(Repo.Problem problem, Quiet work)
			throws Exception {
		try {
			work.run();
		} catch (Repo.Failure e) {
			assertEquals(e.getMessage(), problem, e.problem);
			return e;
		}
		fail("no failure");
		return null;
	}

	private void nothingHasBegun() throws Exception {
		assertFalse(new File(here, ".git/MERGE_HEAD").exists());
		assertFalse(new File(here, ".git/index.lock").exists());
		assertTrue(status().getConflicting().isEmpty());
	}

	// Every kind of conflict, and what Git merges beside them.
	private void conflicts() throws Exception {
		put(work, "sun.frag", "one\ntwo there\nthree\n");
		put(work, "both.frag", "there\n");
		put(work, "new.frag", "there\n");
		put(work, "lib/calm.glsl", "calm there\n");
		put(work, "gone here.frag", "a there\n");
		assertTrue(new File(work, "gone there.frag").delete());
		Files.write(new File(work, "paper.png").toPath(), RAIN);
		publish();
		put(here, "sun.frag", "one\ntwo here\nthree\n");
		put(here, "both.frag", "here\n");
		put(here, "mine.frag", "mine\n");
		put(here, "gone there.frag", "b here\n");
		assertTrue(new File(here, "gone here.frag").delete());
		Files.write(new File(here, "paper.png").toPath(), STAR);
		commit();
	}

	private Repo.Pulled pull() throws Exception {
		Repo.fetch(here, QUIET);
		return Repo.merge(here, Set.of());
	}

	private void choose(String path, boolean there) throws Exception {
		for (Merge.Conflict conflict : Merge.look(here).conflicts()) {
			if (conflict.path().equals(path)) {
				Merge.choose(here, conflict, there);
				return;
			}
		}
		fail(path + " is in no conflict");
	}

	private ObjectId commit() throws Exception {
		Changes.commit(here, Changes.look(here, Set.of()).files(), "here",
				new Changes.Author("anna", "anna@example.org"));
		return head(here);
	}

	private ObjectId publish() throws Exception {
		author.add().addFilepattern(".").call();
		author.add().setUpdate(true).addFilepattern(".").call();
		author.commit().setMessage("there").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		author.push().call();
		return head(work);
	}

	private static RevCommit head(File folder) throws Exception {
		try (Git git = Git.open(folder)) {
			return git.getRepository().parseCommit(
					git.getRepository().resolve(Constants.HEAD));
		}
	}

	private FileMode mode(String path) throws Exception {
		try (Git git = Git.open(here);
				TreeWalk walk =
						TreeWalk.forPath(
								git.getRepository(), path,
								head(here).getTree())) {
			return walk.getFileMode(0);
		}
	}

	private Status status() throws Exception {
		try (Git git = Git.open(here)) {
			return git.status().call();
		}
	}

	private String read(String path) throws Exception {
		return Files.readString(new File(here, path).toPath());
	}

	private static void put(File folder, String path, String text)
			throws Exception {
		File file = new File(folder, path);
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text);
	}
}
