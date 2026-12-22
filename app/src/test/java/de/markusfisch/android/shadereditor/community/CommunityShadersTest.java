package de.markusfisch.android.shadereditor.community;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Zips;

// A shader fetched is one answer of its own: the ZIP and the file its
// entry names.
public class CommunityShadersTest {
	@Test
	public void aWholeIsTheZipAndTheFileItsEntryNames() throws Exception {
		byte[] zip = new Zips().add("Tide/main.frag", "void main(){}")
				.add("lib/x.glsl", "").add("LICENSE", "MIT").end();
		Projects.Whole whole = CommunityShaders.whole(new Site.Fetched(
				shader("Tide/main.frag"), zip));
		assertNull(whole.key());
		assertEquals(ProjectPath.parse("Tide/main.frag").value(),
				whole.entry());
		assertEquals(3, whole.zip().paths().size());
		assertEquals("Low tide", whole.name());
		// A file the ZIP does not have is no answer.
		assertThrows(Site.Failure.class, () -> CommunityShaders.whole(
				new Site.Fetched(shader("Tide.frag"), zip)));
	}

	private static Index.Shader shader(String entry) {
		return new Index.Shader("mira/Tide", "Low tide", "", "mira", "MIT",
				null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", 1, "0".repeat(64)), 0, 0, null, "",
				"", "", "", List.of(), entry);
	}
}
