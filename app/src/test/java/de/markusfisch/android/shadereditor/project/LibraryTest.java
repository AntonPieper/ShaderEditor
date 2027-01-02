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
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class LibraryTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	@Test
	public void theLibraryIsTheUserFilesAndItsStateIsBesideThem()
			throws IOException {
		Library library = library();
		LibraryMove.Result result = move(library, 2);
		assertEquals(2, result.moved().size());

		assertEquals(new File(temp.getRoot(), "user-files"),
				library.folder());
		assertEquals(Map.of("Clouds.frag", "", "Plasma.frag", "",
				"textures/noise.png", ""), names(library.folder()));
		assertEquals(Map.of("moved", "", "settings", ""),
				withoutPreviews(new File(temp.getRoot(), "files/library")));
		// A later start reads all of it again.
		Library again = library();
		assertEquals(path("Clouds.frag"), again.note().moved(2));
		assertEquals(path("Clouds.frag"), again.settings().template());
		assertEquals(.5f, again.settings().quality(path("Clouds.frag")), 0f);
		assertTrue(again.previews().get(path("Plasma.frag")) != null);
		assertEquals(2 * MoveDatabase.DAY, new File(again.folder(),
				"Clouds.frag").lastModified());
		assertTrue(move(again, 2).moved().isEmpty());
	}

	// A repository brings links; one to its own folder lists a shader
	// again and again, two never end.
	@Test
	public void theListOfShadersFollowsNoLink() throws IOException {
		Library library = library();
		File folder = new File(library.folder(), "sky");
		assertTrue(folder.mkdirs());
		Files.write(new File(folder, "a.frag").toPath(),
				MAIN.getBytes(StandardCharsets.UTF_8));
		Files.createSymbolicLink(new File(folder, "again").toPath(),
				Paths.get("."));
		assertEquals(List.of("sky/a.frag"), library.runnableFiles().stream()
				.map(Library.RootFile::name)
				.collect(Collectors.toList()));
	}

	// What is kept is not changed while it still has to follow a
	// rename: the change would land on the wrong file.
	@Test
	public void nothingIsChangedWhileARenameIsNotFollowed()
			throws IOException {
		Library library = library();
		move(library, 2);
		File settings = new File(temp.getRoot(), "files/library/settings");
		FileTexts.Kept kept = library.kept();
		assertTrue(settings.setReadable(false, false));
		String waiting = "what is kept about the files of the library " +
				"has not followed a rename yet; try again";
		try {
			assertFalse(settings.canRead());
			assertTrue(kept.follow(new Journal.Move(path("Clouds.frag"),
					path("Sky.frag"))));
			assertEquals(waiting, library.setPreview(path("Clouds.frag"),
					"r", Pictures.png(8)).english());
			assertEquals(waiting, library.create(null, "Untitled",
					MAIN.getBytes(StandardCharsets.UTF_8), null)
					.problem().english());
			assertEquals(waiting, move(library, 2).problem().english());
			assertEquals(waiting, library.setTemplate(null).english());
			assertEquals(waiting, library.dress(path("Clouds.frag"),
					new byte[0], null).english());
			assertFalse(new File(library.folder(), "Untitled.frag").exists());
		} finally {
			settings.setReadable(true);
		}
		// Followed on the way in, the change is made.
		assertNull(library.setPreview(path("Clouds.frag"), "r",
				Pictures.png(8)));
		assertEquals(.5f, library.settings().quality(path("Sky.frag")), 0f);
		assertArrayEquals(Pictures.png(5),
				library.previews().get(path("Sky.frag")).png());
		assertArrayEquals(Pictures.png(8),
				library.previews().get(path("Clouds.frag")).png());
	}

	// What Undo of a deletion puts back beside the file itself, and only
	// for that file; until then nothing is kept of it.
	@Test
	public void whatIsKeptOfADeletedFileComesBackWithIt()
			throws IOException {
		Library library = library();
		ProjectPath sky = path("Sky.frag");
		ProjectPath sea = path("Sea.frag");
		assertNull(library.setQuality(sky, .5f));
		assertNull(library.setQuality(sea, .25f));
		assertTrue(library.settings().setFrameRateLimit(sky, 30));
		assertTrue(library.settings().setTemplate(sky));
		assertNull(library.setPreview(sky, "r", Pictures.png(8)));
		FileTexts.Kept kept = library.kept();

		Journal.Move aside = Asides.of(sky);
		Journal.Move back = new Journal.Move(aside.to(), sky);
		assertTrue(kept.follow(aside));
		assertEquals(1f, library.settings().quality(sky), 0f);
		assertNull(library.settings().template());
		assertNull(library.previews().get(sky));
		assertTrue(kept.follow(back));

		assertEquals(.5f, library.settings().quality(sky), 0f);
		assertEquals(30, library.settings().frameRateLimit(sky));
		assertEquals(sky, library.settings().template());
		assertArrayEquals(Pictures.png(8), library.previews().get(sky).png());
		assertEquals("r", library.previews().get(sky).revision());
		assertEquals(.25f, library.settings().quality(sea), 0f);

		// A template chosen since stays.
		assertTrue(kept.follow(aside));
		assertTrue(library.settings().setTemplate(sea));
		assertTrue(kept.follow(back));
		assertEquals(sea, library.settings().template());
	}

	// A shader of several files made elsewhere, as an import from
	// ShaderToy is: a folder of its own, or nothing at all.
	@Test
	public void aFolderOfTextsGetsAnUnusedNameOrIsNotMade()
			throws IOException {
		Library library = library();
		Map<String, String> texts = new java.util.LinkedHashMap<>();
		texts.put("README.md", "# Ink Drop\n");
		texts.put("bufferA.frag", MAIN);
		texts.put("main.frag", MAIN);

		Library.Created first = library.addFolder("Ink Drop", "ShaderToy",
				texts, "main.frag");
		assertNull(first.problem());
		assertEquals(path("Ink Drop/main.frag"), first.path());
		assertEquals(Map.of("Ink Drop/README.md", "",
				"Ink Drop/bufferA.frag", "", "Ink Drop/main.frag", ""),
				names(library.folder()));
		assertEquals(MAIN, text(new File(library.folder(),
				"Ink Drop/bufferA.frag")));
		// A taken name gets a number, whatever its case, and a title
		// that is no name is made one.
		write(new File(library.folder(), "ink drop 2"), "a file\n");
		assertEquals(path("ink drop 3/main.frag"), library.addFolder(
				"ink drop", "ShaderToy", texts, "main.frag").path());
		assertEquals(path("a_b/main.frag"), library.addFolder(" a/b ",
				"ShaderToy", texts, "main.frag").path());
		assertEquals(path("ShaderToy/main.frag"), library.addFolder(null,
				"ShaderToy", texts, "main.frag").path());
		assertEquals(MAIN, text(new File(library.folder(),
				"Ink Drop/main.frag")));

		// One file that cannot be written leaves no folder behind, and
		// a path that leaves the folder is not written at all.
		texts.put("main.frag/below", MAIN);
		Library.Created refused = library.addFolder("Half", "ShaderToy",
				texts, "main.frag");
		assertNull(refused.path());
		assertTrue(refused.problem().english(),
				refused.problem().english().startsWith(
				"Half/main.frag/below cannot be written: "));
		assertFalse(new File(library.folder(), "Half").exists());
		texts.remove("main.frag/below");
		texts.put("../Out.frag", MAIN);
		assertEquals("Half/../Out.frag is not a path of a file",
				library.addFolder("Half", "ShaderToy", texts, "main.frag")
						.problem().english());
		assertFalse(new File(library.folder(), "Out.frag").exists());
		assertFalse(new File(library.folder(), "Half").exists());
	}

	@Test
	public void aNewShaderIsAFileFromTheBuiltInTemplate()
			throws IOException {
		Library library = library();
		byte[] builtIn = MAIN.getBytes(StandardCharsets.UTF_8);

		Library.Created first = library.create(null, "Untitled", builtIn,
				Pictures.png(7));
		assertNull(first.problem());
		assertEquals(path("Untitled.frag"), first.path());
		assertEquals(MAIN, text(new File(library.folder(),
				"Untitled.frag")));
		Previews.Picture picture = library.previews().get(first.path());
		assertArrayEquals(Pictures.png(7), picture.png());
		assertEquals(((ProjectFiles.Content) library.files().read(
				first.path())).revision(), picture.revision());
		// It runs as it is.
		assertNotNull(Preparation.prepare(library.files(), first.path(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());

		// The next ones get the next names, whatever the case.
		assertEquals(path("Untitled 2.frag"), library.create(null,
				"Untitled", builtIn, null).path());
		assertEquals(path("untitled 3.frag"), library.create("untitled",
				"Untitled", builtIn, null).path());
		assertEquals(path("a_b.frag"), library.create(" a/b.glsl ",
				"Untitled", builtIn, null).path());
		assertNull(library.previews().get(path("Untitled 2.frag")));
		assertEquals(MAIN, text(new File(library.folder(),
				"Untitled.frag")));
	}

	@Test
	public void aNewShaderIsACopyOfTheOneChosenForIt() throws IOException {
		Library library = library();
		move(library, 2);
		byte[] builtIn = "// built in\n".getBytes(StandardCharsets.UTF_8);

		Library.Created created = library.create("Clouds", "Untitled",
				builtIn, Pictures.png(7));
		assertEquals(path("Clouds 2.frag"), created.path());
		assertEquals(MAIN, text(new File(library.folder(),
				"Clouds 2.frag")));
		assertEquals(.5f, library.settings().quality(created.path()), 0f);
		assertArrayEquals(Pictures.png(5),
				library.previews().get(created.path()).png());
		// The chosen file as it is now, not as it was moved.
		write(new File(library.folder(), "Clouds.frag"), "// edited\n");
		assertEquals("// edited\n", text(new File(library.folder(),
				library.create(null, "Untitled", builtIn, null).path()
						.toString())));

		// Gone, or no text: the built-in one, as when the id was gone.
		write(new File(library.folder(), "Clouds.frag"),
				new String(Pictures.png(1), StandardCharsets.ISO_8859_1),
				StandardCharsets.ISO_8859_1);
		Library.Created plain = library.create("Plain", "Untitled",
				builtIn, Pictures.png(7));
		assertEquals("// built in\n", text(new File(library.folder(),
				"Plain.frag")));
		assertEquals(1f, library.settings().quality(plain.path()), 0f);
		assertArrayEquals(Pictures.png(7),
				library.previews().get(plain.path()).png());
		assertTrue(new File(library.folder(), "Clouds.frag").delete());
		assertEquals("// built in\n", text(new File(library.folder(),
				library.create("Other", "Untitled", builtIn, null).path()
						.toString())));
	}

	@Test
	public void aLibraryThatTakesNoFileSaysWhy() {
		Library library = library();
		library.files();
		assertTrue(library.folder().setWritable(false));
		try {
			Library.Created created = library.create(null, "Untitled",
					MAIN.getBytes(StandardCharsets.UTF_8), null);
			assertNull(created.path());
			assertTrue(created.problem().english(),
				created.problem().english().startsWith(
					"Untitled.frag cannot be written: "));
		} finally {
			library.folder().setWritable(true);
		}
	}

	// The limit of a template is the limit of any text file.
	@Test
	public void aLargeTemplateIsCopiedWhole() throws IOException {
		Library library = library();
		String source = "//" + "x".repeat((1 << 20) + 1) + "\n" + MAIN;
		write(new File(library.folder(), "Template.frag"), source);
		assertNull(library.setTemplate(path("Template.frag")));
		Library.Created created = library.create(null, "Untitled",
				"// built in\n".getBytes(StandardCharsets.UTF_8), null);
		assertNull(created.problem());
		assertEquals(source, text(new File(library.folder(),
				created.path().toString())));
	}

	// Only a template that is gone or is no text gives way to the
	// built-in one; one that cannot be read now is told.
	@Test
	public void aTemplateThatCannotBeReadIsToldNotReplaced()
			throws IOException {
		Library library = library();
		File template = new File(library.folder(), "Template.frag");
		write(template, MAIN);
		assertNull(library.setTemplate(path("Template.frag")));
		assertTrue(template.setReadable(false, false));
		try {
			assertFalse(template.canRead());
			Library.Created created = library.create(null, "Untitled",
					"// built in\n".getBytes(StandardCharsets.UTF_8), null);
			assertNull(created.path());
			assertTrue(created.problem().english(),
				created.problem().english().startsWith(
					"Template.frag, which new shaders are copied from, " +
							"cannot be read: "));
			assertFalse(new File(library.folder(), "Untitled.frag")
					.exists());
		} finally {
			template.setReadable(true);
		}
	}

	// A copy in the root of a shader in a folder would look for its
	// includes and textures in the wrong place.
	@Test
	public void theTemplateMustBeInTheLibrarysRoot() throws IOException {
		Library library = library();
		write(new File(library.folder(), "sub/Template.frag"),
				"#include \"helper.glsl\"\n" + MAIN);
		write(new File(library.folder(), "sub/helper.glsl"), "// helper\n");
		write(new File(library.folder(), "Root.frag"), MAIN);
		assertNull(library.setTemplate(path("Root.frag")));
		assertEquals("the shader new ones are copied from must be in the " +
				"library itself, not in a folder of it",
				library.setTemplate(path("sub/Template.frag")).english());
		assertEquals(path("Root.frag"), library.settings().template());
		Library.Created created = library.create(null, "Untitled",
				"// built in\n".getBytes(StandardCharsets.UTF_8), null);
		assertNotNull(Preparation.prepare(library.files(), created.path(),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).plan());
	}

	// The file is there, so it is told with what could not be kept,
	// and trying that again makes no second file.
	@Test
	public void aNewShaderSaysWhatOfItsSettingsWasNotKept()
			throws IOException {
		Library library = library();
		write(new File(library.folder(), "Template.frag"), MAIN);
		assertNull(library.setTemplate(path("Template.frag")));
		assertTrue(library.settings().setQuality(path("Template.frag"),
				.25f));
		assertTrue(library.previews().put(path("Template.frag"), "r",
				Pictures.png(4)));
		byte[] builtIn = "// built in\n".getBytes(StandardCharsets.UTF_8);
		File state = new File(temp.getRoot(), "files/library");
		File pictures = new File(state, "previews");
		assertTrue(state.setWritable(false));
		assertTrue(pictures.setWritable(false));
		Library.Created created;
		try {
			created = library.create(null, "Untitled", builtIn, null);
			assertEquals(path("Untitled.frag"), created.path());
			assertEquals("the quality and the picture of Untitled.frag " +
					"could not be kept", created.problem().english());
			assertEquals(1f, library.settings().quality(created.path()),
					0f);
		} finally {
			state.setWritable(true);
			pictures.setWritable(true);
		}
		assertNull(library.dress(created.path(), builtIn, null));
		assertEquals(.25f, library.settings().quality(created.path()), 0f);
		assertArrayEquals(Pictures.png(4),
				library.previews().get(created.path()).png());
		assertFalse(new File(library.folder(), "Untitled 2.frag").exists());
	}

	// A picture copied from a file that changed since it was drawn
	// is still a picture of what it was drawn from.
	@Test
	public void aCopiedPictureKeepsTheRevisionItWasMadeFrom()
			throws IOException {
		Library library = library();
		move(library, 2);
		String drawnFrom = library.previews().get(path("Clouds.frag"))
				.revision();
		write(new File(library.folder(), "Clouds.frag"),
				"// edited since the picture\n" + MAIN);
		Library.Created created = library.create(null, "Untitled",
				MAIN.getBytes(StandardCharsets.UTF_8), null);
		assertNull(created.problem());
		assertEquals(drawnFrom,
				library.previews().get(created.path()).revision());
		assertFalse(drawnFrom.equals(((ProjectFiles.Content)
				library.files().read(created.path())).revision()));
	}

	private static LibraryMove.Result move(Library library, long template) {
		return library.move(database(), "Untitled",
				new LibraryMove.Chosen(template, 0), null, null);
	}

	// Somebody of the released app, then a new phone: what a shader reads,
	// what none reads and a cube map come along.
	@Test
	public void everyTextureOfTheDatabaseIsInTheExport() throws IOException {
		MoveDatabase database = database();
		database.textures.put("spare", new de.markusfisch.android
				.shadereditor.project.legacy.LegacyShaderConverter
				.LibraryTexture(false, 8, 8));
		database.images.put("spare", Pictures.png(2));
		database.textures.put("sky", new de.markusfisch.android
				.shadereditor.project.legacy.LegacyShaderConverter
				.LibraryTexture(true, 8, 12));
		database.images.put("sky", Pictures.png(3));
		Library library = library();
		library.move(database, "Untitled", new LibraryMove.Chosen(0, 0),
				null, null);
		java.io.ByteArrayOutputStream zip =
				new java.io.ByteArrayOutputStream();
		assertNull(library.export("1", 0, zip).problem());

		Library other = new Library(temp.newFolder("other-files"),
				temp.newFolder("other"));
		assertNull(other.take(new java.io.ByteArrayInputStream(
				zip.toByteArray()), new File(temp.getRoot(), "staging"))
				.problem());
		assertEquals(Map.of("Clouds.frag", "", "Plasma.frag", "",
				"textures/noise.png", "", "textures/sky.png", "",
				"textures/spare.png", ""), names(other.folder()));
		for (String name : database.images.keySet()) {
			org.junit.Assert.assertArrayEquals(database.images.get(name),
					Files.readAllBytes(new File(other.folder(),
							"textures/" + name + ".png").toPath()));
		}
	}

	// An example or shared text: a file of the root, its texture in
	// textures/ once, nothing of the user's written over.
	@Test
	public void aShaderAddedFromTextIsAFileWithItsTextures()
			throws IOException {
		Library library = library();
		MoveDatabase database = database();
		database.rows.add(new MoveDatabase.Row(3, "Plasma",
				"uniform sampler2D noise;\n// again\n" + MAIN, .25f, 0,
				Pictures.png(7)));

		Library.Created first = library.add("Plasma", "Untitled",
				database.convert(1), 1f);
		assertNull(first.problem());
		assertEquals(path("Plasma.frag"), first.path());
		assertTrue(new File(library.folder(), "textures/noise.png").isFile());
		assertTrue(text(new File(library.folder(), "Plasma.frag"))
				.contains("textures/noise.png"));

		// The texture that is there is used; the name gets a number.
		Library.Created second = library.add("Plasma", "Untitled",
				database.convert(3), .25f);
		assertNull(second.problem());
		assertEquals(path("Plasma 2.frag"), second.path());
		assertEquals(.25f, library.settings().quality(second.path()), 0f);
		assertNotNull(library.previews().get(second.path()));

		// Another file where its texture goes stays as it is.
		write(new File(library.folder(), "textures/noise.png"), "mine");
		Library.Created refused = library.add("Plasma", "Untitled",
				database.convert(1), 1f);
		assertNull(refused.path());
		assertTrue(refused.problem().english(),
				refused.problem().english().contains(
				"textures/noise.png"));
		assertEquals("mine", text(new File(library.folder(),
				"textures/noise.png")));
		assertFalse(new File(library.folder(), "Plasma 3.frag").exists());
	}

	@Test
	public void aCopyLiesAsInItsFolderAndSharesWhatIsThere()
			throws IOException {
		Library library = library();
		File folder = library.folder();
		new File(folder, "Ink").mkdirs();
		new File(folder, "lib").mkdirs();
		Files.write(new File(folder, "Tilt.frag").toPath(),
				MAIN.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(folder, "lib/noise.glsl").toPath(),
				new byte[]{1});

		ProjectPath tilt = path("Tilt.frag");
		ProjectPath sdf = path("lib/sdf.glsl");
		assertEquals(Map.of(tilt, path("Tilt 2.frag"), sdf, sdf),
				library.places(tilt, null, List.of(tilt, sdf), null,
				OwnNumbers.NONE));

		// A README open with nothing run is copied as itself.
		ProjectPath readme = path("README.md");
		assertEquals(Map.of(readme, readme), library.places(readme, null,
				List.of(readme), null, OwnNumbers.NONE));

		ProjectPath ink = path("Ink/main.frag");
		ProjectPath pass = path("Ink/ink.frag");
		ProjectPath noise = path("lib/noise.glsl");
		assertEquals(Map.of(ink, path("Ink 2/main.frag"),
						pass, path("Ink 2/ink.frag")),
				library.places(ink, "Ink", List.of(ink, pass, noise), null,
				OwnNumbers.NONE));
	}

	// A main.frag takes its own folder along, wherever it lies, under its
	// own name; alone in it, it becomes one file; what it reads outside
	// keeps its path and the lines that name it are written from the new
	// place.
	@Test
	public void aMainFragTakesItsOwnFolderAlong() throws IOException {
		Library library = library();
		ProjectPath waves = path("a/b/Waves/main.frag");
		ProjectPath pass = path("a/b/Waves/wave.frag");
		ProjectPath shared = path("a/b/shared.glsl");
		Map<ProjectPath, ProjectPath> places = library.places(waves,
				waves.getFolder(), List.of(waves, pass, shared), null,
				OwnNumbers.NONE);
		assertEquals(Map.of(waves, path("Waves/main.frag"),
				pass, path("Waves/wave.frag"), shared, shared), places);
		Library.Copy copy = library.copy(places);
		String text = "#include \"../shared.glsl\"\n#pragma se input "
				+ "\"wave.frag\"\n" + MAIN;
		assertTrue(copy.write(waves, text.getBytes(StandardCharsets.UTF_8),
				null) instanceof ProjectStore.Done);
		assertEquals("#include \"../a/b/shared.glsl\"\n#pragma se input "
				+ "\"wave.frag\"\n" + MAIN, text(new File(
				library.folder(), "Waves/main.frag")));

		ProjectPath alone = path("x/Waves/main.frag");
		assertEquals(Map.of(alone, path("Waves.frag"), shared, shared),
				library.places(alone, alone.getFolder(),
				List.of(alone, shared), null, OwnNumbers.NONE));
		assertEquals(Map.of(alone, path("Waves.frag")),
				library.places(alone, alone.getFolder(),
				List.of(alone), null, OwnNumbers.NONE));
		// Another entry keeps the rule of the first folder.
		ProjectPath other = path("x/Waves/other.frag");
		assertEquals(Map.of(other, other),
				library.places(other, null, List.of(other), null,
				OwnNumbers.NONE));
		new File(library.folder(), "Waves").mkdirs();
		assertEquals(path("Waves 2/main.frag"), library.places(waves,
				waves.getFolder(), List.of(waves, pass), null,
				OwnNumbers.NONE).get(waves));
	}

	// A shader somebody else made is put together aside, in the app's own
	// storage, and comes into the library whole in one rename, named as
	// the shader: no line that names a file changes, its lib/ is its own,
	// who made it lies beside it, and nothing of the library is written
	// over or deleted. What a copy a process ended left aside goes first.
	@Test
	public void aShaderOfSomebodyElseComesIntoTheLibraryWhole()
			throws IOException {
		Library library = library();
		File folder = library.folder();
		new File(folder, "lib").mkdirs();
		new File(folder, "Low tide").mkdirs();
		new File(folder, ".copy/x").mkdirs();
		Files.write(new File(folder, "lib/noise.glsl").toPath(),
				"mine".getBytes(StandardCharsets.UTF_8));
		File aside = new File(temp.getRoot(), "files/copying");
		new File(aside, "left/over").mkdirs();
		ProjectPath main = path("Wallpapers/Tide/main.frag");
		String text = "#include \"../../lib/noise.glsl\"\r" + MAIN;
		Map<ProjectPath, byte[]> files = new HashMap<>(Map.of(main,
				text.getBytes(StandardCharsets.UTF_8), path("lib/noise.glsl"),
				"theirs".getBytes(StandardCharsets.UTF_8), path("Wallpapers/Tide/ABOUT.txt"),
				"their own".getBytes(StandardCharsets.UTF_8),
				path("Wallpapers/Tide/ABOUT 2.txt/tint.glsl"),
				new byte[0],
				path("Wallpapers/Tide/about 3.TXT/x.glsl"), new byte[0]));
		Library.Created made = library.copyWhole(aside, files, main,
				"by mira\n", "Low tide");
		assertNull(made.problem());
		assertEquals(path("Low tide 2/Wallpapers/Tide/main.frag"),
				made.path());
		assertEquals(text, text(new File(folder,
				"Low tide 2/Wallpapers/Tide/main.frag")));
		assertEquals("theirs", text(new File(folder,
				"Low tide 2/lib/noise.glsl")));
		assertEquals("their own", text(new File(folder,
				"Low tide 2/Wallpapers/Tide/ABOUT.txt")));
		assertEquals("by mira\n", text(new File(folder,
				"Low tide 2/Wallpapers/Tide/ABOUT 4.txt")));
		assertTrue(new File(folder, "Low tide 2/Wallpapers/Tide/" +
				"ABOUT 2.txt/tint.glsl")
				.isFile());
		assertEquals("mine", text(new File(folder, "lib/noise.glsl")));
		assertTrue(new File(folder, ".copy/x").isDirectory());
		assertTrue(new File(folder, "Low tide").isDirectory());
		String[] left = aside.list();
		assertTrue(left == null || left.length == 0);
	}

	// A copy that cannot be put together leaves the library as it was.
	@Test
	public void aCopyThatFailsLeavesTheLibraryAsItWas() throws IOException {
		Library library = library();
		File aside = new File(temp.getRoot(), "files/copying");
		aside.getParentFile().mkdirs();
		Files.write(aside.toPath(), new byte[]{1});
		Library.Created made = library.copyWhole(aside, Map.of(
				path("Tide.frag"), MAIN.getBytes(StandardCharsets.UTF_8)),
				path("Tide.frag"), null, "Tide");
		assertNull(made.path());
		assertNotNull(made.problem());
		String[] listed = library.folder().list();
		assertTrue(listed == null || listed.length == 0);
	}

	// An undo removes the folders the copy made, never one that was there,
	// empty or not.
	@Test
	public void anUndoLeavesTheFoldersThatWereThere() throws IOException {
		Library library = library();
		File folder = library.folder();
		new File(folder, "lib").mkdirs();
		ProjectPath ink = path("Ink/main.frag");
		ProjectPath pass = path("Ink/ink.frag");
		ProjectPath noise = path("lib/noise.glsl");
		Library.Copy copy = library.copy(library.places(ink, "Ink",
				List.of(ink, pass, noise), null, OwnNumbers.NONE));
		byte[] main = MAIN.getBytes(StandardCharsets.UTF_8);
		for (ProjectPath path : List.of(ink, pass, noise)) {
			assertTrue(copy.write(path, main, null)
					instanceof ProjectStore.Done);
		}
		assertNull(copy.undo());
		assertFalse(new File(folder, "Ink").exists());
		assertFalse(new File(folder, "lib/noise.glsl").exists());
		assertTrue(new File(folder, "lib").isDirectory());
	}

	// A lib/ the library has with other bytes is kept and named; a copy
	// that fails half way leaves nothing behind.
	@Test
	public void aCopyNamesWhatItKeptAndCanBeUndone() throws IOException {
		Library library = library();
		File folder = library.folder();
		new File(folder, "lib").mkdirs();
		Files.write(new File(folder, "lib/noise.glsl").toPath(),
				"mine".getBytes(StandardCharsets.UTF_8));
		Files.write(new File(folder, "lib/same.glsl").toPath(),
				"same".getBytes(StandardCharsets.UTF_8));
		ProjectPath ink = path("Ink/main.frag");
		ProjectPath pass = path("Ink/ink.frag");
		ProjectPath noise = path("lib/noise.glsl");
		ProjectPath same = path("lib/same.glsl");
		Map<ProjectPath, ProjectPath> places = library.places(ink, "Ink",
				List.of(ink, pass, noise, same), null,
				OwnNumbers.NONE);

		Library.Copy copy = library.copy(places);
		byte[] main = MAIN.getBytes(StandardCharsets.UTF_8);
		assertTrue(copy.write(ink, main, null) instanceof ProjectStore.Done);
		assertTrue(copy.write(pass, main, null) instanceof ProjectStore.Done);
		assertTrue(copy.write(noise, "theirs".getBytes(
				StandardCharsets.UTF_8), null) instanceof ProjectStore.Done);
		assertTrue(copy.write(same, "same".getBytes(
				StandardCharsets.UTF_8), null) instanceof ProjectStore.Done);
		assertEquals(List.of(ink, pass), copy.copied());
		assertEquals(List.of(noise), copy.kept());
		assertEquals("mine", text(new File(folder, "lib/noise.glsl")));
		assertTrue(new File(folder, "Ink/main.frag").isFile());

		assertNull(copy.undo());
		assertFalse(new File(folder, "Ink").exists());
		assertTrue(new File(folder, "lib/noise.glsl").isFile());
		assertEquals(List.of(), copy.copied());
	}

	// A copy runs as its original did; one that failed halfway leaves no
	// setting behind.
	@Test
	public void aCopyKeepsTheQualityAndTheLimitAndAFailedOneNone()
			throws IOException {
		Library library = library();
		ProjectPath ink = path("Ink/main.frag");
		ProjectPath copied = library.places(ink, "Ink", List.of(ink), null,
				OwnNumbers.NONE).get(ink);
		Library.Copy copy = library.copy(Map.of(ink, copied));
		assertTrue(copy.write(ink, MAIN.getBytes(StandardCharsets.UTF_8),
				null) instanceof ProjectStore.Done);
		assertNull(library.keepLooks(copied, 0.5f, 15));
		assertEquals(0.5f, library.settings().quality(copied), 0f);
		assertEquals(15, library.settings().frameRateLimit(copied));

		ProjectPath failed = path("Ink 2/main.frag");
		assertNull(library.copy(Map.of(ink, failed)).undo());
		assertEquals(1f, library.settings().quality(failed), 0f);
		assertEquals(0, library.settings().frameRateLimit(failed));
	}

	private Library library() {
		return library(temp.getRoot());
	}

	private static Library library(File root) {
		File userFiles = new File(root, "user-files");
		File files = new File(root, "files");
		userFiles.mkdirs();
		files.mkdirs();
		return new Library(userFiles, files);
	}

	private static MoveDatabase database() {
		MoveDatabase database = new MoveDatabase();
		database.textures.put("noise", new de.markusfisch.android
				.shadereditor.project.legacy.LegacyShaderConverter
				.LibraryTexture(false, 8, 8));
		database.images.put("noise", Pictures.png(1));
		database.add(1, "Plasma", "uniform sampler2D noise;\n" + MAIN);
		database.rows.add(new MoveDatabase.Row(2, "Clouds", MAIN, .5f,
				2 * MoveDatabase.DAY, Pictures.png(5)));
		return database;
	}

	// The files under folder by their path, without their content.
	private static Map<String, String> names(File folder) {
		Map<String, String> names = new TreeMap<>();
		collect(names, folder, "");
		return names;
	}

	private static Map<String, String> withoutPreviews(File folder) {
		Map<String, String> names = names(folder);
		names.keySet().removeIf(name -> name.startsWith("previews/"));
		return names;
	}

	private static void collect(Map<String, String> names, File folder,
			String prefix) {
		for (File file : folder.listFiles()) {
			if (file.isDirectory()) {
				collect(names, file, prefix + file.getName() + "/");
			} else {
				names.put(prefix + file.getName(), "");
			}
		}
	}

	private static String text(File file) throws IOException {
		return new String(Files.readAllBytes(file.toPath()),
				StandardCharsets.UTF_8);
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

	@Test
	public void onlyFilesOfTheRootAreConvertedFromShaderToy() {
		assertTrue(Library.convertsShaderToy(path("Ported.frag")));
		assertTrue(Library.convertsShaderToy(path("notes.txt")));
		assertFalse(Library.convertsShaderToy(path("Port/Image.frag")));
		assertFalse(Library.convertsShaderToy(path("Port/Common.glsl")));
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
