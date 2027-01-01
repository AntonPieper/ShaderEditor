package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.project.LibraryMove.Result;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;

public class LibraryMoveTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final byte[] NOISE = Pictures.png(1);
	private static final byte[] SKY_STRIP = Pictures.png(2);
	private static final byte[] SPARE = Pictures.png(3);
	private static final byte[] CAVE_STRIP = Pictures.png(4);
	private static final long DAY = MoveDatabase.DAY;

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// The process dies at a step: nothing after it happens, and
	// nothing catches it.
	private static final class Death extends Error {
	}

	// One start of the app: what it keeps is read from storage again.
	private final class Start {
		final File root;
		final File library;
		final DirectoryProjectFiles files;
		final MoveNote note;
		final LibrarySettings settings;
		final Previews previews;
		final Map<String, Long> stamped = new TreeMap<>();
		// What the library's root held each time the move said it found
		// shaders to move.
		final List<Set<String>> found = new ArrayList<>();
		long lastOpened;
		boolean selectionFails;
		int steps;

		Start(File root) {
			this.root = root;
			library = new File(root, "user-files");
			library.mkdirs();
			files = new DirectoryProjectFiles(library);
			note = new MoveNote(new File(root, "library/moved"));
			settings = new LibrarySettings(new File(root,
					"library/settings"));
			previews = new Previews(new File(root, "library/previews"));
		}

		Result move(MoveDatabase database) {
			return move(database, 0, -1);
		}

		// Dies before step die, counted from 0; never when negative.
		Result move(MoveDatabase database, long template, int die) {
			LibraryMove move = new LibraryMove(database, files, note,
					settings, previews, (path, time) -> {
				stamped.put(path.toString(), time);
				new File(library, path.toString()).setLastModified(time);
			}, new LibraryMove.Selector() {
				@Override
				public boolean select(ProjectPath path) {
					return Start.this.select(path);
				}

				@Override
				public boolean shows() {
					return new File(root, "shown").isFile();
				}
			}, "Untitled", new LibraryMove.Chosen(template, lastOpened),
					() -> found.add(new TreeSet<>(Arrays.asList(
							library.list()))));
			move.between = () -> {
				if (steps++ == die) {
					throw new Death();
				}
			};
			return move.run();
		}

		// What a session keeps as the file it shows, as a file.
		private boolean select(ProjectPath path) {
			if (selectionFails) {
				return false;
			}
			try {
				write(new File(root, "shown"), path.toString());
				return true;
			} catch (IOException e) {
				return false;
			}
		}

		String text(String path) throws IOException {
			File file = new File(library, path);
			return file.isFile() ? new String(Files.readAllBytes(
					file.toPath()), StandardCharsets.UTF_8) : null;
		}

		// Every file of the library and what the app keeps beside it,
		// with its bytes, and the file times.
		Map<String, String> everything() throws IOException {
			Map<String, String> all = new TreeMap<>();
			collect(all, library, "");
			for (ProjectStore.Entry entry : ((ProjectStore.Entries)
					files.list(null)).entries()) {
				if (entry.folder()) {
					continue;
				}
				ProjectPath path = path(entry.name());
				all.put("time of " + entry.name(), String.valueOf(
						new File(library, entry.name()).lastModified()));
				all.put("quality of " + entry.name(),
						String.valueOf(settings.quality(path)));
				Previews.Picture picture = previews.get(path);
				all.put("picture of " + entry.name(), picture == null
						? "none"
						: ProjectFiles.revision(picture.png()) + " of " +
								picture.revision());
			}
			all.put("template", String.valueOf(settings.template()));
			File shown = new File(root, "shown");
			all.put("shown", shown.isFile() ? new String(
					Files.readAllBytes(shown.toPath()),
					StandardCharsets.UTF_8) : "none");
			all.put("selected", String.valueOf(note.selected()));
			return all;
		}

		private void collect(Map<String, String> all, File folder,
				String prefix) throws IOException {
			for (File file : folder.listFiles()) {
				if (file.isDirectory()) {
					collect(all, file, prefix + file.getName() + "/");
				} else {
					all.put(prefix + file.getName(), ProjectFiles.revision(
							Files.readAllBytes(file.toPath())));
				}
			}
		}
	}

	private Start start(File root, long lastOpened) {
		Start start = new Start(root);
		start.lastOpened = lastOpened;
		return start;
	}

	private MoveDatabase database() {
		MoveDatabase database = new MoveDatabase();
		database.textures.put("noise", new LibraryTexture(false, 256, 128));
		database.textures.put("sky", new LibraryTexture(true, 64, 96));
		database.images.put("noise", NOISE);
		database.images.put("sky", SKY_STRIP);
		// Nothing reads these two.
		database.texture("spare", false, SPARE);
		database.texture("cave", true, CAVE_STRIP);
		database.add(1, "Plasma", "uniform sampler2D noise;\n" + MAIN);
		database.add(2, "Plasma", MAIN);
		database.add(3, null, "// untitled\n" + MAIN);
		database.add(4, "", "// empty\n" + MAIN);
		database.add(5, "a/b: c?", "// invalid\n" + MAIN);
		database.add(6, "Sky", "uniform samplerCube sky;\n" + MAIN);
		database.add(7, "Feedback", "uniform sampler2D backbuffer;" +
				"///p:noise;\n" + MAIN);
		database.add(8, "plasma.glsl", "// lower case\n" + MAIN);
		return database;
	}

	@Test
	public void everyShaderBecomesAFileThatBuilds() throws IOException {
		MoveDatabase database = database();
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);

		assertTrue(result.failed().isEmpty());
		assertTrue(result.skipped().isEmpty());
		assertEquals(List.of("1 Plasma.frag", "2 Plasma 2.frag",
				"3 Untitled.frag", "4 Untitled 2.frag", "5 a_b_ c_.frag",
				"6 Sky.frag", "7 Feedback.frag", "8 plasma 3.frag"),
				moved(result));
		assertEquals(Set.of("Plasma.frag", "Plasma 2.frag", "Untitled.frag",
				"Untitled 2.frag", "a_b_ c_.frag", "Sky.frag",
				"Feedback.frag", "plasma 3.frag", "textures/noise.png",
				"textures/sky.png", "textures/spare.png",
				"textures/cave.png", "presets/noise.frag"), files(start));
		assertEquals("#pragma se input \"textures/noise.png\" " +
				"min=nearest mag=linear wrap=repeat\n" +
				"uniform sampler2D noise;\n" + MAIN,
				start.text("Plasma.frag"));
		assertArrayEquals(NOISE, Files.readAllBytes(new File(start.library,
				"textures/noise.png").toPath()));
		assertArrayEquals(SKY_STRIP, Files.readAllBytes(new File(
				start.library, "textures/sky.png").toPath()));
		assertTrue(start.text("Feedback.frag").contains(
				"initial=\"presets/noise.frag\""));
		for (LibraryMove.Moved moved : result.moved()) {
			Preparation preparation = Preparation.prepare(start.files,
					moved.path(), ProjectLimits.DEFAULT, BuiltinNames.ALL);
			assertNotNull(moved.path() + ": " + preparation.diagnostics(),
					preparation.plan());
		}
	}

	@Test
	public void pictureQualityDateAndTemplateGoWithTheFile()
			throws IOException {
		MoveDatabase database = new MoveDatabase();
		database.rows.add(new MoveDatabase.Row(3, "Clouds", MAIN, .25f, 5 * DAY,
				Pictures.png(9)));
		database.rows.add(new MoveDatabase.Row(4, "Bare", MAIN, 1f, 0, null));
		Start start = new Start(temp.getRoot());
		Result result = start.move(database, 3, -1);

		assertEquals(List.of("3 Clouds.frag", "4 Bare.frag"), moved(result));
		Previews.Picture picture = start.previews.get(path("Clouds.frag"));
		assertArrayEquals(Pictures.png(9), picture.png());
		// The old app's picture is not a capture of the file here: it is
		// shown until the shader has run once.
		assertEquals(Previews.NOT_CAPTURED, picture.revision());
		assertFalse(picture.shows(((ProjectFiles.Content) start.files.read(
				path("Clouds.frag"))).revision()));
		assertNull(start.previews.get(path("Bare.frag")));
		assertEquals(.25f, start.settings.quality(path("Clouds.frag")), 0f);
		assertEquals(1f, start.settings.quality(path("Bare.frag")), 0f);
		assertEquals(path("Clouds.frag"), start.settings.template());
		assertEquals(5 * DAY, new File(start.library,
				"Clouds.frag").lastModified());
		assertEquals(Map.of("Clouds.frag", 5 * DAY), start.stamped);
		// The note says which file a database shader became.
		assertEquals(path("Clouds.frag"),
				new Start(temp.getRoot()).note.moved(3));
	}

	@Test
	public void itSaysOnceBeforeTheFirstFileWhenItFindsShadersToMove() {
		MoveDatabase database = database();
		Start first = new Start(temp.getRoot());
		first.move(database);
		assertEquals(List.of(Set.of()), first.found);

		Start second = new Start(temp.getRoot());
		second.move(database);
		assertEquals(List.of(), second.found);

		database.add(9, "Late", MAIN);
		Start third = new Start(temp.getRoot());
		Result result = third.move(database);
		assertEquals(List.of("9 Late.frag"), moved(result));
		assertEquals(1, third.found.size());
		assertFalse(third.found.get(0).contains("Late.frag"));
		assertTrue(third.found.get(0).contains("Sky.frag"));
	}

	@Test
	public void aSecondRunMovesNothingAgain() throws IOException {
		MoveDatabase database = database();
		Start first = new Start(temp.getRoot());
		first.move(database);
		Map<String, String> before = first.everything();
		database.conversions = 0;

		Start second = new Start(temp.getRoot());
		Result result = second.move(database, 1, -1);
		assertTrue(result.moved().isEmpty());
		assertTrue(result.failed().isEmpty());
		assertEquals(8, result.skipped().size());
		assertEquals(path("Plasma 2.frag"), result.skipped().get(1).path());
		assertEquals(before, second.everything());
		// Not even read again, and a template chosen since stays.
		assertEquals(0, database.conversions);
		assertNull(second.settings.template());
	}

	@Test
	public void whatTheUserDidToAMovedFileStays() throws IOException {
		MoveDatabase database = database();
		Start first = new Start(temp.getRoot());
		first.move(database);
		write(new File(first.library, "Plasma.frag"), "// mine\n");
		write(new File(first.library, "textures/noise.png"), "painted");
		assertTrue(new File(first.library, "Sky.frag").delete());
		assertTrue(new File(first.library, "Feedback.frag").renameTo(
				new File(first.library, "Loop.frag")));
		first.settings.setQuality(path("Plasma.frag"), .5f);

		Start second = new Start(temp.getRoot());
		// A shader that came into the database since reads the same
		// texture, and gets a name that was not given before.
		database.add(9, "Sky", "uniform sampler2D noise;\n" + MAIN);
		Result result = second.move(database);
		assertEquals(List.of("9 Sky 2.frag"), moved(result));
		assertEquals("// mine\n", second.text("Plasma.frag"));
		assertEquals("painted", second.text("textures/noise.png"));
		assertNull(second.text("Sky.frag"));
		assertNull(second.text("Feedback.frag"));
		assertNotNull(second.text("Loop.frag"));
		assertEquals(.5f, second.settings.quality(path("Plasma.frag")), 0f);
	}

	@Test
	public void aDeathAtAnyStepAndASecondRunGiveTheSameLibrary()
			throws IOException {
		MoveDatabase database = database();
		Start whole = new Start(temp.newFolder("whole"));
		whole.lastOpened = 7;
		whole.move(database, 2, -1);
		assertEquals("Feedback.frag", whole.everything().get("shown"));
		Map<String, String> expected = whole.everything();
		int steps = whole.steps;
		assertTrue(steps > 40);

		for (int die = 0; die < steps; ++die) {
			File root = temp.newFolder("death" + die);
			try {
				start(root, 7).move(database, 2, die);
				throw new AssertionError("no step " + die);
			} catch (Death death) {
				// The process is gone; storage is what it left.
			}
			// It dies again at its second step, then runs.
			try {
				start(root, 7).move(database, 2, 1);
			} catch (Death death) {
				// Gone again.
			}
			Start last = start(root, 7);
			Result result = last.move(database, 2, -1);
			assertTrue("death at " + die + ": " + result.failed(),
					result.failed().isEmpty());
			assertEquals("death at " + die, expected, last.everything());
			assertEquals("death at " + die, 8,
					result.moved().size() + result.skipped().size());
		}
	}

	// The database was lost and another took its place, with the old ids:
	// the library stays as it is, and the new rows become files too.
	@Test
	public void aDeathAtAnyStepAfterTheDatabaseWasLostGivesTheSameLibrary()
			throws IOException {
		MoveDatabase old = database();
		MoveDatabase fresh = new MoveDatabase();
		fresh.id = 5;
		fresh.texture("fresh", false, Pictures.png(7));
		fresh.texture("spare", false, Pictures.png(8));
		fresh.add(1, "Fresh", "uniform sampler2D fresh;\n" + MAIN);
		fresh.add(2, "Feedback", MAIN);
		Map<String, String> expected = null;
		// The first goes through and says how many steps there are.
		for (int die = -1, steps = 0; die < steps; ++die) {
			File root = temp.newFolder("lost" + die);
			start(root, 7).move(old, 2, -1);
			Start first = start(root, 7);
			Map<String, String> before = first.everything();
			try {
				first.move(fresh, 2, die);
				assertEquals("no step " + die, -1, die);
				steps = first.steps;
				assertTrue(steps > 10);
			} catch (Death death) {
				// It dies again at its second step, then runs.
				try {
					start(root, 7).move(fresh, 2, 1);
				} catch (Death again) {
					// Gone again.
				}
			}
			Start last = start(root, 7);
			Result result = last.move(fresh, 2, -1);
			String at = "death at " + die;
			assertEquals(at, List.of(), result.failed());
			Map<String, String> after = last.everything();
			expected = expected != null ? expected : after;
			assertEquals(at, expected, after);
			for (String name : before.keySet()) {
				assertEquals(at, before.get(name), after.get(name));
			}
			assertEquals(at, path("Fresh.frag"), last.note.moved(1));
			assertEquals(at, path("Feedback 2.frag"), last.note.moved(2));
			assertArrayEquals(at, Pictures.png(8),
					bytes(last, "textures/spare 2.png"));
			assertFalse(at, last.note.wasMoved(7));
		}
	}

	// A new start finds what an earlier one wrote, whatever the user did
	// with it since.
	@Test
	public void aTextureIsWrittenOnceAndNeverComesBack() throws IOException {
		MoveDatabase database = database();
		Start first = new Start(temp.getRoot());
		assertTrue(first.move(database).failed().isEmpty());
		assertArrayEquals(SPARE, bytes(first, "textures/spare.png"));
		assertArrayEquals(CAVE_STRIP, bytes(first, "textures/cave.png"));
		// What a shader read was not read again for its own sake.
		assertEquals(2, database.reads);
		byte[] note = Files.readAllBytes(new File(temp.getRoot(),
				"library/moved").toPath());

		File textures = new File(first.library, "textures");
		assertTrue(new File(textures, "spare.png").delete());
		assertTrue(new File(textures, "noise.png").delete());
		assertTrue(new File(textures, "cave.png").renameTo(
				new File(textures, "grotto.png")));
		write(new File(textures, "sky.png"), "painted");
		Map<String, String> before = first.everything();

		Start second = new Start(temp.getRoot());
		assertTrue(second.move(database).failed().isEmpty());
		assertEquals(before, second.everything());
		assertEquals(2, database.reads);
		assertArrayEquals(note, Files.readAllBytes(new File(temp.getRoot(),
				"library/moved").toPath()));

		// One that came since, also by the name of one that is gone.
		database.ids.put("spare", 200L);
		database.texture("late", false, Pictures.png(5));
		Start third = new Start(temp.getRoot());
		assertTrue(third.move(database).failed().isEmpty());
		assertArrayEquals(SPARE, bytes(third, "textures/spare.png"));
		assertArrayEquals(Pictures.png(5), bytes(third,
				"textures/late.png"));
		assertEquals("painted", third.text("textures/sky.png"));
		assertNull(third.text("textures/noise.png"));
	}

	// Names the released app never gave, but an imported database may
	// have, and two that only differ in case, which an export refuses.
	@Test
	public void everyNameOfATextureBecomesAFileOfItsOwn()
			throws IOException {
		MoveDatabase database = new MoveDatabase();
		List<String> names = List.of("noise", "Noise", "a/b", "a?b", "", "..",
				".hidden", ".git", "C:", "x\ny", "Gr\u00fcn", "y".repeat(300),
				"y".repeat(299));
		for (int i = 0; i < names.size(); ++i) {
			database.texture(names.get(i), false, Pictures.png(i));
		}
		Start start = new Start(temp.getRoot());
		assertEquals(List.of(), start.move(database).failed());
		assertEquals(Set.of("noise.png", "Noise 2.png", "a_b.png",
				"a_b 2.png", "_.png", "__.png", "_hidden.png", "_git.png",
				"C_.png", "x_y.png", "Gr\u00fcn.png",
				"y".repeat(100) + ".png", "y".repeat(100) + " 2.png"),
				new HashSet<>(Arrays.asList(new File(start.library,
						"textures").list())));
		for (int i = 0; i < names.size(); ++i) {
			assertArrayEquals(names.get(i), Pictures.png(i), bytes(start,
					start.note.texture(database.ids.get(names.get(i)))
							.toString()));
		}
		try {
			LibraryExport.write(start.files, start.settings.read(), "1", 0,
					LibraryArchive.Limits.DEFAULT,
					new java.io.ByteArrayOutputStream());
		} catch (LibraryArchive.Refused e) {
			throw new AssertionError(e.getMessage(), e);
		}
	}

	@Test
	public void aTextureGoesBesideAnotherFileOfItsName() throws IOException {
		Start start = new Start(temp.getRoot());
		write(new File(start.library, "textures/spare.png"), "mine");
		start.files.write(path("textures/cave.png"), CAVE_STRIP, null);
		assertTrue(start.move(database()).failed().isEmpty());
		assertEquals("mine", start.text("textures/spare.png"));
		assertArrayEquals(SPARE, bytes(start, "textures/spare 2.png"));
		// The same bytes are the same texture.
		assertNull(start.text("textures/cave 2.png"));
	}

	@Test
	public void aTextureThatCannotBeReadIsSaidAndTheOthersAreWritten()
			throws IOException {
		MoveDatabase database = database();
		database.broken.put("spare", "it is broken");
		Result result = new Start(temp.getRoot()).move(database);
		assertEquals(List.of("-103 spare: it is broken"), failed(result));
		assertEquals(8, result.moved().size());
		Start second = new Start(temp.getRoot());
		assertArrayEquals(CAVE_STRIP, bytes(second, "textures/cave.png"));
		database.broken.clear();
		assertTrue(second.move(database).failed().isEmpty());
		assertArrayEquals(SPARE, bytes(second, "textures/spare.png"));
	}

	@Test
	public void aLibraryThatTakesNoFileSaysSoOfEachTexture()
			throws IOException {
		Start start = new Start(temp.getRoot());
		write(new File(start.library, "textures"), "a file");
		MoveDatabase database = new MoveDatabase()
				.texture("spare", false, SPARE)
				.texture("cave", true, CAVE_STRIP);
		assertEquals(2, start.move(database).failed().size());
		// No room for one is none for the next, which is not read.
		assertEquals(1, database.reads);
		assertTrue(new File(start.library, "textures").delete());
		assertTrue(new Start(temp.getRoot()).move(database).failed()
				.isEmpty());
		assertArrayEquals(SPARE, bytes(start, "textures/spare.png"));
	}

	// A preset by its row has the row's number as its file; a cube map
	// read as a picture is the image as stored, not its strip.
	@Test
	public void whatAShaderReadsIsNotWrittenTwiceButBothKindsAre()
			throws IOException {
		MoveDatabase database = new MoveDatabase()
				.texture("spare", false, SPARE)
				.texture("cave", true, CAVE_STRIP);
		database.textures();
		database.add(1, "Row", "uniform sampler2D backbuffer;///p:101;\n" +
				MAIN);
		database.add(2, "Flat", "uniform sampler2D cave;\n" + MAIN);
		Start start = new Start(temp.getRoot());
		assertTrue(start.move(database).failed().isEmpty());
		assertEquals(Set.of("101.png", "cave.atlas.png", "cave.png"),
				new HashSet<>(Arrays.asList(new File(start.library,
						"textures").list())));
	}

	private static byte[] bytes(Start start, String path)
			throws IOException {
		return Files.readAllBytes(new File(start.library, path).toPath());
	}

	@Test
	public void aNameInTheLibraryIsNotTakenAgain() throws IOException {
		Start start = new Start(temp.getRoot());
		write(new File(start.library, "plasma.FRAG"), "// mine\n");
		new File(start.library, "Untitled.frag").mkdirs();
		MoveDatabase database = new MoveDatabase()
				.add(1, "Plasma", MAIN)
				.add(2, null, MAIN);
		Result result = start.move(database);
		assertEquals(List.of("1 Plasma 2.frag", "2 Untitled 2.frag"),
				moved(result));
		assertEquals("// mine\n", start.text("plasma.FRAG"));
	}

	@Test
	public void aTextureThatCannotBeReadLeavesItsShaderInTheDatabase()
			throws IOException {
		MoveDatabase database = database();
		database.broken.put("noise", "The library texture \"noise\" " +
				"could not be read from the database; try again");
		Start first = new Start(temp.getRoot());
		Result result = first.move(database);
		assertEquals(List.of("1 Plasma: The library texture \"noise\" " +
						"could not be read from the database; try again",
				"7 Feedback: The library texture \"noise\" could not be " +
						"read from the database; try again",
				"-101 noise: The library texture \"noise\" could not be " +
						"read from the database; try again"),
				failed(result));
		assertEquals(6, result.moved().size());
		assertNull(first.text("Plasma.frag"));
		// The next start tries them again, under the names they got.
		database.broken.clear();
		Result second = new Start(temp.getRoot()).move(database);
		assertEquals(List.of("1 Plasma.frag", "7 Feedback.frag"),
				moved(second));
		assertEquals(6, second.skipped().size());
		assertTrue(second.failed().isEmpty());
	}

	@Test
	public void anotherFileWhereATextureGoesFailsOnlyItsShaders()
			throws IOException {
		Start start = new Start(temp.getRoot());
		write(new File(start.library, "textures/noise.png"), "mine");
		write(new File(start.library, "textures/sky.png"),
				new String(SKY_STRIP, StandardCharsets.ISO_8859_1),
				StandardCharsets.ISO_8859_1);
		Result result = start.move(database());
		assertEquals(List.of("1 Plasma: textures/noise.png is another " +
				"file than the one this shader reads; rename it, then " +
				"the shader is moved at the next start",
				"7 Feedback: textures/noise.png is another file than " +
						"the one this shader reads; rename it, then the " +
						"shader is moved at the next start"),
				failed(result));
		// The same bytes are the same texture.
		assertNotNull(start.text("Sky.frag"));
		assertEquals("mine", start.text("textures/noise.png"));
	}

	@Test
	public void aLibraryThatTakesNoFileMovesNothing() throws IOException {
		Start start = new Start(temp.getRoot());
		assertTrue(start.library.setWritable(false));
		try {
			Result result = start.move(new MoveDatabase().add(1, "A", MAIN));
			assertTrue(result.moved().isEmpty());
			assertEquals(1, result.failed().size());
			assertTrue(result.failed().get(0).reason().english(),
					result.failed().get(0).reason().english().startsWith(
							"A.frag cannot be written: "));
		} finally {
			start.library.setWritable(true);
		}
		assertNull(new Start(temp.getRoot()).note.moved(1));
		assertEquals(List.of("1 A.frag"), moved(new Start(temp.getRoot())
				.move(new MoveDatabase().add(1, "A", MAIN))));
	}

	@Test
	public void whatTheConversionChangedIsToldWithTheShader()
			throws IOException {
		MoveDatabase database = new MoveDatabase().add(1, "Drops",
				"void main() {\n\tdiscard;\n}\n");
		Result result = new Start(temp.getRoot()).move(database);
		assertEquals(1, result.moved().size());
		assertFalse(result.moved().get(0).changes().isEmpty());
		assertEquals(2, result.moved().get(0).changes().get(0).line());
	}

	// A name that was noted says only that it was meant for the
	// shader. Another file under it is nobody's proof of a copy.
	@Test
	public void aFileUnderANotedNameThatIsNotTheShaderIsNotTakenForIt()
			throws IOException {
		Start first = new Start(temp.getRoot());
		assertTrue(first.note.noteName(1, "Alpha.frag"));
		write(new File(first.library, "Alpha.frag"), "// someone else's\n");
		MoveDatabase database = new MoveDatabase().add(1, "Alpha", MAIN);

		Result result = first.move(database);
		assertTrue(result.moved().isEmpty());
		assertEquals(List.of("1 Alpha: Alpha.frag is another file than " +
				"this shader; it is moved as Alpha 2.frag at the next " +
				"start"), failed(result));
		assertEquals("// someone else's\n", first.text("Alpha.frag"));
		assertNull(new Start(temp.getRoot()).note.moved(1));
		assertNull(first.previews.get(path("Alpha.frag")));

		Start second = new Start(temp.getRoot());
		assertEquals(List.of("1 Alpha 2.frag"), moved(second.move(database)));
		assertEquals(MAIN, second.text("Alpha 2.frag"));
		assertEquals("// someone else's\n", second.text("Alpha.frag"));
	}

	@Test
	public void aRowThatCannotBeReadFailsAloneAndTheOthersMove()
			throws IOException {
		MoveDatabase database = new MoveDatabase()
				.add(1, "Alpha", MAIN).add(2, "Beta", MAIN);
		database.unreadable.add(1L);
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);
		assertNull(result.problem());
		assertEquals(List.of("1 Alpha: it cannot be read: database read " +
				"failed"), failed(result));
		assertEquals(List.of("2 Beta.frag"), moved(result));
		database.unreadable.clear();
		assertEquals(List.of("1 Alpha.frag"),
				moved(new Start(temp.getRoot()).move(database)));
	}

	@Test
	public void aDatabaseThatCannotBeListedIsOneFailureOfTheWholeRun()
			throws IOException {
		MoveDatabase database = new MoveDatabase().add(1, "Alpha", MAIN);
		database.unlistable = "disk I/O error";
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);
		assertEquals("the database cannot be read: disk I/O error",
				result.problem().english());
		assertTrue(result.moved().isEmpty());
		assertTrue(result.failed().isEmpty());
		assertTrue(files(start).isEmpty());
	}

	@Test
	public void theFileHoldsTheTextTheUserWrote() throws IOException {
		String source = "// Gr\u00fc\u00dfe \u4e16\u754c\r\n" +
				"uniform sampler2D noise; ///min:l;mag:l;\n" +
				"/* \u00e9t\u00e9 */ void main() {\u00a0\n" +
				"\tgl_FragColor = vec4(1.0); // \ud83d\ude00\n}\n";
		MoveDatabase database = database();
		database.rows.clear();
		database.add(1, "Alpha", source);
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);

		assertEquals(List.of("1 Alpha.frag"), moved(result));
		// Every character is there; only what the file form needs
		// was added, and line ends are line feeds.
		assertEquals("// Gr\u00fc\u00dfe \u4e16\u754c\n" +
				"#pragma se input \"textures/noise.png\" " +
				"wrap=repeat\n" +
				"uniform sampler2D noise;\n" +
				"/* \u00e9t\u00e9 */ void main() {\u00a0\n" +
				"\tgl_FragColor = vec4(1.0); // \ud83d\ude00\n}\n",
				start.text("Alpha.frag"));
		// And it draws: the engine reads a space for each.
		Preparation preparation = Preparation.prepare(start.files,
				path("Alpha.frag"), ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
	}

	@Test
	public void aShaderThatCannotBeKeptAsWrittenStaysInTheDatabase()
			throws IOException {
		// The old renderer read "float ab": a file would read "a b".
		MoveDatabase database = new MoveDatabase()
				.add(1, "Joined", "float a\u200bb;\n" + MAIN)
				.add(2, "Fine", MAIN);
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);
		assertEquals(List.of("2 Fine.frag"), moved(result));
		assertEquals(1, result.failed().size());
		// Nor a comment that is rewritten and holds more than ASCII.
		assertEquals(List.of("1 Lost: line 1 has the character \u2603 in " +
				"a comment the conversion takes away"), failed(
				new Start(temp.newFolder()).move(new MoveDatabase().add(1,
						"Lost", "uniform sampler2D backbuffer; " +
								"///min:l;mag:l; \u2603\n" + MAIN))));
		assertTrue(result.failed().get(0).reason().english(),
				result.failed().get(0).reason().english().startsWith(
						"line 1 has the character"));
		assertNull(start.text("Joined.frag"));
		assertNull(new Start(temp.getRoot()).note.moved(1));
	}

	@Test
	public void aNoteThatCannotBeReadMovesNothing() throws IOException {
		MoveDatabase database = new MoveDatabase().add(1, "Alpha", MAIN);
		Start first = new Start(temp.getRoot());
		first.move(database);
		File note = new File(temp.getRoot(), "library/moved");
		assertTrue(note.setReadable(false, false));
		try {
			assertFalse(note.canRead());
			Start second = new Start(temp.getRoot());
			Result result = second.move(database);
			assertEquals("the note of what was moved before cannot be " +
					"read, so nothing is moved", result.problem().english());
			assertTrue(result.moved().isEmpty());
			assertNull(second.text("Alpha 2.frag"));
		} finally {
			note.setReadable(true);
		}
		assertEquals(1, new Start(temp.getRoot()).move(database)
				.skipped().size());
	}

	@Test
	public void aMoveReadsTheNoteWhenItRunsNotWhenItWasMade()
			throws IOException {
		MoveDatabase database = new MoveDatabase().add(1, "Alpha", MAIN);
		Start first = new Start(temp.getRoot());
		Start second = new Start(temp.getRoot());
		assertEquals(1, first.move(database).moved().size());
		Result late = second.move(database);
		assertTrue(late.moved().isEmpty());
		assertEquals(1, late.skipped().size());
		assertNull(second.text("Alpha 2.frag"));
	}

	@Test
	public void aShaderLargerThanAFileMayBeIsNotMoved() throws IOException {
		MoveDatabase database = new MoveDatabase()
				.add(1, "Large", "//" + "x".repeat(16 * 1024 * 1024) +
						"\n" + MAIN)
				.add(2, "Small", MAIN);
		Start start = new Start(temp.getRoot());
		Result result = start.move(database);
		assertEquals(List.of("1 Large: it is larger than 16 MiB, the " +
				"most text a file may hold"), failed(result));
		assertEquals(List.of("2 Small.frag"), moved(result));
		// Told by its size, before its text was read.
		assertEquals(1, database.conversions);
		assertNull(start.text("Large.frag"));
	}

	@Test
	public void whatTheLibraryShowsFirstIsSettledOnce() throws IOException {
		MoveDatabase database = database();
		Start first = start(temp.getRoot(), 7);
		first.selectionFails = true;
		first.move(database);
		// It could not be kept, so it is not settled.
		assertEquals("false", first.everything().get("selected"));

		Start second = start(temp.getRoot(), 7);
		assertTrue(second.move(database).moved().isEmpty());
		assertEquals("Feedback.frag", second.everything().get("shown"));
		assertEquals("true", second.everything().get("selected"));

		// The user opens another shader; no later start undoes that.
		write(new File(temp.getRoot(), "shown"), "Sky.frag");
		Start third = start(temp.getRoot(), 7);
		third.move(database);
		assertEquals("Sky.frag", third.everything().get("shown"));
	}

	// The session could not take the selection. Before the next start
	// the user opens another shader: that is what the library shows,
	// and the retry leaves it.
	@Test
	public void aFileTheUserPickedAfterAFailedSelectionStays()
			throws IOException {
		MoveDatabase database = database();
		Start first = start(temp.getRoot(), 7);
		first.selectionFails = true;
		first.move(database);
		assertEquals("none", first.everything().get("shown"));
		assertEquals("false", first.everything().get("selected"));

		write(new File(temp.getRoot(), "shown"), "Sky.frag");
		Start second = start(temp.getRoot(), 7);
		second.move(database);
		assertEquals("Sky.frag", second.everything().get("shown"));
		assertEquals("true", second.everything().get("selected"));
	}

	@Test
	public void aShaderThatWasNotMovedIsNotShownByALaterStart()
			throws IOException {
		MoveDatabase database = database();
		database.broken.put("noise", "broken");
		Start first = start(temp.getRoot(), 7);
		// Two shaders and the texture they read.
		assertEquals(3, first.move(database).failed().size());
		assertEquals("none", first.everything().get("shown"));
		assertEquals("true", first.everything().get("selected"));
		database.broken.clear();
		Start second = start(temp.getRoot(), 7);
		assertEquals(2, second.move(database).moved().size());
		assertEquals("none", second.everything().get("shown"));
	}

	private static List<String> moved(Result result) {
		List<String> moved = new ArrayList<>();
		for (LibraryMove.Moved shader : result.moved()) {
			moved.add(shader.id() + " " + shader.path());
		}
		return moved;
	}

	private static List<String> failed(Result result) {
		List<String> failed = new ArrayList<>();
		for (LibraryMove.Failed shader : result.failed()) {
			failed.add(shader.id() + " " + shader.title() + ": " +
					shader.reason());
		}
		return failed;
	}

	private static Set<String> files(Start start) throws IOException {
		Set<String> files = new HashSet<>();
		for (String key : start.everything().keySet()) {
			if (!key.contains(" of ") && !key.equals("template") &&
					!key.equals("shown") && !key.equals("selected")) {
				files.add(key);
			}
		}
		return files;
	}

	private static void write(File file, String text) throws IOException {
		write(file, text, StandardCharsets.UTF_8);
	}

	private static void write(File file, String text,
			java.nio.charset.Charset charset) throws IOException {
		file.getParentFile().mkdirs();
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(text.getBytes(charset));
		}
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
