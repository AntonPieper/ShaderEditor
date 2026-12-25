package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.States;

// Save state and Open state in the list of the sheet.
@RunWith(RobolectricTestRunner.class)
public class StateRowsTest {
	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theListSavesAndThenOpensAlsoInFullScreen() {
		world.start("Sea/main.frag");
		world.activity().findViewById(R.id.bar_code).performClick();
		world.work();
		assertTrue(StateWorld.<Frame>field(world.activity(), "frame")
				.fullScreen().isActive());
		assertFalse(list().contains(text(R.string.state_open)));
		tap(R.string.state_save);
		world.view.gives(States.of(5));
		world.work();
		assertEquals(List.of("Sea 1.state"), world.named("Sea", ".state"));
		Snackbar said = StateWorld.field(world.states(), "said");
		assertTrue(said.isShownOrQueued());
		assertTrue(list().contains(text(R.string.state_open)));
	}

	@Test
	public void whatRemembersNothingHasNoRows() {
		world.start("Sea/main.frag");
		world.view.remembers = false;
		assertFalse(list().contains(text(R.string.state_save)));
	}

	@Test
	public void aTurnKeepsTheRowsOfTheOpenList() {
		world.start("Sea/main.frag");
		tap(R.string.state_save);
		world.view.gives(States.of(5));
		world.work();
		assertTrue(list().contains(text(R.string.state_open)));
		world.turn();
		world.work();
		world.library().onFrame();
		world.work();
		assertTrue(titles().contains(text(R.string.state_save)));
		assertTrue(titles().contains(text(R.string.state_open)));
	}

	@Test
	public void theOpenListGetsTheRowOnceTheShaderSettles() {
		world.start("Sea/main.frag");
		world.view.remembers = false;
		assertFalse(list().contains(text(R.string.state_save)));
		world.view.remembers = true;
		StateWorld.<ShaderViewManager.Listener>field(StateWorld.field(
				world.activity(), "shaderViewManager"), "listener")
				.onShaderSettled(true);
		world.work();
		assertTrue(titles().contains(text(R.string.state_save)));
	}

	@Test
	public void anUnsetGlobalIsToldOnceThePictureIsThere() throws IOException {
		world.write("Grey/main.frag", "float open_;\n" +
				"void main() { gl_FragColor = vec4(open_); }\n");
		world.start("Grey/main.frag");
		ShaderViewManager.Listener screen = StateWorld.field(StateWorld.field(
				world.activity(), "shaderViewManager"), "listener");
		assertEquals(List.of(), world.file().getProject().diagnostics());
		screen.onShaderSettled(true);
		world.work();
		assertEquals(List.of(1), world.file().getProject().diagnostics().stream()
				.map(ProjectDiagnostic::line).collect(Collectors.toList()));
	}

	// Of the sheet, opened.
	private List<String> list() {
		world.activity().findViewById(R.id.bar_names).performClick();
		world.work();
		world.activity().findViewById(R.id.sheet_more).performClick();
		return titles();
	}

	private List<String> titles() {
		List<String> titles = new ArrayList<>();
		for (int i = 0; i < rows().getChildCount(); ++i) {
			titles.add(rows().getChildAt(i).<TextView>findViewById(
					R.id.act_title).getText().toString());
		}
		return titles;
	}

	private void tap(int title) {
		rows().getChildAt(list().indexOf(text(title))).performClick();
		world.work();
	}

	private ViewGroup rows() {
		return world.activity().findViewById(R.id.list_acts);
	}

	private String text(int id) {
		return world.activity().getString(id);
	}
}
