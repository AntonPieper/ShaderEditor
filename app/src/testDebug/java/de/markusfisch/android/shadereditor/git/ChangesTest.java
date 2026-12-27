package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.dircache.DirCache;
import org.eclipse.jgit.dircache.DirCacheIterator;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevCommit;
import org.eclipse.jgit.treewalk.FileTreeIterator;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.eclipse.jgit.treewalk.WorkingTreeIterator;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

public class ChangesTest {
	private static final Changes.Author ANNA =
			new Changes.Author("anna", "anna@example.org");

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File there;
	private File here;
	private Git author;

	@Before
	public void cloneOne() throws Exception {
		home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		there = temporary.newFolder("there");
		here = temporary.newFolder("here");
		author = Git.init().setDirectory(there).call();
		write(there, "Sunset drive.frag", "sun");
		write(there, "deep/Rain.frag", "rain");
		write(there, "Old.frag", "old");
		write(there, ".gitignore", "*.log\nbuild/\n");
		publish("first");
		Repo.clone(there.toURI().toString(), here, QUIET);
	}

	/**
	 * Where Git's own config is, and nothing of this computer's. Read anew:
	 * JGit keeps both by process.
	 */
	static void home(File home) {
		FS.DETECTED.setUserHome(home);
		FS.DETECTED.setGitSystemConfig(new File(home, "none"));
		for (String config : List.of("userConfig", "systemConfig")) {
			ReflectionHelpers.<AtomicReference<?>>getField(
					SystemReader.getInstance(), config).set(null);
		}
	}

	@After
	public void close() {
		author.close();
	}

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	@Test
	public void aFreshCloneHasNothingToCommit() throws Exception {
		assertEquals("", look());
		assertEquals(0, Changes.look(here, Set.of()).waiting());
	}

	@Test
	public void eachKindOfChangeIsNamed() throws Exception {
		write(here, "Sunset drive.frag", "warmer");
		write(here, "deep/Waves.frag", "waves");
		delete("Old.frag");
		Files.move(file("deep/Rain.frag"), file("Regen 雨.frag"));
		assertEquals("DELETED Old.frag\n" +
				"RENAMED deep/Rain.frag > Regen 雨.frag\n" +
				"CHANGED Sunset drive.frag\n" +
				"NEW deep/Waves.frag\n", look());
	}

	@Test
	public void whatIsNobodysIsNotListed() throws Exception {
		write(here, "a.log", "ignored");
		write(here, "build/out.frag", "ignored");
		write(here, ".shadereditor-12.tmp", "a save cut short");
		write(here, "other/x.frag", "x");
		Git.init().setDirectory(new File(here, "other")).call().close();
		write(here, "empty/.keep", "");
		delete("empty/.keep");
		assertEquals("", look());
	}

	// While Undo is offered the folder lies beside it under a hidden name.
	@Test
	public void aFolderSetAsideIsDeletedAndNothingNew() throws Exception {
		Files.move(file("deep"), file(".shadereditor-deleted-1"));
		assertEquals("DELETED deep/Rain.frag\n", look());
	}

	// Its own .gitignore says so, and it is none itself.
	@Test
	public void anUpdateOfALibraryThatWaitsIsNothingNew() throws Exception {
		write(here, "deep/lib/.glow/.gitignore", "*\n");
		write(here, "deep/lib/.glow/.update.zip", "zip");
		write(here, "deep/lib/.glow/glow/glow.glsl", "<<<<<<< 0,1\n");
		assertEquals("", look());
	}

	@Test
	public void unsavedTextIsNamedWhereItsFileCounts() throws Exception {
		write(here, "a.log", "ignored");
		write(here, "new.frag", "new");
		assertEquals(Set.of("Old.frag", "new.frag"), Changes.look(here,
				Set.of("Old.frag", "new.frag", "a.log", "gone.frag"))
				.unsaved());
	}

	@Test
	public void onlyWhatIsChosenIsCommitted() throws Exception {
		write(here, "Sunset drive.frag", "warmer");
		write(here, "Waves.frag", "waves");
		delete("Old.frag");
		commit("  Warmer sky\n\nmore \n", "Sunset drive.frag", "Old.frag");
		assertEquals("NEW Waves.frag\n", look());
		assertEquals(".gitignore, Sunset drive.frag, deep/Rain.frag",
				committed());
		assertEquals("warmer", content("Sunset drive.frag"));
		try (Git git = Git.open(here)) {
			RevCommit last = git.log().call().iterator().next();
			assertEquals("Warmer sky\n\nmore\n", last.getFullMessage());
			assertEquals("anna", last.getAuthorIdent().getName());
			assertEquals("anna@example.org",
					last.getCommitterIdent().getEmailAddress());
			assertEquals(1, last.getParentCount());
		}
		assertEquals(1, Changes.look(here, Set.of()).waiting());
		commit("Waves", "Waves.frag");
		assertEquals("", look());
		assertEquals(2, Changes.look(here, Set.of()).waiting());
	}

	@Test
	public void aRenamedFileIsCommittedAsOne() throws Exception {
		Files.move(file("deep/Rain.frag"), file("Regen.frag"));
		commit("Rename", "Regen.frag");
		assertEquals("", look());
		assertEquals(".gitignore, Old.frag, Regen.frag, Sunset drive.frag",
				committed());
	}

	@Test
	public void aFileAndAFolderChangePlaces() throws Exception {
		delete("deep/Rain.frag");
		Files.delete(file("deep"));
		write(here, "deep", "a file now");
		delete("Old.frag");
		write(here, "Old.frag/in.frag", "a folder now");
		assertEquals("DELETED Old.frag\nNEW Old.frag/in.frag\n" +
				"NEW deep\nDELETED deep/Rain.frag\n", look());
		commit("Swap", "Old.frag", "Old.frag/in.frag", "deep",
				"deep/Rain.frag");
		assertEquals("", look());
		assertEquals(".gitignore, Old.frag/in.frag, Sunset drive.frag, deep",
				committed());
	}

	// JGit asks its index then, which has a folder there.
	@Test
	public void theyChangePlacesWhereLineEndingsAreConverted()
			throws Exception {
		write(here, ".gitattributes", "* text=auto\n");
		write(here, "deep/er/Snow.frag", "snow\r\n");
		commit("Attributes", ".gitattributes", "deep/er/Snow.frag");
		delete("deep/er/Snow.frag");
		delete("deep/er");
		delete("deep/Rain.frag");
		delete("deep");
		write(here, "deep", "a file\r\n");
		assertEquals("NEW deep\nDELETED deep/Rain.frag\n" +
				"DELETED deep/er/Snow.frag\n", look());
		commit("Swap", "deep", "deep/Rain.frag", "deep/er/Snow.frag");
		assertEquals("a file\n", content("deep"));
		assertEquals("", look());
	}

	@Test
	public void aLargeBinaryFileIsCommittedWhole() throws Exception {
		byte[] bytes = new byte[17 << 20];
		new Random(1).nextBytes(bytes);
		Files.write(file("noise.png"), bytes);
		commit("Noise", "noise.png");
		assertEquals("", look());
		try (Repository repository = Git.open(here).getRepository()) {
			assertEquals(bytes.length, repository.open(
					repository.resolve("HEAD:noise.png")).getSize());
		}
	}

	// Nothing of it, not even of the files that are as they were.
	@Test
	public void whatChangedAfterTheLookIsNotCommitted() throws Exception {
		write(here, "Sunset drive.frag", "warmer");
		write(here, "Waves.frag", "waves");
		write(here, "Two.frag", "two");
		List<Changes.Change> chosen = chosen("Sunset drive.frag",
				"Waves.frag", "Two.frag");
		for (Edit edit : List.<Edit>of(
				() -> write(here, "Waves.frag", "WAVES"),
				() -> delete("Waves.frag"),
				() -> {
					write(here, "Waves.frag", "waves");
					write(here, "Sunset drive.frag", "sun");
				})) {
			edit.run();
			ObjectId head = head();
			refused(Repo.Problem.CHANGED, chosen);
			assertEquals(head, head());
		}
	}

	private interface Edit {
		void run() throws Exception;
	}

	@Test
	public void nothingIsCommittedWhileAMergeIsOpen() throws Exception {
		write(here, "Waves.frag", "waves");
		List<Changes.Change> chosen = chosen("Waves.frag");
		write(here, ".git/MERGE_HEAD", head().name() + "\n");
		refused(Repo.Problem.MERGE_OPEN, chosen);
		try {
			look();
			fail("a merge is open");
		} catch (Repo.Failure e) {
			assertEquals(Repo.Problem.MERGE_OPEN, e.problem);
		}
	}

	@Test
	public void aFolderGoneOnTheWayIsSaidAndNotMadeAgain() throws Exception {
		write(here, "Waves.frag", "waves");
		List<Changes.Change> chosen = chosen("Waves.frag");
		assertTrue(here.renameTo(new File(temporary.getRoot(), "renamed")));
		refused(Repo.Problem.NO_REPOSITORY, chosen);
		Changes.keepDraft(here, "half a mess");
		assertFalse(here.exists());
	}

	// As where the storage is full: the objects cannot be written.
	@Test
	public void aCommitThatFailsHalfwayIsNone() throws Exception {
		write(here, "Waves.frag", "waves");
		List<Changes.Change> chosen = chosen("Waves.frag");
		Changes.keepDraft(here, "Waves");
		ObjectId head = head();
		File objects = new File(here, ".git/objects");
		File kept = new File(temporary.newFolder("kept"), "objects");
		assertTrue(objects.renameTo(kept));
		// Reads what there is, and has no room for more.
		assertTrue(objects.mkdir());
		write(objects, "info/alternates", kept.getPath() + "\n");
		for (int i = 0; i < 256; ++i) {
			write(objects, String.format("%02x", i), "in the way");
		}
		try {
			assertEquals("NEW Waves.frag\n", look());
			refused(Repo.Problem.OTHER, chosen);
		} finally {
			for (int i = 0; i < 256; ++i) {
				assertTrue(new File(objects, String.format("%02x", i))
						.delete());
			}
		}
		assertEquals(head, head());
		assertEquals("NEW Waves.frag\n", look());
		assertEquals("Waves", Changes.draft(here));
		commit("Waves", "Waves.frag");
		assertEquals("", look());
	}

	@Test
	public void theLocksOfAnEndedProcessAreNoBar() throws Exception {
		write(here, "Waves.frag", "waves");
		String branch;
		try (Git git = Git.open(here)) {
			branch = git.getRepository().getFullBranch();
		}
		for (String lock : Arrays.asList("HEAD", branch, "index")) {
			write(here, ".git/" + lock + ".lock", "");
		}
		commit("Waves", "Waves.frag");
		assertEquals("", look());
	}

	// Its files would look changed here.
	@Test
	public void aPullCutShortIsFinishedFirst() throws Exception {
		write(there, "Old.frag", "newer");
		write(there, "Sunset drive.frag", "newer");
		publish("second");
		Repo.fetch(here, QUIET);
		ObjectId target = author.getRepository().resolve(Constants.HEAD);
		write(here, ".git/" + Repo.PULLING, target.name());
		write(here, "Old.frag", "newer");
		write(here, "Waves.frag", "waves");
		assertTrue(Repo.finish(here));
		assertFalse(Repo.finish(here));
		assertEquals(target, head());
		assertEquals("NEW Waves.frag\n", look());
	}

	@Test
	public void theFirstCommitOfAnEmptyRepository() throws Exception {
		File empty = temporary.newFolder("empty");
		Git.init().setDirectory(empty).call().close();
		here = empty;
		write(here, "a.frag", "a");
		commit("First", "a.frag");
		assertEquals("a.frag", committed());
		// It has no remote, so nothing waits for one.
		assertEquals(0, Changes.look(here, Set.of()).waiting());
	}

	@Test
	public void theDraftStaysUntilItIsCommitted() throws Exception {
		assertEquals("", Changes.draft(here));
		Changes.keepDraft(here, "Wärmer\n雨");
		assertEquals("Wärmer\n雨", Changes.draft(here));
		assertEquals("", look());
		write(here, "Waves.frag", "waves");
		commit("Waves", "Waves.frag");
		assertEquals("", Changes.draft(here));
	}

	@Test
	public void theAuthorIsOneForAllRepositories() throws Exception {
		assertEquals(new Changes.Author("", ""), Changes.author());
		Changes.keep(ANNA);
		home(new File(temporary.getRoot(), "home"));
		assertEquals(ANNA, Changes.author());
	}

	// Git's index has to know the files' size and time, or each look would
	// read every file.
	@Test
	public void nothingIsReadAgainAfterACloneOrACommit() throws Exception {
		assertEquals(4, known());
		write(here, "Sunset drive.frag", "warmer");
		write(here, "Waves.frag", "waves");
		write(here, "Old.frag", "older");
		for (String path : List.of("Sunset drive.frag", "Waves.frag",
				"Old.frag")) {
			Files.setLastModifiedTime(file(path), FileTime.fromMillis(1000));
		}
		commit("Warmer", "Sunset drive.frag", "Waves.frag");
		// All but what was left out.
		assertEquals(4, known());
		assertEquals("CHANGED Old.frag\n", look());
	}

	// The files the index knows as they are.
	private int known() throws Exception {
		try (Repository repository = Git.open(here).getRepository();
				TreeWalk walk = new TreeWalk(repository)) {
			FileTreeIterator folder = new FileTreeIterator(repository);
			walk.addTree(folder);
			walk.addTree(new DirCacheIterator(DirCache.read(repository)));
			walk.setRecursive(true);
			int files = 0;
			while (walk.next()) {
				DirCacheIterator index = walk.getTree(1,
						DirCacheIterator.class);
				assertNotNull(index);
				if (walk.getTree(0, FileTreeIterator.class)
						.compareMetadata(index.getDirCacheEntry()) ==
						WorkingTreeIterator.MetadataDiff.EQUAL) {
					++files;
				}
			}
			return files;
		}
	}

	// As after "another history": the files have the same time, and a digit
	// changed leaves the size.
	@Test
	public void aNewCloneUnderTheOldNameIsClean() throws Exception {
		assertEquals("", look());
		Repo.delete(here);
		write(there, "Sunset drive.frag", "SUN");
		publish("second");
		Repo.clone(there.toURI().toString(), here, QUIET);
		assertEquals("", look());
	}

	// The process ends between the branch's step and the marker's deletion.
	@Test
	public void aMarkerLeftByAnEndedCommitIsNoBar() throws Exception {
		write(there, "Old.frag", "newer");
		publish("second");
		Repo.fetch(here, QUIET);
		ObjectId target = author.getRepository().resolve(Constants.HEAD);
		write(here, "Old.frag", "mine");
		write(here, ".git/" + Repo.PULLING, target.name());
		assertFalse(Repo.finish(here));
		commit("Mine", "Old.frag");
		ObjectId mine = head();
		write(here, ".git/" + Repo.PULLING, target.name());
		assertFalse(Repo.finish(here));
		assertFalse(new File(here, ".git/" + Repo.PULLING).exists());
		assertEquals(mine, head());
		assertEquals("", look());
	}

	// The process ended while name and e-mail were written.
	@Test
	public void aLockOnTheConfigIsNoBar() throws Exception {
		Changes.keep(ANNA);
		write(temporary.getRoot(), "home/.gitconfig.lock", "");
		Changes.Author ann = new Changes.Author("ann", "ann@example.org");
		Changes.keep(ann);
		home(new File(temporary.getRoot(), "home"));
		assertEquals(ann, Changes.author());
	}

	@Test
	public void namesOfAllKinds() throws Exception {
		write(here, "-rf.frag", "a");
		write(here, "größe ü/雨 б.frag", "b");
		write(here, "crlf.frag", "a\r\nb\r\n");
		Files.createSymbolicLink(file("link.frag"), Paths.get("Old.frag"));
		commit("All", "-rf.frag", "größe ü/雨 б.frag", "crlf.frag",
				"link.frag");
		assertEquals("", look());
		assertEquals("a\r\nb\r\n", content("crlf.frag"));
	}

	@Test
	public void aDetachedHeadIsCommittedTo() throws Exception {
		try (Git git = Git.open(here)) {
			git.checkout().setName(head().name()).call();
		}
		write(here, "a.frag", "a");
		commit("Detached", "a.frag");
		assertEquals("", look());
	}

	@Test
	public void aFileWrittenAgainAtOnceIsSeen() throws Exception {
		for (int i = 0; i < 20; ++i) {
			write(here, "Waves.frag", "wave" + (char) ('a' + i));
			commit("Waves " + i, "Waves.frag");
			assertEquals("wave" + (char) ('a' + i), content("Waves.frag"));
		}
	}

	@Test
	public void fiveThousandFiles() throws Exception {
		for (int i = 0; i < 5000; ++i) {
			write(here, "many/" + i % 50 + "/" + i + ".frag", "// " + i);
		}
		Changes.Look look = Changes.look(here, Set.of());
		assertEquals(5000, look.files().size());
		// Each file is forced to the disk, which takes its time.
		Changes.commit(here, look.files().subList(0, 500), "Many", ANNA);
		assertEquals(4500, Changes.look(here, Set.of()).files().size());
	}

	private String look() throws Repo.Failure {
		StringBuilder text = new StringBuilder();
		for (Changes.Change change : Changes.look(here, Set.of()).files()) {
			text.append(change.kind()).append(' ');
			if (change.from() != null) {
				text.append(change.from()).append(" > ");
			}
			text.append(change.path()).append('\n');
		}
		return text.toString();
	}

	private List<Changes.Change> chosen(String... paths) throws Repo.Failure {
		List<Changes.Change> chosen = new ArrayList<>();
		for (Changes.Change change : Changes.look(here, Set.of()).files()) {
			if (Arrays.asList(paths).contains(change.path())) {
				chosen.add(change);
			}
		}
		assertEquals(paths.length, chosen.size());
		return chosen;
	}

	private void commit(String message, String... paths)
			throws Exception {
		ObjectId head = head();
		Changes.commit(here, chosen(paths), message, ANNA);
		assertNotEquals(head, head());
	}

	private void refused(Repo.Problem problem, List<Changes.Change> chosen) {
		try {
			Changes.commit(here, chosen, "no", ANNA);
			fail("it was committed");
		} catch (Repo.Failure e) {
			assertEquals(problem, e.problem);
		}
	}

	private ObjectId head() throws IOException {
		try (Git git = Git.open(here)) {
			return git.getRepository().resolve(Constants.HEAD);
		}
	}

	// The paths of the last commit.
	private String committed() throws IOException {
		List<String> paths = new ArrayList<>();
		try (Repository repository = Git.open(here).getRepository();
				TreeWalk walk = new TreeWalk(repository)) {
			walk.addTree(repository.resolve("HEAD^{tree}"));
			walk.setRecursive(true);
			while (walk.next()) {
				paths.add(walk.getPathString());
			}
		}
		return String.join(", ", paths);
	}

	private String content(String path) throws IOException {
		try (Repository repository = Git.open(here).getRepository()) {
			return new String(repository.open(repository.resolve(
					"HEAD:" + path)).getBytes(), StandardCharsets.UTF_8);
		}
	}

	private java.nio.file.Path file(String path) {
		return new File(here, path).toPath();
	}

	private void delete(String path) throws IOException {
		Files.delete(file(path));
	}

	private void publish(String message) throws Exception {
		author.add().addFilepattern(".").call();
		author.commit().setMessage(message).setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}

	private static void write(File folder, String path, String text)
			throws IOException {
		File file = new File(folder, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}
}
