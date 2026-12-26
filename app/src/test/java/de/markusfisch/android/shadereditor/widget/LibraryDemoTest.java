package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.res.AssetManager;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.InsertTexture;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.LibraryAdding;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;

@RunWith(RobolectricTestRunner.class)
public class LibraryDemoTest {
	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	private static final String HEAD = "precision mediump float;\n";

	private static Preparation prepare(ProjectFiles files, String entry) {
		return Preparation.prepare(files, ProjectPath.of(entry),
				ProjectLimits.DEFAULT, UniformTable.builtins());
	}

	private static ProjectFiles files(Map<String, String> texts) {
		return path -> {
			String text = texts.get(path.toString());
			if (text == null) {
				return null;
			}
			byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
			return new ProjectFiles.Content(bytes,
					ProjectFiles.revision(bytes));
		};
	}

	// What the sheet of each library the app brings runs, and shows where
	// it cannot.
	@Test
	public void everyBundledLibraryHasADemoAndOnlySpectrumsAsks() {
		AssetManager assets = RuntimeEnvironment.getApplication().getAssets();
		String[] names = new File("src/debug/assets/" + LibraryAdding.BUNDLED)
				.list();
		assertTrue(names.length > 0);
		for (String name : names) {
			Preparation preparation = prepare(
					LibraryDemo.bundledFiles(assets, name), "main.frag");
			assertEquals(name, List.of(), preparation.diagnostics());
			assertNotNull(name, preparation.plan());
			// spectrum's listens: its picture stays.
			assertEquals(name, name.equals("spectrum"),
					LibraryDemo.asks(preparation.plan()));
			assertTrue(name, new File("src/debug/assets/" +
					LibraryDemo.DEMOS + "/" + name + "/picture.webp")
					.length() > 0);
		}
	}

	// What one gets who only taps Add: drag does not drag without its pass.
	@Test
	public void theTickedFilesOfEveryBundledLibraryMakeAShaderThatRuns()
			throws Exception {
		DirectoryProjectFiles bundled = new DirectoryProjectFiles(
				new File("src/debug/assets/" + LibraryAdding.BUNDLED));
		for (String name : new File("src/debug/assets/" +
				LibraryAdding.BUNDLED).list()) {
			File project = folder.newFolder();
			File shader = new File(project, "New/main.frag");
			assertTrue(shader.getParentFile().mkdir());
			Files.write(shader.toPath(), (HEAD + "void main() {\n" +
					"\tgl_FragColor = vec4(0.0);\n}\n")
					.getBytes(StandardCharsets.UTF_8));
			DirectoryProjectFiles files = new DirectoryProjectFiles(project);
			ProjectPath main = ProjectPath.of("New/main.frag");
			LibraryAdding.Source source =
					LibraryAdding.Source.bundled(bundled, name);
			LibraryAdding.Look look = LibraryAdding.look(files, main,
					path -> null, source);
			List<String> ticked = new ArrayList<>();
			for (LibraryAdding.Include include : look.files()) {
				if (LibraryAdding.ticked(name, look.entry(),
						include.file())) {
					ticked.add(include.file());
				}
			}
			// The lines, as AddingLibrary writes them for what was added.
			StringBuilder lines = new StringBuilder(HEAD);
			for (String include : LibraryAdding.add(files, main,
					path -> null, source, ticked).includes()) {
				lines.append(LibraryAdding.isPass(include)
						? InsertTexture.of("", "New/main.frag",
								"New/lib/" + include).statement()
						: "#include <" + include + ">").append('\n');
			}
			Files.write(shader.toPath(), lines.append("void main() {\n" +
					"\tgl_FragColor = vec4(0.0);\n}\n").toString()
					.getBytes(StandardCharsets.UTF_8));
			Preparation preparation = prepare(files, "New/main.frag");
			assertEquals(name, List.of(), preparation.diagnostics());
			assertEquals(name, name.equals("drag") ? 2 : 1,
					preparation.plan().passes().size());
		}
	}

	// As a published library comes: its folder, with what it needs in lib/.
	@Test
	public void aPublishedDemoReadsTheLibrariesItNeeds() {
		Map<String, String> texts = new HashMap<>();
		texts.put("noise/shader-project.json",
				"{\"libraries\":{\"hash\":\"mira/hash@1\"}}");
		texts.put("noise/main.frag", HEAD + "#include \"noise.glsl\"\n" +
				"void main() { gl_FragColor = vec4(noise()); }\n");
		texts.put("noise/noise.glsl", "#include <hash/hash.glsl>\n" +
				"float noise() { return hash(); }\n");
		texts.put("noise/lib/hash/hash.glsl",
				"float hash() { return 0.5; }\n");
		Preparation preparation = prepare(files(texts), "noise/main.frag");
		assertEquals(List.of(), preparation.diagnostics());
		assertFalse(LibraryDemo.asks(preparation.plan()));
	}

	@Test
	public void cameraAndMicrophoneAreSeen() {
		for (String reads : new String[]{
				"uniform float micAmplitude;\n",
				"uniform int notificationCount;\n",
				"#extension GL_OES_EGL_image_external : require\n" +
						"uniform samplerExternalOES cameraBack;\n",
				"#pragma se input microphone\nuniform sampler2D heard;\n"}) {
			Preparation preparation = prepare(files(Map.of("main.frag",
					HEAD + reads + "void main() { gl_FragColor = vec4(1.0); }\n")),
					"main.frag");
			assertEquals(reads, List.of(), preparation.diagnostics());
			assertTrue(reads, LibraryDemo.asks(preparation.plan()));
		}
	}
}
