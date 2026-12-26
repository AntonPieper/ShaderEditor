package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;

// What #pragma se output keep=yes is told where it cannot hold.
public class KeepLineTest {
	private static final String SELF = "#pragma se input self " +
			"frame=previous\nuniform sampler2D before;\n";

	@Test
	public void whatIsKeptHasASizeOfItsOwnAndIsRead() {
		assertSaid("", "size=8x4", "keep=yes", SELF);
		assertSaid("same size on every screen", "scale=0.5", "keep=yes",
				SELF);
		assertSaid("would keep 64 MB", "size=4096x4096", "keep=yes", SELF);
		// With its levels.
		assertSaid("would keep 22 MB", "size=2048x2048 levels=12",
				"keep=yes", SELF);
		assertSaid("no effect because nothing reads", "size=8x4", "keep=yes",
				"");
		assertSaid("write keep=yes or remove it", "size=8x4", "keep=no",
				SELF);
	}

	private static void assertSaid(String message, String size, String keep,
			String input) {
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		put(files, "main.frag", "#pragma se input \"a.frag\"\n" +
				"uniform sampler2D a;\n" +
				"void main() { gl_FragColor = texture2D(a, vec2(0.0)); }\n");
		put(files, "a.frag", "#pragma se pass " + size + "\n" +
				"#pragma se output " + keep + "\n" + input +
				"void main() { gl_FragColor = " + (input.isEmpty()
				? "vec4(1.0)" : "texture2D(before, vec2(0.0))") + "; }\n");
		var said = Preparation.prepare(files::get,
				ProjectPath.of("main.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).diagnostics();
		assertEquals(said.toString(), message.isEmpty() ? 0 : 1, said.size());
		if (!message.isEmpty()) {
			assertTrue(said.toString(),
					said.get(0).message().contains(message));
			assertEquals(ProjectPath.of("a.frag"), said.get(0).file());
			assertEquals(2, said.get(0).line());
		}
	}

	private static void put(HashMap<ProjectPath, ProjectFiles.Content> files,
			String path, String text) {
		files.put(ProjectPath.of(path), new ProjectFiles.Content(
				text.getBytes(StandardCharsets.UTF_8), path));
	}
}
