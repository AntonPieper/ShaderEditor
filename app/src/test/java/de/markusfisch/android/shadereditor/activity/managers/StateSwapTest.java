package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.opengl.ShaderStateFile;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// From the tap on a state to the one that runs, whatever happens in
// between: what ran is never lost.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateSwapTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final ProjectPath SAVED =
			ProjectPath.of("Pond/Pond 1.state");
	private static final String DAMAGED = "This state is damaged or was " +
			"cut short. It cannot be opened.";

	@Rule
	public final StateWorld world = new StateWorld();
	@Rule
	public final TemporaryFolder elsewhere = new TemporaryFolder();

	@Before
	public void save() throws Exception {
		world.write(SAVED.toString(), States.file(5, POND.toString()));
		world.write("Pond/bad.state", new byte[]{1});
		world.start(POND.toString());
	}

	@Test
	public void whatRanIsBeforeAndUndoSwapsThemBack() throws Exception {
		open(SAVED, 66);
		assertEquals(5, States.number(world.view.from.get(0)));
		// Not before the other has started.
		assertEquals(0, world.kept().left(POND));
		started();
		assertEquals("Pond 1 opened", world.said());
		assertEquals(66, before());

		world.states().act();
		world.view.gives(States.of(7));
		world.work();
		assertEquals(66, States.number(world.view.from.get(1)));
		world.view.started.get(1).onStarted(null);
		world.work();
		assertEquals("Before opened", world.said());
		assertEquals(7, before());
	}

	@Test
	public void aTurnRightAfterTheSwapKeepsWhatRan() throws Exception {
		open(SAVED, 66);
		world.view.started.get(0).onStarted(null);
		world.turn();
		world.library().onFrame();
		world.work();
		assertEquals(66, before());
		assertEquals("Pond 1 opened", world.said());
		assertEquals(List.of(), world.view.asked);
	}

	@Test
	public void aTurnBeforeTheSwapOpensItInTheNextScreen()
			throws Exception {
		world.opening().open(SAVED);
		world.turn();
		reopened(1);
		// And while the engine has it, which its view tells then.
		world.opening().open(SAVED);
		world.view.gives(States.of(2));
		world.work();
		var before = world.view;
		world.turn();
		before.started.get(1).onStarted(States.overtaken());
		reopened(3);
		assertNull(world.refusal());
	}

	private void reopened(int ran) throws Exception {
		world.library().onFrame();
		world.view.gives(States.of(ran));
		world.work();
		assertEquals(5, States.number(world.view.from.get(0)));
		started();
		assertEquals(ran, before());
		assertEquals("Pond 1 opened", world.said());
	}

	@Test
	public void anotherFolderMeanwhileDoesNotGetIt() throws Exception {
		File other = new File(elsewhere.newFolder("Lake"), "Pond");
		assertTrue(other.mkdirs());
		Files.write(new File(other, "main.frag").toPath(),
				StateWorld.PAST.getBytes(StandardCharsets.UTF_8));
		String key = world.openFolder(other.getParentFile());
		world.opening().open(SAVED);
		world.open(key, POND.toString());
		world.view.gives(States.of(66));
		world.work();
		assertEquals(List.of(), world.view.from);
		assertNull(world.refusal());
		assertFalse(world.opening().isBusy());
		assertEquals(0, world.kept().left(POND));
	}

	@Test
	public void aRefusalIsSaidUntilItIsRead() {
		open(ProjectPath.of("Pond/bad.state"), 66);
		String said = "This file holds no saved state of a shader.";
		assertEquals(said, world.refusal());
		assertEquals(0, world.kept().left(POND));
		assertEquals(List.of(), world.view.from);
		world.turn();
		world.work();
		assertEquals(said, world.refusal());
		AlertDialog says = StateWorld.field(world.opening(), "says");
		says.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		world.work();
		world.turn();
		world.work();
		assertNull(world.refusal());
	}

	@Test
	public void theStateOfAnotherShaderIsRefusedByName() throws Exception {
		world.write("Pond/Pond 2.state", States.file(5, "Sea/main.frag"));
		open(ProjectPath.of("Pond/Pond 2.state"), 66);
		assertEquals("“Pond 2” was saved from Sea and cannot run here.",
				world.refusal());
		assertEquals(List.of(), world.view.from);
	}

	@Test
	public void aFileThatIsGoneIsNoRawReason() {
		open(ProjectPath.of("Pond/gone.state"), 66);
		assertEquals("The file could not be read. It may have been moved " +
				"or deleted.", world.refusal());
	}

	// The app ended between the swap and what follows it.
	@Test
	public void whatWasPutAsideIsBeforeAtTheNextStart() throws Exception {
		world.kept().put(POND, out -> ShaderStateFile.write(States.of(8),
				"", out), null);
		assertEquals(0, world.kept().left(POND));
		world.opening().look(() -> {
		});
		world.work();
		assertEquals(8, before());
		assertTrue(world.opening().hasFound());
	}

	@Test
	public void aCutBeforeIsDamagedAndNoCrash() throws Exception {
		open(SAVED, 66);
		started();
		File file = file(new File(world.activity().getFilesDir(),
				"library/before"));
		for (byte[] bytes : new byte[][]{{}, {0, 0, 0, 9, 1},
				{-1, -1, -1, -1}}) {
			Files.write(file.toPath(), bytes);
			open(null, 7);
			assertEquals(DAMAGED, world.refusal());
			AlertDialog says = StateWorld.field(world.opening(), "says");
			assertEquals(View.GONE, says.getButton(
					DialogInterface.BUTTON_NEGATIVE).getVisibility());
			says.dismiss();
			world.work();
		}
	}

	private static File file(File folder) {
		return new File(folder.listFiles()[0], "state");
	}

	// The swap is asked of the engine, unless it is refused.
	private void open(ProjectPath path, int runs) {
		world.opening().open(path);
		world.view.gives(States.of(runs));
		world.work();
	}

	private void started() {
		world.view.started.get(0).onStarted(null);
		world.work();
	}

	private int before() throws Exception {
		try (var in = world.kept().read(POND)) {
			return States.number(ShaderStateFile.read(in));
		}
	}
}
