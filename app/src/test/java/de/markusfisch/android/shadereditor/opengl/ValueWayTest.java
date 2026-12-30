package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// From the word card to the row under the line, through the app's screen and
// engine: only what GL itself would write is made up.
@RunWith(RobolectricTestRunner.class)
public class ValueWayTest extends StateFixture {
	private static final String VERT = lines(
			"#version 300 es",
			"#pragma se draw triangle_strip vertices=2 copies=2 blend=mix",
			"uniform float time;",
			"void main() {",
			"	float bend = float(gl_VertexID);",
			"	float along = bend;",
			"	gl_Position = vec4(bend, along, time, 1.0);",
			"}");
	private static final String FRAG = lines(
			"#version 300 es",
			"precision highp float;",
			"out vec4 color;",
			"void main() { color = vec4(1.0); }");

	@Rule
	public final Screens screens = new Screens();

	private CodeView code;

	@Before
	public void open() throws Exception {
		File library = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		var folder = new File(library, "Way");
		assertTrue(folder.mkdirs());
		Files.writeString(new File(folder, "main.frag").toPath(), FRAG);
		Files.writeString(new File(folder, "main.vert").toPath(), VERT);
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		var root = screen.get().getWindow().getDecorView();
		var view = find(root, ShaderView.class);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		ReflectionHelpers.setField(ShaderView.class, view, "engine", engine);
		// One float of each of four vertices, reached once.
		device.captured = new float[4 * 5];
		for (int i = 0; i < 4; ++i) {
			device.captured[i * 5] = i / 2f;
			device.captured[i * 5 + 4] = Float.intBitsToFloat(256 + 1);
		}
		Object files = ReflectionHelpers.getField(ReflectionHelpers
				.getField(screen.get(), "screen"), "files");
		ReflectionHelpers.callInstanceMethod(files, "open",
				ClassParameter.from(String.class,
						ReflectionHelpers.callInstanceMethod(files, "key")),
				ClassParameter.from(ProjectPath.class, path("Way/main.vert")),
				ClassParameter.from(boolean.class, false));
		code = find(root, CodeView.class);
		Screens.until("the vertex shader is open", () -> document() != null &&
				document().text().toString().contains("bend"));
		// The plan comes over other threads, and that of the file the app
		// started with may come to this engine before it.
		Screens.untilOnClock("the shader is drawn", () -> {
			engine.drawFrame();
			return device.draws.stream().anyMatch(d -> d.drawn() != null);
		});
	}

	private static <T extends View> T find(View view, Class<T> type) {
		if (type.isInstance(view)) {
			return type.cast(view);
		}
		for (int i = 0; view instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			T found = find(group.getChildAt(i), type);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	// The screen may give the editor another one for the same file.
	private Document document() {
		return ReflectionHelpers.getField(code, "document");
	}

	private void select(String word) {
		int at = document().text().toString().indexOf(word);
		document().select(at, at + word.length());
	}

	private void answered() {
		now += SECOND;
		engine.drawFrame();
		Screens.until("the answer is posted", () -> true);
	}

	private String row() {
		Object row = ReflectionHelpers.getField(code, "row");
		String[] text = ReflectionHelpers.callInstanceMethod(row, "text");
		return String.join("|", text).replace('\u00a0', ' ');
	}

	private View valueButton() {
		var card = ShadowDialog.getLatestDialog();
		return card != null ? card.findViewById(R.id.docs_value) : null;
	}

	// The card knows the name once the text is read, and offers its value
	// once the text is the one built.
	private void askOnTheCard() {
		Screens.untilOnClock("the card offers the value", () -> {
			select("bend");
			ReflectionHelpers.callInstanceMethod(code, "lookUpSelection");
			return valueButton() != null &&
					valueButton().getVisibility() == View.VISIBLE;
		});
		valueButton().performClick();
	}

	@Test
	public void theCardsButtonShowsTheValueUnderItsLine() {
		engine.lookAtVertex(3);
		askOnTheCard();
		assertEquals("", row());
		answered();
		assertEquals("bend = 1.5000|gl_VertexID 1 \u00b7 gl_InstanceID 1|" +
				"All vertices: 0 to 1.5000", row());
		assertEquals(4, (int) ReflectionHelpers.callInstanceMethod(
				ReflectionHelpers.getField(code, "row"), "line"));
	}

	@Test
	public void askingEndsTheSelectionTheLongPressMade() {
		askOnTheCard();
		assertTrue(document().selection().isEmpty());
		answered();
		assertTrue(row(), row().startsWith("bend = "));
	}

	@Test
	public void closeGivesTheRowsRoomBack() {
		askOnTheCard();
		answered();
		ReflectionHelpers.callInstanceMethod(code, "applyRowFix",
				ClassParameter.from(int.class, 0));
		Object lines = ReflectionHelpers.getField(code, "lines");
		assertEquals(-1, (int) ReflectionHelpers.callInstanceMethod(lines,
				"rowLine"));
		assertEquals(0, (int) ReflectionHelpers.callInstanceMethod(lines,
				"rowHeight"));
	}

	@Test
	public void theRowGoesToTheNextNameAndItsValueAlone() {
		askOnTheCard();
		// Before the first has answered.
		int along = document().text().toString().indexOf("along");
		document().select(along, along);
		answered();
		assertTrue(row(), row().startsWith("along = 0|"));
	}

	@Test
	public void anEditEndsItAndTheEngineAsksNoMore() {
		askOnTheCard();
		answered();
		int asked = device.captures.size();
		assertTrue(asked > 0);
		document().replace(0, 0, Text.of(" "));
		assertEquals("", row());
		answered();
		answered();
		assertEquals(asked, device.captures.size());
	}

	@Test
	public void aValueThatGrowsShorterKeepsTheRowsHeight() {
		askOnTheCard();
		device.captured[5] = Float.NaN;
		answered();
		int lines = row().split("\\|", -1).length;
		assertEquals(4, lines);
		device.captured[5] = 0.5f;
		answered();
		answered();
		assertEquals(lines, row().split("\\|", -1).length);
		assertTrue(row(), row().endsWith("1.5000|"));
	}
}
