package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.ActivityManager;
import android.content.Context;
import android.content.pm.ConfigurationInfo;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Adapter;
import android.widget.ListView;
import android.widget.TextView;

import androidx.viewpager2.widget.ViewPager2;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;
import de.markusfisch.android.shadereditor.editor.NewText;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// New sound, from the page Sound of Add to shader and back.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h1000dp")
public class NewSoundTest extends DrawerOnScreen {
	private static final String HEAD = "#ifdef GL_ES\nprecision mediump float;\n#endif\n";
	private static final String SHADER = HEAD + "uniform float time;\n" +
			"void main() {\n\tgl_FragColor = vec4(time);\n}\n";
	private static final String LINE = "#pragma se sound \"Meins sound.frag\"";

	// Robolectric says nothing of the device's OpenGL ES.
	@Before
	public void es3() {
		ConfigurationInfo info = new ConfigurationInfo();
		info.reqGlEsVersion = 0x30000;
		Shadows.shadowOf((ActivityManager) RuntimeEnvironment
				.getApplication().getSystemService(Context.ACTIVITY_SERVICE))
				.setDeviceConfigurationInfo(info);
	}

	@Test
	public void aTapMakesTheSoundAndOpensIt() throws Exception {
		open("Meins.frag", SHADER);
		tapRow("New sound");
		until("Meins sound.frag");
		assertEquals(NewText.SOUND, read("Meins sound.frag"));
		assertEquals(NewText.SOUND, text());
		// The shader goes on running, and reads the sound without a fault.
		var project = open().getProject();
		assertEquals(ProjectPath.of("Meins.frag"), project.running());
		assertTrue(project.used().toString(), project.used().stream()
				.anyMatch(use -> use.path().equals(
						ProjectPath.of("Meins sound.frag"))));
		openFile(ProjectPath.of("Meins.frag"));
		assertTrue(text(), text().contains("uniform float time;\n" + LINE +
				"\n"));
		editor().undo();
		work();
		assertEquals(SHADER, text());
		assertTrue(new File(library, "Meins sound.frag").isFile());
	}

	@Test
	public void aShaderWithASoundIsOfferedIt() throws Exception {
		start();
		file("Song.frag", NewText.SOUND, 0);
		show("Meins.frag", "#pragma se sound \"Song.frag\"\n" + SHADER);
		tapRow("Open the sound");
		until("Song.frag");
		openFile(ProjectPath.of("Meins.frag"));
		assertEquals("#pragma se sound \"Song.frag\"\n" + SHADER, text());
		assertFalse(new File(library, "Meins sound.frag").exists());
	}

	@Test
	public void aTakenNameIsLeftAlone() throws Exception {
		start();
		file("Meins sound.frag", "// mine\n", 0);
		show("Meins.frag", SHADER);
		tapRow("New sound");
		until("Meins sound 2.frag");
		assertEquals("// mine\n", read("Meins sound.frag"));
	}

	@Test
	public void unsavedTextStaysAndAMicrophoneIsNoHindrance()
			throws Exception {
		open("Meins.frag", "uniform sampler2D rawMicrophone;\n" + SHADER);
		open().getProject().document(open().getPath())
				.replace(0, 0, Text.of("// new\n"));
		tapRow("New sound");
		until("Meins sound.frag");
		for (ProjectDiagnostic found : open().getProject().diagnostics()) {
			assertFalse(found.toString(), found.severity() ==
					ProjectDiagnostic.Severity.ERROR);
		}
		openFile(ProjectPath.of("Meins.frag"));
		assertTrue(text(), text().startsWith("// new\n"));
		assertTrue(text(), text().contains(LINE));
	}

	// From a file the running shader includes, it goes to that shader.
	@Test
	public void fromAnIncludeItGoesToTheShaderThatRuns() throws Exception {
		start();
		file("Sun/shader-project.json", "{}\n", 0);
		file("Sun/glow.glsl", "float glow() { return 1.0; }\n", 0);
		show("Sun/main.frag", "#include \"glow.glsl\"\n" + SHADER);
		openFile(ProjectPath.of("Sun/glow.glsl"));
		tapRow("New sound");
		until("Sun/Sun sound.frag");
		openFile(ProjectPath.of("Sun/main.frag"));
		assertTrue(text(), text().contains(
				"#pragma se sound \"Sun sound.frag\""));
		assertEquals("float glow() { return 1.0; }\n",
				read("Sun/glow.glsl"));
	}

	@Test
	public void anExampleSaysItIsReadOnly() throws Exception {
		start();
		ProjectPath example = ExamplesTest.shaders().get(0);
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		openFile(key, example);
		String before = text();
		tapRow("sound");
		Screens.until("why", () -> said().contains("is read-only"));
		assertEquals(before, text());
	}

	private String read(String path) throws IOException {
		return new String(Files.readAllBytes(
				new File(library, path).toPath()), StandardCharsets.UTF_8);
	}

	private void until(String path) {
		Screens.until(path, () -> open() != null &&
				open().getPath().equals(ProjectPath.of(path)));
		work();
	}

	private void show(String path, String text) throws IOException {
		file(path, text, 0);
		openFile(ProjectPath.of(path));
	}

	private void open(String path, String text) throws IOException {
		start();
		show(path, text);
	}

	private void openFile(ProjectPath path) {
		openFile(new Projects(screen).libraryKey(), path);
	}

	private void openFile(String key, ProjectPath path) {
		drawer.openFile(key, path, null);
		Screens.until(path + " open", () -> open() != null &&
				open().getProject().id().equals(key) &&
				open().getPath().equals(path));
		work();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen, "screen");
	}

	private ProjectFile open() {
		return ReflectionHelpers.<Object>getField(library(), "open")
				instanceof ProjectFile file ? file : null;
	}

	private EditorFragment editor() {
		return ReflectionHelpers.getField(library(), "editorFragment");
	}

	private String text() {
		return editor().getText();
	}

	// The row of the page Sound, the last, that holds name, tapped.
	private void tapRow(String name) {
		((ShaderScreen) library()).addUniform();
		ShadowActivity.IntentForResult request = Shadows.shadowOf(screen)
				.getNextStartedActivityForResult();
		ActivityController<AddUniformActivity> page = screens.build(
				AddUniformActivity.class, request.intent).setup();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		ViewPager2 pager = page.get().findViewById(R.id.pager);
		pager.setCurrentItem(pager.getAdapter().getItemCount() - 1, false);
		ListView[] list = {null};
		int[] at = {-1};
		Screens.until("the row " + name, () -> {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			list[0] = list(page.get().findViewById(android.R.id.content));
			Adapter adapter = list[0] != null ? list[0].getAdapter() : null;
			for (int i = 0; adapter != null && i < adapter.getCount(); ++i) {
				if (said(adapter.getView(i, null, list[0])).contains(name)) {
					at[0] = i;
					return true;
				}
			}
			return false;
		});
		list[0].performItemClick(null, at[0], 0);
		assertTrue(page.get().isFinishing());
		ShadowActivity shadow = Shadows.shadowOf(page.get());
		Shadows.shadowOf(screen).receiveResult(request.intent,
				shadow.getResultCode(), shadow.getResultIntent());
		work();
	}

	private static ListView list(View view) {
		if (view instanceof ListView list) {
			return list.getAdapter() != null && view.isShown() ? list : null;
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView found = list(group.getChildAt(i));
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private String said() {
		return said(screen.getWindow().getDecorView());
	}

	private static String said(View view) {
		StringBuilder said = new StringBuilder();
		if (view instanceof TextView text) {
			said.append(text.getText()).append('\n');
		} else if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				said.append(said(group.getChildAt(i)));
			}
		}
		return said.toString();
	}
}
