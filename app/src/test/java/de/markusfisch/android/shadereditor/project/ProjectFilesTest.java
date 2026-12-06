package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

public class ProjectFilesTest {
	private final MemoryProjectFiles files = new MemoryProjectFiles()
			.put("main.frag", "void main() {}");

	@Test
	public void textsWithTheSameStringHashGetDifferentRevisions() {
		String a = "float Aa=0.0; float BB=1.0; " +
				"void main(){gl_FragColor=vec4(Aa);}";
		String b = "float Aa=0.0; float BB=1.0; " +
				"void main(){gl_FragColor=vec4(BB);}";
		assertEquals(a.hashCode(), b.hashCode());
		assertNotEquals(ProjectFiles.revision(utf8(a)),
				ProjectFiles.revision(utf8(b)));
	}

	@Test
	public void revisionChangesWithAnyByte() {
		byte[] png = {(byte) 0x89, 'P', 'N', 'G', 0, 1, 2, 3};
		String revision = ProjectFiles.revision(png);
		for (int i = 0; i < png.length; ++i) {
			byte[] changed = png.clone();
			++changed[i];
			assertNotEquals(revision, ProjectFiles.revision(changed));
		}
		assertEquals(revision, ProjectFiles.revision(png.clone()));
	}

	@Test
	public void revisionIsTheSha256OfTheBytes() {
		assertEquals("sha256:ba7816bf8f01cfea414140de5dae2223" +
						"b00361a396177a9cb410ff61f20015ad",
				ProjectFiles.revision(utf8("abc")));
		assertEquals("sha256:e3b0c44298fc1c149afbf4c8996fb924" +
						"27ae41e4649b934ca495991b7852b855",
				ProjectFiles.revision(new byte[0]));
	}

	@Test
	public void readOnlyStoreRefusesEveryChange() {
		ProjectPath main = path("main.frag");
		assertUnsupported(files.write(main, new byte[0],
				files.read(main).revision()));
		assertUnsupported(files.write(path("new.glsl"), new byte[0], null));
		assertUnsupported(files.write(main, out -> out.write(1),
				files.read(main).revision()));
		assertUnsupported(files.createFolder(path("passes")));
		assertUnsupported(files.rename(main, path("other.glsl")));
		assertUnsupported(files.delete(main));
		assertEquals("void main() {}", new String(
				((ProjectFiles.Content) files.read(main)).bytes()));
		assertNull(files.read(path("new.glsl")));
	}

	@Test
	public void readOnlyStoreCannotList() {
		assertTrue(files.list(null) instanceof ProjectStore.Unlisted);
		ProjectStore lambda = path -> null;
		assertTrue(lambda.list(path("passes")) instanceof ProjectStore.Unlisted);
	}

	private static void assertUnsupported(ProjectStore.Change change) {
		assertTrue(change instanceof ProjectStore.Refused);
		assertEquals(ProjectStore.Refusal.UNSUPPORTED,
				((ProjectStore.Refused) change).refusal());
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}

	private static byte[] utf8(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}
}
