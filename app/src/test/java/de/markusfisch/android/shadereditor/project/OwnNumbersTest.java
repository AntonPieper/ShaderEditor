package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A copy and what is shared have the chosen values as their own numbers
 * (SPEC 3.3), and nothing else of the text is changed.
 */
public class OwnNumbersTest {
	private static final String CONTROLS = """
			#ifndef CONTROLS
			#define CONTROLS
			#pragma se control min=0 max=1
			const float DROPS = 0.5; // how much rain
			#pragma se control min=1 max=9
			const	int	COUNT	=	3	;	/* tabs */
			#pragma se control choices="Street, Neon, Harbour"
			const int LIGHTS = 0;
			#pragma se control
			const vec3 MIST = vec3(0.5, 0.6, 0.8);
			#endif
			""";
	private static final String PASS = """
			#include "controls.glsl"
			precision mediump float;
			void main() { gl_FragColor = vec4(MIST * DROPS, 1.0); }
			""";
	private static final String MAIN = """
			#include "controls.glsl"
			#include <rain/drop.glsl>
			#pragma se control min=0 max=1
			const float SIZE = 0.5;
			#pragma se control min=0 max=2
			uniform float time;
			#pragma se input "pass.frag"
			uniform sampler2D pass;
			precision mediump float;
			void main() { gl_FragColor = texture2D(pass, vec2(SIZE)); }
			""";
	private static final String LIBRARY = """
			#pragma se control min=0 max=1
			const float SIZE = 0.25;
			""";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final MemoryProjectFiles files = new MemoryProjectFiles();
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		store = Previews.store(temp.newFolder("store"));
		files.put("main.frag", MAIN).put("pass.frag", PASS)
				.put("controls.glsl", CONTROLS)
				.put("lib/rain/drop.glsl", LIBRARY)
				.put("shader-project.json", "{\"libraries\":"
						+ "{\"rain\":\"a/rain@1\"}}");
	}

	@Test
	public void everyKindIsWrittenWhereItIsDeclared() throws IOException {
		choose("controls.glsl", "DROPS", 0.85);
		choose("controls.glsl", "COUNT", 7);
		choose("controls.glsl", "LIGHTS", 2);
		choose("controls.glsl", "MIST", 1, 0, 0.125);
		choose("main.frag", "SIZE", 1e-7);
		choose("lib/rain/drop.glsl", "SIZE", 1);
		choose("main.frag", "time", 0.5);
		Sharing shared = share(false, Set.of());

		assertEquals(CONTROLS.replace("0.5; //", "0.85; //")
				.replace("\t3\t", "\t7\t").replace("LIGHTS = 0", "LIGHTS = 2")
				.replace("vec3(0.5, 0.6, 0.8)", "vec3(1.0, 0.0, 0.125)"),
				text(shared, "controls.glsl"));
		// The same constant of another file has its own, and the speed is
		// no number of the text.
		assertEquals(MAIN.replace("SIZE = 0.5", "SIZE = 0.00000010"),
				text(shared, "main.frag"));
		assertEquals(LIBRARY.replace("0.25", "1.0"),
				text(shared, "lib/rain/drop.glsl"));
		assertEquals(PASS, text(shared, "pass.frag"));
		// What is shared is all that changes.
		assertEquals(CONTROLS, files.text("controls.glsl"));
	}

	@Test
	public void lineEndingsAndAByteOrderMarkStay() throws IOException {
		for (String end : List.of("\r\n", "\r")) {
			String text = "\uFEFF" + CONTROLS.replace("\n", end);
			files.put("controls.glsl", text);
			choose("controls.glsl", "DROPS", 0.85);
			assertArrayEquals(text.replace("0.5; //", "0.85; //")
					.getBytes(StandardCharsets.UTF_8),
					share(false, Set.of()).files().get("controls.glsl"));
		}
	}

	@Test
	public void theAuthorsValueAndASpeedLeaveTheBytes() throws IOException {
		choose("controls.glsl", "DROPS", 0.5);
		choose("main.frag", "time", 2);
		Sharing shared = share(false, Set.of());

		assertArrayEquals(files.read(path("controls.glsl")).bytes(),
				shared.files().get("controls.glsl"));
		assertArrayEquals(files.read(path("main.frag")).bytes(),
				shared.files().get("main.frag"));
	}

	@Test
	public void aRangeThatShrankTakesTheNearest() throws IOException {
		choose("controls.glsl", "DROPS", 0.85);
		files.put("controls.glsl", CONTROLS.replace("max=1", "max=0.75"));

		assertEquals(CONTROLS.replace("max=1", "max=0.75")
				.replace("0.5; //", "0.75; //"),
				text(share(false, Set.of()), "controls.glsl"));
	}

	// Typed over in a folder that can be changed, the number typed is what
	// is seen; an example keeps the value chosen. Nothing kept is changed.
	@Test
	public void anotherNumberTypedSinceCountsOnlyWhereItWasTyped()
			throws IOException {
		choose("controls.glsl", "DROPS", 0.85);
		String typed = CONTROLS.replace("DROPS = 0.5", "DROPS = 0.2");
		files.put("controls.glsl", typed);

		assertEquals(typed, text(share(true, Set.of()), "controls.glsl"));
		assertEquals(typed, text(share(false,
				Set.of(path("controls.glsl"))), "controls.glsl"));
		assertEquals(CONTROLS.replace("0.5; //", "0.85; //"),
				text(share(false, Set.of()), "controls.glsl"));
		files.put("controls.glsl", CONTROLS);
		assertEquals(CONTROLS.replace("0.5; //", "0.85; //"),
				text(share(true, Set.of()), "controls.glsl"));
	}

	@Test
	public void whereNothingIsKeptNothingIsRead() throws IOException {
		OwnNumbers numbers = of(files, false, Set.of());

		assertEquals(0, files.reads);
		byte[] bytes = {1, 2};
		assertEquals(bytes, numbers.into(path("main.frag"), bytes));
	}

	@Test
	public void aTextOfOneMebibyte() throws IOException {
		String rest = "// filling\n".repeat((1 << 20) / 11);
		files.put("controls.glsl", CONTROLS + rest);
		choose("controls.glsl", "DROPS", 0.85);

		assertEquals(CONTROLS.replace("0.5; //", "0.85; //") + rest,
				text(share(false, Set.of()), "controls.glsl"));
	}

	// Save a copy of the unsaved text.
	@Test
	public void aCopyHasThemInTheUnsavedText() throws IOException {
		ProjectOnDisk disk = new ProjectOnDisk(temp.newFolder("disk"),
				"main.frag", MAIN, "pass.frag", PASS, "controls.glsl",
				CONTROLS, "lib/rain/drop.glsl", LIBRARY);
		disk.build(path("main.frag"));
		disk.project.load(path("main.frag"), ProjectStore.UNKNOWN,
				problem -> assertNull(problem));
		disk.settle();
		disk.project.document(path("main.frag")).replace(0, 0,
				de.markusfisch.android.shadereditor.editor.Text.of(
						"// typed\n"));
		choose("main.frag", "SIZE", 0.75);
		OpenProject.Moment moment = disk.project.moment();
		MemoryProjectFiles copy = new MemoryProjectFiles();
		copy.writable = true;
		String[] problem = {"not answered"};
		moment.copyTo(copy, List.of(path("main.frag")), moment.numbers(
				(read, entry) -> of(read, true, disk.project.unsaved()),
				path("main.frag")),
				problems -> problem[0] = problems.get(path("main.frag")));
		disk.settle();

		assertNull(problem[0]);
		assertEquals("// typed\n" + MAIN.replace("SIZE = 0.5", "SIZE = 0.75"),
				copy.text("main.frag"));
		assertEquals(MAIN, disk.stored("main.frag"));
	}

	// The wallpaper takes what is seen, and keeps it from then on.
	@Test
	public void theWallpaperHasThemAsItsOwn() throws IOException {
		choose("controls.glsl", "DROPS", 0.85);
		choose("main.frag", "time", 0.5);
		WallpaperSnapshots wallpaper = new WallpaperSnapshots(
				temp.newFolder("wallpaper"));
		assertNull(install(wallpaper, of(files, false, Set.of())));
		WallpaperSnapshots.Snapshot set = wallpaper.current();
		choose("controls.glsl", "DROPS", 0.1);
		choose("main.frag", "time", 2);

		assertEquals(0.5f, set.speed(), 0f);
		assertEquals(CONTROLS.replace("0.5; //", "0.85; //"),
				new String(((ProjectFiles.Content) set.files().read(
						path("controls.glsl"))).bytes(),
						StandardCharsets.UTF_8));
		assertEquals(0.5f, wallpaper.current().speed(), 0f);
		// Set without any, the clock goes as ever.
		assertNull(install(wallpaper, OwnNumbers.NONE));
		assertEquals(1f, wallpaper.current().speed(), 0f);
	}

	private String install(WallpaperSnapshots wallpaper, OwnNumbers numbers) {
		return wallpaper.install(Preparation.prepare(files, path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL), path("main.frag"),
				1f, 0, null, null, numbers);
	}

	private void choose(String file, String constant, double... value) {
		List<Control> controls = PassGraph.discover(new CapturedFiles(files,
				ProjectLimits.DEFAULT), path("main.frag"),
				ProjectLimits.DEFAULT, BuiltinNames.ALL).controls;
		Control control = controls.stream().filter(one -> one.key().equals(
				new Control.Key(path(file), constant))).findFirst().get();
		Map<Control.Key, double[]> values = new HashMap<>();
		values.put(control.key(), value);
		assertNull(ChosenValues.keep(store, path("main.frag"),
				List.of(control), values));
		files.reads = 0;
	}

	private OwnNumbers of(ProjectFiles read, boolean writable,
			Set<ProjectPath> unsaved) {
		return OwnNumbers.of(store, read, path("main.frag"), writable,
				unsaved, BuiltinNames.ALL);
	}

	private Sharing share(boolean writable, Set<ProjectPath> unsaved)
			throws IOException {
		return Sharing.of(files, path("main.frag"), path("main.frag"),
				BuiltinNames.ALL).with(of(files, writable, unsaved));
	}

	private static String text(Sharing shared, String path) {
		return new String(shared.files().get(path), StandardCharsets.UTF_8);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
