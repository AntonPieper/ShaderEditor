package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.List;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderEngine;
import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.ShaderView;

// What the screen does with a shader's own Save and Open (se ask).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateAskTest {
	private static final String STATE = StateActions.SUFFIX;
	private static final String EXAMPLE = "First steps/GLES 3/main.frag";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void theScreenOffersItsStatesToTheShader() {
		world.start("Pond/main.frag");
		ShaderView view = world.activity().findViewById(R.id.preview);
		float slop = ReflectionHelpers.getField(view.getEngine(), "tapSlop");
		assertTrue(slop > 0);
	}

	@Test
	public void saveSavesAtOnceAsSaveStateDoes() throws Exception {
		world.start("Pond/main.frag");
		ask(true);
		world.view.gives(States.of(5));
		world.work();
		assertEquals(List.of("Pond 1.state"), world.named("Pond", STATE));
		assertEquals("Pond 1 saved", world.said());
	}

	@Test
	public void aNewTapSavesAgainWhileTheMessageShows() {
		world.start("Pond/main.frag");
		ask(true);
		world.view.gives(States.of(5));
		world.work();
		assertEquals("Pond 1 saved", message());
		ask(true);
		world.view.gives(States.of(6));
		world.work();
		assertEquals(List.of("Pond 1.state", "Pond 2.state"),
				world.named("Pond", STATE));
		// The newest has the message, and with it Rename.
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertEquals("Pond 2 saved", message());
		assertEquals("Pond 2 saved", world.said());
		assertEquals(R.string.nav_rename, world.states().action());
	}

	@Test
	public void noSecondFileUntilTheSaveBeforeIsDone() {
		world.start("Pond/main.frag");
		for (int i = 0; i < 20; ++i) {
			ask(true);
		}
		assertEquals(1, world.view.asked.size());
		world.view.gives(States.of(5));
		world.work();
		assertEquals(List.of("Pond 1.state"), world.named("Pond", STATE));
	}

	@Test
	public void anExampleSaysWhatSaveStateSaysThere() {
		world.start("Pond/main.frag");
		String[] examples = {null};
		new Projects(world.activity()).examples("Examples",
				key -> examples[0] = key);
		world.until(() -> examples[0] != null);
		world.open(examples[0], EXAMPLE);
		ask(true);
		assertEquals("Examples cannot be changed", world.said());
		assertEquals(0, world.view.asked.size());
	}

	@Test
	public void openWithNothingSavedSaysSo() {
		world.start("Pond/main.frag");
		ask(false);
		world.work();
		assertEquals("No saved states yet", message());
	}

	@Test
	public void openShowsTheSheetOfStates() throws Exception {
		world.write("Pond/Pond 1.state", States.file(5, "Pond/main.frag"));
		world.start("Pond/main.frag");
		ask(false);
		world.work();
		Object sheet = StateWorld.field(world.opening(), "sheet");
		assertTrue(sheet != null);
	}

	@Test
	public void aShaderWithNothingToSaveAsksForNothing() {
		world.start("Pond/main.frag");
		world.view.remembers = false;
		ask(true);
		ask(false);
		world.work();
		assertEquals(0, world.view.asked.size());
		assertEquals("", world.said());
	}

	@Test
	public void statesOpenedByTheShadersOwnButtonLeaveOneBefore()
			throws Exception {
		twoStates();
		openByButton(1, 10);
		openByButton(2, 11);
		assertEquals(1, befores());
	}

	// Also one that paints where it asks nothing, as a stroke does.
	@Test
	public void whatWasPaintedStaysTouchedThroughTheButtons()
			throws Exception {
		twoStates();
		finger(MotionEvent.ACTION_DOWN);
		finger(MotionEvent.ACTION_UP);
		openByButton(1, 10);
		finger(MotionEvent.ACTION_DOWN);
		finger(MotionEvent.ACTION_MOVE);
		finger(MotionEvent.ACTION_UP);
		openByButton(2, 11);
		assertEquals(2, befores());
	}

	private void twoStates() throws Exception {
		world.write("Pond/Pond 1.state", States.file(5, "Pond/main.frag"));
		world.write("Pond/Pond 2.state", States.file(6, "Pond/main.frag"));
		world.start("Pond/main.frag");
	}

	// A tap on Open, then on the tile of state i, while runs is what ran.
	private void openByButton(int i, int runs) {
		finger(MotionEvent.ACTION_DOWN);
		finger(MotionEvent.ACTION_UP);
		ask(false);
		int started = world.view.started.size();
		world.opening().open(
				ProjectPath.of("Pond/Pond " + i + ".state"));
		world.view.gives(States.of(runs));
		world.work();
		world.view.started.get(started).onStarted(null);
		world.work();
	}

	private void finger(int action) {
		MotionEvent event = MotionEvent.obtain(0, 0, action, 100, 100, 0);
		world.activity().findViewById(R.id.preview).dispatchTouchEvent(event);
		event.recycle();
	}

	private int befores() {
		return world.kept().left(ProjectPath.of("Pond/main.frag")).size();
	}

	private void ask(boolean save) {
		world.library().onAsk(save);
		world.work();
	}

	private String message() {
		View said = world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return said != null ? ((TextView) said).getText().toString() : "";
	}
}
