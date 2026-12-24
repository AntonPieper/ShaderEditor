package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.database.Database;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

/** What becomes of a text another app shared or opened. */
@RunWith(RobolectricTestRunner.class)
public class SharedTextTest {
	private static final String MAIN = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";
	private static final String CONTROL =
			"#pragma se control min=0 max=1\nuniform float speed;\n";
	private static final String TODAY = "precision mediump float;\n" +
			CONTROL +
			"#pragma se sound\n" +
			"#pragma se pass \"trail.frag\" scale=0.5\n" +
			"#pragma se input frame=previous\n" +
			"uniform sampler2D trail; // Größe\n" +
			MAIN;

	private Projects projects;

	@Before
	public void setUp() {
		// Both outlive the storage of the test that made them.
		ReflectionHelpers.setStaticField(Projects.class, "libraryId", null);
		ReflectionHelpers.setStaticField(Projects.class, "live", null);
		projects = new Projects(RuntimeEnvironment.getApplication());
	}

	@Test
	public void whatShareSendsComesBackWithTheSameBytes() throws Exception {
		ShaderEditorApp.preferences.init(RuntimeEnvironment.getApplication());
		String sent = NavigationManager.withTabs(TODAY);

		assertEquals(sent, stored(null, sent));
	}

	@Test
	public void aTextWithAHostDirectiveIsStoredAsItCame() throws Exception {
		String crlf = TODAY.replace("\n", "\r\n");
		assertEquals(crlf, stored("Crlf.frag", crlf));
		assertEquals(TODAY, stored("Mark.frag", "\uFEFF" + TODAY));
		// An old sampler annotation beside it is left to the build.
		String old = CONTROL + "uniform sampler2D noise; ///p:ll;\n" + MAIN;
		assertEquals(old, stored("Old.frag", old));
	}

	@Test
	public void aTextWithoutOneIsConverted() throws Exception {
		for (String text : new String[]{
				MAIN,
				"// " + CONTROL.replace("\n", "\n// ") + "\n" + MAIN,
				"/*\n" + CONTROL + "*/\n" + MAIN,
				"#define NOTE \"#pragma se control\"\n" + MAIN}) {
			assertEquals(text,
					stored(null, text.replace("\n", "\r\n")));
		}
	}

	@Test
	public void aShaderToyTabKeepsItsDirectives() throws Exception {
		String stored = stored(null, CONTROL +
				"void mainImage(out vec4 c, in vec2 p) {\n" +
				"\tc = vec4(speed);\n}\n");

		assertEquals(true, stored.contains("\n" + CONTROL));
		assertEquals(true, stored.contains("void main() {"));
	}

	@Test
	public void aLinkOpenedAgainShowsTheFileItMade() throws Exception {
		empty();
		String directive = "#pragma se sound\n" + MAIN;
		for (String text : new String[]{MAIN, directive}) {
			String name = text.equals(MAIN) ? "Glow.glsl" : "Hum.frag";
			ProjectPath first = added(name, text);
			assertEquals(first, added(name, text));
			// Also the second of that name, once its text is another.
			ProjectPath second = added(name, "// b\n" + text);
			assertNotEquals(first, second);
			assertEquals(second, added(name, "// b\n" + text));
			assertEquals(first, added(name, text));
		}
		assertEquals(4, library().list().length);
		// Text without a file is no link: it is another shader each time.
		assertNotEquals(added(null, MAIN), added(null, MAIN));
	}

	@Test
	public void aShaderToyLinkOpenedAgainShowsTheFolderItMade()
			throws Exception {
		empty();
		String json = "{\"Shader\":{\"info\":{\"name\":\"Sea\"}," +
				"\"renderpass\":[{\"type\":\"image\",\"name\":\"Image\"," +
				"\"code\":\"void mainImage(out vec4 c, in vec2 p) {}\"," +
				"\"inputs\":[],\"outputs\":[]}]}}";

		assertEquals(added("sea.json", json), added("sea.json", json));
		assertEquals(1, library().list().length);
	}

	@Test
	public void aLinkOpenedAgainSeesToItsTexturesAsTheFirstTime()
			throws Exception {
		empty();
		Database.getInstance(RuntimeEnvironment.getApplication())
				.getDataSource().texture.insertTexture("grain",
						Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		String text = "uniform sampler2D grain;\n" + MAIN;
		ProjectPath first = added("Grain.glsl", text);
		File[] textures = new File(library(), "textures").listFiles();
		assertEquals(1, textures.length);
		byte[] bytes = Files.readAllBytes(textures[0].toPath());

		Files.delete(textures[0].toPath());
		assertEquals(first, added("Grain.glsl", text));
		assertArrayEquals(bytes, Files.readAllBytes(textures[0].toPath()));

		Files.write(textures[0].toPath(), new byte[]{1});
		assertNull(added("Grain.glsl", text));
		assertTrue(failed, failed.contains("is another file than"));
		assertArrayEquals(new byte[]{1},
				Files.readAllBytes(textures[0].toPath()));
	}

	private String failed;

	private void empty() throws Exception {
		ShaderEditorApp.preferences.init(RuntimeEnvironment.getApplication());
		for (File file : library().listFiles()) {
			Files.delete(file.toPath());
		}
	}

	// Where a share of text named name is shown.
	private ProjectPath added(String name, String text)
			throws InterruptedException {
		ProjectPath[] shown = {null};
		failed = null;
		LibraryAdd add = new LibraryAdd(RuntimeEnvironment.getApplication(),
				projects, Database.getInstance(
						RuntimeEnvironment.getApplication()).getDataSource(),
				new LibraryAdd.Listener() {
					@Override
					public void onAdded(String key, ProjectPath path) {
						shown[0] = path;
					}

					@Override
					public void onCopied(String key, ProjectPath path,
							de.markusfisch.android.shadereditor.project
									.OpenProject.Moment moment,
							java.util.List<ProjectPath> copied) {
					}

					@Override
					public void onFailed(String message) {
						failed = message;
					}
				});
		add.addShared(name, text);
		Screens.until("the shader",
				() -> shown[0] != null || failed != null);
		add.destroy();
		return shown[0];
	}

	// The text of the file a share of text named name makes.
	private String stored(String name, String text)
			throws IOException, InterruptedException {
		File folder = library();
		for (File file : folder.listFiles()) {
			Files.delete(file.toPath());
		}
		LibraryAdd add = new LibraryAdd(RuntimeEnvironment.getApplication(),
				projects, Database.getInstance(
						RuntimeEnvironment.getApplication()).getDataSource(),
				new LibraryAdd.Listener() {
					@Override
					public void onAdded(String key, ProjectPath path) {
					}

					@Override
					public void onCopied(String key, ProjectPath path,
							de.markusfisch.android.shadereditor.project
									.OpenProject.Moment moment,
							java.util.List<ProjectPath> copied) {
					}

					@Override
					public void onFailed(String message) {
					}
				});
		ShaderManager.Shared shared = new ShaderManager.Shared(text, name);
		add.addShared(shared.name(), shared.text());
		// The queue is done with it once it does what is asked next.
		library();
		// It hears so: else each start in a later test waits for it.
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		add.destroy();
		File[] made = folder.listFiles((dir, file) -> file.endsWith(".frag"));
		assertEquals(1, made.length);
		return new String(Files.readAllBytes(made[0].toPath()),
				StandardCharsets.UTF_8);
	}

	// The library's folder, once the queue has done what it was asked.
	private File library() throws InterruptedException {
		CountDownLatch done = new CountDownLatch(1);
		projects.onLibrary(library -> {
			done.countDown();
			return null;
		}, problem -> null, ignored -> {
		});
		done.await();
		File folder = UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication());
		folder.mkdirs();
		return folder;
	}
}
