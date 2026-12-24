package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// A tap on a saved state in the drawer: its shader runs, and goes on from
// it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateTapTest {
	@Rule
	public final StateWorld world = new StateWorld();

	// main.frag reads rain.frag, so by itself nothing but main.frag runs.
	@Before
	public void files() throws Exception {
		world.write("Pond/main.frag", "#pragma se input \"rain.frag\"\n" +
				"uniform sampler2D rain;\n" +
				"void main() { gl_FragColor = texture2D(rain, vec2(0.0)); }\n");
		world.write("Pond/rain.frag", StateWorld.PAST);
		world.write("Reef/main.frag", StateWorld.PAST);
		world.write("Pond/rain 1.state", States.file(5, "Pond/rain.frag"));
		world.write("Sea/Sea 1.state", States.file(6, "Sea/main.frag"));
		world.write("Sea/bad.state", new byte[]{1});
		world.write("Sea/theirs.state", States.file(7, "Pond/main.frag"));
	}

	@Test
	public void theShaderItIsFromRunsAndGoesOnFromIt() {
		world.start("Pond/main.frag");
		tap("Sea/Sea 1.state");
		assertRuns("Sea/main.frag", 6);
		world.view.started.get(0).onStarted(null);
		world.work();
		assertEquals("Sea 1 opened", world.said());
		// Nothing of it ran before.
		assertEquals(0, world.states().action());
	}

	// Another is opened before its shader drew.
	@Test
	public void onlyItsOwnShaderGetsIt() {
		world.start("Pond/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.work();
		assertEquals("Sea/main.frag", world.shown());
		world.open("Reef/main.frag");
		world.library().onFrame();
		world.work();
		world.open("Sea/main.frag");
		world.library().onFrame();
		world.work();
		assertEquals(List.of(), world.view.from);
		assertFalse(world.opening().isBusy());
	}

	@Test
	public void theStateOfAPassRunsThatPassItself() {
		world.start("Pond/main.frag");
		tap("Pond/rain 1.state");
		assertRuns("Pond/rain.frag", 5);
	}

	@Test
	public void theStateOfAPassOfAnotherFolderDoesToo() {
		world.start("Sea/main.frag");
		tap("Pond/rain 1.state");
		assertRuns("Pond/rain.frag", 5);
	}

	@Test
	public void whereItsShaderRunsWhatRanIsKept() {
		world.start("Sea/main.frag");
		tap("Sea/Sea 1.state");
		assertEquals(List.of(), world.view.from);
		world.view.gives(States.of(1));
		world.work();
		world.view.started.get(0).onStarted(null);
		world.work();
		assertEquals("Sea 1 opened", world.said());
		assertEquals(R.string.undo,
				world.states().action());
	}

	@Test
	public void aRefusedOneLeavesWhatRuns() {
		world.start("Pond/main.frag");
		tap("Sea/bad.state");
		assertEquals("This file holds no saved state of a shader.",
				world.refusal());
		assertEquals("Pond/main.frag", world.shown());
	}

	@Test
	public void oneOfAnotherShaderIsRefused() {
		world.start("Sea/main.frag");
		tap("Sea/theirs.state");
		assertEquals("“theirs” was saved from Pond and cannot run here.",
				world.refusal());
		assertEquals(List.of(), world.view.asked);
	}

	@Test
	public void aTurnWhileItIsReadOpensItInTheNextScreen() {
		world.start("Pond/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.turn();
		world.work();
		world.library().onFrame();
		world.work();
		world.library().onFrame();
		world.work();
		assertRuns("Sea/main.frag", 6);
		assertNull(world.refusal());
	}

	// It began only over a shader with a past, whenever that was.
	@Test
	public void aTurnOverAShaderWithoutAPastDoesNotKeepItForLater() {
		world.start("Pond/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.turn();
		world.view.remembers = false;
		world.work();
		world.library().onFrame();
		world.work();
		assertEquals("Sea/main.frag", world.shown());
		world.library().onFrame();
		world.work();
		assertRuns("Sea/main.frag", 6);
	}

	@Test
	public void aSaveCutByATurnDoesNotBlockTheDrawer() {
		world.start("Pond/main.frag");
		world.states().save();
		world.turn();
		world.view.remembers = false;
		world.open("Reef/main.frag");
		world.library().onFrame();
		world.view.asked.clear();
		tap("Sea/Sea 1.state");
		assertEquals("Sea/main.frag", world.shown());
	}

	private String key() {
		return world.file().getProject().id();
	}

	// Its shader draws, if it is another one.
	private void tap(String path) {
		world.states().openFile(key(), ProjectPath.of(path));
		world.work();
		world.library().onFrame();
		world.work();
	}

	private void assertRuns(String shader, int state) {
		assertEquals(shader, world.shown());
		assertEquals(shader, world.file().getProject().running().toString());
		assertEquals(1, world.view.from.size());
		assertEquals(state, States.number(world.view.from.get(0)));
	}
}
