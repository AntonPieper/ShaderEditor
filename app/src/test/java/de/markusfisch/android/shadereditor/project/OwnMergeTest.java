package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.editor.Conflicts;
import de.markusfisch.android.shadereditor.editor.Text;

// A copy of a library of one's own and that library, both changed: both are
// put into the copy, and the library stays.
public class OwnMergeTest {
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");
	private static final String BOTH = "(?s)<<<<<<< [^\n]*\n(.*?)=======\n" +
			"(.*?)>>>>>>> [^\n]*\n";

	private static final class Killed extends Error {
	}

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private File root;
	private File updates;
	// How many writes are left until the app is killed.
	private int left = Integer.MAX_VALUE;

	@Before
	public void open() throws IOException {
		root = new File(folder.newFolder(), "project");
		updates = folder.newFolder();
		write("Sunset/main.frag", "void main() {}\n");
		write("Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"../glow\"}}\n");
		write(COPY + "/glow.glsl", "top\nmine\nsame\nend\nonly mine\n");
		write(COPY + "/alike.glsl", "alike\n");
		write(COPY + "/mine.glsl", "mine\n");
		write("glow/glow.glsl", "top\nits\nsame\nnew\nend\n");
		write("glow/alike.glsl", "alike\r\n");
		write("glow/its.glsl", "its\n");
		write("glow/main.frag", "void main() { glow(); }\n");
		write("LICENSE", "free\n");
	}

	private void write(String path, byte[] bytes) throws IOException {
		File file = new File(root, path);
		assertTrue(file.getParentFile().isDirectory() ||
				file.getParentFile().mkdirs());
		Files.write(file.toPath(), bytes);
	}

	private void write(String path, String text) throws IOException {
		write(path, text.getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, String> read(String path) throws IOException {
		Map<String, String> all = new TreeMap<>();
		File[] files = new File(root, path).listFiles();
		for (File file : files != null ? files : new File[0]) {
			if (file.isDirectory()) {
				for (Map.Entry<String, String> one :
						read(path + "/" + file.getName()).entrySet()) {
					all.put(file.getName() + "/" + one.getKey(),
							one.getValue());
				}
			} else {
				all.put(file.getName(), new String(Files.readAllBytes(
						file.toPath()), StandardCharsets.UTF_8));
			}
		}
		return all;
	}

	private <T> T killed(Class<T> type, T of, Set<String> counted) {
		return type.cast(Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{type}, (proxy, method, arguments) -> {
					if (counted.contains(method.getName()) &&
							(type != Disk.class || method.getName().equals(
									"rename") ||
									((File) arguments[0]).exists()) &&
							left-- <= 0) {
						throw new Killed();
					}
					try {
						return method.invoke(of, arguments);
					} catch (InvocationTargetException e) {
						throw e.getCause();
					}
				}));
	}

	private ProjectStore files() {
		return WaitingUpdates.in(killed(ProjectStore.class,
				new DirectoryProjectFiles(root), Set.of("write", "delete")),
				new WaitingUpdates(updates, killed(Disk.class, Disk.REAL,
						Set.of("rename", "delete"))));
	}

	private OpenProject.FolderTexts texts() throws IOException {
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return texts[0];
	}

	private LibraryUpdate.Compared sheet() throws Exception {
		return LibraryUpdate.compare(files(), texts(), COPY, null,
				9_000_000_000_000L, "%s old");
	}

	// The merge that is offered, or the one that waits; null for neither.
	private LibraryUpdate.Compared merge() throws Exception {
		LibraryUpdate.Compared sheet = sheet();
		return sheet.merges() ? sheet : sheet.merge();
	}

	private static Set<String> open(LibraryUpdate.Compared merge) {
		Set<String> open = new TreeSet<>();
		for (HalfUpdate.Clash clash : merge.take().clashes()) {
			if (clash.open() > 0) {
				open.add(clash.file());
			}
		}
		return open;
	}

	private static ProjectPath text(String file) {
		return ProjectPath.of(HalfUpdate.folder(COPY) + "/" + file);
	}

	private String draft(String file) {
		return files().read(text(file)) instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8) : null;
	}

	private void draft(String file, String text) throws Exception {
		LibraryUpdate.write(files(), text(file), text.getBytes(
				StandardCharsets.UTF_8), COPY, Set.of());
	}

	private void begin(LibraryUpdate.Compared merge) throws Exception {
		assertNull(merge.take().refused());
		merge.half().write(files(), merge.take().clashes());
	}

	// As the app does it: what the sheet showed, compared again.
	private LibraryUpdate.Applied apply() throws Exception {
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				merge().take(), false);
		LibraryUpdate.named(files(), COPY, null, applied);
		return applied;
	}

	private void decide(String with) throws Exception {
		LibraryUpdate.Compared merge = merge();
		begin(merge);
		for (String file : open(merge)) {
			draft(file, draft(file).replaceAll(BOTH, with));
		}
	}

	private static final Map<String, String> END = Map.of(
			"glow.glsl", "top\nmine\nits\nsame\nnew\nend\nonly mine\n",
			"alike.glsl", "alike\n", "mine.glsl", "mine\n",
			"its.glsl", "its\n", "LICENSE", "free\n");

	@Test
	public void bothGoIntoTheCopyAndTheLibraryStays() throws Exception {
		Map<String, String> library = read("glow");
		LibraryUpdate.Compared merge = merge();
		assertEquals(Map.of("LICENSE", LibraryUpdate.State.NEW,
				"glow.glsl", LibraryUpdate.State.MERGED,
				"its.glsl", LibraryUpdate.State.NEW,
				"mine.glsl", LibraryUpdate.State.ONLY),
				merge.take().files());
		assertEquals(Set.of("glow.glsl"), open(merge));
		assertEquals(Set.of(), merge.take().lost());
		begin(merge);
		assertEquals("top\n<<<<<<< -1,1\nmine\n=======\nits\n" +
				">>>>>>> .mine/library@1\nsame\n<<<<<<< -3,0\n=======\nnew\n" +
				">>>>>>> .mine/library@1\nend\n<<<<<<< -4,1\nonly mine\n" +
				"=======\n>>>>>>> .mine/library@1\n", draft("glow.glsl"));
		assertTrue(HalfUpdate.shown(files(), text("glow.glsl")).isOwn());
		decide("$1$2");
		Map<String, String> before = read(COPY.toString());
		LibraryUpdate.Applied applied = apply();
		assertEquals(END, read(COPY.toString()));
		assertEquals(library, read("glow"));
		assertFalse(HalfUpdate.waits(files(), COPY));
		assertNull(applied.takeBack(files()));
		applied.named(files());
		assertEquals(before, read(COPY.toString()));
		assertEquals("decided still", Set.of(), open(merge()));
		apply();
		assertEquals(END, read(COPY.toString()));
	}

	@Test
	public void itIsOfferedOnlyWhereBothHaveSomething() throws Exception {
		assertNotNull(merge());
		// Only the copy has more, and only the library.
		write("glow/glow.glsl", "top\nsame\nend\n");
		assertTrue(new File(root, "glow/its.glsl").delete());
		assertTrue(new File(root, "LICENSE").delete());
		assertNull(merge());
		write("glow/glow.glsl", "top\nmine\nsame\nend\nonly mine\nmore\n");
		assertTrue(new File(root, COPY + "/mine.glsl").delete());
		assertNull(merge());
		write("glow/glow.glsl", "top\r\nmine\r\nsame\r\nend\r\nonly mine");
		assertNull(merge());
	}

	// What was decided against stays out: that is not asked for ever.
	@Test
	public void theSameLibraryIsNotMergedAgain() throws Exception {
		decide("$1");
		apply();
		assertEquals("top\nmine\nsame\nend\nonly mine\n",
				read(COPY.toString()).get("glow.glsl"));
		LibraryUpdate.Compared sheet = sheet();
		assertFalse(sheet.same());
		assertNull(sheet.merge());
		assertTrue(sheet.put().changes() && sheet.take().changes());
		write(COPY + "/glow.glsl", "top\nother\n");
		assertNull("only the copy is another", merge());
		write("glow/its.glsl", "its, later\n");
		assertEquals(Set.of("glow.glsl", "its.glsl"), open(merge()));
	}

	// As by Git, which knows nothing of the merge.
	@Test
	public void theCopyOfBeforePutBackIsMergedAgain() throws Exception {
		Map<String, String> before = read(COPY.toString());
		decide("$1$2");
		apply();
		assertNull("nothing changed", merge());
		for (String file : read(COPY.toString()).keySet()) {
			assertTrue(new File(root, COPY + "/" + file).delete());
		}
		for (Map.Entry<String, String> file : before.entrySet()) {
			write(COPY + "/" + file.getKey(), file.getValue());
		}
		assertEquals(Set.of("glow.glsl"), open(merge()));
		decide("$1$2");
		apply();
		assertEquals(END, read(COPY.toString()));
		assertNull(merge());
	}

	// The merge changed nothing, so the copy is as before it.
	@Test
	public void aMergeThatTookOnlyTheCopyIsNotAskedForEver()
			throws Exception {
		assertTrue(new File(root, "glow/its.glsl").delete());
		assertTrue(new File(root, "LICENSE").delete());
		Map<String, String> before = read(COPY.toString());
		decide("$1");
		apply();
		assertEquals(before, read(COPY.toString()));
		assertNull(merge());
	}

	@Test
	public void theMergedCopyPutIntoTheLibraryMakesBothAlike()
			throws Exception {
		decide("$2$1");
		apply();
		LibraryUpdate.apply(files(), sheet().put(), false);
		assertTrue(sheet().same());
		assertEquals("void main() { glow(); }\n", read("glow").get(
				"main.frag"));
	}

	@Test
	public void itGoesOnWithTheLibraryAsItWas() throws Exception {
		decide("$1$2");
		write("glow/glow.glsl", "all other\n");
		write("glow/late.glsl", "late\n");
		assertEquals(Set.of(), open(merge()));
		apply();
		assertEquals(END, read(COPY.toString()));
		assertEquals("then it is asked for", Set.of("glow.glsl"),
				open(merge()));
		decide("$1");
		assertTrue(new File(root, "glow").renameTo(new File(root, "gone")));
		apply();
		Map<String, String> end = new TreeMap<>(END);
		end.put("late.glsl", "late\n");
		assertEquals(end, read(COPY.toString()));
	}

	@Test
	public void withAnUndoOnTheWayNothingIsTakenForDone() throws Exception {
		decide("$1$2");
		Map<String, String> before = read(COPY.toString());
		LibraryUpdate.Applied applied = apply();
		for (int n = 0; ; ++n) {
			left = n;
			try {
				assertNull(applied.takeBack(files()));
				applied.named(files());
				break;
			} catch (Killed e) {
				left = Integer.MAX_VALUE;
				LibraryUpdate.Compared merge = merge();
				if (merge != null) {
					assertEquals("after " + n, Set.of(), open(merge));
				} else {
					assertEquals("after " + n, END, read(COPY.toString()));
				}
			}
		}
		left = Integer.MAX_VALUE;
		assertEquals(before, read(COPY.toString()));
		assertTrue(HalfUpdate.waits(files(), COPY));
	}

	private void killAnywhere(Map<String, String> end) throws Exception {
		for (int first : new int[]{0, 3}) {
			boolean killed = true;
			for (int n = first; killed; ++n) {
				killed = false;
				begun();
				boolean decided = false;
				for (int more = n; ; more += 1 + first) {
					left = more;
					try {
						LibraryUpdate.Compared merge = merge();
						if (merge != null) {
							Set<String> open = open(merge);
							assertFalse(n + ": asked again",
									decided && !open.isEmpty());
							if (!open.isEmpty()) {
								decide("$1$2");
							}
							decided = true;
							apply();
						}
						break;
					} catch (Killed e) {
						killed = true;
						// Told once the last text was written.
						left = Integer.MAX_VALUE;
						LibraryUpdate.Compared merge = merge();
						decided = merge == null || open(merge).isEmpty();
					}
				}
				left = Integer.MAX_VALUE;
				assertNull(merge());
				assertEquals("after " + n, end, read(COPY.toString()));
				assertFalse(HalfUpdate.waits(files(), COPY));
			}
		}
	}

	private boolean alike;

	private void begun() throws IOException {
		left = Integer.MAX_VALUE;
		open();
		if (alike) {
			write("glow/glow.glsl", read(COPY.toString()).get("glow.glsl"));
		}
	}

	@Test
	public void aKillLosesNothing() throws Exception {
		killAnywhere(END);
	}

	// There is nothing to decide, so nothing waits: only a mark tells of it.
	@Test
	public void aKillLosesNothingWhereNoFileDiffers() throws Exception {
		alike = true;
		Map<String, String> end = new TreeMap<>(END);
		end.put("glow.glsl", "top\nmine\nsame\nend\nonly mine\n");
		killAnywhere(end);
	}

	@Test
	public void givenUpNothingChanged() throws Exception {
		Map<String, String> before = read("");
		decide("$2");
		HalfUpdate.abort(files(), COPY);
		assertEquals(before, read(""));
		assertEquals(Set.of("glow.glsl"), open(merge()));
		assertNotNull("the two others again", sheet().put().files().get(
				"glow.glsl"));
	}

	// As a merge that waits for the version of a published library.
	@Test
	public void oneWhoseLibraryIsAnotherByNowIsNotGoneOnWith()
			throws Exception {
		decide("$1");
		write("Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"mira/glow@2\"}}\n");
		assertTrue(assertThrows(LibraryUpdate.Published.class,
				this::sheet).stale);
		write("Sunset/shader-project.json",
				"{\"libraries\": {\"glow\": \"../renamed\"}}\n");
		assertEquals("it needs the library no more", Set.of(),
				open(merge()));
	}

	@Test
	public void aPictureIsTakenWhole() throws Exception {
		write(COPY + "/pic.png", new byte[]{1, 0, 2});
		write("glow/pic.png", new byte[]{1, 0, 3});
		LibraryUpdate.Compared merge = merge();
		assertEquals(Set.of("glow.glsl", "pic.png"), open(merge));
		begin(merge);
		draft("glow.glsl", draft("glow.glsl").replaceAll(BOTH, "$1"));
		assertEquals(Set.of("pic.png"), open(merge()));
		HalfUpdate.choose(files(), COPY, "pic.png", new byte[]{1, 0, 2},
				HalfUpdate.Choice.THEIRS);
		assertEquals(Set.of(), open(merge()));
		apply();
		assertEquals("\u0001\u0000\u0003", read(COPY.toString()).get(
				"pic.png"));
		assertNull(merge());
	}

	@Test
	public void nothingAlikeIsAConflictOfAll() throws Exception {
		write("glow/glow.glsl", "of\nanother\nkind\n");
		decide("$1$2");
		apply();
		assertEquals("top\nmine\nsame\nend\nonly mine\nof\nanother\nkind\n",
				read(COPY.toString()).get("glow.glsl"));
	}

	@Test
	public void whatCannotBeSaysWhyAndTheOthersStay() throws Exception {
		// Not every storage has room for both.
		write(COPY + "/ITS.glsl", "mine\n");
		LibraryUpdate.Compared sheet = sheet();
		assertEquals(Said.Kind.NAME_TAKEN_ALIKE,
				sheet.merge().take().refused().kind());
		assertNull(sheet.put().refused());
		assertTrue(new File(root, COPY + "/ITS.glsl").delete());
		// Each has room, both together have none.
		for (int i = 0; i < 400; ++i) {
			write(COPY + "/a" + i + ".glsl", "a\n");
			write("glow/b" + i + ".glsl", "b\n");
		}
		sheet = sheet();
		assertEquals(Said.Kind.TOO_MANY_FILES,
				sheet.merge().take().refused().kind());
		assertNull(sheet.take().refused());
		assertNull(sheet.put().refused());
	}

	// Else all would be decided first, and refused then.
	@Test
	public void aFolderInTheWayIsToldBeforeAnythingIsDecided()
			throws Exception {
		for (String[] two : new String[][]{{"shapes", "shapes/box.glsl"},
				{"shapes/box.glsl", "shapes"},
				{"Shapes/a.glsl", "shapes/b.glsl"}}) {
			open();
			write(COPY + "/" + two[0], "mine\n");
			write("glow/" + two[1], "its\n");
			assertEquals(two[0], Said.Kind.NAME_TAKEN_ALIKE,
					sheet().merge().take().refused().kind());
			delete(new File(root, COPY + "/" + two[0].split("/")[0]));
			delete(new File(root, "glow/" + two[1].split("/")[0]));
		}
		assertTrue(new File(root, COPY + "/its.glsl").mkdir());
		assertEquals("also an empty one", Said.Kind.NAME_TAKEN_ALIKE,
				sheet().merge().take().refused().kind());
		delete(new File(root, COPY + "/its.glsl"));
		write(COPY + "/shapes/a.glsl", "mine\n");
		write("glow/shapes/ab.glsl", "its\n");
		write("glow/shapes.glsl", "its\n");
		assertNull(merge().take().refused());
	}

	private static void delete(File file) {
		File[] files = file.listFiles();
		for (File one : files != null ? files : new File[0]) {
			delete(one);
		}
		assertTrue(file.delete());
	}

	@Test
	public void whatCouldNotBeReadAgainIsNotBegun() throws Exception {
		Map<String, String> before = read(COPY.toString());
		assertTrue(new File(root, "glow").renameTo(
				new File(root, "shadereditor-update")));
		write("Sunset/shader-project.json", "{\"libraries\": " +
				"{\"glow\": \"../shadereditor-update\"}}\n");
		LibraryUpdate.Compared merge = merge();
		assertThrows(LibraryAdding.Refused.class, () -> begin(merge));
		assertFalse(HalfUpdate.waits(files(), COPY));
		assertEquals(before, read(COPY.toString()));
	}

	@Test
	public void whatTheLibraryBecomesBeforeItBeginsIsAskedForNext()
			throws Exception {
		LibraryUpdate.Compared merge = merge();
		write("glow/glow.glsl", "top\nits\nsame\nnew\nend\nlate\n");
		begin(merge);
		decide("$1$2");
		apply();
		assertEquals("as it was shown", END, read(COPY.toString()));
		assertEquals(Set.of("glow.glsl"), open(merge()));
		assertTrue(draftOf(merge(), "glow.glsl").contains("\nlate\n"));
	}

	private static String draftOf(LibraryUpdate.Compared merge,
			String file) {
		for (HalfUpdate.Clash clash : merge.take().clashes()) {
			if (clash.file().equals(file)) {
				return string(clash.merged());
			}
		}
		return "";
	}

	// Not every storage writes a file as a whole: the first time, in a retry
	// that finds a file in part, and in an Undo.
	@Test
	public void aMarkCutOffItselfHidesNothing() throws Exception {
		alike = true;
		begun();
		Map<String, String> before = read(COPY.toString());
		String note = merge().take().note();
		Map<String, String> end = null;
		for (int length = 0; length < note.length(); length += 7) {
			begun();
			kill(1, () -> LibraryUpdate.apply(files(), merge().take(),
					false));
			write(COPY + "/.updating", note.substring(0, length));
			write(COPY + "/its.glsl", "it");
			LibraryUpdate.Compared again = sheet();
			assertTrue("at " + length, again.merges() && again.cut());
			assertEquals("at " + length, LibraryUpdate.State.PART,
					again.take().files().get("its.glsl"));
			apply();
			end = read(COPY.toString());
			assertEquals("at " + length, "its\n", end.get("its.glsl"));
			assertFalse(end.containsKey(".updating"));
		}
		assertFalse(before.equals(end));
		begun();
		LibraryUpdate.Applied applied = apply();
		kill(2, () -> applied.takeBack(files()));
		String undo = read(COPY.toString()).get(".updating");
		write(COPY + "/.updating", undo.substring(0, undo.length() / 2));
		assertTrue("nothing was put back yet", sheet().same());
	}

	// Another app, or an app of before, wrote it: nobody knows what is there.
	@Test
	public void aMarkNobodyCanReadIsACutAndStays() throws Exception {
		String note = merge().take().note();
		int rows = note.indexOf('\n', note.indexOf('\n') + 1) + 1;
		for (String mark : new String[]{note.substring(0, 6),
				note.substring(0, rows) + "<<<<<<< HEAD\n" +
						note.substring(rows, note.lastIndexOf('\n')) +
						"\n=======\n>>>>>>> topic\nend"}) {
			write(COPY + "/.updating", mark);
			LibraryUpdate.Compared sheet = sheet();
			assertTrue(sheet.cut());
			assertNull(sheet.merge());
			assertNull(sheet.later());
			assertEquals(mark, read(COPY.toString()).get(".updating"));
		}
	}

	private interface Step {
		void run() throws Exception;
	}

	private void kill(int after, Step step) throws Exception {
		left = after;
		try {
			step.run();
			throw new AssertionError("not killed");
		} catch (Killed e) {
			left = Integer.MAX_VALUE;
		}
	}

	@Test
	public void aDecisionMadeAfterAKillAtTheEndIsNotDroppedInSilence()
			throws Exception {
		for (int n = 0; n < 12; ++n) {
			begun();
			decide("$1$2");
			LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
					merge().take(), false);
			left = n;
			try {
				LibraryUpdate.named(files(), COPY, null, applied);
			} catch (Killed e) {
				// It goes on below.
			}
			left = Integer.MAX_VALUE;
			if (HalfUpdate.waits(files(), COPY)) {
				draft("glow.glsl", "decided later\n");
				assertEquals("after " + n, Set.of("glow.glsl"),
						sheet().take().dropped());
				assertEquals("decided later\n", draft("glow.glsl"));
			} else {
				merge();
				assertEquals("after " + n, END.get("glow.glsl"),
						read(COPY.toString()).get("glow.glsl"));
			}
		}
	}

	@Test
	public void aFileShortenedAfterAKillIsNotMadeWholeInSilence()
			throws Exception {
		decide("$1$2");
		LibraryUpdate.apply(files(), merge().take(), false);
		write(COPY + "/glow.glsl", "top\nmine\n");
		assertEquals(LibraryUpdate.State.PART,
				sheet().take().files().get("glow.glsl"));
	}

	@Test
	public void aPathDecidedInAManifestBelowIsWritten() throws Exception {
		String path = "below/shader-project.json";
		String decided = "{\"libraries\": {\"noise\": \"../decided\"}}\n";
		write(COPY + "/" + path, decided.replace("decided", "noise"));
		write("glow/" + path, decided.replace("decided", "other"));
		decide("$1");
		draft(path, decided);
		apply();
		assertEquals(decided, read(COPY.toString()).get(path));
	}

	// Else nothing could read it again after a kill.
	@Test
	public void bothTogetherAreNotLargerThanALibraryMayBe()
			throws Exception {
		write(COPY + "/mine.bin", new byte[9 << 20]);
		write("glow/new.bin", new byte[8 << 20]);
		assertEquals(Said.Kind.NAMED, merge().take().refused().kind());
	}

	@Test
	public void aFileThatCameAfterTheSheetIsLeftForTheNext()
			throws Exception {
		LibraryUpdate.Compared shown = merge();
		write("glow/late.glsl", "late\n");
		begin(shown);
		decide("$1$2");
		apply();
		assertEquals(END, read(COPY.toString()));
		assertEquals(LibraryUpdate.State.NEW,
				merge().take().files().get("late.glsl"));
	}

	// The manifest names another version by then, so nothing can finish it.
	@Test
	public void givenUpAfterAKillEachFileIsWhatItWas() throws Exception {
		boolean killed = true;
		for (int n = 3; killed; ++n) {
			begun();
			decide("$2");
			Map<String, String> before = read(COPY.toString());
			LibraryUpdate.Side side = merge().take();
			left = n;
			try {
				LibraryUpdate.apply(files(), side, false);
				killed = false;
			} catch (Killed e) {
				// Of what was written last only the start is there.
			}
			left = Integer.MAX_VALUE;
			if (read(COPY.toString()).get("glow.glsl").startsWith("top\nits")) {
				write(COPY + "/glow.glsl", "top\ni");
			}
			write("Sunset/shader-project.json",
					"{\"libraries\": {\"glow\": \"mira/glow@2\"}}\n");
			assertTrue(assertThrows(LibraryUpdate.Published.class,
					this::sheet).stale);
			LibraryUpdate.abort(files(), COPY);
			assertEquals("after " + n, before, read(COPY.toString()));
			assertFalse(HalfUpdate.waits(files(), COPY));
		}
	}

	@Test
	public void ofManyFilesEachIsAskedForOnce() throws Exception {
		for (int i = 0; i < 150; ++i) {
			write(COPY + "/a" + i + ".glsl", "x\na\n");
			write("glow/a" + i + ".glsl", "x\nb\n");
		}
		assertEquals(151, open(merge()).size());
		decide("$1$2");
		apply();
		assertEquals("x\na\nb\n", read(COPY.toString()).get("a149.glsl"));
		assertNull(merge());
	}

	@Test
	public void whatTheLibraryNeedsComesAlongWithItsLine() throws Exception {
		write("glow/shader-project.json",
				"{\"libraries\": {\"noise\": \"../noise\"}}\n");
		write("glow/lib/noise/noise.glsl", "noise\n");
		assertEquals(Map.of("noise", "../noise"), merge().take().names());
		decide("$1");
		assertTrue(new File(root, "glow").renameTo(new File(root, "gone")));
		LibraryUpdate.Compared merge = merge();
		assertEquals("as it began", Map.of("noise", "../noise"),
				merge.take().names());
		assertEquals(List.of("noise"), merge.take().needed());
	}

	// Two people's worth of changes: what each line of both, typed or not,
	// becomes is what was decided, whatever the copy becomes meanwhile.
	@Test
	public void noLineIsLostOrDoubledHoweverOftenTheCopyChanges() {
		Random random = new Random(6);
		int typed = 0;
		for (int run = 0; run < 3_000; ++run) {
			List<String> mine = new ArrayList<>();
			List<String> its = new ArrayList<>();
			for (int i = 0; i < 12; ++i) {
				int what = random.nextInt(5);
				String line = random.nextInt(4) == 0 ? "}" : "same " + i;
				if (what != 1) {
					mine.add(what > 2 ? line : "mine " + i);
				}
				if (what != 2) {
					its.add(what > 2 ? line : "its " + i);
				}
			}
			String of = text(mine);
			byte[] marked = LineMerge.apart(bytes(of), bytes(text(its)), "n");
			String draft = string(marked);
			assertEquals(of, draft.replaceAll(BOTH, "$1"));
			assertEquals(text(its), draft.replaceAll(BOTH, "$2"));
			Set<String> wanted = new TreeSet<>();
			// Both sides of a conflict may have these.
			Set<String> copied = new TreeSet<>(mine);
			for (int round = 0; round < 5; ++round) {
				List<String> lines = new ArrayList<>(Arrays.asList(
						draft.split("\n")));
				Conflicts open = Conflicts.of(Text.of(draft), "n");
				for (int i = open.count(); i-- > 0; ) {
					Conflicts.Conflict one = open.get(i);
					String line = "typed " + typed++;
					int what = random.nextInt(3);
					if (what == 0) {
						lines.remove(one.end());
						lines.set(one.middle(), line);
						lines.remove(one.start());
					} else if (what == 1) {
						lines.add(one.middle() + random.nextInt(2), line);
					} else {
						continue;
					}
					wanted.add(line);
				}
				for (int i = 0; i < 2; ++i) {
					String line = "copy " + typed++;
					mine.add(random.nextInt(mine.size() + 1), line);
					copied.add(line);
				}
				String is = text(mine);
				draft = string(LineMerge.rebased(bytes(of), LineMerge.apart(
						bytes(of), bytes(text(its)), "n"), bytes(
						String.join("\n", lines) + "\n"), bytes(is), "n"));
				of = is;
				Map<String, Integer> found = new TreeMap<>();
				for (String line : draft.split("\n")) {
					found.put(line, found.getOrDefault(line, 0) + 1);
				}
				for (String line : wanted) {
					assertEquals(run + "." + round + " " + line + " in\n" +
							draft, 1, (int) found.getOrDefault(line, 0));
				}
				copied.addAll(its);
				for (String line : copied) {
					assertTrue(run + "." + round + " " + line + " in\n" +
							draft, found.containsKey(line));
				}
			}
		}
	}

	private static String text(List<String> lines) {
		return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private static String string(byte[] text) {
		return new String(text, StandardCharsets.UTF_8);
	}
}
