package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// The warnings read once the picture is there, beside the engine's reports.
@RunWith(RobolectricTestRunner.class)
public class LateWarningsTest {
	private static final String UNSET = "float open_;\n" +
			"void main() { gl_FragColor = vec4(open_); }\n";
	private static final String SET = "float open_ = 0.0;\n" +
			"void main() { gl_FragColor = vec4(open_); }\n";
	private static final String TOLD = "open_";
	private static final String READS = "#include \"lib.glsl\"\n" +
			"void main() { gl_FragColor = vec4(open_); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void aNewBuildsReportTakesThoseOfTheOneBefore() throws IOException {
		start(UNSET);
		report();
		settle();
		assertEquals(List.of(TOLD), told());
		type(SET);
		unsettle();
		report();
		assertEquals(List.of(), told());
	}

	@Test
	public void oneStillTrueReturnsAlsoAfterALaterReport() throws IOException {
		start(UNSET);
		report();
		settle();
		// As after textures are loaded, with the picture there.
		report();
		world.work();
		assertEquals(List.of(TOLD), told());
	}

	@Test
	public void aReadingTheTextsMovedOnFromIsAskedAgain() throws IOException {
		start(UNSET);
		report();
		// Before the answer comes a letter is typed and taken back.
		setSettled(true);
		screen().onShaderSettled(true);
		var document = world.file().getProject()
				.document(world.file().getPath());
		document.replace(0, 0, Text.of(" "));
		document.replace(0, 1, Text.of(""));
		world.library().onEditPaused(UNSET);
		world.work();
		assertEquals(List.of(TOLD), told());
	}

	@Test
	public void oneReadLateDoesNotTakeTheBarOfTheEngines() throws IOException {
		world.write("Grey/lib.glsl", "float open_;\n");
		start("#include \"lib.glsl\"\n" +
				"void main() { gl_FragColor = vec4(open_); }\n");
		screen().onInfoLog(List.of(of(ProjectDiagnostic.Severity.WARNING)));
		ShadowLooper.idleMainLooper();
		View before = bar(world.activity().getWindow().getDecorView());
		assertNotNull(before);
		settle();
		assertEquals(2, told().size());
		assertSame(before,
				bar(world.activity().getWindow().getDecorView()));

		// Nor is an error's bar made again when its build fails.
		screen().onInfoLog(List.of(of(ProjectDiagnostic.Severity.ERROR)));
		ShadowLooper.idleMainLooper();
		View error = bar(world.activity().getWindow().getDecorView());
		assertNotNull(error);
		world.library().onFailed();
		world.work();
		assertSame(error, bar(world.activity().getWindow().getDecorView()));
		assertEquals(1, told().size());
	}

	@Test
	public void oneThatHadNoBarInFullScreenGetsItLater() throws IOException {
		included(READS);
		BarFrame frame = StateWorld.field(world.library(), "frame");
		frame.fullScreen().start();
		report();
		settle();
		frame.fullScreen().end();
		world.work();
		type(READS + "\n");
		report();
		settle();
		assertNotNull(bar(world.activity().getWindow().getDecorView()));
	}

	@Test
	public void theBarOfACuredOneGoes() throws IOException {
		included(READS);
		report();
		settle();
		View told = bar(world.activity().getWindow().getDecorView());
		assertTrue(told.isShown());
		type("#include \"lib.glsl\"\n" +
				"void main() { open_ = 1.0; gl_FragColor = vec4(open_); }\n");
		report();
		settle();
		assertFalse(told.isShown());
	}

	@Test
	public void anErrorsBarStaysWhenOneIsReadLate() throws IOException {
		included(READS);
		// As for an image that cannot be read: the picture runs.
		screen().onInfoLog(List.of(of(ProjectDiagnostic.Severity.ERROR)));
		ShadowLooper.idleMainLooper();
		View error = bar(world.activity().getWindow().getDecorView());
		assertNotNull(error);
		settle();
		assertEquals(2, told().size());
		assertSame(error, bar(world.activity().getWindow().getDecorView()));
	}

	@Test
	public void anotherShaderIsNotToldTheReportBefore() throws IOException {
		world.write("Grey/b.frag", READS);
		included(READS);
		screen().onInfoLog(List.of(of(ProjectDiagnostic.Severity.WARNING)));
		settle();
		setSettled(false);
		var project = world.file().getProject();
		project.runThisFile(ProjectPath.of("Grey/b.frag"));
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.run();
		world.work();
		assertFalse(project.diagnosedNow());
	}

	// A build may take seconds: the bar names the new shader from its start.
	@Test
	public void theBarOfAnotherShaderIsNotToldTheErrorsBefore()
			throws IOException {
		world.write("Grey/p.frag", SET);
		start(SET);
		world.open("Grey/p.frag");
		screen().onInfoLog(List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, "engine's",
				ProjectPath.of("Grey/p.frag"), 1)));
		ShadowLooper.idleMainLooper();
		assertEquals(world.activity().getString(R.string.bar_fails), line());

		world.open("Grey/main.frag");

		assertNotEquals(world.activity().getString(R.string.bar_fails),
				line());
	}

	private String line() {
		return world.activity().<TextView>findViewById(R.id.bar_line)
				.getText().toString();
	}

	private void included(String main) throws IOException {
		world.write("Grey/lib.glsl", "float open_;\n");
		start(main);
	}

	private void start(String main) throws IOException {
		world.write("Grey/main.frag", main);
		world.start("Grey/main.frag");
		// The first picture goes to full screen, which has no bars.
		ReflectionHelpers.setField(world.library(), "firstPicture", false);
	}

	private ShaderViewManager.Listener screen() {
		return StateWorld.field(manager(), "listener");
	}

	private ShaderViewManager manager() {
		return StateWorld.field(world.activity(), "shaderViewManager");
	}

	private void report() {
		screen().onInfoLog(List.of());
		ShadowLooper.idleMainLooper();
	}

	// Nothing draws here: what was set last settles, or does not.
	private void setSettled(boolean settled) {
		ShaderView view = StateWorld.field(manager(), "shaderView");
		ReflectionHelpers.setField(manager(), "settledRequest",
				view.getEngine().requested() - (settled ? 0 : 1));
	}

	private void unsettle() {
		setSettled(false);
	}

	private void settle() {
		setSettled(true);
		screen().onShaderSettled(true);
		world.work();
	}

	private void type(String text) {
		var document = world.file().getProject()
				.document(world.file().getPath());
		document.replace(0, document.text().length(), Text.of(text));
		unsettle();
		world.library().onEditPaused(text);
		world.work();
	}

	// The names the warnings read late tell, and the engine's messages.
	private List<String> told() {
		return world.file().getProject().diagnostics().stream()
				.map(d -> d.message().contains(TOLD) ? TOLD : d.message())
				.collect(Collectors.toList());
	}

	private static ProjectDiagnostic of(ProjectDiagnostic.Severity severity) {
		return new ProjectDiagnostic(severity, "engine's",
				ProjectPath.of("Grey/lib.glsl"), 1);
	}

	// What stands in the bar, told apart by its view.
	private static View bar(View view) {
		if (view.getId() == com.google.android.material.R.id.snackbar_text) {
			return view;
		}
		for (int i = 0; view instanceof ViewGroup g &&
				i < g.getChildCount(); ++i) {
			View found = bar(g.getChildAt(i));
			if (found != null) {
				return found;
			}
		}
		return null;
	}
}
