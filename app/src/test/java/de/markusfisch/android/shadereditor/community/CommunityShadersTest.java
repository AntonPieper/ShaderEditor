package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Zips;

// A shader fetched is one answer of its own: the ZIP, the file its entry
// names, and a copy that says who made it, its licence and where it is
// from, in the words of the list and never more.
public class CommunityShadersTest {
	private static final String SITE = "https://a.test/";

	@Test
	public void aCopySaysWhatTheListSaysOnly() {
		assertEquals("Low tide\nby mira\nLicence: MIT, as the list says\n" +
						"From https://a.test/ as mira/Tide\n",
				CommunityShaders.about("Low tide", "mira/Tide", "MIT", SITE));
		assertEquals("Low tide\nby mira\nLicence: none the list knows by " +
						"name, as the list says\nFrom https://a.test/ as mira/Tide\n",
				CommunityShaders.about("Low tide", "mira/Tide", "other", SITE));
		assertEquals("Low tide\nby mira\nFrom https://a.test/ as mira/Tide\n",
				CommunityShaders.about("Low tide", "mira/Tide", "", SITE));
	}

	@Test
	public void whatACopySaysIsReadAgain() {
		for (String licence : List.of("MIT", "other", "")) {
			assertEquals(new CommunityShaders.Origin("Low tide", "mira",
					licence, "mira/Tide"), CommunityShaders.origin(
					CommunityShaders.about("Low tide", "mira/Tide", licence,
							SITE)));
		}
		// By another editor, with a line added and its ends changed.
		assertEquals("mira", CommunityShaders.origin(
				"Low tide\r\nby mira\r\nFrom https://a.test/ as mira/Tide" +
						"\r\nmine is blue\r\n").author());
	}

	@Test
	public void whatSaysNothingOfThatKindIsNoOrigin() {
		for (String text : List.of("", "My own notes\nby hand\n",
				"\nby mira\nFrom https://a.test/ as mira/Tide\n",
				"Low tide\nFrom https://a.test/ as mira/Tide\n",
				"Low tide\nby mira\nFrom https://a.test/ as Tide\n",
				"\u202e\nby \u0007\nFrom https://a.test/ as mira/Tide\n",
				"x".repeat(5 << 20))) {
			assertNull(CommunityShaders.origin(text));
		}
		assertNull(CommunityShaders.origin(new String(CommunityShaders.about(
				"Low tide", "mira/Tide", "MIT", SITE).getBytes(
				StandardCharsets.UTF_16), StandardCharsets.UTF_8)));
	}

	@Test
	public void aNameShowsNoHiddenCharactersAndEnds() {
		CommunityShaders.Origin origin = CommunityShaders.origin(
				"\u202eLow\u0007 tide\nby " + "m".repeat(5000) +
						"\nFrom https://a.test/ as mira/Tide\n");
		assertEquals("Low tide", origin.name());
		assertEquals(48, origin.author().length());
	}

	@Test
	public void aWholeIsTheZipAndTheFileItsEntryNames() throws Exception {
		byte[] zip = new Zips().add("Tide/main.frag", "void main(){}")
				.add("lib/x.glsl", "").add("LICENSE", "MIT").end();
		Projects.Whole whole = CommunityShaders.whole(new Site.Fetched(
				shader("Tide"), zip), SITE);
		// What the session it was opened in before is found by.
		assertEquals("0".repeat(64) + "/mira/Tide", whole.key());
		assertEquals(ProjectPath.parse("Tide/main.frag").value(),
				whole.entry());
		assertEquals(3, whole.zip().paths().size());
		assertEquals("Tide", whole.name());
		assertEquals(CommunityShaders.about("Low tide", "mira/Tide", "MIT",
				SITE), whole.about());
		// No folder in the app: named as the shader.
		assertEquals("Low tide", CommunityShaders.whole(new Site.Fetched(
				shader(""), zip), SITE).name());
		// A file the ZIP does not have is no answer.
		assertThrows(Site.Failure.class, () -> CommunityShaders.whole(
				new Site.Fetched(shader("", "Tide.frag"), zip), SITE));
	}

	private static Index.Shader shader(String folder) {
		return shader(folder, "Tide/main.frag");
	}

	private static Index.Shader shader(String folder, String entry) {
		return new Index.Shader("mira/Tide", "Low tide", "", "mira", "MIT",
				null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", 1, "0".repeat(64)), 0, 0, null, "",
				"", folder, "", List.of(), entry, List.of());
	}
}
