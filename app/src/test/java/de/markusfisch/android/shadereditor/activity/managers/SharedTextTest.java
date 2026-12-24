package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.os.Looper;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;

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
