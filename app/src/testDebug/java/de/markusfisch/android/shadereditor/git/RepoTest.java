package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.dircache.DirCacheEditor;
import org.eclipse.jgit.dircache.DirCacheEntry;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;

public class RepoTest {
	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private File library;
	private File served;
	private File work;
	private Git author;
	private GitServer server;

	private static final Repo.Progress QUIET = new Repo.Progress() {
		@Override
		public void step(Repo.Step step, int done, int total) {
		}

		@Override
		public boolean cancelled() {
			return false;
		}
	};

	@Before
	public void serve() throws Exception {
		// Nothing of this computer's configuration, and JGit measures the disk
		// beside the test instead of holding it up.
		ChangesTest.home(temporary.newFolder("home"));
		FS.FileStoreAttributes.setBackground(true);
		library = temporary.newFolder("library");
		served = temporary.newFolder("served");
		work = temporary.newFolder("work");
		Git.init().setBare(true).setDirectory(new File(served, "sky.git"))
				.call().close();
		author = Git.init().setDirectory(work).call();
		author.remoteAdd().setName("origin").setUri(new URIish(
				new File(served, "sky.git").getPath())).call();
		server = new GitServer(served);
	}

	@After
	public void stop() throws IOException {
		author.close();
		server.close();
	}

	@Test
	public void cloneMakesAFolderThatKnowsItsAddress() throws Exception {
		write("Sunset drive.frag", "sun");
		write("Небо/雨 rain.frag", "rain");
		publish();
		File folder = cloned("sky");
		assertEquals("sun", read(folder, "Sunset drive.frag"));
		assertEquals("rain", read(folder, "Небо/雨 rain.frag"));
		assertEquals(server.url("sky.git"), Repo.remote(folder));
		assertEquals("sky", Repo.of(library, "sky/Небо"));
		assertNull(Repo.of(library, "elsewhere"));
		assertFalse(new File(library, Repo.STAGING).exists());
	}

	// Recent and the lists outside the drawer go by last change: what a
	// clone wrote is nobody's work, and what is changed after it is.
	@Test
	public void aCloneStandsBehindWhatWasWorkedOn() throws Exception {
		String shader = "void main() {}\n";
		File mine = new File(library, "mine.frag");
		Files.write(mine.toPath(), shader.getBytes(StandardCharsets.UTF_8));
		assertTrue(mine.setLastModified(
				System.currentTimeMillis() - 86_400_000L));
		write("a.frag", shader);
		write("deep/b.frag", shader);
		publish();
		File folder = cloned("sky");
		assertEquals(Arrays.asList("mine.frag", "sky/a.frag",
				"sky/deep/b.frag"), shaders());
		// Also after an export and an import into an empty library.
		ByteArrayOutputStream backup = new ByteArrayOutputStream();
		new Library(library, temporary.getRoot()).export("1",
				System.currentTimeMillis(), backup);
		Library restored = new Library(temporary.newFolder("restored"),
				temporary.newFolder("state"));
		restored.take(new ByteArrayInputStream(backup.toByteArray()),
				temporary.newFolder("staging"));
		List<String> names = new ArrayList<>();
		for (Library.RootFile file : restored.runnableFiles()) {
			names.add(file.name());
		}
		assertEquals(Arrays.asList("mine.frag", "sky/a.frag",
				"sky/deep/b.frag"), names);
		Files.write(new File(folder, "deep/b.frag").toPath(),
				(shader + "// mine\n").getBytes(StandardCharsets.UTF_8));
		assertEquals(Arrays.asList("sky/deep/b.frag", "mine.frag",
				"sky/a.frag"), shaders());
	}

	// The library's shaders, the one changed last first.
	private List<String> shaders() {
		List<String> names = new ArrayList<>();
		for (Library.RootFile file :
				new Library(library, temporary.getRoot()).runnableFiles()) {
			names.add(file.name());
		}
		return names;
	}

	@Test
	public void cancelWhileReceivingKeepsNothing() throws Exception {
		byte[] noise = new byte[200_000];
		new Random(1).nextBytes(noise);
		for (int i = 0; i < 5; ++i) {
			noise[0] = (byte) i;
			Files.write(new File(work, i + ".bin").toPath(), noise);
		}
		publish();
		boolean[] cancelled = {false};
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.CANCELLED, () -> Repo.clone(
				server.url("sky.git"), into, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
						cancelled[0] |= step == Repo.Step.RECEIVING;
					}

					@Override
					public boolean cancelled() {
						return cancelled[0];
					}
				}));
		Repo.discard(into);
		assertTrue(cancelled[0]);
		assertArrayEquals(new String[0], library.list());
	}

	@Test
	public void aTakenNameIsLeftAsItIs() throws Exception {
		write("a.frag", "new");
		publish();
		Files.createDirectory(new File(library, "sky").toPath());
		File into = Repo.stage(library);
		Repo.clone(server.url("sky.git"), into, QUIET);
		assertFalse(Repo.place(into, new File(library, "sky")));
		Repo.discard(into);
		assertArrayEquals(new String[0], new File(library, "sky").list());
		assertArrayEquals(new String[]{"sky"}, library.list());
	}

	@Test
	public void noRepositoryNoServerAndABrokenConnection() throws Exception {
		assertProblem(Repo.Problem.NO_REPOSITORY, () -> Repo.clone(
				server.url("secret.git"), Repo.stage(library), QUIET));
		int free;
		try (ServerSocket socket = new ServerSocket(0)) {
			free = socket.getLocalPort();
		}
		assertProblem(Repo.Problem.UNREACHABLE, () -> Repo.clone(
				"http://127.0.0.1:" + free + "/a.git", Repo.stage(library),
				QUIET));
		byte[] noise = new byte[200_000];
		new Random(2).nextBytes(noise);
		Files.write(new File(work, "noise.bin").toPath(), noise);
		publish();
		server.breakAfter = 50_000;
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.BROKEN,
				() -> Repo.clone(server.url("sky.git"), into, QUIET));
		Repo.discard(into);
		assertFalse(into.exists());
	}

	@Test
	public void whatIsNotTheConnectionSaysItsOwnReason() throws Exception {
		write("a.frag", "a");
		publish();
		File into = Repo.stage(library);
		assertProblem(Repo.Problem.OTHER, () -> Repo.clone(
				server.url("sky.git"), into, new Repo.Progress() {
					@Override
					public void step(Repo.Step step, int done, int total) {
						if (step == Repo.Step.RECEIVING) {
							throw new OutOfMemoryError("a huge object");
						}
					}

					@Override
					public boolean cancelled() {
						return false;
					}
				}));
		Repo.discard(into);
	}

	@Test
	public void theNextCloneClearsWhatAnEndedProcessLeft() throws Exception {
		File left = new File(library, Repo.STAGING + "/c123/.git");
		assertTrue(left.mkdirs());
		File into = Repo.stage(library);
		assertFalse(left.getParentFile().exists());
		// A second clone leaves the first one, which still runs, alone.
		File second = Repo.stage(library);
		assertTrue(into.exists());
		Repo.discard(into);
		Repo.discard(second);
		assertArrayEquals(new String[0], library.list());
	}

	@Test
	public void anEmptyRepositoryIsAFolderAndPullsWhatComes()
			throws Exception {
		File folder = cloned("sky");
		assertArrayEquals(new String[]{".git"}, folder.list());
		assertEquals(0, pull(folder).files());
		write("first.frag", "1");
		publish();
		assertEquals(1, pull(folder).files());
		assertEquals("1", read(folder, "first.frag"));
		write("first.frag", "2");
		publish();
		assertEquals(1, pull(folder).files());
		assertEquals("2", read(folder, "first.frag"));
	}

	@Test
	public void pullBringsNewRenamedAndDeletedFiles() throws Exception {
		write("keep.frag", "keep");
		write("old name.frag", "a long enough text to be seen as renamed\n");
		write("gone.frag", "gone");
		publish();
		File folder = cloned("sky");
		assertEquals(new Repo.Pulled(0, List.of()), pull(folder));

		move("old name.frag", "новое имя.frag");
		assertTrue(new File(work, "gone.frag").delete());
		write("lib/new.glsl", "new");
		publish();
		assertEquals(new Repo.Pulled(3, List.of()), pull(folder));
		assertFalse(new File(folder, "gone.frag").exists());
		assertFalse(new File(folder, "old name.frag").exists());
		assertTrue(new File(folder, "новое имя.frag").exists());
		assertEquals("new", read(folder, "lib/new.glsl"));
	}

	@Test
	public void aFileChangedHereAndThereLeavesEverythingAsItIs()
			throws Exception {
		write("a.frag", "a");
		write("b.frag", "b");
		publish();
		File folder = cloned("sky");
		write("a.frag", "a there");
		write("b.frag", "b there");
		write("new.frag", "there");
		publish();
		put(folder, "a.frag", "a here");
		put(folder, "new.frag", "here, never committed");
		Repo.Pulled pulled = pull(folder);
		assertEquals(Arrays.asList("a.frag", "new.frag"), pulled.changed());
		assertEquals("a here", read(folder, "a.frag"));
		assertEquals("b", read(folder, "b.frag"));
		assertEquals("here, never committed", read(folder, "new.frag"));
	}

	@Test
	public void whatIsChangedOnlyHereStays() throws Exception {
		write("a.frag", "a");
		write("b.frag", "b");
		publish();
		File folder = cloned("sky");
		write("b.frag", "b there");
		publish();
		put(folder, "a.frag", "a here");
		put(folder, "mine.frag", "mine");
		assertEquals(1, pull(folder).files());
		assertEquals("a here", read(folder, "a.frag"));
		assertEquals("b there", read(folder, "b.frag"));
		assertEquals("mine", read(folder, "mine.frag"));
	}

	@Test
	public void deletedOnOneSideAndChangedOnTheOtherTouchesNothing()
			throws Exception {
		write("gone there.frag", "a");
		write("other.frag", "c");
		publish();
		File folder = cloned("sky");
		assertTrue(new File(work, "gone there.frag").delete());
		write("other.frag", "c there");
		publish();
		put(folder, "gone there.frag", "a here");
		Repo.Pulled pulled = pull(folder);
		assertEquals(0, pulled.files());
		assertEquals(List.of("gone there.frag"),
				pulled.changed());
		assertEquals("c", read(folder, "other.frag"));
		assertEquals("a here", read(folder, "gone there.frag"));
	}

	// As Git does: a file that is not there is in nobody's way.
	@Test
	public void aFileDeletedHereAndChangedThereComesBack() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		write("a.frag", "a there");
		publish();
		assertTrue(new File(folder, "a.frag").delete());
		assertEquals(1, pull(folder).files());
		assertEquals("a there", read(folder, "a.frag"));
	}

	@Test
	public void aHistoryWrittenAnewIsNotTaken() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		write("a.frag", "rewritten");
		author.add().addFilepattern(".").call();
		author.commit().setAmend(true).setMessage("again").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		author.push().setForce(true).call();
		assertProblem(Repo.Problem.UNRELATED, () -> pull(folder));
		assertEquals("a", read(folder, "a.frag"));
	}

	@Test
	public void locksAnEndedProcessLeftDoNotStopThePull() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		write("a.frag", "b");
		publish();
		for (String lock : new String[]{"index", "HEAD", "refs/heads/master",
				"refs/remotes/origin/master"}) {
			put(folder, ".git/" + lock + ".lock", "");
		}
		assertEquals(1, pull(folder).files());
		assertEquals("b", read(folder, "a.frag"));
	}

	// Full storage, say: some files are written and the rest are not. The
	// server moves on before the next Pull.
	@Test
	public void aPullThatFailedHalfWayIsFinishedByTheNext() throws Exception {
		write("a.frag", "a");
		write("z/b.frag", "b");
		publish();
		File folder = cloned("sky");
		write("a.frag", "a there");
		write("new.frag", "new there");
		write("z/b.frag", "b there");
		publish();
		File z = new File(folder, "z");
		assertTrue(z.setWritable(false));
		try {
			assertProblem(Repo.Problem.OTHER, () -> pull(folder));
		} finally {
			z.setWritable(true);
		}
		assertEquals("a there", read(folder, "a.frag"));
		write("a.frag", "a later");
		assertTrue(new File(work, "new.frag").delete());
		publish();
		assertEquals(List.of(), pull(folder).changed());
		assertEquals("a later", read(folder, "a.frag"));
		assertEquals("b there", read(folder, "z/b.frag"));
		assertFalse(new File(folder, "new.frag").exists());
	}

	// In an old clone Git goes by a file's size and time, and does not look
	// into it.
	@Test
	public void aFileAlreadyAsFetchedIsPulledAgainLater() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = aged(cloned("sky"));
		write("a.frag", "a there");
		publish();
		put(folder, "a.frag", "a there");
		assertEquals(List.of(), pull(folder).changed());
		write("a.frag", "a later");
		publish();
		assertEquals(new Repo.Pulled(1, List.of()), pull(folder));
		assertEquals("a later", read(folder, "a.frag"));
	}

	// Made executable there, and nothing else, then changed there.
	@Test
	public void aFileOnlyMadeExecutableIsPulledAgainLater() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = aged(cloned("sky"));
		// Said to Git, as not every computer has executable files.
		Repository there = author.getRepository();
		there.getConfig().setBoolean("core", null, "filemode", false);
		there.getConfig().save();
		DirCacheEditor index = there.lockDirCache().editor();
		index.add(new DirCacheEditor.PathEdit("a.frag") {
			@Override
			public void apply(DirCacheEntry entry) {
				entry.setFileMode(FileMode.EXECUTABLE_FILE);
			}
		});
		assertTrue(index.commit());
		publish();
		assertEquals(new Repo.Pulled(1, List.of()), pull(folder));
		write("a.frag", "a later");
		publish();
		assertEquals(new Repo.Pulled(1, List.of()), pull(folder));
		assertEquals("a later", read(folder, "a.frag"));
	}

	// With git add, from a PC say.
	@Test
	public void aFileOnlyStagedHereStays() throws Exception {
		File empty = cloned("empty");
		put(empty, "own.frag", "mine");
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		put(folder, "lib/own.glsl", "mine");
		write("lib", "a file");
		publish();
		for (File each : List.of(empty, folder)) {
			try (Git git = Git.open(each)) {
				git.add().addFilepattern(".").call();
			}
		}
		assertEquals(new Repo.Pulled(2, List.of()), pull(empty));
		assertEquals("mine", read(empty, "own.frag"));
		assertEquals(List.of("lib/own.glsl"), pull(folder).changed());
		assertEquals("mine", read(folder, "lib/own.glsl"));
	}

	// Begun with a PC's git: no Pull forgets that it is a merge.
	@Test
	public void anOpenMergeStaysOpen() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		put(folder, ".git/MERGE_HEAD",
				author.getRepository().resolve("HEAD").name() + "\n");
		write("a.frag", "a there");
		publish();
		assertProblem(Repo.Problem.MERGE_OPEN, () -> pull(folder));
		assertTrue(new File(folder, ".git/MERGE_HEAD").exists());
		assertEquals("a", read(folder, "a.frag"));
	}

	@Test
	public void aDamagedIndexIsMadeAnew() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		write("a.frag", "a there");
		publish();
		put(folder, ".git/index", "");
		assertEquals(new Repo.Pulled(1, List.of()), pull(folder));
		assertEquals("a there", read(folder, "a.frag"));
	}

	// Ended after the files, before the index and the branch.
	@Test
	public void aFolderThatBecameAFileIsStillThereAfterACutPull()
			throws Exception {
		write("lib/a.glsl", "a");
		publish();
		File folder = cloned("sky");
		assertTrue(new File(work, "lib/a.glsl").delete());
		assertTrue(new File(work, "lib").delete());
		write("lib", "a file");
		publish();
		assertTrue(new File(folder, "lib/a.glsl").delete());
		assertTrue(new File(folder, "lib").delete());
		put(folder, "lib", "a file");
		put(folder, ".git/PULLING",
				author.getRepository().resolve("HEAD").name());
		assertEquals(List.of(), pull(folder).changed());
		assertEquals("a file", read(folder, "lib"));
	}

	// JGit asks its index for the line endings, which has a folder there.
	@Test
	public void aFileInPlaceOfAFolderIsNoBarWhereLineEndingsAreConverted()
			throws Exception {
		write(".gitattributes", "* text=auto\n");
		write("lib/a.glsl", "a");
		write("b.frag", "b");
		publish();
		File folder = cloned("sky");
		assertTrue(new File(folder, "lib/a.glsl").delete());
		assertTrue(new File(folder, "lib").delete());
		put(folder, "lib", "mine");
		// Not changed there: it stays, and the rest is pulled.
		write("b.frag", "b there");
		publish();
		assertEquals(new Repo.Pulled(1, List.of()), pull(folder));
		assertEquals("mine", read(folder, "lib"));
		assertEquals("b there", read(folder, "b.frag"));
		// Changed there in the same way, once with other words.
		author.rm().addFilepattern("lib/a.glsl").call();
		write("lib", "theirs");
		publish();
		assertEquals(List.of("lib"), pull(folder).changed());
		assertEquals("mine", read(folder, "lib"));
		write("lib", "mine");
		publish();
		assertEquals(List.of(), pull(folder).changed());
		assertEquals("mine", read(folder, "lib"));
	}

	// The link's bytes are its target's name, so only its kind differs.
	@Test
	public void aLinkThatBecameAFileOfTheSameBytesIsNoLongerALink()
			throws Exception {
		write("b.frag", "b");
		Files.createSymbolicLink(new File(work, "a.frag").toPath(),
				new File("b.frag").toPath());
		publish();
		File folder = cloned("sky");
		assertTrue(new File(work, "a.frag").delete());
		write("a.frag", "b.frag");
		publish();
		pull(folder);
		assertFalse(Files.isSymbolicLink(
				new File(folder, "a.frag").toPath()));
		assertEquals("b.frag", read(folder, "a.frag"));
		assertEquals("b", read(folder, "b.frag"));
	}

	@Test
	public void aPullMovesTheBranchWhereTheConfigSaysToSquash()
			throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		try (Git git = Git.open(folder)) {
			StoredConfig config = git.getRepository().getConfig();
			config.setString("branch", git.getRepository().getBranch(),
					"mergeoptions", "--squash");
			config.save();
		}
		write("a.frag", "a there");
		publish();
		pull(folder);
		try (Git git = Git.open(folder)) {
			assertEquals(author.getRepository().resolve("HEAD"),
					git.getRepository().resolve("HEAD"));
		}
	}

	// An empty folder of one's own, where a file comes, is seen by Git only.
	@Test
	public void aRefusedPullDoesNotStopTheNext() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = aged(cloned("sky"));
		write("a.frag", "a there");
		write("new", "a file");
		publish();
		put(folder, "a.frag", "a there");
		assertTrue(new File(folder, "new").mkdir());
		assertEquals(List.of("new"), pull(folder).changed());
		assertTrue(new File(folder, "new").delete());
		put(folder, "a.frag", "a");
		write("a.frag", "a later");
		publish();
		assertEquals(List.of(), pull(folder).changed());
		assertEquals("a later", read(folder, "a.frag"));
	}

	// Ended after the files and the index, before the branch moved.
	@Test
	public void filesAlreadyAsTheFetchedOnesAreNoConflict() throws Exception {
		write("a.frag", "a");
		publish();
		File folder = cloned("sky");
		write("a.frag", "a there");
		write("new.frag", "new there");
		publish();
		put(folder, "a.frag", "a there");
		put(folder, "new.frag", "new there");
		assertEquals(List.of(), pull(folder).changed());
		assertEquals(0, pull(folder).files());
	}

	// Git writes over an ignored file, and over one where a folder comes.
	@Test
	public void aFileGitDoesNotTrackIsNeverWrittenOver() throws Exception {
		write(".gitignore", "notes.txt\nlib\n");
		publish();
		File folder = cloned("sky");
		put(folder, "notes.txt", "mine");
		put(folder, "lib", "mine too");
		// The rules go there with them, and still stand here.
		write(".gitignore", "");
		write("notes.txt", "there");
		write("lib/a.glsl", "there");
		publish();
		assertEquals(List.of("lib", "notes.txt"), pull(folder).changed());
		assertEquals("mine", read(folder, "notes.txt"));
		assertEquals("mine too", read(folder, "lib"));
	}

	@Test
	public void unsavedTextOfAPulledFileStaysAsAConflict() throws Exception {
		write("main.frag", "void main() {}\n");
		publish();
		File home = temporary.newFolder("app");
		File folder = new File(home, "project");
		Repo.clone(server.url("sky.git"), folder, QUIET);
		ProjectOnDisk disk = new ProjectOnDisk(home);
		ProjectPath main = ProjectPath.parse("main.frag").value();
		disk.project.load(main, ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		disk.project.document(main).replace(0, 0, Text.of("// typed\n"));
		disk.settle();

		write("main.frag", "void main() { }\n");
		publish();
		Repo.fetch(folder, QUIET);
		assertEquals(1, Repo.merge(folder, Set.of()).files());
		disk.project.refresh(read -> {
		});
		disk.settle();
		assertEquals("void main() { }\n", disk.stored("main.frag"));
		assertEquals("// typed\nvoid main() {}\n",
				disk.project.document(main).text().toString());
		assertNotNull(disk.project.conflict(main));
	}

	private File cloned(String name) throws Exception {
		File into = Repo.stage(library);
		Repo.clone(server.url("sky.git"), into, QUIET);
		File folder = new File(library, name);
		assertTrue(Repo.place(into, folder));
		return folder;
	}

	// As if cloned long ago: the index holds each file's size and time.
	private static File aged(File folder) throws Exception {
		for (File file : folder.listFiles(File::isFile)) {
			assertTrue(file.setLastModified(1_000_000_000_000L));
		}
		try (Git git = Git.open(folder)) {
			git.add().addFilepattern(".").call();
		}
		return folder;
	}

	private static Repo.Pulled pull(File folder) throws Repo.Failure {
		Repo.fetch(folder, QUIET);
		return Repo.merge(folder, Set.of());
	}

	private void write(String path, String text) throws IOException {
		put(work, path, text);
	}

	private static void put(File folder, String path, String text)
			throws IOException {
		File file = new File(folder, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String read(File folder, String path) throws IOException {
		return new String(Files.readAllBytes(new File(folder, path).toPath()),
				StandardCharsets.UTF_8);
	}

	private void move(String from, String to) {
		assertTrue(new File(work, from).renameTo(new File(work, to)));
	}

	// Commit all of the working folder and push it, as from a PC.
	private void publish() throws GitAPIException, URISyntaxException {
		author.add().addFilepattern(".").call();
		author.add().setUpdate(true).addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
		author.push().call();
	}

	private interface Network {
		void run() throws Repo.Failure;
	}

	private static void assertProblem(Repo.Problem problem, Network network) {
		try {
			network.run();
			fail("no failure");
		} catch (Repo.Failure e) {
			assertEquals(e.getMessage(), problem, e.problem);
		}
	}
}
