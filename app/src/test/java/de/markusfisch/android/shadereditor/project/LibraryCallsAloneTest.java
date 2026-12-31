package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// Which files that no shader includes an update says it could not check.
public class LibraryCallsAloneTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private void write(File root, String path, String text) throws Exception {
		File file = new File(root, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	// A file that reads the library only as a pass of it does calls nothing
	// of it, and the pass is checked by itself.
	@Test
	public void onlyWhatIncludesTheLibraryItself() throws Exception {
		File root = new File(folder.newFolder(), "project");
		String was = "float f() { return 1.0; }\n";
		write(root, "Sunset/lib/fft/fft.glsl", was);
		write(root, "Sunset/lib/sound/sound.glsl",
				"#pragma se input \"beat.frag\"\n" +
				"uniform sampler2D beat;\n");
		write(root, "Sunset/lib/sound/beat.frag", "precision mediump float;\n" +
				"#include <fft/fft.glsl>\n" +
				"void main() { gl_FragColor = vec4(f()); }\n");
		write(root, "Sunset/spare.glsl", "#include \"helper.glsl\"\n");
		write(root, "Sunset/helper.glsl", "#include <fft/fft.glsl>\n");
		write(root, "Sunset/main.frag", "precision mediump float;\n" +
				"void main() { gl_FragColor = vec4(1.0); }\n");
		ProjectOnDisk disk = new ProjectOnDisk(root.getParentFile());
		OpenProject.FolderTexts[] texts = {null};
		disk.project.folderTexts(() -> true, read -> texts[0] = read);
		disk.settle();
		ProjectPath at = ProjectPath.of("Sunset/lib/fft/fft.glsl");
		LibraryCalls.Calls calls = LibraryCalls.of(texts[0], texts[0].files(),
				ProjectPath.of("Sunset/lib/fft"), Set.of(at), Set.of(),
				Map.of(at, (was + "float g() { return 2.0; }\n")
						.getBytes(StandardCharsets.UTF_8)),
				UniformTable.builtins(), () -> true);
		assertEquals(List.of("Sunset/helper.glsl", "Sunset/spare.glsl"),
				calls.unread());
	}
}
