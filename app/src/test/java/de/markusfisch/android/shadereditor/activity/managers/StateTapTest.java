package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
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
		leaves(3);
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

	// It took seconds to compile, and nobody waited.
	@Test
	public void goingBackBeforeItDrewGivesTheTapUp() {
		world.start("Reef/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		leaves(3);
		assertEquals("Sea/main.frag", world.shown());
		world.open("Reef/main.frag");
		world.library().onFrame();
		world.work();
		assertFalse(world.opening().isBusy());
		int asked = world.view.asked.size();
		world.states().save();
		assertEquals(asked + 1, world.view.asked.size());
		world.turn();
		world.work();
		world.library().onFrame();
		world.work();
		assertEquals("Reef/main.frag", world.shown());
	}

	// The picture goes on where it was, so nothing begins anew.
	@Test
	public void aLookAtAPageLeavesWhatRunsTouched() throws Exception {
		world.write("Sea/README.md", "Sea");
		world.start("Sea/main.frag");
		world.states().touched();
		StateWorld.<ProjectFileManager>field(world.library(), "files").open(
				key(), ProjectPath.of("Sea/README.md"), false);
		world.until(() -> "Sea/README.md".equals(world.shown()));
		world.work();
		world.open("Sea/main.frag");
		StateActions.Model model = StateWorld.field(world.states(), "model");
		assertEquals(true, StateWorld.field(model.opening, "touched"));
	}

	// Behind the text of a page no picture shows.
	@Test
	public void aTapWhileAPageIsReadShowsItsShader() throws Exception {
		world.write("Sea/README.md", "Sea");
		world.start("Sea/main.frag");
		StateWorld.<ProjectFileManager>field(world.library(), "files").open(
				key(), ProjectPath.of("Sea/README.md"), false);
		world.until(() -> "Sea/README.md".equals(world.shown()));
		world.work();
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		leaves(3);
		assertRuns("Sea/main.frag", 6);
	}

	@Test
	public void whatRanInTheOtherShaderIsItsBefore() throws Exception {
		world.start("Reef/main.frag");
		world.states().touched();
		tap("Sea/Sea 1.state");
		assertEquals(List.of(1), befores("Reef/main.frag"));
		world.view.started.get(0).onStarted(null);
		world.work();
		assertEquals(0, world.states().action());
		assertEquals(List.of(), befores("Sea/main.frag"));
	}

	// Nothing is lost for a state that is not opened then.
	@Test
	public void whereWhatRunsCannotBeKeptItRunsOn() {
		world.start("Reef/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.work();
		world.view.refuses(States.tooLarge());
		world.work();
		assertEquals("Reef/main.frag", world.shown());
		assertFalse(world.opening().isBusy());
		assertNotNull(world.refusal());
	}

	@Test
	public void anotherShaderOpenedWhileItIsTakenStays() throws Exception {
		world.write("Lake/main.frag", StateWorld.PAST);
		world.start("Reef/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.work();
		var asked = world.view.asked.get(0);
		world.open("Lake/main.frag");
		asked.onState(States.of(1), null, null);
		world.work();
		assertEquals("Lake/main.frag", world.shown());
		assertFalse(world.opening().isBusy());
		assertEquals(List.of(), world.kept().left(
				ProjectPath.of("Lake/main.frag")));
	}

	@Test
	public void aTurnWhileItIsTakenOpensItInTheNextScreen() throws Exception {
		world.start("Reef/main.frag");
		world.states().touched();
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.work();
		world.turn();
		world.library().onFrame();
		leaves(4);
		world.library().onFrame();
		world.work();
		assertRuns("Sea/main.frag", 6);
		assertEquals(List.of(4), befores("Reef/main.frag"));
	}

	// The phone was full, and has room again.
	@Test
	public void aRefusedTapLeavesWhatRunsTouched() throws Exception {
		world.start("Reef/main.frag");
		world.states().touched();
		// Nothing can be put where a file is.
		File folder = new File(world.activity().getFilesDir(),
				"library/before");
		Files.write(folder.toPath(), new byte[0]);
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		leaves(66);
		assertEquals("Reef/main.frag", world.shown());
		assertNotNull(world.refusal());
		assertTrue(folder.delete());
		world.write("Reef/Reef 1.state", States.file(1, "Reef/main.frag"));
		for (int i = 0; i < 2; ++i) {
			world.opening().open(ProjectPath.of("Reef/Reef 1.state"));
			leaves(66 + i);
			world.view.started.get(i).onStarted(null);
			world.work();
		}
		assertEquals(List.of(67, 66), befores("Reef/main.frag"));
		world.opening().open(ProjectPath.of("Reef/Reef 1.state"));
		leaves(68);
		world.view.started.get(2).onStarted(null);
		world.work();
		assertEquals(List.of(68, 66), befores("Reef/main.frag"));
	}

	@Test
	public void aShaderThatCannotBeOpenedEndsTheTap() throws Exception {
		world.write("Sea/main.frag", new byte[]{0, 1, (byte) 0xff, 0, 2});
		world.start("Reef/main.frag");
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		leaves(66);
		assertEquals("Reef/main.frag", world.shown());
		assertEquals("Reef/main.frag",
				world.file().getProject().running().toString());
		assertFalse(world.opening().isBusy());
		int asked = world.view.asked.size();
		world.states().save();
		assertEquals(asked + 1, world.view.asked.size());
	}

	@Test
	public void aShaderThatRemembersNothingIsJustLeft() {
		world.start("Reef/main.frag");
		world.view.remembers = false;
		world.states().openFile(key(), ProjectPath.of("Sea/Sea 1.state"));
		world.work();
		assertEquals(List.of(), world.view.asked);
		assertEquals("Sea/main.frag", world.shown());
	}

	// Undo opens what a tap started, over which was painted.
	@Test
	public void undoOverATappedStateKeepsWhatRan() throws Exception {
		world.write("Sea/Sea 2.state", States.file(8, "Sea/main.frag"));
		world.start("Pond/main.frag");
		tap("Sea/Sea 1.state");
		world.view.started.get(0).onStarted(null);
		world.work();
		tap("Sea/Sea 2.state");
		leaves(61);
		world.view.started.get(1).onStarted(null);
		world.work();
		world.states().touched();
		world.states().act();
		leaves(77);
		world.view.started.get(2).onStarted(null);
		world.work();
		assertEquals(61, States.number(world.view.from.get(2)));
		assertEquals(List.of(77, 61), befores("Sea/main.frag"));
	}

	@Test
	public void theStateOfAPassRunsThatPassItself() {
		world.start("Pond/main.frag");
		world.states().openFile(key(), ProjectPath.of("Pond/rain 1.state"));
		leaves(1);
		world.library().onFrame();
		world.work();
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
		leaves(1);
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

	// What runs is taken, once it was asked for.
	private void leaves(int number) {
		world.work();
		world.view.gives(States.of(number));
		world.work();
	}

	private List<Integer> befores(String shader) throws Exception {
		ProjectPath path = ProjectPath.of(shader);
		List<Integer> numbers = new ArrayList<>();
		for (long left : world.kept().left(path)) {
			try (var in = world.kept().read(path, left)) {
				numbers.add(States.number(ShaderStateFile.read(in)));
			}
		}
		return numbers;
	}

	// What another shader ran is taken, as 1, and the one tapped draws.
	private void tap(String path) {
		String folder = path.substring(0, path.indexOf('/'));
		boolean leaves = !world.shown().startsWith(folder) &&
				world.view.remembers;
		world.states().openFile(key(), ProjectPath.of(path));
		world.work();
		if (leaves && world.view.asked.size() > 0) {
			leaves(1);
		}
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
