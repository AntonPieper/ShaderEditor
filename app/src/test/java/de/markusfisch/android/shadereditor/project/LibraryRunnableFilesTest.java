package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class LibraryRunnableFilesTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	// The wallpaper is chosen among the files of the library, wherever
	// they are, and only among those that start a shader.
	@Test
	public void theFilesOfFoldersThatRunAreListedByTheirPaths()
			throws IOException {
		Library library = library();
		File root = library.folder();
		write(new File(root, "Glow.frag"), MAIN, 3000);
		write(new File(root, "Evening/Loop.frag"), MAIN, 5000);
		write(new File(root, "Evening/deep/Dusk.frag"),
				"void mainImage(out vec4 c, in vec2 p) {\n\tc = vec4(0.);\n}\n",
				4000);
		// Code that is only included, a picture, another language, a text
		// that is no shader, a file and a folder of a dot name.
		write(new File(root, "lib/sdf.glsl"),
				"float sdf(vec2 p) {\n\treturn length(p);\n}\n", 2000);
		write(new File(root, "textures/noise.png"), new byte[]{(byte) 0x89,
				0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 1}, 2000);
		write(new File(root, "Other.wgsl"), MAIN, 2000);
		write(new File(root, "words.txt"), MAIN, 2000);
		write(new File(root, "README.md"), MAIN, 2000);
		write(new File(root, "binary.bin"), new byte[]{(byte) 0xff, (byte) 0xfe,
				0, 1, 2}, 2000);
		write(new File(root, ".hidden.frag"), MAIN, 2000);
		write(new File(root, ".trash/Gone.frag"), MAIN, 2000);

		write(new File(root, "Half.FRAG"), "void mai() {}\n", 6000);

		List<String> names = new ArrayList<>();
		for (Library.RootFile file : library.runnableFiles()) {
			names.add(file.name());
		}
		// Last changed first.
		assertEquals(List.of("Half.FRAG", "Evening/Loop.frag", "Evening/deep/Dusk.frag",
				"Glow.frag"), names);
	}

	@Test
	public void aLibraryWithoutFilesListsNone() {
		assertEquals(List.of(), library().runnableFiles());
	}

	private Library library() {
		File userFiles = new File(temp.getRoot(), "user-files");
		File files = new File(temp.getRoot(), "files");
		userFiles.mkdirs();
		files.mkdirs();
		return new Library(userFiles, files);
	}

	private static void write(File file, String text, long modified)
			throws IOException {
		write(file, text.getBytes(StandardCharsets.UTF_8), modified);
	}

	private static void write(File file, byte[] bytes, long modified)
			throws IOException {
		file.getParentFile().mkdirs();
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(bytes);
		}
		file.setLastModified(modified);
	}
}
