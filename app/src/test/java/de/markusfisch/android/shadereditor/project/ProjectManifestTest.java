package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProjectManifestTest {
	@Test
	public void theMainShaderIsTheEntryElseMainFrag() {
		ProjectPath wide = ProjectPath.of("Pond/src/wide.frag");
		ProjectPath main = ProjectPath.of("Pond/main.frag");
		assertEquals(wide, ProjectManifest.mainShader("Pond", wide,
				at -> true));
		assertEquals(main, ProjectManifest.mainShader("Pond", wide,
				main::equals));
		assertEquals(main, ProjectManifest.mainShader("Pond", null,
				main::equals));
		assertNull(ProjectManifest.mainShader("Pond", wide, at -> false));
	}

	@Test
	public void absentManifestIsVersionOneWithMainEntry() {
		assertEquals(1, ProjectManifest.DEFAULT.projectVersion());
		assertEquals("main.frag", ProjectManifest.DEFAULT.entry().toString());
		assertEquals("shader-project.json", ProjectManifest.FILE.toString());
	}

	@Test
	public void emptyObjectUsesDefaults() {
		assertEquals(ProjectManifest.DEFAULT, parse("{}"));
		assertEquals(ProjectManifest.DEFAULT, parse(" \n{ \r\n}\t"));
	}

	@Test
	public void fullManifest() {
		ProjectManifest manifest = parse(
				"{\n  \"projectVersion\": 1,\n  \"entry\": \"passes/run.glsl\"\n}\n");
		assertEquals(1, manifest.projectVersion());
		assertEquals("passes/run.glsl", manifest.entry().toString());
	}

	@Test
	public void partialManifestOverridesOnlyGivenField() {
		assertEquals(ProjectManifest.DEFAULT, parse("{\"projectVersion\":1}"));
		assertEquals("demo.glsl", parse("{\"entry\":\"demo.glsl\"}").entry().toString());
	}

	@Test
	public void entryIsNormalized() {
		assertEquals("a/caf\u00e9.glsl",
				parse("{\"entry\":\"./a/cafe\\u0301.glsl\"}").entry().toString());
	}

	@Test
	public void acceptsLeadingBom() {
		assertEquals("x.glsl", parse("\uFEFF{\"entry\":\"x.glsl\"}").entry().toString());
	}

	@Test
	public void rejectsNonObject() {
		assertError("", "The manifest must be a JSON object", 1);
		assertError("[]", "The manifest must be a JSON object", 1);
		assertError("\"main.frag\"", "The manifest must be a JSON object", 1);
	}

	@Test
	public void rejectsMalformedJson() {
		assertError("{\"entry\":\"a.glsl\"",
				"The file ends too early; add what is missing", 1);
		assertError("{\"entry\":\"a.glsl\" 1}", "Expected ',' or '}'", 1);
		assertError("{\"entry\" \"a.glsl\"}", "Expected ':' after key", 1);
		assertError("{\"entry\":\"a.glsl\",}", "Expected a string in double quotes", 1);
		assertError("{} {}", "Unexpected text after the JSON object", 1);
		assertError("{\"entry\":\"a\nb\"}", "Control character in string; remove it or close the quote", 1);
		assertError("{\"entry\":\"a\\x\"}", "Invalid escape sequence in string; write \\\\ for a backslash", 1);
		assertError("{\"entry\":\"a.glsl", "Unterminated string", 1);
		assertError("{'entry':1}", "Expected a string in double quotes", 1);
	}

	@Test
	public void rejectsNestedValues() {
		assertError("{\"entry\":[\"a.glsl\"]}", "Values must be strings or numbers", 1);
		assertError("{\"entry\":{}}", "Values must be strings or numbers", 1);
	}

	@Test
	public void readsLibraries() {
		ProjectManifest manifest = parse("{\"entry\": \"a.frag\", " +
				"\"libraries\": {\"noise\": \"anna/noise@3\", " +
				"\"glow\": \"../glow\", \"far\": \"../../x y/glow\"}}");
		assertEquals("a.frag", manifest.entry().toString());
		assertEquals("{noise=anna/noise@3, glow=../glow, far=../../x y/glow}",
				manifest.libraries().toString());
		assertEquals("{}", parse("{\"libraries\": {}}").libraries().toString());
		assertEquals("{}", parse("{}").libraries().toString());
	}

	@Test
	public void warnsOfAnUnknownValueOnItsLineAndKeepsTheRest() {
		String problem = "Library \"noise\": name it author/name@version or " +
				"by a path that begins with ../";
		for (String value : new String[]{"\"anna/noise\"", "\"anna/noise@\"",
				"\"anna/noise@0\"", "\"anna/noise@03\"", "\"anna/noise@1.5\"",
				"\"noise@3\"", "\"a/b/c@1\"", "\"/noise@1\"", "\"anna/@1\"",
				"\"an na/noise@1\"", "\"glow\"", "\"./glow\"", "\"/glow\"",
				"\"../\"", "\"\"", "3", "true", "null", "{}",
				"{\"id\": [1, {}]}", "[]", "[\"anna/noise@3\"]"}) {
			assertWarning("{\"libraries\": {\n\"noise\":\n" + value +
					",\n\"glow\": \"../glow\"}}", problem, 3);
		}
	}

	@Test
	public void warnsOfAKeyThatIsNoFolderOfLib() {
		for (String key : new String[]{"", "a/b", ".x", "..", "a>b", "a/",
				".git"}) {
			assertWarning("{\"libraries\": {\n\"" + key + "\": \"../x\",\n" +
					"\"glow\": \"../glow\"}}",
					"\"" + key + "\" is not the name of a folder in lib/; use a plain folder name, not hidden", 2);
		}
	}

	@Test
	public void warnsOfKeysEqualButForCaseOrForm() {
		assertWarning("{\"libraries\": {\"glow\": \"../glow\",\n" +
				"\"Glow\": \"../y\"}}", "Duplicate library \"Glow\"; delete one of the two entries", 2);
		assertEquals("Duplicate library \"cafe\u0301\"; delete one of the two entries", parse(
				"{\"libraries\": {\"caf\u00e9\": \"../x\",\n" +
						"\"cafe\u0301\": \"../y\"}}").problem().message());
		// The same key twice is no JSON object, as anywhere.
		assertError("{\"libraries\": {\"a\": \"../x\",\n\"a\": \"../y\"}}",
				"Duplicate key \"a\"; delete one of the two", 2);
	}

	@Test
	public void rejectsWhatIsNoJson() {
		assertError("{\n\"libraries\": \"../glow\"}",
				"\"libraries\" must be an object, found \"../glow\"; write \"name\": \"source\" pairs between { and }", 2);
		assertError("{\"libraries\": [}", "Values must be strings or numbers", 1);
		assertError("{\"libraries\": {\"a\": " + "[".repeat(100000),
				"It is nested too deeply; remove some brackets", 1);
	}

	@Test
	public void renamingAKeyLeavesAllElse() {
		String text = "{\n  \"libraries\": {\n    \"noise\":  {},\n" +
				"    \"glow\":  \"x:y\"\n  }\n}\n";
		assertEquals(text.replace("\"noise\"", "\"shine\""), apply(text,
				ProjectManifest.rename(text, "noise", "shine")));
		assertNull(ProjectManifest.rename(text, "sdf", "shine"));
		assertNull(ProjectManifest.rename(text, "noise", "Glow"));
		assertNull(ProjectManifest.rename(text, "noise", "a>b"));
		assertNull(ProjectManifest.rename("{", "noise", "shine"));
	}

	// Where the entry is renamed beside a manifest.
	@Test
	public void namingAnotherEntryLeavesAllElse() {
		assertEquals("{\"entry\": \"a.frag\", \"libraries\": {}}", apply(
				"{\"libraries\": {}}", ProjectManifest.retarget(
						"{\"libraries\": {}}", "main.frag", "a.frag")));
		String lines = "{\n\t\"libraries\": {}\n}\n";
		assertEquals("{\n\t\"entry\": \"a.frag\",\n\t\"libraries\": {}\n}\n",
				apply(lines, ProjectManifest.retarget(lines, "main.frag",
						"a.frag")));
		String named = "{\"libraries\": {}, \"entry\" : \"a.frag\"}";
		assertEquals(named.replace("a.frag", "b.frag"), apply(named,
				ProjectManifest.retarget(named, "a.frag", "b.frag")));
		assertNull(ProjectManifest.retarget(named, "main.frag", "b.frag"));
		assertEquals("{\"entry\": \"b.frag\"}", apply("{}",
				ProjectManifest.retarget("{}", "main.frag", "b.frag")));
		assertNull(ProjectManifest.retarget("{", "main.frag", "b.frag"));
	}

	private static String apply(String text, ProjectManifest.Edit edit) {
		return text.substring(0, edit.start()) + edit.text() +
				text.substring(edit.end());
	}

	private static void assertWarning(String text, String message, int line) {
		ProjectManifest manifest = parse(text);
		assertEquals(text, message, manifest.problem().message());
		assertEquals(line, manifest.problem().line());
		assertEquals(ProjectDiagnostic.Severity.WARNING,
				manifest.problem().severity());
		assertEquals("../glow", manifest.libraries().get("glow"));
	}

	@Test
	public void rejectsDuplicateKeys() {
		assertError("{\"entry\":\"a.glsl\",\n\"entry\":\"b.glsl\"}",
				"Duplicate key \"entry\"; delete one of the two", 2);
	}

	@Test
	public void rejectsUnknownKeys() {
		assertError("{\n\"name\":\"x\"}", "Unknown key \"name\"", 2);
		assertError("{\"Entry\":\"a.glsl\"}", "Unknown key \"Entry\"", 1);
	}

	@Test
	public void rejectsUnsupportedVersion() {
		assertError("{\"projectVersion\":2}",
				"Unsupported projectVersion 2, this app reads version 1; update the app; if no newer app wrote this, write 1", 1);
		assertError("{\"projectVersion\":1.0}",
				"Unsupported projectVersion 1.0, this app reads version 1; update the app; if no newer app wrote this, write 1", 1);
		assertError("{\"projectVersion\":\"1\"}",
				"Unsupported projectVersion \"1\", this app reads version 1; update the app; if no newer app wrote this, write 1", 1);
		assertError("{\"projectVersion\":null}",
				"Unsupported projectVersion null, this app reads version 1; update the app; if no newer app wrote this, write 1", 1);
	}

	@Test
	public void rejectsNonStringEntry() {
		assertError("{\"entry\":1}", "\"entry\" must be a string, found 1", 1);
		assertError("{\"entry\":true}", "\"entry\" must be a string, found true", 1);
	}

	@Test
	public void rejectsEntryOutsideRoot() {
		assertError("{\n\n\"entry\":\"../main.frag\"}",
				"Invalid entry: Path leaves the project folder: ../main.frag", 3);
		assertError("{\"entry\":\"/main.frag\"}",
				"Invalid entry: Path is absolute: /main.frag", 1);
		assertError("{\"entry\":\"a\\\\b.glsl\"}",
				"Invalid entry: Path contains a backslash, use / instead: a\\b.glsl", 1);
	}

	@Test
	public void entryMayHaveAnyName() {
		for (String name : new String[]{"noise.png", "main", "a/b.frag"}) {
			ProjectParseResult<ProjectManifest> manifest =
					ProjectManifest.parse("{\"entry\":\"" + name + "\"}");
			assertTrue(name, manifest.isSuccess());
			assertEquals(name, manifest.value().entry().toString());
		}
		assertEquals("main.frag", ProjectManifest.parse("{}").value()
				.entry().toString());
	}

	@Test
	public void diagnosticNamesManifestFile() {
		ProjectDiagnostic diagnostic = ProjectManifest.parse("{\"x\":1}").diagnostic();
		assertEquals(ProjectDiagnostic.Severity.ERROR, diagnostic.severity());
		assertEquals(ProjectManifest.FILE, diagnostic.file());
	}

	private static ProjectManifest parse(String text) {
		ProjectParseResult<ProjectManifest> result = ProjectManifest.parse(text);
		assertTrue(String.valueOf(result.diagnostic()), result.isSuccess());
		return result.value();
	}

	private static void assertError(String text, String message, int line) {
		ProjectParseResult<ProjectManifest> result = ProjectManifest.parse(text);
		assertFalse(text, result.isSuccess());
		assertEquals(message, result.diagnostic().message());
		assertEquals(line, result.diagnostic().line());
	}

	// What one meets while typing a manifest has words in every language
	// (SaidWordsTest), not only the English of this parser.
	@Test
	public void whatOneMeetsWhileTypingAManifestHasAKind() {
		for (String manifest : new String[]{
				"{\"entry\" \"a.frag\"}",
				"{\"entry\": \"a.frag\" \"libraries\": {}}",
				"{entry: 1}",
				"{\"entry\": \"a.frag",
				"[]",
				"{\"entry\": true}",
				"{} }",
				"{\"entri\": \"a.frag\"}",
				"{\"entry\": 1}",
				"{\"libraries\": {\"noise\": \"noise\"}}"}) {
			ProjectParseResult<ProjectManifest> read =
					ProjectManifest.parse(manifest);
			ProjectDiagnostic problem = read.isSuccess()
					? read.value().problem()
					: read.diagnostic();
			assertNotNull(manifest, problem);
			assertNotNull(manifest + ": " + problem.message(), problem.said());
		}
	}
}
