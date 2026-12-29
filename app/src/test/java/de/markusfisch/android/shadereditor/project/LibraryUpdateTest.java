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
		return compare(library, () -> true);
	}

	private LibraryUpdate.Compared compare(ProjectPath library,
			OpenProject.Wanted wanted) throws Exception {
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		return LibraryUpdate.compare(files(), texts[0], COPY, library, NOW, "%s old")
				.looked(texts[0], texts[0].files(), BuiltinNames.ALL, wanted);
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
		assertEquals(List.of("CHANGED n() {Sunset/main.frag=[5]}",
				"UNKNOWN n() {Sunset/main.frag=[4]}"),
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
				"UNKNOWN Ray {Sunset/main.frag=[5]}",
				"UNKNOWN at {Sunset/main.frag=[6]}"), calls(compare().take()));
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
		after.put("Sunset/lib/glow old/", "");
		after.put("Sunset/lib/glow old/.aside", "");
		after.put("Sunset/lib/glow old/glow.glsl", GLOW);
		after.put("Sunset/lib/glow old/old/", "");
		after.put("Sunset/lib/glow old/old/a.glsl", "float a;\n");
		assertEquals(after, all());
		assertTrue(compare().same());
		assertNull(applied.takeBack(files()));
		assertEquals(before, all());
	}

	// Nobody runs or includes it, and the app laid it there.
	@Test
	public void theOldCopyKeptAsideIsNoWarning() throws Exception {
		open(shader("gl_FragColor = vec4(glow(vec2(1.0), 1.0));"), GLOW,
				GLOW + FOG);
		LibraryUpdate.apply(files(), compare().take(), true);
		put("glow/glow.glsl", GLOW + FOG + "float more;\n");
		assertEquals(List.of(), compare().take().calls().unread());
	}

	// Each look into a picked folder asks another app.
	@Test
	public void theMarkOfAnOldCopyIsLookedForOnceAFolder() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		for (int i = 0; i < 40; ++i) {
			put("Sunset/lib/glow old/a/b" + i + ".glsl",
					"#include <glow/glow.glsl>\n");
		}
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		int[] looks = {0};
		ProjectStore files = texts[0].files();
		ProjectStore counting = (ProjectStore) java.lang.reflect.Proxy
				.newProxyInstance(getClass().getClassLoader(),
						new Class<?>[]{ProjectStore.class},
						(proxy, method, arguments) -> {
							looks[0] += method.getName().equals("exists") &&
									arguments[0].toString().endsWith(".aside")
									? 1 : 0;
							return method.invoke(files, arguments);
						});
		LibraryUpdate.Side take = LibraryUpdate.compare(files(), texts[0],
				COPY, null, NOW, "%s old").looked(texts[0], counting,
				BuiltinNames.ALL, () -> true).take();
		assertEquals(40, take.calls().unread().size());
		// a, glow old, lib and Sunset, for each of the two sides.
		assertTrue(looks[0] + " looks", looks[0] <= 8);
	}

	@Test
	public void puttingLeavesWhatIsTheLibrarysOwn() throws Exception {
		open(shader(""), GLOW + FOG, GLOW);
		put("glow/shader-project.json", "{ \"entry\":\"main.frag\"}\n");
		put("LICENSE", "newer\n");
		put("Sunset/lib/glow/LICENSE", "older\n");
		put("glow old/a.txt", "taken\n");
		Map<String, String> after = all();
		LibraryUpdate.Side side = compare().put();
		assertEquals(ProjectPath.of("glow old 2"), side.keep());
		LibraryUpdate.apply(files(), side, true);
		after.put("glow/glow.glsl", GLOW + FOG);
		after.put("glow old 2/", "");
		after.put("glow old 2/.aside", "");
		after.put("glow old 2/glow.glsl", GLOW);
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
		assertEquals(FOG + GLOW, all().get("Sunset/lib/glow old/glow.glsl"));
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
		put("Sunset/lib/glow/glow.glsl", "float later;\n");
		before = all();
		assertEquals("Sunset/lib/glow/glow.glsl was changed since",
				applied.takeBack(files()).english());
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
				// Not only in English.
				assertEquals(Said.Kind.NOT_WRITTEN, e.said().kind());
			}
		}
		// The mark twice, two kept and theirs, one changed, one new, one gone.
		assertEquals(9, changes);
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
		assertTrue(compared.put().refused().english(),
				compared.put().refused().english().contains("needs rain"));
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

	// Each read of the storage in turn fails, once: nothing is lost, and
	// what Undo cannot put back it says.
	@Test
	public void aReadThatFailsLosesNoFile() throws Exception {
		boolean failed = true;
		for (int n = 0; failed; ++n) {
			open(shader(""), GLOW, GLOW + FOG);
			put("Sunset/lib/glow/old.glsl", "float mine;\n");
			Map<String, String> before = all();
			LibraryUpdate.Side take = compare().take();
			int[] left = {n};
			ProjectStore store = store((name, call) ->
					name.equals("read") && left[0]-- == 0
							? new ProjectFiles.Failed("I/O error") : call.run());
			try {
				assertNull(LibraryUpdate.apply(store, take, false)
						.takeBack(files()));
				failed = left[0] < 0;
			} catch (LibraryAdding.Refused e) {
				assertTrue(e.getMessage(), e.getMessage().contains("I/O error"));
			}
			assertEquals("read " + n, before, all());
			assertTrue("ends", n < 40);
		}
	}

	private interface Call {
		Object run() throws Exception;
	}

	private interface Instead {
		Object of(String name, Call call) throws Exception;
	}

	private ProjectStore store(Instead instead) {
		DirectoryProjectFiles files = files();
		return (ProjectStore) java.lang.reflect.Proxy.newProxyInstance(
				getClass().getClassLoader(), new Class<?>[]{ProjectStore.class},
				(proxy, method, arguments) -> instead.of(method.getName(),
						() -> method.invoke(files, arguments)));
	}

	private static final class Killed extends Error {
	}

	// A store that ends the app at the change after left more of them.
	private ProjectStore dying(int left) {
		int[] changes = {left};
		return store((name, call) -> {
			if ((name.equals("write") || name.equals("delete")) &&
					changes[0]-- <= 0) {
				throw new Killed();
			}
			return call.run();
		});
	}

	// Whatever was written, the way that was cut off is chosen again, the
	// old files are kept, and nothing tells of it afterwards.
	@Test
	public void whatWasCutOffIsFinishedTheSameWay() throws Exception {
		for (boolean keep : new boolean[]{true, false}) {
			for (boolean put : new boolean[]{false, true}) {
				boolean killed = true;
				for (int n = 0; killed; ++n) {
					open(shader(""), GLOW + "// one\n", GLOW + FOG);
					put("Sunset/lib/glow/a.glsl", "float a;\n");
					put("glow/a.glsl", "float b;\n");
					date("Sunset/lib/glow/a.glsl", put ? 1000 : 2_000_000);
					date("Sunset/lib/glow/glow.glsl", put ? 1000 : 2_000_000);
					String old = put ? GLOW + FOG : GLOW + "// one\n";
					LibraryUpdate.Compared compared = compare();
					assertFalse(compared.cut());
					try {
						LibraryUpdate.apply(dying(n), put ? compared.put()
								: compared.take(), keep);
						killed = false;
					} catch (Killed e) {
						compared = compare();
						if (n > 0) {
							String at = "keep " + keep + " put " + put + " " + n;
							assertEquals(at, !compared.same(), compared.cut());
							if (!compared.same()) {
								LibraryUpdate.Side side = put ? compared.put()
										: compared.take();
								assertSame(at, side, compared.later());
								LibraryUpdate.apply(files(), side, keep);
							}
							assertTrue(at, compare().same());
							assertFalse(at, compare().cut());
						}
					}
					if (keep && (n > 0 || !killed)) {
						assertTrue(all().containsValue(old));
						assertTrue(all().containsValue(put ? "float b;\n"
								: "float a;\n"));
					}
				}
			}
		}
	}

	// Half taken back, neither way is the right one.
	@Test
	public void anUndoThatWasCutOffChoosesNone() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("glow/a.glsl", "float b;\n");
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compare().take(), false);
		try {
			applied.takeBack(dying(2));
			fail("not killed");
		} catch (Killed e) {
			assertTrue(compare().cut());
			assertNull(compare().later());
		}
	}

	private void assertTake(String shader, String was, String is,
			String... told) throws Exception {
		open(shader, was, is);
		assertEquals(is, List.of(told), calls(compare().take()));
	}

	@Test
	public void whatIsNotKnownToFitIsNotSaidToFit() throws Exception {
		String unknown = "UNKNOWN %s {Sunset/main.frag=[3]}";
		assertTake("#include <glow/glow.glsl>\n#define G(p) glow(p, 1.0)\n" +
				"void main() { G(vec2(1.0)); }\n", GLOW,
				"float glow(vec2 p) { return 1.0; }\n",
				"CHANGED glow() {Sunset/main.frag=[2]}");
		assertTake(shader("float a = K(2.0);"), "#define K(x) x\n",
				"#define K 1.0\n", "CHANGED K() {Sunset/main.frag=[3]}");
		assertTake(shader("float a = K;"), "#define K 1.0\n",
				"#define K(x) x\n", "CHANGED K {Sunset/main.frag=[3]}");
		assertTake(shader("float a = K(2.0);"), "#define K(x) x\n",
				"#define K(x) vec2(x)\n", String.format(unknown, "K()"));
		assertTake(shader("float a = K;"), "#define K 1.0\n",
				"#define K vec2(1.0)\n", String.format(unknown, "K"));
		for (String is : new String[]{"const float k = 1.0;\n",
				"uniform float k;\n"}) {
			assertTake(shader("k = 2.0;"), "float k = 1.0;\n", is,
					String.format(unknown, "k"));
		}
		assertTake(shader("float a[N];"), "const int N = 4;\n",
				"int N = 4;\n", String.format(unknown, "N"));
		assertTake(shader("float a = t[3];"), "float t[4];\n",
				"float t[2];\n", "CHANGED t {Sunset/main.frag=[3]}");
		assertTake(shader("float a[4]; f(a);"),
				"float f(float a[4]) { return a[0]; }\n",
				"float f(float a[8]) { return a[0]; }\n",
				"CHANGED f() {Sunset/main.frag=[3]}");
		String call = shader("float g = glow(vec2(1.0), 1.0);");
		assertTake(call, GLOW, "#define glow(p, r) (r / length(p))\n",
				String.format(unknown, "glow()"));
		assertTake(call, GLOW, "float mist(vec2 p, float r) { return r; }\n" +
				"#define glow mist\n", String.format(unknown, "glow()"));
		// By name: what it stands for may be another number now.
		assertTake(shader("float a = t[3];"),
				"#define N 4\nfloat t[N];\n", "#define N 2\nfloat t[N];\n",
				String.format(unknown, "t"));
	}

	@Test
	public void whatIsKnownToFitStillFits() throws Exception {
		String fits = "FITS %s {Sunset/main.frag=[3]}";
		assertTake(shader("float a = K;"), "const float K = 1.0;\n",
				"const float K = 2.5;\n", String.format(fits, "K"));
		assertTake(shader("int a = N;"), "const int N = 4;\n",
				"const highp int N = 8;\n", String.format(fits, "N"));
		// A macro beside it is not in the way.
		assertTake("#include <glow/glow.glsl>\n#define PI 3.14\n" +
						"void main() { float a = PI; f(\n\t1.0, mat3(a)); }\n",
				"void f(float a, mat3 m) {}\n",
				"void f(in float b, mat3 n) { b; }\n",
				String.format(fits, "f()"));
		assertTake(shader("float a = f(1.0);"),
				"float f(float x) { return max(min(\n\tx, 1.0),\n\t2.0); }\n",
				"float f(float x) { return x; }\n", String.format(fits, "f()"));
		// Declared first, with its body behind.
		assertTake(shader("float a = f(1.0);"), "float f(float x) { return x; }\n",
				"float f(float x);\nfloat f(float x) { return 1.0; }\n",
				String.format(fits, "f()"));
		// Bodies are left out when shaders are read: with braces in
		// comments, on one line and around a directive.
		assertTake(shader("float a = h(1.0) + g(1.0);"),
				"float h(float x) { // {\n\tif (x > 1.0) {\n\t\treturn 1.0;" +
						"\n\t}\n\treturn x;\n}\n",
				"float h(float x)\n{\n/* } */\n#define TWO 2.0\n" +
						"\treturn TWO;\n}\n" +
						"float g(float x) { return x; }\n",
				"FITS h() {Sunset/main.frag=[3]}");
	}

	@Test
	public void aNewNameThatIsOnesOwnIsTold() throws Exception {
		String mine = "#include <glow/glow.glsl>\n" +
				"float mine(float x) { return x; }\nvoid main() { mine(1.0); }\n";
		String twice = "TWICE mine() glow.glsl {Sunset/main.frag=[2]}";
		assertTake(mine, GLOW, GLOW + "float mine(float y) { return y; }\n",
				twice);
		assertTake(mine, GLOW, GLOW + "#define mine(x) 2.0\n", twice);
		assertTake("#include <glow/glow.glsl>\nconst float PI = 3.0;\n" +
				"void main() { float a = PI; }\n", GLOW,
				"#define PI 3.14\n" + GLOW,
				"TWICE PI glow.glsl {Sunset/main.frag=[2]}");
		// Another form, a name in a function, and one asked for first.
		assertTake(mine, GLOW, GLOW + "float mine(vec2 y) { return y.x; }\n");
		assertTake("#include <glow/glow.glsl>\n" +
				"void main() { float mine = 1.0; }\n", GLOW,
				GLOW + "float mine;\n");
		assertTake("#include <glow/glow.glsl>\n#ifndef PI\n" +
				"#define PI 3.0\n#endif\nvoid main() { float a = PI; }\n",
				GLOW, "#define PI 3.14\n" + GLOW);
	}

	// No shader includes them, so nothing says what their names mean.
	@Test
	public void aFileNobodyIncludesCouldNotBeChecked() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("Sunset/helper.glsl", "float h() { return glow(vec2(1.0), 1.0); }\n");
		put("Sunset/other.glsl", "// glow\nfloat other;\n");
		put("helper.glsl", "float h() { return glow(vec2(1.0), 1.0); }\n");
		put("far.glsl", "#include \"Sunset/lib/glow/glow.glsl\"\n");
		put("Sunset/used.glsl", "float u() { return glow(vec2(1.0), 1.0); }\n");
		put("Sunset/main.frag", "#include <glow/glow.glsl>\n" +
				"#include \"used.glsl\"\nvoid main() { u(); }\n");
		LibraryUpdate.Side take = compare().take();
		assertEquals(List.of("Sunset/helper.glsl", "far.glsl"),
				take.calls().unread());
		assertEquals(List.of("FITS glow() {Sunset/used.glsl=[1]}"),
				calls(take));
	}

	// A licence is prose: it declares nothing, and nothing calls from it.
	@Test
	public void aLicenceIsNoCodeToBeChecked() throws Exception {
		String licence = "Permission is hereby granted, free of charge;\n" +
				"float warranty;\nthe software and glow;\n";
		open(shader("glow(p, 1.0)"), GLOW, GLOW + FOG);
		put("Sunset/lib/glow/LICENSE", licence);
		put("glow/LICENSE", licence);
		put("Sunset/lib/mist/LICENSE", licence);
		put("Sunset/helper.glsl", "float warranty() { return 1.0; }\n");
		put("Sunset/lib/mist/mist.vert", "void m() { glow(vec2(1.0), 1.0); }\n");
		put("Sunset/old", "#include <glow/glow.glsl>\n");
		assertEquals(List.of("Sunset/lib/mist/mist.vert", "Sunset/old"),
				compare().take().calls().unread());
	}

	@Test
	public void aLicenceThatCannotBeReadIsNoCodeEither() throws Exception {
		open(shader("glow(p, 1.0)"), GLOW, GLOW + FOG);
		byte[] latin = "Copyright \u00a9 J\u00fcrgen\n".getBytes(
				StandardCharsets.ISO_8859_1);
		Files.write(new File(root, "Sunset/lib/glow/LICENSE").toPath(), latin);
		Files.write(new File(root, "Sunset/mine.glsl").toPath(), latin);
		Files.write(new File(root, "Sunset/words").toPath(), latin);
		put("Sunset/main.frag", shader("glow(p, 1.0)") +
				"#include \"words\"\n");
		put("Sunset/lib/mist/LICENSE", "words of a licence\n".repeat(200000));
		assertEquals(List.of("Sunset/mine.glsl", "Sunset/words"),
				compare().take().calls().unread());
	}

	// Where the storage takes both names for one folder, too.
	@Test
	public void aFolderInOtherCaseIsReplaced() throws Exception {
		open(shader(""), GLOW, GLOW);
		put("Sunset/lib/glow/Noise/a.glsl", "float n;\n");
		put("Sunset/lib/glow/Noise/gone.glsl", "float gone;\n");
		put("glow/noise/a.glsl", "float n;\n");
		Map<String, String> before = all();
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compare().take(), false);
		assertTrue(compare().same());
		assertTrue(all().containsKey("Sunset/lib/glow/noise/a.glsl"));
		assertNull(applied.takeBack(files()));
		assertEquals(before, all());
	}

	@Test
	public void whatCannotBePutBackIsNotSaidToBeAsItWas() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("glow/a.glsl", "float b;\n");
		LibraryUpdate.Side take = compare().take();
		int[] changes = {2};
		ProjectStore full = store((name, call) ->
				(name.equals("write") || name.equals("delete")) &&
						changes[0]-- <= 0
						? new ProjectStore.Refused(ProjectStore.Refusal.FAILED,
								"full") : call.run());
		try {
			LibraryUpdate.apply(full, take, false);
			fail("done");
		} catch (LibraryUpdate.Half e) {
			assertTrue(e.getMessage(), e.getMessage().contains("full"));
		}
		assertTrue(compare().cut());
	}

	@Test
	public void withoutMemoryAllIsPutBack() throws Exception {
		open(shader(""), GLOW, GLOW + FOG);
		put("glow/a.glsl", "float b;\n");
		Map<String, String> before = all();
		LibraryUpdate.Side take = compare().take();
		int[] writes = {2};
		try {
			LibraryUpdate.apply(store((name, call) -> {
				if (name.equals("write") && writes[0]-- == 0) {
					throw new OutOfMemoryError();
				}
				return call.run();
			}), take, false);
			fail("done");
		} catch (LibraryAdding.Refused e) {
			assertTrue(e.getMessage(), e.getMessage().contains(
					ProjectFiles.NO_MEMORY.english()));
		}
		assertEquals(before, all());
	}

	// Nothing more is read, and nothing told, once it is not wanted.
	@Test
	public void lookingEndsBetweenTwoShaders() throws Exception {
		open(shader("glow(vec2(1.0), 1.0);"), GLOW, GLOW + FOG);
		put("Sunset/two.frag", shader("glow(vec2(1.0), 1.0);"));
		int[] asked = {0};
		assertNull(compare(null, () -> ++asked[0] < 2));
		assertEquals(2, asked[0]);
	}

	// The copy was being replaced, old files kept, when the app ended.
	private void cutOff(int changes) throws Exception {
		open(shader(""), "float mine1;\n", "float lib1;\n");
		put("Sunset/lib/glow/b.glsl", "float mine2;\n");
		put("glow/b.glsl", "float lib2;\n");
		try {
			LibraryUpdate.apply(dying(changes), compare().take(), true);
			fail("not killed");
		} catch (Killed e) {
			assertTrue(compare().cut());
		}
	}

	private boolean isKept(String text) throws IOException {
		return all().containsValue(text);
	}

	@Test
	public void whatIsWrittenAfterACutIsKeptToo() throws Exception {
		String work = "float work;\n";
		for (int n = 1; n < 5; ++n) {
			cutOff(n);
			put("Sunset/lib/glow/glow.glsl", work);
			LibraryUpdate.apply(files(), compare().take(), true);
			assertTrue("after " + n, isKept(work));
			assertTrue(isKept("float mine1;\n") || n < 4);
			assertTrue(isKept("float mine2;\n"));
		}
	}

	@Test
	public void aCutChoosesOnlyTheUpdateItCutOff() throws Exception {
		// Deleted and added again, it is another copy.
		cutOff(4);
		files().delete(COPY);
		put("Sunset/lib/glow/glow.glsl", "float work;\n");
		assertFalse(compare().cut());
		// The other way was chosen, so both were the same since.
		cutOff(4);
		LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
				compare().put(), true);
		put("Sunset/lib/glow/glow.glsl", "float work;\n");
		assertFalse(compare().cut());
		// Undone, the copy is a mix again.
		put("Sunset/lib/glow/glow.glsl", all().get("glow/glow.glsl"));
		assertNull(applied.takeBack(files()));
		assertTrue(compare().cut());
		assertSame(LibraryUpdate.State.CHANGES,
				compare().take().files().values().iterator().next());
		// With another library it says nothing of which is the right one.
		put("light/glow.glsl", "float light;\n");
		LibraryUpdate.Compared other = compare(ProjectPath.of("light"));
		assertTrue(other.cut());
		assertNull(other.later());
	}

	@Test
	public void aFolderThatIsRenamedOrMovedIsStillKnownAsCutOff()
			throws Exception {
		cutOff(4);
		ProjectPath away = ProjectPath.of("Sunset/lib/glare");
		files().rename(COPY, away);
		put("Sunset/lib/glow/glow.glsl", "float work;\n");
		assertFalse(compare().cut());
		files().delete(COPY);
		files().rename(away, COPY);
		LibraryUpdate.Compared compared = compare();
		assertTrue(compared.cut());
		assertSame(compared.take(), compared.later());
	}

	// Each change of an Undo in turn fails, once: asked again, all is back.
	@Test
	public void anUndoThatFailedCanBeAskedAgain() throws Exception {
		for (String what : new String[]{"read", "write", "delete"}) {
			boolean failed = true;
			for (int n = 0; failed; ++n) {
				open(shader(""), GLOW, GLOW + FOG);
				put("Sunset/lib/glow/old.glsl", "float mine;\n");
				put("glow/new.glsl", "float b;\n");
				Map<String, String> before = all();
				LibraryUpdate.Applied applied = LibraryUpdate.apply(files(),
						compare().take(), true);
				int[] left = {n};
				Said problem = applied.takeBack(store((name, call) ->
						!name.equals(what) || left[0]-- != 0 ? call.run()
								: what.equals("read")
								? new ProjectFiles.Failed("I/O error")
								: new ProjectStore.Refused(
										ProjectStore.Refusal.FAILED, "I/O error")));
				failed = left[0] < 0;
				if (problem != null) {
					assertNull(what + " " + n, applied.takeBack(files()));
				}
				// A folder that could not be deleted is empty.
				Map<String, String> after = all();
				after.keySet().removeIf(path -> path.endsWith("/"));
				before.keySet().removeIf(path -> path.endsWith("/"));
				assertEquals(what + " " + n, before, after);
				assertTrue("ends", n < 40);
			}
		}
	}

	// The storage takes both names for one folder, and a kill or a write
	// that fails may leave one without a file.
	@Test
	public void anEmptyFolderInOtherCaseIsNotInTheWay() throws Exception {
		boolean ended = true;
		for (int n = 0; ended; ++n) {
			FakeDocuments documents = new FakeDocuments() {
				@Override
				public void delete(String id) throws IOException {
					if (changes-- == 0) {
						throw new Killed();
					}
					super.delete(id);
				}

				@Override
				public void write(String id, byte[] bytes) throws IOException {
					if (changes-- == 0) {
						throw new IOException("full");
					}
					super.write(id, bytes);
				}
			};
			documents.foldsCase = true;
			documents.put("Sunset/shader-project.json", MANIFEST);
			documents.put("Sunset/lib/glow/glow.glsl", GLOW);
			documents.put("Sunset/lib/glow/n/O/a.glsl", "float n;\n");
			documents.put("glow/glow.glsl", GLOW);
			documents.put("glow/N/o/a.glsl", "float n;\n");
			changes = n;
			SafProjectFiles store = new SafProjectFiles(documents,
					documents.root.id, true);
			try {
				LibraryUpdate.apply(store, compareIn(store).take(), false);
				ended = false;
			} catch (Killed | LibraryAdding.Refused e) {
				changes = -1;
				LibraryUpdate.apply(store, compareIn(store).take(), false);
			}
			assertTrue("after " + n, compareIn(store).same());
		}
	}

	private int changes;

	private static LibraryUpdate.Compared compareIn(ProjectStore store)
			throws Exception {
		return LibraryUpdate.compare(store, new OpenProject.FolderTexts(
				Map.of(), Map.of(), List.of(), null, store), COPY, null, NOW, "%s old");
	}

	// Of each, the first text of the library is replaced by the second.
	@Test
	public void onlyThePlainCaseIsSaidToFit() throws Exception {
		String g = shader("float g = glow(vec2(1.0), 1.0);");
		String two = "float glow2(vec2 p, float r) { return r; }\n";
		String ray = "struct Ray { vec3 at; };\n";
		String longer = "struct Ray { vec3 at; float t; };\n";
		String head = "#include <glow/glow.glsl>\n";
		String es3 = "#version 300 es\n";
		String[][] unsure = {
				{head + "#define G \\\n\tglow(vec2(1.0), 1.0)\n" +
						"void main() { G; }\n", GLOW, GLOW + "// newer\n"},
				{head + "#define M(a) a\nvoid main() { M({ ; glow(vec2(1.0), " +
						"1.0); }) }\n", GLOW, GLOW + "// newer\n"},
				{g, two + "#define glow glow2\n", "float glow2(vec2 p) " +
						"{ return 1.0; }\n#define glow glow2\n"},
				{g, two + "#define glow glow2\n", "#define glow glow2\n"},
				{shader("float a = TINT;"),
						"float tint() { return 1.0; }\n#define TINT tint()\n",
						"vec3 tint() { return vec3(1.0); }\n" +
								"#define TINT tint()\n"},
				{shader("float a = SOFT(vec2(1.0));"),
						"float s(vec2 p) { return 1.0; }\n#define SOFT(p) s(p)\n",
						"float s(vec3 p) { return 1.0; }\n#define SOFT(p) s(p)\n"},
				{head + "#define R Ray\nvoid main() { R r = R(vec3(0.0)); }\n",
						ray, longer},
				{head + "#define MAKE(T) T(vec3(0.0))\n" +
						"void main() { MAKE(Ray); }\n", ray, longer},
				{shader("Ray r = Ray", "(vec3(0.0));"), ray, longer},
				{head + "#define APPLY(f) f(vec2(1.0), 1.0)\n" +
						"void main() { float a = APPLY(", "glow); }\n", GLOW,
						GLOW + "// newer\n"},
				{g, GLOW, "float glow(vec2 p, float r);\n"},
				{shader("float a[N]; a[3] = 1.0;"), "#define N 4\n",
						"#define N 2\n"},
				{shader("float a[N]; a[3] = 1.0;"), "const int N = 4;\n",
						"const int N = 2;\n"},
				{shader("const int M = N; float a[M];"), "const int N = 4;\n",
						"const int N = 0;\n"},
				{es3 + shader("S s = S(float[4](1.,1.,1.,1.));"),
						"const int N = 4;\nstruct S { float a[N]; };\n",
						"const int N = 2;\nstruct S { float a[N]; };\n"},
				{es3 + shader("t[0] = 1.0;"), "float[4] t;\n",
						"const float[4] t = float[4](1.,1.,1.,1.);\n"},
				{shader("float a = 1.0; glow(vec2(1.0), a);"),
						"float glow(vec2 p, out float r) { return r = 1.0; }\n",
						"float glow(vec2 p, inout float r) { return r; }\n"},
				{shader("vec3 a = m().at;"),
						"struct Q { vec3 at; };\nQ m() { return Q(vec3(1.)); }\n",
						"struct Q { vec2 at; };\nQ m() { return Q(vec2(1.)); }\n"},
				{shader("float a = f(1.0);"),
						"#define REAL float\nREAL f(REAL x) { return x; }\n",
						"#define REAL vec2\nREAL f(REAL x) { return x; }\n"},
		};
		for (String[] one : unsure) {
			boolean lines = one.length == 4;
			String shader = lines ? one[0] + "\n" + one[1] : one[0];
			open(shader, one[one.length - 2], one[one.length - 1]);
			List<String> calls = calls(compare().take());
			String at = shader + one[one.length - 1] + calls;
			assertFalse(at, calls.isEmpty());
			for (String call : calls) {
				assertFalse(at, call.startsWith("FITS"));
			}
		}
	}

	// Of files that stay as they are nothing is told.
	@Test
	public void aShaderThatReadsNoFileThatChangesIsNotToldOf()
			throws Exception {
		open(shader("float a = K;"), "#define K 1.0\n", "#define K 1.0\n");
		put("glow/new.glsl", FOG);
		assertEquals(List.of(), calls(compare().take()));
	}
}
