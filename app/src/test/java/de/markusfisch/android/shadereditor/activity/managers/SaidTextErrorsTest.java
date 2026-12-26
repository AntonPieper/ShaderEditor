package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;

import java.io.IOException;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.fragment.EditorFragment;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

// A file taken as GLSL, run and taken back as text has no errors.
@RunWith(RobolectricTestRunner.class)
public class SaidTextErrorsTest {
	private static final ProjectPath NOTE = ProjectPath.of("Grey/note.txt");

	private static final List<ProjectDiagnostic> ERRORS = List.of(
			new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					"'x' : syntax error", NOTE, 1));

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void textHasNoErrors() throws IOException {
		world.write("Grey/main.frag", "void main() {}\n");
		world.write(NOTE.toString(), "x\n");
		world.start("Grey/main.frag");
		show(NOTE);
		OpenProject project = world.file().getProject();
		project.chooseLanguage(NOTE, ShaderLanguage.GLSL);
		world.work();
		project.runThisFile(NOTE);
		world.work();
		report(ERRORS);
		assertTrue(editor().hasErrors());
		assertEquals(1, project.errors());

		project.chooseLanguage(NOTE, ShaderLanguage.TEXT);
		world.work();
		assertNone(project);
		// The build of before may be reported again.
		report(ERRORS);
		assertNone(project);
		show(ProjectPath.of("Grey/main.frag"));
		// The main file runs from here on, and its build says nothing.
		report(List.of());
		show(NOTE);
		assertNone(project);

		// A shader again, it has them again.
		project.chooseLanguage(NOTE, ShaderLanguage.GLSL);
		world.work();
		report(ERRORS);
		assertTrue(editor().hasErrors());
	}

	// Unlike StateWorld.open, also of a file that does not run.
	private void show(ProjectPath path) {
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.open(world.file().getProject().id(), path, false);
		world.until(() -> world.file() != null &&
				path.equals(world.file().getPath()));
		world.work();
	}

	private void assertNone(OpenProject project) {
		assertFalse(editor().hasErrors());
		assertEquals(0, project.errors());
		assertEquals(List.of(), project.diagnostics(NOTE));
		assertNotEquals(world.activity().getString(R.string.bar_fails),
				world.activity().<TextView>findViewById(R.id.bar_line)
						.getText().toString());
	}

	private EditorFragment editor() {
		return StateWorld.field(world.library(), "editorFragment");
	}

	private void report(List<ProjectDiagnostic> diagnostics) {
		ShaderViewManager manager = StateWorld.field(world.activity(),
				"shaderViewManager");
		ShaderViewManager.Listener listener =
				StateWorld.field(manager, "listener");
		listener.onInfoLog(diagnostics);
		ShadowLooper.idleMainLooper();
	}
}
