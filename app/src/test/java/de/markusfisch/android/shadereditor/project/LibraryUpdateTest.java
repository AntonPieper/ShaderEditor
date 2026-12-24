package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

public class LibraryUpdateTest {
	private static final long NOW = 9_000_000_000_000L;
	private static final String GLOW = "float glow(vec2 p, float r) {\n" +
			"\treturn r / length(p);\n}\n";
	private static final String FOG = "vec3 fog(vec3 c, float y) {\n" +
			"\treturn c * y;\n}\n";
	private static final String MANIFEST =
			"{\"libraries\": {\"glow\": \"../glow\"}}\n";
	private static final ProjectPath COPY = ProjectPath.of("Sunset/lib/glow");
	private static final ProjectPath MAIN = ProjectPath.of("Sunset/main.frag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private ProjectOnDisk disk;
	private File root;

	private void open(String... files) throws IOException {
		File at = folder.newFolder();
		disk = new ProjectOnDisk(at, Long.MAX_VALUE, files);
		root = new File(at, "project");
	}

	// Sunset, which has copy, and the library glow, with a main.frag.
	private void open(String shader, String copy, String library)
			throws IOException {
		open("Sunset/main.frag", shader,
				"Sunset/shader-project.json", MANIFEST,
				"Sunset/lib/glow/glow.glsl", copy,
				"glow/glow.glsl", library,
				"glow/main.frag", "#include \"glow.glsl\"\n" +
						"void main() { gl_FragColor = vec4(glow(" +
						"gl_FragCoord.xy, 1.0)); }\n",
				"glow/lib/hash/hash.glsl", "float hash;\n");
	}

	private static String shader(String... lines) {
		return "#include <glow/glow.glsl>\nvoid main() {\n" +
				String.join("\n", lines) + "\n}\n";
	}

	private DirectoryProjectFiles files() {
		return new DirectoryProjectFiles(root);
	}

	private LibraryUpdate.Compared compare(ProjectPath library)
			throws Exception {
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return LibraryUpdate.compare(files(), texts[0], BuiltinNames.ALL,
				COPY, library, NOW);
	}

	private LibraryUpdate.Compared compare() throws Exception {
		return compare(null);
	}

	// Each call as "FATE name to file:lines".
	private static List<String> calls(LibraryUpdate.Side side) {
		assertNull(side.refused());
		List<String> calls = new ArrayList<>();
		for (LibraryCalls.Call call : side.calls().calls()) {
			calls.add(call.fate() + " " + call.name() +
					(call.function() ? "()" : "") +
					(call.to() != null ? " " + call.to() : "") + " " +
					call.lines());
		}
		return calls;
	}

	private void date(String path, long time) {
		assertTrue(new File(root, path).setLastModified(time));
	}

	private void put(String path, String text) throws IOException {
		File file = new File(root, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, String> all() throws IOException {
		Map<String, String> all = new TreeMap<>();
		all(root, "", all);
		return all;
	}

	private static void all(File at, String prefix, Map<String, String> all)
			throws IOException {
		for (File file : at.listFiles()) {
			if (file.isDirectory()) {
				all.put(prefix + file.getName() + "/", "");
				all(file, prefix + file.getName() + "/", all);
			} else {
				all.put(prefix + file.getName(), new String(
						Files.readAllBytes(file.toPath()),
						StandardCharsets.UTF_8));
			}
		}
	}

	@Test
	public void equalCopiesAreTheSame() throws Exception {
		open(shader("glow(vec2(1.0), 1.0);"), GLOW, GLOW);
		assertTrue(compare().same());
	}

	@Test
	public void aCallOfWhatIsGoneIsToldByFileAndLine() throws Exception {
		open(shader("float g = glow(vec2(1.0), 1.0);",
				"vec3 c = fog(vec3(g), 1.0);", "c = fog(c, g);"),
				GLOW + FOG, GLOW + "// newer\n");
		assertEquals(List.of("GONE fog() {Sunset/main.frag=[4, 5]}",
				"FITS glow() {Sunset/main.frag=[3]}"),
				calls(compare().take()));
	}

	// The library's own small shader calls what the copy may lack.
	@Test
	public void theOtherWayTheCallsOfTheLibraryAreTold() throws Exception {
		open(shader(""), FOG, GLOW + FOG);
		LibraryUpdate.Compared compared = compare();
		assertEquals(List.of("GONE glow() {glow/main.frag=[2]}"),
				calls(compared.put()));
		assertEquals(List.of(), calls(compared.take()));
	}

	@Test
	public void aFunctionThatTakesOrGivesSomethingElseHasChanged()
			throws Exception {
		String[] news = {
				"float glow(vec2 p) { return 1.0; }\n",
				"float glow(vec3 p, float r) { return 1.0; }\n",
				"vec3 glow(vec2 p, float r) { return vec3(1.0); }\n",
				"float glow(vec2 p, out float r) { r = 1.0; return 1.0; }\n",
				"const float glow = 1.0;\n",
				"#define glow(p) 1.0\n",
		};
		for (String one : news) {
			open(shader("float g = glow(vec2(1.0), 1.0);"), GLOW, one);
			assertEquals(one, List.of(
					"CHANGED glow() {Sunset/main.frag=[3]}"),
					calls(compare().take()));
		}
	}

	@Test
	public void otherWordsForTheSameFormFit() throws Exception {
		String[] news = {
				"float glow(in vec2 at, float size) { return size; }\n",
				"float glow(highp vec2 p, float r);\n" + GLOW,
				"float glow(vec3 p, float r) { return r; }\n" + GLOW,
				"#define glow(p, r) (r / length(p))\n",
				"float mist(vec2 p, float r) { return r; }\n" +
						"#define glow mist\n",
		};
		for (String one : news) {
			open(shader("float g = glow(vec2(1.0), 1.0);"), GLOW, one);
			assertEquals(one, List.of("FITS glow() {Sunset/main.frag=[3]}"),
					calls(compare().take()));
		}
	}

	@Test
	public void ofSeveralFormsOnlyCallsOfTheOneThatWentAreTold()
			throws Exception {
		String flat = "float n(vec2 p) { return p.x; }\n";
		String deep = "float n(vec3 p) { return p.x; }\n";
		open(shader("vec2 a = vec2(1.0);", "float b = n(a);",
				"float c = n(vec3(a, b));"), flat + deep, flat);
		assertEquals(List.of("CHANGED n() {Sunset/main.frag=[5]}"),
				calls(compare().take()));
	}

	@Test
	public void aFunctionInAnotherFileIsNotGone() throws Exception {
		open(shader("vec3 c = fog(vec3(1.0), 1.0);"), GLOW + FOG, GLOW);
		put("glow/rain.glsl", FOG);
		assertEquals(List.of("MOVED fog() rain.glsl {Sunset/main.frag=[3]}"),
				calls(compare().take()));
		// Included by the file that had it, it is seen as before.
		put("glow/glow.glsl", "#include \"rain.glsl\"\n" + GLOW);
		assertEquals(List.of("FITS fog() {Sunset/main.frag=[3]}"),
				calls(compare().take()));
	}

	@Test
	public void anIncludedFileThatGoesIsTold() throws Exception {
		open("#include <glow/glow.glsl>\n#include <glow/rain.glsl>\n" +
				"void main() {}\n", GLOW, GLOW);
		put("Sunset/lib/glow/rain.glsl", FOG);
		LibraryUpdate.Side take = compare().take();
		assertEquals(List.of("GONE rain.glsl {Sunset/main.frag=[2]}"),
				calls(take));
		assertEquals(Map.of("rain.glsl", LibraryUpdate.State.GOES),
				take.files());
	}

	@Test
	public void macrosConstantsAndStructsAreCallsToo() throws Exception {
		String was = "#define PI 3.14\nconst float E = 2.7;\n" +
				"struct Ray { vec3 at; vec3 to; };\n";
		String is = "const vec2 E = vec2(2.7);\n" +
				"struct Ray { vec3 at; float far; };\n";
		open(shader("float a = PI;", "float b = E;",
				"Ray r = Ray(vec3(a), vec3(b));", "vec3 c = r.at;",
				"vec3 d = r.to;"), was, is);
		assertEquals(List.of("GONE PI {Sunset/main.frag=[3]}",
				"GONE to {Sunset/main.frag=[7]}",
				"CHANGED E {Sunset/main.frag=[4]}",
				"CHANGED Ray() {Sunset/main.frag=[5]}",
				"FITS at {Sunset/main.frag=[6]}"), sorted(compare().take()));
	}

	private static List<String> sorted(LibraryUpdate.Side side) {
		List<String> calls = calls(side);
		calls.removeIf(call -> call.startsWith("FITS Ray"));
		return calls;
	}

	@Test
	public void ownNamesConditionsAndCommentsAreNoCalls() throws Exception {
		open("#include <glow/glow.glsl>\n// fog(c, 1.0)\n#ifdef FOG_H\n" +
				"#endif\nfloat f(float fog) { return fog; }\n" +
				"void main() { float fog = 1.0; f(fog); }\n",
				"#define FOG_H\n" + GLOW + FOG, GLOW);
		assertEquals(List.of(), calls(compare().take()));
	}

	@Test
	public void passesIncludesAndOtherShadersAreLookedAt() throws Exception {
		open(shader(""), FOG, GLOW);
		put("Sunset/main.frag", "#pragma se input " +
				"\"passes/soft.frag\"\nuniform sampler2D soft;\n" +
				"void main() { gl_FragColor = texture2D(soft, vec2(0.0)); }\n");
		put("Sunset/passes/soft.frag", "#include \"../own.glsl\"\n" +
				"void main() { gl_FragColor = vec4(mine(), 1.0); }\n");
		put("Sunset/own.glsl", "#include <glow/glow.glsl>\n" +
				"vec3 mine() { return fog(vec3(1.0), 1.0); }\n");
		put("Dunes.frag", "#include \"Sunset/lib/glow/glow.glsl\"\n" +
				"void main() { fog(vec3(1.0), 1.0); }\n");
		assertEquals(List.of("GONE fog() {Dunes.frag=[2], " +
				"Sunset/own.glsl=[2]}"), calls(compare().take()));
	}

	@Test
	public void theLaterDateIsChosenAndNoneWhereOneIsNotKnown()
			throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		date("Sunset/lib/glow/glow.glsl", 1_000_000);
		date("glow/glow.glsl", 2_000_000);
		LibraryUpdate.Compared compared = compare();
		assertSame(compared.take(), compared.later());
		date("Sunset/lib/glow/glow.glsl", 3_000_000);
		compared = compare();
		assertSame(compared.put(), compared.later());
		date("glow/glow.glsl", 0);
		assertNull(compare().later());
	}

	@Test
	public void takingReplacesTheCopyAndUndoPutsItBack() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("Sunset/lib/glow/old/a.glsl", "float a;\n");
		put("glow/new/b.glsl", "float b;\n");
		put("LICENSE", "free\n");
		Map<String, String> before = all();
		LibraryUpdate.Compared compared = compare();
		assertEquals(Map.of("LICENSE", LibraryUpdate.State.NEW,
				"glow.glsl", LibraryUpdate.State.CHANGES,
				"new/b.glsl", LibraryUpdate.State.NEW,
				"old/a.glsl", LibraryUpdate.State.GOES),
				compared.take().files());
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compared.take(), true);
		Map<String, String> after = new TreeMap<>(before);
		after.put("Sunset/lib/glow/glow.glsl", GLOW + FOG);
		after.put("Sunset/lib/glow/LICENSE", "free\n");
		after.put("Sunset/lib/glow/new/", "");
		after.put("Sunset/lib/glow/new/b.glsl", "float b;\n");
		after.remove("Sunset/lib/glow/old/");
		after.remove("Sunset/lib/glow/old/a.glsl");
		after.put("Sunset/lib/glow 2/", "");
		after.put("Sunset/lib/glow 2/glow.glsl", GLOW);
		after.put("Sunset/lib/glow 2/old/", "");
		after.put("Sunset/lib/glow 2/old/a.glsl", "float a;\n");
		assertEquals(after, all());
		assertTrue(compare().same());
		assertNull(applied.takeBack(files()));
		assertEquals(before, all());
	}

	@Test
	public void puttingLeavesWhatIsTheLibrarysOwn() throws Exception {
		open(shader(""), GLOW + FOG, GLOW);
		put("glow/shader-project.json", "{ \"entry\":\"main.frag\"}\n");
		put("LICENSE", "newer\n");
		put("Sunset/lib/glow/LICENSE", "older\n");
		put("glow 2/a.txt", "taken\n");
		Map<String, String> after = all();
		LibraryUpdate.Side side = compare().put();
		assertEquals(ProjectPath.of("glow 3"), side.keep());
		LibraryUpdate.apply(files(), side, true);
		after.put("glow/glow.glsl", GLOW + FOG);
		after.put("glow 3/", "");
		after.put("glow 3/glow.glsl", GLOW);
		assertEquals(after, all());
	}

	@Test
	public void unsavedTextCountsAndIsKept() throws Exception {
		open(shader(""), GLOW, GLOW);
		ProjectPath file = ProjectPath.of("Sunset/lib/glow/glow.glsl");
		disk.project.load(file, ProjectStore.UNKNOWN,
				problem -> disk.project.show(file));
		disk.settle();
		Document document = disk.project.document(file);
		document.replace(0, 0, Text.of(FOG));
		date("glow/glow.glsl", 2_000_000);
		LibraryUpdate.Compared compared = compare();
		assertEquals(NOW, compared.put().changed());
		assertSame(compared.put(), compared.later());
		LibraryUpdate.Applied taken = LibraryUpdate.apply(files(),
				compared.take(), true);
		assertEquals(Map.of(file, FOG + GLOW), taken.unsaved());
		assertEquals(FOG + GLOW, all().get("Sunset/lib/glow 2/glow.glsl"));
		assertNull(taken.takeBack(files()));
		LibraryUpdate.apply(files(), compared.put(), false);
		assertEquals(FOG + GLOW, all().get("glow/glow.glsl"));
		assertEquals(FOG + GLOW, document.text().toString());
	}

	@Test
	public void whatWasChangedSinceIsNotReplaced() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		LibraryUpdate.Side take = compare().take();
		put("Sunset/lib/glow/glow.glsl", "float mine;\n");
		Map<String, String> before = all();
		try {
			LibraryUpdate.apply(files(), take, true);
			fail("replaced");
		} catch (LibraryAdding.Refused e) {
			assertTrue(e.getMessage(), e.getMessage()
					.startsWith("Sunset/lib/glow/glow.glsl was changed"));
		}
		assertEquals(before, all());
		// Nor is it taken back.
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compare().take(), false);
		put("Sunset/lib/glow/glow.glsl", "float mine;\n");
		before = all();
		assertEquals("Sunset/lib/glow/glow.glsl", applied.takeBack(files()));
		assertEquals(before, all());
	}

	// Each change of the storage in turn fails, once.
	@Test
	public void aFailureHalfwayLeavesAllAsItWas() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("Sunset/lib/glow/old.glsl", "float a;\n");
		put("glow/new/b.glsl", "float b;\n");
		Map<String, String> before = all();
		LibraryUpdate.Side take = compare().take();
		int changes = 0;
		for (boolean failed = true; failed; ++changes) {
			int[] left = {changes};
			ProjectStore failing = failing(left);
			try {
				LibraryUpdate.apply(failing, take, true);
				failed = false;
			} catch (LibraryAdding.Refused e) {
				assertEquals(before, all());
			}
		}
		// Two kept, one changed, one new, one gone.
		assertEquals(6, changes);
	}

	private ProjectStore failing(int[] left) {
		DirectoryProjectFiles files = files();
		return (ProjectStore) java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) ->
						(method.getName().equals("write") ||
								method.getName().equals("delete")) &&
								left[0]-- == 0
								? new ProjectStore.Refused(
								ProjectStore.Refusal.FAILED, "full")
								: method.invoke(files, arguments));
	}

	@Test
	public void aLibraryThatMovedIsAskedFor() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		assertTrue(new File(root, "glow").renameTo(
				new File(root, "light")));
		try {
			compare();
			fail("compared");
		} catch (LibraryUpdate.Gone e) {
			assertEquals("../glow", e.path);
		}
		LibraryUpdate.Compared compared = compare(ProjectPath.of("light"));
		assertTrue(compared.take().changes());
		assertEquals("{\"libraries\": {\"glow\": \"../light\"}}\n",
				LibraryAdding.named(MANIFEST, compared.manifest(),
						compared.origin()));
	}

	@Test
	public void aFolderThatIsNoLibraryBesideTheProjectIsRefused()
			throws Exception {
		open(shader(""), GLOW, GLOW);
		put("empty/a.txt", "");
		for (String path : new String[]{"Sunset", "Sunset/lib/glow",
				"empty"}) {
			try {
				compare(ProjectPath.of(path));
				fail(path);
			} catch (LibraryAdding.Refused e) {
				assertNotNull(e.getMessage());
			}
		}
	}

	@Test
	public void whatItNeedsNowComesAlong() throws Exception {
		open(shader(""), GLOW, "#include <hash/hash.glsl>\n" + GLOW);
		LibraryUpdate.Side take = compare().take();
		assertEquals(List.of("hash"), take.needed());
		Map<String, String> before = all();
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(), take,
				false);
		assertEquals("float hash;\n",
				all().get("Sunset/lib/hash/hash.glsl"));
		assertNull(applied.takeBack(files()));
		assertEquals(before, all());
	}

	@Test
	public void aCopyThatNeedsWhatTheLibraryLacksIsNotPutThere()
			throws Exception {
		open(shader(""), "#include <rain/rain.glsl>\n" + GLOW, GLOW);
		LibraryUpdate.Compared compared = compare();
		assertTrue(compared.put().refused(),
				compared.put().refused().contains("needs rain"));
		assertTrue(compared.take().changes());
		assertFalse(compared.same());
		// Nor one without a file to include.
		assertTrue(new File(root, "Sunset/lib/glow/glow.glsl").delete());
		put("Sunset/lib/glow/a.txt", "");
		compared = compare();
		assertNotNull(compared.put().refused());
		assertTrue(compared.take().changes());
	}

	@Test
	public void bytesThatAreNoTextAreCopiedAsTheyAre() throws Exception {
		open(shader(""), GLOW, GLOW);
		byte[] bytes = {0, (byte) 0xff, 13, 10, (byte) 0x89};
		Files.write(new File(root, "glow/ramp.png").toPath(), bytes);
		LibraryUpdate.apply(files(), compare().take(), true);
		assertArrayEquals(bytes, Files.readAllBytes(
				new File(root, "Sunset/lib/glow/ramp.png").toPath()));
	}
}
