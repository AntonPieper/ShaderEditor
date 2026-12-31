package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.app.Dialog;
import android.os.Handler;
import android.os.Looper;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.textfield.TextInputLayout;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.NewSheet;

// A shader made beside a vertex shader speaks its version, in the app's
// own storage, however it is made.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class NewJoinsTest {
	private static final String VERTEX = "#version 300 es\nvoid main() {}\n";
	private static final String OLD = "precision mediump float;\n" +
			"void main() { gl_FragColor = vec4(0.5); }\n";

	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private Projects projects;
	private NewFile made;
	private ProjectPath opened;

	@Before
	public void aLibrary() throws ReflectiveOperationException {
		for (String name : new String[]{"live", "libraryId"}) {
			Field field = Projects.class.getDeclaredField(name);
			field.setAccessible(true);
			field.set(null, null);
		}
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		ProjectHolds holds = new ProjectHolds(
				new ProjectHolds.Shared(projects, 0));
		projects.openLibrary(library -> {
			holds.hold(library.project());
			holds.release(library.project());
		});
		until("the library", () -> projects.libraryKey() != null);
		made = new NewFile(activity, holds, Runnable::run,
				new Handler(Looper.getMainLooper()), new NewFile.Created() {
			@Override
			public void onFile(@NonNull String key,
					@NonNull ProjectPath path) {
				opened = path;
			}

			@Override
			public void onFolder(@NonNull String key,
					@NonNull ProjectPath path) {
				throw new AssertionError(path);
			}

			@Override
			public void onFailed(@NonNull String message) {
				throw new AssertionError(message);
			}
		});
	}

	private void write(String name, String text) {
		boolean[] done = {false};
		projects.change(projects.libraryKey(), files -> files.write(
				ProjectPath.of(name), text.getBytes(StandardCharsets.UTF_8),
				null), change -> done[0] = true);
		until(name, () -> done[0]);
	}

	private String read(ProjectPath path) throws IOException {
		return new String(Files.readAllBytes(new File(activity.getFilesDir(),
				"user-files/" + path).toPath()), StandardCharsets.UTF_8);
	}

	// Create in the library's root, as the New sheet asks for it.
	private String create(String name, String reads) throws IOException {
		NewSheet sheet = new NewSheet(activity, NewSheet.Kind.SHADER,
				(NewSheet.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null));
		made.reads = reads != null ? ProjectPath.of(reads) : null;
		made.show(sheet, Level.folder(projects.libraryKey(), null));
		Dialog dialog = ShadowDialog.getLatestDialog();
		until("Create enabled", () -> dialog.findViewById(R.id.new_create)
				.isEnabled());
		made.create(NewSheet.Kind.SHADER, name);
		until("the file opened", () -> opened != null);
		return read(opened);
	}

	private String chosen(String template) throws IOException {
		write("Template.frag", template);
		boolean[] done = {false, false};
		projects.setTemplate(ProjectPath.of("Template.frag"),
				problem -> done[0] = true);
		projects.setQuality(ProjectPath.of("Template.frag"), .25f,
				problem -> done[1] = true);
		until("the template", () -> done[0] && done[1]);
		write("Form.vert", VERTEX);
		return create("Form.frag", null);
	}

	@Test
	public void anOldTemplateGivesWayAndKeepsItsQuality() throws IOException {
		assertTrue(chosen(OLD).startsWith("#version 300 es\n"));
		float[] quality = {0};
		projects.looks(opened, looks -> quality[0] = looks.quality());
		until("the looks", () -> quality[0] != 0);
		assertEquals(.25f, quality[0], 0f);
	}

	@Test
	public void aTemplateOfTheVersionIsCopiedAsItIs() throws IOException {
		String mine = "#version 300 es\n// mine\nprecision highp float;\n" +
				"out vec4 c;\nvoid main() { c = vec4(0.5); }\n";
		assertEquals(mine, chosen(mine));
	}

	@Test
	public void aVertexShaderMadeFirstDrawsWithTheShaderMadeAfter()
			throws IOException {
		String vertex = create("Form.vert", null);
		assertTrue(vertex, vertex.contains("#pragma se draw"));
		opened = null;
		assertTrue(create("Form.frag", null).startsWith("#version 300 es\n"));
	}

	@Test
	public void aVertexShaderMadeSecondStartsAsOne() throws IOException {
		create("Form.frag", null);
		opened = null;
		assertTrue(create("Form.vert", null).contains("#pragma se draw"));
	}

	@Test
	public void aVertexShaderBesideAnOldShaderSaysFirstWhatThatNeeds()
			throws IOException {
		write("Form.frag", OLD);
		write("New.frag", VERTEX);
		NewSheet sheet = new NewSheet(activity, NewSheet.Kind.SHADER,
				(NewSheet.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NewSheet.Listener.class},
						(proxy, method, args) -> null));
		made.show(sheet, Level.folder(projects.libraryKey(), null));
		Dialog dialog = ShadowDialog.getLatestDialog();
		until("Create enabled", () -> dialog.findViewById(R.id.new_create)
				.isEnabled());
		TextInputLayout layout = dialog.findViewById(R.id.new_name_layout);
		EditText name = dialog.findViewById(R.id.new_name);
		name.setText("Form.vert");
		until("what it needs", () -> layout.getHelperText() != null);
		assertTrue(layout.getHelperText().toString(), layout.getHelperText()
				.toString().contains("Form.frag"));
		assertTrue(dialog.findViewById(R.id.new_create).isEnabled());
		for (String fine : new String[]{"New.vert", "Other.vert"}) {
			name.setText(fine);
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertNull(fine, layout.getHelperText());
		}
		assertEquals(OLD, read(ProjectPath.of("Form.frag")));
	}

	@Test
	public void addPassSpeaksIt() throws IOException {
		write("Old.frag", OLD);
		write("b.vert", VERTEX);
		assertTrue(create("b.frag", "Old.frag")
				.startsWith("#version 300 es\n"));
	}

	@Test
	public void newShaderHereSpeaksIt() throws IOException {
		String untitled = activity.getString(R.string.nav_untitled);
		for (String folder : new String[]{null, "sub"}) {
			String in = folder == null ? "" : folder + "/";
			write(in + untitled + ".vert", VERTEX);
			opened = null;
			made.here(projects.libraryKey(), folder == null ? null
					: ProjectPath.of(folder));
			until("the file opened", () -> opened != null);
			assertTrue(opened.toString(), read(opened)
					.startsWith("#version 300 es\n"));
		}
	}
}
