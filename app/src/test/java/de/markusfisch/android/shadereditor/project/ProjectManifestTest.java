package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProjectManifestTest {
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
		assertError("{\"entry\":\"a.glsl\"", "Expected ',' or '}'", 1);
		assertError("{\"entry\" \"a.glsl\"}", "Expected ':' after key", 1);
		assertError("{\"entry\":\"a.glsl\",}", "Expected a string in double quotes", 1);
		assertError("{} {}", "Unexpected text after the JSON object", 1);
		assertError("{\"entry\":\"a\nb\"}", "Control character in string", 1);
		assertError("{\"entry\":\"a\\x\"}", "Invalid escape sequence in string", 1);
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
	public void rejectsBadLibraryValuesWithTheirLine() {
		String problem = "Library \"noise\": name it author/name@version or " +
				"by a path that begins with ../";
		for (String value : new String[]{"anna/noise", "anna/noise@",
				"anna/noise@0", "anna/noise@03", "anna/noise@1.5",
				"noise@3", "a/b/c@1", "/noise@1", "anna/@1", "an na/noise@1",
				"glow", "./glow", "/glow", "../", "..", "", "..\\\\glow"}) {
			assertError("{\"libraries\": {\n\"noise\":\n\"" + value + "\"}}",
					problem, 3);
		}
		assertError("{\"libraries\": {\n\"noise\": 3}}", problem, 2);
		assertError("{\n\"libraries\": \"../glow\"}",
				"\"libraries\" must be an object, found \"../glow\"", 2);
		assertError("{\"libraries\": {\"a\": {}}}",
				"Values must be strings or numbers", 1);
		assertError("{\"libraries\": [}", "Values must be strings or numbers", 1);
	}

	@Test
	public void rejectsKeysThatAreNoFolderOfLib() {
		for (String key : new String[]{"", "a/b", ".x", "..", "a>b", "a/",
				".git"}) {
			assertError("{\"libraries\": {\n\"" + key + "\": \"../x\"}}",
					"\"" + key + "\" is not the name of a folder in lib/", 2);
		}
	}

	@Test
	public void rejectsKeysEqualButForCaseOrForm() {
		assertError("{\"libraries\": {\"noise\": \"../x\",\n" +
				"\"Noise\": \"../y\"}}", "Duplicate library \"Noise\"", 2);
		assertError("{\"libraries\": {\"caf\u00e9\": \"../x\",\n" +
				"\"cafe\u0301\": \"../y\"}}",
				"Duplicate library \"cafe\u0301\"", 2);
		assertError("{\"libraries\": {\"a\": \"../x\",\n\"a\": \"../y\"}}",
				"Duplicate key \"a\"", 2);
	}

	private static final String TWO = "{\n  \"entry\" :\"a.frag\",\n" +
			"  \"libraries\": {\n    \"noise\":  \"anna/noise@3\",\n" +
			"    \"glow\":  \"../glow\"\n  },\n  \"projectVersion\": 1\n}\n";

	@Test
	public void writingChangesOneEntryAndNothingElse() {
		assertEquals(TWO.replace("@3", "@4"),
				edit(TWO, "noise", "noise", "anna/noise@4"));
		assertEquals(TWO.replace("\"glow\":", "\"shine\":"),
				edit(TWO, "glow", "shine", null));
		assertEquals("{\"libraries\": {\"cafe\": \"../x\"}}",
				edit("{\"libraries\": {\"caf\u00e9\": \"../x\"}}",
						"cafe\u0301", "cafe", null));
	}

	@Test
	public void writingAddsAnEntryAsTheOthersStand() {
		assertEquals(TWO.replace("\"../glow\"\n",
						"\"../glow\",\n    \"sdf\":  \"anna/sdf@1\"\n"),
				edit(TWO, "sdf", "sdf", "anna/sdf@1"));
		assertEquals("{\"libraries\": {\"a\": \"../a\"}}",
				edit("{\"libraries\": {}}", "a", "a", "../a"));
		assertEquals("{\n\t\"entry\": \"b.frag\",\n" +
						"\t\"libraries\": {\"a\": \"../a\"}\n}\n",
				edit("{\n\t\"entry\": \"b.frag\"\n}\n", "a", "a", "../a"));
		assertEquals("{\"libraries\": {\"a\": \"../a\"}}\n",
				edit("{}\n", "a", "a", "../a"));
		// Where there is only a main.frag.
		assertEquals("{\n\t\"libraries\": {\n\t\t\"a\": \"../a\"\n\t}\n}\n",
				edit(null, "a", "a", "../a"));
	}

	@Test
	public void writingDropsAnEntry() {
		assertEquals(TWO.replace("\n    \"noise\":  \"anna/noise@3\",", ""),
				edit(TWO, "noise", null, null));
		assertEquals(TWO.replace(",\n    \"glow\":  \"../glow\"", ""),
				edit(TWO, "glow", null, null));
		assertEquals("{\"libraries\": {}}",
				edit("{\"libraries\": {\n\"a\": \"../a\"\n}}", "a", null, null));
	}

	@Test
	public void writingLeavesWhatItCannotDoAlone() {
		// Not a manifest, nothing to change, or no manifest after it.
		assertNull(edit("{\"libraries\": 1}", "a", "a", "../a"));
		assertNull(edit("{", "a", "a", "../a"));
		assertNull(edit(TWO, "sdf", null, null));
		assertNull(edit(TWO, "sdf", "other", null));
		assertNull(edit(null, "a", null, null));
		assertNull(edit(TWO, "glow", "Noise", null));
		assertNull(edit(TWO, "glow", "a\"b", null));
		assertNull(edit(TWO, "sdf", "sdf", "sdf"));
	}

	private static String edit(String text, String key, String newKey,
			String value) {
		ProjectManifest.Edit edit = ProjectManifest.edit(text, key, newKey,
				value);
		return edit == null ? null
				: text == null ? edit.text()
				: text.substring(0, edit.start()) + edit.text() +
						text.substring(edit.end());
	}

	@Test
	public void rejectsDuplicateKeys() {
		assertError("{\"entry\":\"a.glsl\",\n\"entry\":\"b.glsl\"}",
				"Duplicate key \"entry\"", 2);
	}

	@Test
	public void rejectsUnknownKeys() {
		assertError("{\n\"name\":\"x\"}", "Unknown key \"name\"", 2);
		assertError("{\"Entry\":\"a.glsl\"}", "Unknown key \"Entry\"", 1);
	}

	@Test
	public void rejectsUnsupportedVersion() {
		assertError("{\"projectVersion\":2}",
				"Unsupported projectVersion 2, this app reads version 1", 1);
		assertError("{\"projectVersion\":1.0}",
				"Unsupported projectVersion 1.0, this app reads version 1", 1);
		assertError("{\"projectVersion\":\"1\"}",
				"Unsupported projectVersion \"1\", this app reads version 1", 1);
		assertError("{\"projectVersion\":null}",
				"Unsupported projectVersion null, this app reads version 1", 1);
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
}
