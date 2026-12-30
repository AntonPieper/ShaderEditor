package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Stream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.PublishedLibrary;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.community.SiteLibrary;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.LibraryUpdate;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.UpdateLog;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.ZipProjectFiles;
import de.markusfisch.android.shadereditor.widget.LibraryUpdateSheet;

public class UpdatingLibraryTest {
	private static final String OLD = "float glow(float x) { return x; }\n";
	private static final String NEW = "float glow(float x) { return 2.0; }\n";
	private static final String MANIFEST =
			"{\"libraries\": {\"glow\": \"../glow\"}}\n";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private final ProjectPath copy = ProjectPath.of("Sunset/lib/glow");
	private final ProjectPath file = ProjectPath.of("Sunset/lib/glow/glow.glsl");
	private final ProjectPath manifest = ProjectPath.of(
			"Sunset/shader-project.json");
	// What the main thread and the queue do, in turn.
	private final LinkedBlockingQueue<Runnable> queue =
			new LinkedBlockingQueue<>();
	private int working;
	private Runnable cancel;
	private final List<String> told = new ArrayList<>();
	// The kind of the last reason an update was refused with.
	private String why;
	private ProjectOnDisk disk;
	private File root;
	private Runnable undo;
	private boolean full;
	private boolean half;
	private int held;
	private LibraryUpdate.Compared compared;
	private LibraryUpdateSheet.Chosen chosen;
	private UpdatingLibrary updating;
	// Whether a question to give up stays open, and its yes.
	private boolean hold;
	private Runnable confirm;
	// What the site was asked for, what it answers, and when.
	private final List<String> asked = new ArrayList<>();
	private PublishedLibrary site;
	private Site.Failure down;
	private Runnable waits;

	private final UpdatingLibrary.Asker asker = new UpdatingLibrary.Asker() {
		@Override
		public void compares(ProjectPath of, ProjectPath library,
				Runnable end) {
			cancel = end;
		}

		@Override
		public void ended() {
		}

		@Override
		public void show(LibraryUpdate.Compared found, String project,
				LibraryUpdateSheet.Chosen then) {
			told.add("show " + project);
			compared = found;
			chosen = then;
		}

		@Override
		public boolean isHalf() {
			return half;
		}

		@Override
		public void whereIs(ProjectPath of, String path) {
			told.add("where " + of + " " + path);
		}

		@Override
		public void abandon(ProjectPath of, int version, Said because,
				Runnable yes) {
			told.add("abandon " + of + " " + (because != null
					? because.english() : version));
			if (hold) {
				confirm = yes;
			} else {
				yes.run();
			}
		}

		@Override
		public void edit(String key, ProjectPath path) {
			told.add("edit " + path);
		}

		@Override
		public void leave(String key, ProjectPath of, Runnable left) {
			left.run();
		}
	};

	@Before
	public void open() throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, Long.MAX_VALUE,
				"Sunset/main.frag", "#include <glow/glow.glsl>\n" +
						"void main() { glow(1.0); }\n",
				"Sunset/shader-project.json", MANIFEST,
				"Sunset/lib/glow/glow.glsl", OLD,
				"glow/glow.glsl", NEW);
		root = new File(at, "project");
		updating = new UpdatingLibrary(new AddingLibrary.Host() {
			@Override
			public void change(String key, Projects.Change change,
					FileTexts.Callback<ProjectStore.Change> done) {
				queue.add(() -> done.done(change.make(store())));
			}

			@Override
			public void hold(OpenProject project) {
				++held;
			}

			@Override
			public void release(OpenProject project) {
				--held;
			}

			@Override
			public boolean shows(OpenProject project, ProjectPath path) {
				return true;
			}

			@Override
			public void caret(int line, int column) {
			}

			@Override
			public void unsaved(String key,
					FileTexts.Callback<Set<ProjectPath>> done) {
				done.done(Set.of());
			}

			@Override
			public void changed(String key) {
			}

			@Override
			public void tell(int message, Runnable action, Object... args) {
				told.add((message == R.string.library_updated ? "updated "
						: message == R.string.library_same ? "same "
						: message == R.string.library_not_put_back
								? "not undone "
						: message == R.string.library_is_version
								? "version " + args[1] + " "
						: message == R.string.library_up_to_date ? "current "
						: message == R.string.library_renamed
								? "now " + args[1] + " "
						: message == R.string.library_gone ? "gone "
						: message == R.string.library_half ? "half "
						: message == R.string.library_kept
								? "kept " + (args[1] instanceof Said said
										? said.english() : args[1]) + " "
						: message == R.string.library_replaced
								? "version " + args[1] + ", old in " +
										args[2] + " "
						: message == R.string.library_half_gone ? "cut, gone "
						: message == R.string.library_half_renamed
								? "cut, now " + args[1] + " "
						: message == R.string.library_not_updated
								? "not updated " : "cannot compare ") + args[0]);
				if (message == R.string.library_not_updated &&
						args[1] instanceof Said said) {
					why = said.kind().name();
				} else if (message == R.string.library_half) {
					why = ((Said) args[1]).english();
				}
				undo = action != null ? action : undo;
			}
		}, (key, looked) -> {
			++held;
			looked.opened(disk.project, null);
		}, new UpdatingLibrary.Threads() {
			@Override
			public void work(Runnable task) {
				++working;
				new Thread(() -> {
					task.run();
					queue.add(() -> --working);
				}).start();
			}

			@Override
			public void main(Runnable task) {
				queue.add(task);
			}
		}, (id, above, base, done) -> {
			asked.add(id + " above " + above);
			waits = () -> done.done(site, down);
			return () -> asked.add("ended");
		}, new DirectoryProjectFiles(new File(
				ExamplesTest.folder().getParentFile(), "libraries")),
				new DirectoryProjectFiles(new File(ExamplesTest.folder()
						.getParentFile(), "library-old")), "%s old");
	}

	// Without room, nothing can be written.
	private ProjectStore store() {
		ProjectStore files = disk.updating(new DirectoryProjectFiles(root), full);
		return !full ? files : (ProjectStore) Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> method.getName().equals("write")
						? new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
								"full") : method.invoke(files, arguments));
	}

	private String draft(String path) {
		return store().read(ProjectPath.of(path))
				instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8) : null;
	}

	private void draft(String path, String text) {
		ProjectStore files = store();
		ProjectPath at = ProjectPath.of(path);
		assertTrue(files.write(at, text.getBytes(StandardCharsets.UTF_8),
				((ProjectFiles.Content) files.read(at)).revision())
				instanceof ProjectStore.Done);
	}

	private void run() {
		run(false);
	}

	private void run(boolean busy) {
		disk.settle();
		while (!queue.isEmpty() || working > 0) {
			try {
				queue.take().run();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			disk.settle();
		}
		assertEquals("holds left", 0, held);
		assertEquals(busy, updating.isBusy());
	}

	private void compare() {
		compare(copy);
	}

	private void compare(ProjectPath copy) {
		updating.compare("key", copy, asker);
		run();
	}

	private Document load(ProjectPath path) {
		disk.project.load(path, ProjectStore.UNKNOWN, problem -> {
		});
		disk.settle();
		return disk.project.document(path);
	}

	// Another window edits the manifest while the files are written.
	@Test
	public void aManifestChangedDuringAnUpdateKeepsItsLine() throws Exception {
		disk.write("glow/glow.glsl", "#include <noise/noise.glsl>\n" + NEW);
		disk.write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n");
		new File(root, "glow/lib/noise").mkdirs();
		disk.write("glow/lib/noise/noise.glsl", "float n;\n");
		Document names = load(manifest);
		compare();
		chosen.apply(compared.take(), false);
		disk.settle();
		names.replace(0, names.text().length(), Text.of("{\"libraries\": " +
				"{\"glow\": \"../glow\", \"noise\": \"zoe/noise@9\"}}\n"));
		run();
		assertTrue(told.toString(), told.contains("half glow"));
		assertTrue(names.text().toString(),
				names.text().toString().contains("zoe/noise@9"));
	}

	// Its marks are in no file until all is decided, whoever writes.
	@Test
	public void aFileBeingMergedWithStorageIsNotCompared() throws Exception {
		Document text = load(file);
		text.replace(0, 0, Text.of("float mine;\n"));
		disk.settle();
		disk.write(file.toString(), "float other;\n" + OLD);
		disk.project.refresh(read -> {
		});
		disk.settle();
		disk.project.resolve(file, OpenProject.Choice.MERGE,
				disk.project.seen(file));
		disk.settle();
		assertNotNull(disk.project.openMerge(file));
		compare();
		assertEquals(List.of("cannot compare glow"), told);
		disk.restart();
		compare();
		assertEquals("also before it is opened again",
				List.of("cannot compare glow", "cannot compare glow"), told);
	}

	private void mergeWithStorage(ProjectPath path) throws Exception {
		disk.write(path.toString(), "float a;\n");
		load(path).replace(0, 0, Text.of("float mine;\n"));
		disk.settle();
		disk.write(path.toString(), "float other;\nfloat a;\n");
		disk.project.refresh(read -> {
		});
		disk.settle();
		disk.project.resolve(path, OpenProject.Choice.MERGE,
				disk.project.seen(path));
		disk.settle();
		assertNotNull(disk.project.openMerge(path));
	}

	@Test
	public void theMarksOfAMergeWithStorageReachNoShader() throws Exception {
		assertTrue(new File(root, "glow/lib/noise").mkdirs());
		mergeWithStorage(ProjectPath.of("glow/lib/noise/noise.glsl"));
		disk.write("glow/glow.glsl", "#include <noise/noise.glsl>\n" + NEW);
		compare();
		assertEquals(Said.Kind.CHANGED_ELSEWHERE,
				compared.merge().take().refused().kind());
		assertEquals(Said.Kind.CHANGED_ELSEWHERE,
				compared.take().refused().kind());
	}

	private void merging(String decided) throws Exception {
		compare();
		assertNotNull(compared.merge());
		chosen.decide(null);
		run();
		draft(HIDDEN, decided);
		compare();
		assertTrue(compared.merges());
	}

	@Test
	public void anOldQuestionGivesUpNoLaterMerge() throws Exception {
		hold = true;
		merging("float first;\n");
		chosen.abort();
		Runnable old = confirm;
		chosen.abort();
		confirm.run();
		run();
		assertFalse(HalfUpdate.waits(store(), copy));
		merging("float later;\n");
		int before = told.size();
		old.run();
		run();
		assertEquals("float later;\n", draft(HIDDEN));
		assertEquals("said, and shown anew", List.of("not updated glow",
				"show Sunset"), told.subList(before, told.size()));
	}

	@Test
	public void anOldSheetChangesNoLaterChoice() throws Exception {
		Files.write(new File(root, copy + "/pic.png").toPath(),
				new byte[]{0, 1});
		Files.write(new File(root, "glow/pic.png").toPath(),
				new byte[]{0, 2});
		merging("float both;\n");
		LibraryUpdateSheet.Chosen old = chosen;
		HalfUpdate.Clash picture = compared.take().clashes().get(1);
		chosen.choose(picture, HalfUpdate.Choice.YOURS);
		run();
		old.choose(picture, HalfUpdate.Choice.THEIRS);
		run();
		assertEquals(HalfUpdate.Choice.YOURS,
				compared.take().clashes().get(1).choice());
	}

	// The manifest named a published one meanwhile, and names mine again.
	@Test
	public void anOldMergeTakesNoUpdateThatWaits() throws Exception {
		disk.write("glow/glow.glsl", OLD);
		disk.write("glow/theirs.glsl", "float t;\n");
		disk.write(copy + "/mine.glsl", "float m;\n");
		compare();
		LibraryUpdateSheet.Chosen old = chosen;
		LibraryUpdate.Side side = compared.merge().take();
		assertFalse(side.isOpen());
		updateWithConflicts();
		chosen.decide(null);
		run();
		draft(HIDDEN, "float published;\n");
		disk.write(manifest.toString(), MANIFEST);
		hold = true;
		old.apply(side, true);
		run();
		assertEquals("float published;\n", draft(HIDDEN));
		assertFalse(new File(root, copy + "/theirs.glsl").exists());
		assertEquals("abandon " + copy + " a later update of glow waits",
				told.get(told.size() - 1));
	}

	@Test
	public void theFolderChosenForAMergeIsWrittenWithIt() throws Exception {
		assertTrue(new File(root, "glow").renameTo(new File(root, "light")));
		compare();
		updating.compare("key", copy, "key", "light", asker);
		run();
		chosen.decide(null);
		run();
		draft(HIDDEN, "float both;\n");
		compare();
		chosen.apply(compared.take(), true);
		run();
		assertEquals("float both;\n", disk.stored(file.toString()));
		assertEquals("../light", LibraryUpdate.origin(
				load(manifest).text().toString(), "glow"));
	}

	// The folder was chosen anew, and then another window says a third one.
	@Test
	public void aLineWrittenWhileTheSheetIsOpenIsNotWrittenOver()
			throws Exception {
		assertTrue(new File(root, "other").mkdir());
		disk.write("other/glow.glsl", NEW);
		Document names = load(manifest);
		updating.compare("key", copy, "key", "other", asker);
		run();
		String third = "{\"libraries\": {\"glow\": \"../third\"}}\n";
		names.replace(0, names.text().length(), Text.of(third));
		chosen.apply(compared.take(), false);
		run();
		assertEquals("not updated glow", told.get(told.size() - 1));
		assertEquals("CHANGED_SINCE", why);
		assertEquals(third, names.text().toString());
		assertEquals(OLD, disk.stored(file.toString()));
	}

	// The files came and the line did not: Undo leaves nothing to finish.
	@Test
	public void anUndoOfAnUpdateInPartTakesItsMark() throws Exception {
		unchangedNoise();
		File mark = new File(root, "Sunset/lib/noise/.updating");
		String old = disk.stored("Sunset/lib/noise/noise.glsl");
		Document names = load(manifest);
		String newer = "{\"libraries\": {\"noise\": \"zoe/noise@9\"}}\n";
		chosen.apply(compared.take(), false);
		disk.settle();
		queue.take().run();
		names.replace(0, names.text().length(), Text.of(newer));
		run();
		assertEquals("half noise", told.get(told.size() - 1));
		undo.run();
		run();
		assertEquals(old, disk.stored("Sunset/lib/noise/noise.glsl"));
		assertEquals(newer, names.text().toString());
		assertFalse(mark.exists());
	}

	@Test
	public void theOpenFileShowsTheNewTextAndUndoTheOld() throws Exception {
		Document document = load(file);
		compare();
		chosen.apply(compared.take(), true);
		run();
		assertEquals(List.of("show Sunset", "updated glow"), told);
		assertEquals(NEW, document.text().toString());
		assertEquals(OLD, disk.stored("Sunset/lib/glow old/glow.glsl"));
		undo.run();
		run();
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals(OLD, document.text().toString());
		assertFalse(new File(root, "Sunset/lib/glow old").exists());
		// A second tap does nothing.
		undo.run();
		run();
		assertEquals(2, told.size());
	}

	// An older version of one the app brings, changed by the user: the app
	// asks nobody, says so, and takes it back.
	@Test
	public void aBundledOneIsUpdatedWithoutTheSiteAndSaysWhatWasChanged()
			throws Exception {
		ProjectPath mine = ProjectPath.of("Sunset/lib/noise/noise.glsl");
		String wrote = "float hash21(vec2 p) { return 0.5; }\n";
		assertTrue(new File(root, "Sunset/lib/noise").mkdir());
		Files.write(new File(root, mine.toString()).toPath(),
				wrote.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(root, manifest.toString()).toPath(),
				"{\"libraries\": {\"noise\": \"shadereditor/noise@1\"}}\n"
						.getBytes(StandardCharsets.UTF_8));
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals(List.of("show Sunset"), told);
		assertEquals(List.of(), asked);
		assertEquals(Set.of("noise.glsl"), compared.yours());
		// All of it is of version 2, but for what the user wrote.
		chosen.decide(null);
		run();
		String hidden = "Sunset/lib/noise/.shadereditor-update/noise.glsl";
		draft(hidden, draft(hidden).replaceAll(
				"(?s)<<<<<<<.*?=======\n(.*?)>>>>>>>[^\n]*\n", "$1"));
		compare(ProjectPath.of("Sunset/lib/noise"));
		chosen.apply(compared.take(), false);
		run();
		assertTrue(disk.stored(mine.toString()).contains("LIB_NOISE"));
		assertTrue(disk.project.document(manifest).text().toString()
				.contains("shadereditor/noise@2"));
		undo.run();
		run();
		assertEquals(wrote, disk.stored(mine.toString()));
		assertTrue(disk.project.document(manifest).text().toString()
				.contains("shadereditor/noise@1"));
	}

	// A copy of one the app brought in which nothing was changed.
	private void unchangedNoise() throws IOException {
		assertTrue(new File(root, "Sunset/lib/noise").mkdir());
		Files.copy(new File(ExamplesTest.folder().getParentFile(),
				"library-old/noise/1/noise.glsl").toPath(),
				new File(root, "Sunset/lib/noise/noise.glsl").toPath());
		disk.write(manifest.toString(),
				"{\"libraries\": {\"noise\": \"shadereditor/noise@1\"}}\n");
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals(Set.of(), compared.yours());
	}

	@Test
	public void oldFilesThatAreNotKeptComeBackWithUndo() throws Exception {
		unchangedNoise();
		String old = disk.stored("Sunset/lib/noise/noise.glsl");
		chosen.apply(compared.take(), false);
		run();
		assertTrue(disk.stored("Sunset/lib/noise/noise.glsl")
				.contains("LIB_NOISE"));
		assertFalse(new File(root, "Sunset/lib/noise old").exists());
		undo.run();
		run();
		assertEquals(old, disk.stored("Sunset/lib/noise/noise.glsl"));
		// Compared again, it is the same question.
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals(Set.of(), compared.yours());
	}

	@Test
	public void whereTheOldFilesAreIsSaid() throws Exception {
		unchangedNoise();
		chosen.apply(compared.take(), true);
		run();
		assertEquals("version 2, old in Sunset / lib / noise old noise",
				told.get(told.size() - 1));
		undo.run();
		run();
		assertFalse(new File(root, "Sunset/lib/noise old").exists());
	}

	// Kept on purpose, cut off, and a line typed before the next look.
	@Test
	public void theOldFilesAreNamedBesideWhatIsKept() throws Exception {
		unchangedNoise();
		String noise = "Sunset/lib/noise/noise.glsl";
		UpdateLog.begin(store(), compared, compared.take(), true);
		disk.write(noise, "float typed;\n");
		String says = disk.stored(manifest.toString());
		disk.write(manifest.toString(), "{");
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertTrue(why, why.contains(
				"the old files are in Sunset/lib/noise old;"));
		disk.write(manifest.toString(), says);
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals("kept Sunset / lib / noise old 2; the old files are in " +
				"Sunset / lib / noise old noise", told.get(told.size() - 1));
		assertEquals("float typed;\n",
				disk.stored("Sunset/lib/noise old 2/noise.glsl"));
	}

	private Document noise() throws Exception {
		Document document = load(ProjectPath.of(
				"Sunset/lib/noise/noise.glsl"));
		document.replace(0, 0, Text.of("// first\n"));
		return document;
	}

	@Test
	public void whatIsTypedWhileTheSheetIsOpenIsNotLost() throws Exception {
		unchangedNoise();
		Document document = noise();
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		document.replace(0, 0, Text.of("// second\n"));
		chosen.apply(compared.take(), true);
		run();
		assertEquals("not updated noise", told.get(told.size() - 1));
		assertTrue(document.text().toString()
				.startsWith("// second\n// first\n"));
	}

	@Test
	public void whatAnotherWroteIsSeenAndNeverWrittenOver() throws Exception {
		unchangedNoise();
		ProjectPath path = ProjectPath.of("Sunset/lib/noise/noise.glsl");
		String was = load(path).text().toString();
		disk.write(path.toString(), "// other\n" + was);
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals(Set.of("noise.glsl"), compared.yours());
		chosen.apply(compared.take(), false);
		run();
		assertTrue(disk.stored(path.toString()).startsWith("// other\n"));
		// Beside unsaved text only the user can say which stays.
		disk.project.document(path).replace(0, 0, Text.of("// mine\n"));
		disk.write(path.toString(), "// third\n" + was);
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals("cannot compare noise", told.get(told.size() - 1));
	}

	@Test
	public void aManifestThatSaysAnotherVersionSinceIsNotChanged()
			throws Exception {
		unchangedNoise();
		String newer = "{\"libraries\": {\"noise\": " +
				"\"shadereditor/noise@99\"}}\n";
		Document document = load(manifest);
		document.replace(0, document.text().length(), Text.of(newer));
		chosen.apply(compared.take(), false);
		run();
		assertEquals("not updated noise", told.get(told.size() - 1));
		assertEquals(newer, document.text().toString());
	}

	// It could not be stored with the version of the files.
	@Test
	public void aManifestInConflictIsAskedForFirst() throws Exception {
		unchangedNoise();
		String old = disk.stored("Sunset/lib/noise/noise.glsl");
		load(manifest).replace(0, 0, Text.of(" "));
		disk.write(manifest.toString(), "{\"entry\": \"a.frag\", " +
				"\"libraries\": {\"noise\": \"shadereditor/noise@1\"}}\n");
		chosen.apply(compared.take(), false);
		run();
		assertEquals("not updated noise", told.get(told.size() - 1));
		assertEquals(old, disk.stored("Sunset/lib/noise/noise.glsl"));
		updating.compare("key", ProjectPath.of("Sunset/lib/noise"), asker);
		run();
		assertEquals("cannot compare noise", told.get(told.size() - 1));
	}

	@Test
	public void theMarkOfAMergeGoesOnceTheManifestIsStored()
			throws Exception {
		unchangedNoise();
		File mark = new File(root, "Sunset/lib/noise/.updating");
		chosen.apply(compared.take(), false);
		run();
		assertTrue(disk.stored(manifest.toString()).contains("noise@2"));
		assertFalse(mark.exists());
		undo.run();
		run();
		assertTrue(disk.stored(manifest.toString()).contains("noise@1"));
		assertFalse(mark.exists());
	}

	@Test
	public void aFileChangedWhileTheSheetIsOpenIsNotDeleted()
			throws Exception {
		unchangedNoise();
		disk.write("Sunset/lib/noise/noise.glsl", "// mine\n");
		chosen.apply(compared.take(), false);
		run();
		assertEquals("not updated noise", told.get(told.size() - 1));
		assertEquals("CHANGED_SINCE", why);
		assertEquals("// mine\n",
				disk.stored("Sunset/lib/noise/noise.glsl"));
	}

	@Test
	public void aBundledVersionOfANewerAppIsNotPutBack() throws Exception {
		Files.write(new File(root, manifest.toString()).toPath(),
				"{\"libraries\": {\"glow\": \"shadereditor/glow@99\"}}\n"
						.getBytes(StandardCharsets.UTF_8));
		updating.compare("key", copy, asker);
		run();
		assertEquals(1, told.size());
		assertEquals(OLD, disk.stored(file.toString()));
	}

	@Test
	public void anUndoThatFailedIsOfferedAgain() throws Exception {
		compare();
		chosen.apply(compared.take(), false);
		run();
		full = true;
		undo.run();
		run();
		assertTrue(told.toString(), told.get(2).startsWith("not undone "));
		assertEquals(NEW, disk.stored(file.toString()));
		full = false;
		undo.run();
		run();
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals(3, told.size());
	}

	@Test
	public void unsavedTextIsSavedFirstAndComesBack() throws Exception {
		Document document = load(file);
		document.replace(0, 0, Text.of("// mine\n"));
		compare();
		chosen.apply(compared.take(), false);
		run();
		assertEquals(NEW, document.text().toString());
		assertFalse(disk.project.unsaved().contains(file));
		// In reach of the editor's own Undo too.
		assertTrue(document.canUndo());
		undo.run();
		run();
		assertEquals("// mine\n" + OLD, document.text().toString());
		assertEquals("// mine\n" + OLD, disk.stored(file.toString()));
	}

	@Test
	public void whatIsTypedAfterwardsStays() throws Exception {
		Document document = load(file);
		compare();
		chosen.apply(compared.take(), false);
		run();
		document.replace(0, 0, Text.of("// more\n"));
		undo.run();
		run();
		assertEquals("not undone " + file + " was changed since", told.get(told.size() - 1));
		assertEquals("// more\n" + NEW, document.text().toString());
		assertEquals("// more\n" + NEW, disk.stored(file.toString()));
	}

	@Test
	public void theLibraryTakesUnsavedTextAndTheCopyKeepsIt()
			throws Exception {
		Document document = load(file);
		document.replace(0, 0, Text.of("// mine\n"));
		compare();
		chosen.apply(compared.put(), true);
		run();
		assertEquals("// mine\n" + OLD, disk.stored("glow/glow.glsl"));
		assertEquals("// mine\n" + OLD, document.text().toString());
		assertEquals(NEW, disk.stored("glow old/glow.glsl"));
		compare();
		assertEquals("same glow", told.get(told.size() - 1));
	}

	@Test
	public void aMovedLibraryIsAskedForOnce() {
		assertTrue(new File(root, "glow").renameTo(new File(root, "light")));
		compare();
		updating.compare("key", copy, "other", "light", asker);
		updating.compare("key", copy, "key", "light", asker);
		run();
		assertEquals(List.of("where Sunset/lib/glow glow",
				"cannot compare glow", "show Sunset"), told);
		// Not while nothing is chosen: the folder may be a wrong one.
		assertEquals(MANIFEST, load(manifest).text().toString());
		chosen.apply(compared.put(), false);
		run();
		assertEquals(MANIFEST.replace("../glow", "../light"),
				load(manifest).text().toString());
		undo.run();
		run();
		assertEquals(MANIFEST, load(manifest).text().toString());
		chosen.apply(compared.take(), false);
		run();
		// From its text, saved or not.
		compare();
		assertEquals("same glow", told.get(told.size() - 1));
	}

	@Test
	public void aMovedLibraryThatIsTheSameIsNamedAtOnce() throws Exception {
		disk.write("glow/glow.glsl", OLD);
		assertTrue(new File(root, "glow").renameTo(new File(root, "light")));
		updating.compare("key", copy, "key", "light", asker);
		run();
		assertEquals(List.of("same glow"), told);
		assertEquals(MANIFEST.replace("../glow", "../light"),
				load(manifest).text().toString());
	}

	// The copy is of version 3 of a published library, which is files now.
	private void publish(String id, int version, String... files)
			throws IOException {
		disk.write(manifest.toString(),
				"{\"libraries\": {\"glow\": \"mira/glow@3\"}}\n");
		site = published(id, version, files);
	}

	private PublishedLibrary published(String id, int version,
			String... files) throws IOException {
		var library = new SiteLibrary(id, version, Map.of(), files);
		String name = id.substring(id.indexOf('/') + 1);
		ZipProjectFiles zip;
		try {
			zip = ZipProjectFiles.of(library.files.get(library.zip));
		} catch (ZipProjectFiles.Unusable e) {
			throw new AssertionError(e);
		}
		String value = id + "@" + version;
		return new PublishedLibrary(new Index.Library(id, name, "mira",
				"MIT", version, null, Map.of(), false, null, Map.of(), List.of()), version <= 3 && !half
				? null
				: new LibraryAdding.Source(zip, ProjectPath.of(name), name,
				value, false, Set.of()));
	}

	// The comparison, up to what the site answers and then the rest.
	private void update() {
		updating.compare("key", copy, asker);
		run(true);
		waits.run();
		run();
	}

	@Test
	public void aNewerVersionTakesThePlaceOfTheCopyAndUndoBringsItBack()
			throws Exception {
		publish("mira/glow", 5, "glow.glsl", NEW, "rain.glsl", NEW);
		disk.write("Sunset/lib/glow/fog.glsl", OLD);
		Document document = load(file);
		update();
		assertEquals(List.of("mira/glow above 3"), asked);
		assertEquals(List.of("show Sunset"), told);
		assertEquals(Map.of("glow.glsl", LibraryUpdate.State.CHANGES,
				"rain.glsl", LibraryUpdate.State.NEW,
				"fog.glsl", LibraryUpdate.State.GOES),
				compared.take().files());
		// Nothing was changed by asking.
		assertEquals(OLD, disk.stored(file.toString()));
		chosen.apply(compared.take(), true);
		run();
		assertEquals("version 5, old in Sunset / lib / glow old glow",
				told.get(1));
		assertEquals(NEW, document.text().toString());
		assertEquals(OLD, disk.stored("Sunset/lib/glow old/fog.glsl"));
		assertFalse(new File(root, "Sunset/lib/glow/fog.glsl").exists());
		assertTrue(load(manifest).text().toString()
				.contains("\"mira/glow@5\""));
		undo.run();
		run();
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals(OLD, disk.stored("Sunset/lib/glow/fog.glsl"));
		assertFalse(new File(root, "Sunset/lib/glow/rain.glsl").exists());
		assertTrue(load(manifest).text().toString()
				.contains("\"mira/glow@3\""));
	}

	// The tap compares again, and has to have the base then too.
	@Test
	public void theUsersLineStaysInAPublishedOne() throws Exception {
		String old = "float a;\n\n\n\nfloat b;\n";
		disk.write(file.toString(), old.replace("float a", "float mine"));
		publish("mira/glow", 5, "glow.glsl", old.replace("float b", "float c"));
		// The fake hands out an old version only of one that is half.
		half = true;
		LibraryAdding.Source base =
				published("mira/glow", 3, "glow.glsl", old).source();
		half = false;
		site = new PublishedLibrary(site.library(), site.source(), null, base);
		update();
		assertEquals(LibraryUpdate.State.MERGED,
				compared.take().files().get("glow.glsl"));
		chosen.apply(compared.take(), false);
		run();
		assertEquals("float mine;\n\n\n\nfloat c;\n",
				disk.stored(file.toString()));
	}

	// Both changed the line of one file; the other file goes, and the user
	// changed it.
	private void updateWithConflicts() throws Exception {
		disk.write(file.toString(), "float mine;\n");
		disk.write("Sunset/lib/glow/rain.glsl", "float my;\n");
		publish("mira/glow", 5, "glow.glsl", "float its;\n");
		half = true;
		LibraryAdding.Source base = published("mira/glow", 3, "glow.glsl",
				"float a;\n", "rain.glsl", "float r;\n").source();
		half = false;
		site = new PublishedLibrary(site.library(), site.source(), null, base);
		update();
	}

	private static final String HIDDEN =
			"Sunset/lib/glow/.shadereditor-update/glow.glsl";

	@Test
	public void conflictsAreDecidedAndTheUndoLeadsBackToThem()
			throws Exception {
		updateWithConflicts();
		assertTrue(compared.take().isOpen());
		HalfUpdate.Clash rain = compared.take().clashes().get(1);
		chosen.choose(rain, HalfUpdate.Choice.YOURS);
		run();
		assertEquals("the same sheet, looked at again", 2, told.size());
		assertEquals(HalfUpdate.Choice.YOURS,
				compared.take().clashes().get(1).choice());
		chosen.decide(null);
		run();
		assertEquals("edit " + HIDDEN, told.get(2));
		assertEquals("float mine;\n", disk.stored(file.toString()));
		// What the editor has counts, saved or not; no site is asked.
		Document document = load(ProjectPath.of(HIDDEN));
		document.replace(0, document.text().length(),
				Text.of("float both;\n"));
		site = null;
		compare();
		assertEquals(1, asked.size());
		assertFalse(compared.take().isOpen());
		chosen.apply(compared.take(), false);
		run();
		assertEquals("version 5 glow", told.get(told.size() - 1));
		assertEquals("float both;\n", disk.stored(file.toString()));
		assertEquals("float my;\n",
				disk.stored("Sunset/lib/glow/rain.glsl"));
		assertFalse(HalfUpdate.waits(store(), copy));
		undo.run();
		run();
		assertEquals("float mine;\n", disk.stored(file.toString()));
		compare();
		assertEquals(1, asked.size());
		assertFalse(compared.take().isOpen());
	}

	// Another window wrote the library's line while the files came.
	@Test
	public void whatWasDecidedComesBackWhereTheLineIsNotWritten()
			throws Exception {
		updateWithConflicts();
		chosen.choose(compared.take().clashes().get(1),
				HalfUpdate.Choice.YOURS);
		run();
		draft(HIDDEN, "float both;\n");
		compare();
		Document names = load(manifest);
		String was = names.text().toString();
		chosen.apply(compared.take(), false);
		disk.settle();
		queue.take().run();
		names.replace(0, names.text().length(), Text.of(
				"{\"libraries\": {\"glow\": \"zoe/glow@9\"}}\n"));
		run();
		assertEquals("half glow", told.get(told.size() - 1));
		assertEquals("float both;\n", disk.stored(file.toString()));
		assertFalse(HalfUpdate.waits(store(), copy));
		undo.run();
		run();
		assertEquals("float mine;\n", disk.stored(file.toString()));
		assertEquals("float both;\n", draft(HIDDEN));
		assertFalse(new File(root, copy + "/.updating").exists());
		names.replace(0, names.text().length(), Text.of(was));
		compare();
		assertFalse(compared.take().isOpen());
	}

	@Test
	public void anUpdateIsGivenUpAndOneOfAnotherVersionIsAskedAbout()
			throws Exception {
		updateWithConflicts();
		chosen.decide("glow.glsl");
		run();
		compare();
		chosen.abort();
		run();
		assertEquals("abandon " + copy + " 3", told.get(told.size() - 1));
		assertFalse(HalfUpdate.waits(store(), copy));
		assertEquals("float mine;\n", disk.stored(file.toString()));
		update();
		chosen.decide(null);
		run();
		disk.write(manifest.toString(),
				"{\"libraries\": {\"glow\": \"mira/glow@4\"}}\n");
		compare();
		assertEquals("abandon " + copy + " 4", told.get(told.size() - 1));
		assertFalse(HalfUpdate.waits(store(), copy));
	}

	@Test
	public void withoutSpaceNothingIsBegunAndItSaysWhy() throws Exception {
		updateWithConflicts();
		full = true;
		chosen.decide(null);
		run();
		assertEquals("not updated glow", told.get(1));
		assertFalse(updating.isBusy());
		assertFalse(HalfUpdate.waits(store(), copy));
	}

	@Test
	public void whatWaitsGoesAlongWithTheLibrarysName() throws Exception {
		updateWithConflicts();
		chosen.decide(null);
		run();
		String marked = draft(HIDDEN);
		OpenProject.Moved[] moved = {null};
		disk.project.rename(copy, ProjectPath.of("Sunset/lib/light"), null,
				null, done -> moved[0] = done);
		run();
		assertTrue(moved[0] instanceof OpenProject.Renamed);
		assertEquals(marked, draft(HIDDEN.replace("lib/glow", "lib/light")));
		assertFalse(HalfUpdate.waits(store(), copy));
	}

	// Its text was typed and not saved when the update was written.
	@Test
	public void noTextIsLeftOfAnUpdateThatIsOver() throws Exception {
		for (boolean abort : new boolean[]{true, false}) {
			updateWithConflicts();
			chosen.choose(compared.take().clashes().get(1),
					HalfUpdate.Choice.YOURS);
			run();
			Document document = load(ProjectPath.of(HIDDEN));
			document.replace(0, document.text().length(),
					Text.of("float both;\n"));
			compare();
			if (abort) {
				chosen.abort();
			} else {
				chosen.apply(compared.take(), false);
			}
			run();
			assertEquals(Set.of(), disk.project.unsaved());
			assertEquals(Map.of(), disk.project.conflicts());
			assertFalse(HalfUpdate.waits(store(), copy));
		}
	}

	@Test
	public void itsTextIsInNoRowOnceItIsOver() throws Exception {
		ProjectPath draft = ProjectPath.of(HIDDEN);
		disk.build(ProjectPath.of("Sunset/main.frag"));
		for (boolean abort : new boolean[]{true, false}) {
			updateWithConflicts();
			chosen.choose(compared.take().clashes().get(1),
					HalfUpdate.Choice.YOURS);
			run();
			load(draft);
			for (ProjectPath path : List.of(draft, file)) {
				disk.project.show(path);
				disk.project.look(path);
			}
			assertTrue(disk.project.row().contains(draft));
			assertFalse(disk.project.offersRun(draft));
			draft(HIDDEN, "float both;\n");
			compare();
			if (abort) {
				chosen.abort();
			} else {
				chosen.apply(compared.take(), false);
			}
			run();
			assertFalse(disk.project.row().contains(draft));
		}
	}

	// The library is the new version by hand, but something was decided.
	@Test
	public void aDraftIsNotGivenUpWithoutATap() throws Exception {
		updateWithConflicts();
		chosen.decide(null);
		run();
		draft(HIDDEN, "important draft\n");
		disk.write(file.toString(), "float its;\n");
		assertTrue(new File(root, copy + "/rain.glsl").delete());
		compare();
		assertTrue(compared.take().isOpen());
		assertEquals("important draft\n", draft(HIDDEN));
	}

	private static final String UNNAMED =
			"glow is not one of the libraries of this project any more";

	// Its line is gone, or it was moved where no manifest names it.
	@Test
	public void anUpdateOfALibraryNobodyNamesCanBeGivenUp()
			throws Exception {
		for (String to : new String[]{"Sunset/lib/glow", "Sunset/glow"}) {
			updateWithConflicts();
			chosen.decide(null);
			run();
			ProjectPath at = ProjectPath.of(to);
			if (at.equals(copy)) {
				disk.write(manifest.toString(), "{}\n");
			} else {
				disk.project.rename(copy, at, null, null, done -> {
				});
				run();
			}
			assertTrue(HalfUpdate.waits(store(), at));
			compare(at);
			assertEquals("abandon " + at + " " + UNNAMED,
					told.get(told.size() - 1));
			assertFalse(HalfUpdate.waits(store(), at));
			assertEquals("float mine;\n", disk.stored(at + "/glow.glsl"));
			disk.write(manifest.toString(), MANIFEST);
		}
	}

	@Test
	public void anUpdateThatCannotBeReadCanBeGivenUp() throws Exception {
		for (String damaged : new String[]{"zip", "log"}) {
			open();
			updateWithConflicts();
			chosen.decide(null);
			run();
			try (Stream<Path> all = Files.walk(
					root.getParentFile().toPath())) {
				for (Path zip : all.filter(path -> path.endsWith(
						".shadereditor-update/zip")).toList()) {
					Files.write(zip.resolveSibling(damaged),
							new byte[]{'P', 'K'});
				}
			}
			disk.write(copy + "/.updating", "");
			compare();
			assertEquals("abandon " + copy +
							" the update that waits is damaged",
					told.get(told.size() - 1));
			assertFalse(HalfUpdate.waits(store(), copy));
			assertEquals("float mine;\n", disk.stored(file.toString()));
			update();
			assertTrue(compared.cut());
		}
	}

	@Test
	public void whatWasBegunIsFinishedWhereWhatWaitedIsDamaged()
			throws Exception {
		updateWithConflicts();
		chosen.decide(null);
		run();
		draft(HIDDEN, "float both;\n");
		compare();
		chosen.choose(compared.take().clashes().get(1),
				HalfUpdate.Choice.YOURS);
		run();
		UpdateLog.begin(store(), compared, compared.take(), false);
		// The app was killed there: only the app's storage has the rest.
		disk.write(file.toString(), "float b");
		assertFalse(LibraryUpdate.canAbort(store(), copy));
		try (Stream<Path> all = Files.walk(root.getParentFile().toPath())) {
			for (Path zip : all.filter(path -> path.endsWith(
					".shadereditor-update/zip")).toList()) {
				Files.write(zip, new byte[]{'P', 'K'});
			}
		}
		assertFalse(LibraryUpdate.canAbort(store(), copy));
		compare();
		assertEquals("kept Sunset / lib / glow old glow",
				told.get(told.size() - 1));
		assertFalse(UpdateLog.lies(store(), copy));
		assertEquals("float both;\n", disk.stored(file.toString()));
		undo.run();
		run();
		assertEquals("float mine;\n", disk.stored(file.toString()));
		assertTrue(HalfUpdate.waits(store(), copy));
	}

	@Test
	public void whereTheManifestIsBrokenBothAreSaid() throws Exception {
		publish("mira/glow", 5, "glow.glsl", "float its;\n");
		update();
		UpdateLog.begin(store(), compared, compared.take(), false);
		disk.write(file.toString(), "float typed;\n");
		disk.write(manifest.toString(), "{");
		compare();
		String last = told.get(told.size() - 1);
		assertTrue(last, last.startsWith("half glow"));
		assertTrue(why, why.contains("glow old"));
		assertTrue(UpdateLog.lies(store(), copy));
		disk.write(manifest.toString(),
				"{\"libraries\": {\"glow\": \"mira/glow@3\"}}\n");
		compare();
		assertFalse(UpdateLog.lies(store(), copy));
		assertTrue(disk.stored(manifest.toString()).contains("mira/glow@5"));
	}

	@Test
	public void aCopyThatLeftLibIsFinished() throws Exception {
		compare();
		UpdateLog.begin(store(), compared, compared.take(), false);
		ProjectPath to = ProjectPath.of("glow2");
		disk.project.rename(copy, to, done -> {
		});
		run();
		assertTrue(UpdateLog.lies(store(), to));
		compare(to);
		assertFalse(UpdateLog.lies(store(), to));
		assertEquals(NEW, disk.stored("glow2/glow.glsl"));
	}

	@Test
	public void deletingTheProjectKeepsWhatWaitsForItsUndo()
			throws Exception {
		updateWithConflicts();
		chosen.decide(null);
		run();
		ProjectPath project = ProjectPath.of("Sunset");
		boolean[] waits = {false};
		disk.project.waiting(List.of(project), found -> waits[0] = found);
		disk.settle();
		assertTrue(waits[0]);
		String marked = draft(HIDDEN);
		OpenProject.Moved[] moved = {null};
		disk.project.delete(project, Map.of(), done -> moved[0] = done);
		run();
		assertFalse(HalfUpdate.waits(store(), copy));
		disk.project.restore(((OpenProject.Deleted) moved[0]).undo(), done -> {
		});
		run();
		assertEquals(marked, draft(HIDDEN));
	}

	// The manifest names a library of somebody else by the time the site
	// answers.
	@Test
	public void anAnswerForAnotherLibraryChangesNothing() throws Exception {
		publish("mira/glow", 5, "glow.glsl", OLD);
		updating.compare("key", copy, asker);
		run(true);
		String other = MANIFEST.replace("../glow", "zoe/glow@3");
		disk.write(manifest.toString(), other);
		waits.run();
		run();
		assertEquals(List.of("cannot compare glow"), told);
		assertEquals(other, disk.stored(manifest.toString()));
	}

	@Test
	public void ofAPublishedOneUnsavedTextComesBackToo() throws Exception {
		publish("mira/glow", 5, "glow.glsl", NEW);
		Document document = load(file);
		document.replace(0, 0, Text.of("// mine\n"));
		update();
		chosen.apply(compared.take(), true);
		run();
		assertEquals("// mine\n" + OLD,
				disk.stored("Sunset/lib/glow old/glow.glsl"));
		undo.run();
		run();
		assertEquals("// mine\n" + OLD, document.text().toString());
	}

	@Test
	public void withNothingNewerItSaysSoAndAsksNothing() throws Exception {
		publish("mira/glow", 3, "glow.glsl", NEW);
		update();
		assertEquals(List.of("current glow"), told);
		assertEquals(OLD, disk.stored(file.toString()));
	}

	// The user deleted one file and changed the other: that one is named
	// before anything takes its place, though the version is the same.
	@Test
	public void aHalfCopyIsComparedInItsOwnVersion() throws Exception {
		half = true;
		publish("mira/glow", 3, "glow.glsl", NEW, "fog.glsl", NEW);
		update();
		assertEquals(List.of("mira/glow above 0"), asked);
		assertEquals(Map.of("glow.glsl", LibraryUpdate.State.CHANGES,
				"fog.glsl", LibraryUpdate.State.NEW),
				compared.take().files());
		assertEquals(OLD, disk.stored(file.toString()));
		chosen.apply(compared.take(), true);
		run();
		assertEquals(NEW, disk.stored("Sunset/lib/glow/fog.glsl"));
		assertEquals(OLD, disk.stored("Sunset/lib/glow old/glow.glsl"));
	}

	@Test
	public void aVersionWithTheSameFilesIsOnlyNamed() throws Exception {
		publish("mira/glow", 5, "glow.glsl", OLD);
		update();
		assertEquals(List.of("version 5 glow"), told);
		assertTrue(load(manifest).text().toString()
				.contains("\"mira/glow@5\""));
	}

	// An app of before wrote all of version 5 but the manifest's line.
	@Test
	public void whatWasWrittenButNotNamedIsAskedForAndNamed()
			throws Exception {
		publish("mira/glow", 5, "glow.glsl", NEW);
		disk.write(file.toString(), NEW);
		disk.write(copy + "/.updating",
				"mira/glow@5\nmira/glow@3 mira/glow@5\n" +
				"505667ebd46812f5 1 66cbfba9e0b1898e glow.glsl\nend");
		update();
		assertEquals(List.of("mira/glow above 0"), asked);
		assertEquals(List.of("current glow"), told);
		assertTrue(load(manifest).text().toString()
				.contains("\"mira/glow@5\""));
		assertFalse(new File(root, copy + "/.updating").exists());
	}

	@Test
	public void renamedAndTakenDownLeaveTheCopy() throws Exception {
		publish("mira/light", 5, "light.glsl", NEW);
		update();
		site = null;
		down = new Site.Failure(Site.Failure.Why.GONE, "gone", null);
		update();
		assertEquals(List.of("now light glow", "gone glow"), told);
		assertEquals(OLD, disk.stored(file.toString()));
		assertEquals("{\"libraries\": {\"glow\": \"mira/glow@3\"}}\n",
				load(manifest).text().toString());
	}

	// Nothing can finish it: the copy stays half, and what to do is said.
	@Test
	public void aCutOneThatIsRenamedOrTakenDownIsSaidToBeHalf()
			throws Exception {
		disk.write("Sunset/lib/glow/.updating", "mira/glow@5");
		publish("mira/light", 5, "light.glsl", NEW);
		update();
		site = null;
		down = new Site.Failure(Site.Failure.Why.GONE, "gone", null);
		update();
		assertEquals(List.of("cut, now light glow", "cut, gone glow"), told);
	}

	// The files came, and a kill before the manifest was stored.
	@Test
	public void theLineOfANeededLibraryIsWrittenLater() throws Exception {
		File from = new File(ExamplesTest.folder().getParentFile(),
				"libraries/spectrum");
		assertTrue(new File(root, "Sunset/lib/spectrum").mkdirs());
		for (File file : from.listFiles()) {
			if (file.isFile() && !file.getName().equals(
					"shader-project.json") && !file.getName().equals(
					"main.frag")) {
				disk.write("Sunset/lib/spectrum/" + file.getName(),
						new String(Files.readAllBytes(file.toPath()),
								StandardCharsets.UTF_8));
			}
		}
		disk.write(manifest.toString(), "{\"libraries\": {\"spectrum\": " +
				"\"shadereditor/spectrum@4\", \"fft\": " +
				"\"shadereditor/fft@1\"}}\n");
		ProjectPath spectrum = ProjectPath.of("Sunset/lib/spectrum");
		updating.compare("key", spectrum, asker);
		run();
		UpdateLog.begin(store(), compared, compared.take(), false);
		UpdateLog.finish(store(), spectrum);
		updating.compare("key", spectrum, asker);
		run();
		String text = load(manifest).text().toString();
		assertTrue(text, text.contains("shadereditor/fft@2"));
		assertFalse(new File(root, "Sunset/lib/spectrum/.updating").exists());
	}

	@Test
	public void undoLeavesAFolderMadeSince() throws Exception {
		assertTrue(new File(root, "glow/new/inner").mkdirs());
		disk.write("glow/new/inner/n.glsl", "float n;\n");
		compare();
		chosen.apply(compared.take(), false);
		run();
		File inner = new File(root, "Sunset/lib/glow/new/inner");
		assertTrue(new File(inner, "n.glsl").delete());
		assertTrue(inner.delete());
		assertTrue(inner.mkdir());
		undo.run();
		run();
		assertTrue(inner.isDirectory());
	}

	// The files are of two versions, whatever the manifest says: also the
	// version it names is fetched whole.
	@Test
	public void oneThatWasCutOffIsAskedForWhole() throws Exception {
		publish("mira/glow", 5, "glow.glsl", NEW);
		disk.write("Sunset/lib/glow/.updating", "mira/glow@5");
		update();
		assertEquals(List.of("mira/glow above 0"), asked);
		assertTrue(compared.cut());
		chosen.apply(compared.take(), true);
		run();
		assertFalse(new File(root, "Sunset/lib/glow/.updating").exists());
	}

	@Test
	public void cancelWhileTheSiteIsAskedEndsThatToo() throws Exception {
		publish("mira/glow", 5, "glow.glsl", NEW);
		updating.compare("key", copy, asker);
		run(true);
		assertTrue(updating.isBusy());
		cancel.run();
		assertFalse(updating.isBusy());
		assertEquals("ended", asked.get(1));
		waits.run();
		run();
		assertEquals(List.of(), told);
	}

	// One that the app brought once and no longer does: nothing to compare
	// with, and no site to ask.
	@Test
	public void oneTheAppNoLongerBringsIsNotAskedFor() throws Exception {
		disk.write(manifest.toString(),
				"{\"libraries\": {\"glow\": \"shadereditor/gone@1\"}}\n");
		compare();
		assertEquals(List.of("cannot compare glow"), told);
		assertEquals(List.of(), asked);
	}

	// What others ask of the queue is done while calls are looked at, and
	// Cancel ends that without a word.
	@Test
	public void cancelEndsItAndTheQueueIsFree() {
		updating.compare("key", copy, asker);
		assertTrue(updating.isBusy());
		cancel.run();
		// Another starts at once, and the first one does not end it.
		updating.compare("key", copy, asker);
		assertTrue(updating.isBusy());
		cancel.run();
		assertFalse(updating.isBusy());
		run();
		assertEquals(List.of(), told);
		updating.compare("key", copy, asker);
		cancel.run();
		compare();
		assertEquals(List.of("show Sunset"), told);
	}

	@Test
	public void theManifestsLineForWhatComesAlongGoesWithUndo()
			throws Exception {
		disk.write("glow/glow.glsl", "#include <hash/hash.glsl>\n" + NEW);
		disk.write("glow/shader-project.json",
				"{\"libraries\": {\"hash\": \"anna/hash@2\"}}\n");
		assertTrue(new File(root, "glow/lib/hash").mkdirs());
		disk.write("glow/lib/hash/hash.glsl", "float hash;\n");
		compare();
		chosen.apply(compared.take(), false);
		run();
		Document names = disk.project.document(manifest);
		assertTrue(names.text().toString().contains("anna/hash@2"));
		undo.run();
		run();
		assertEquals(MANIFEST, names.text().toString());
		assertFalse(new File(root, "Sunset/lib/hash").exists());
	}
}
