package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;

// From the tap on Save to the file, whatever happens in between.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateSavingTest {
	private static final String STATE = StateActions.SUFFIX;

	@Rule
	public final StateWorld world = new StateWorld();
	@Rule
	public final TemporaryFolder elsewhere = new TemporaryFolder();
	// The key of the library.
	private String library;

	@Test
	public void whatRunsIsSavedBesideIt() throws Exception {
		world.start("Pond/main.frag");
		world.states().save();
		world.view.gives(States.of(5));
		world.work();
		assertEquals(List.of("Pond 1.state"), world.named("Pond", STATE));
		assertEquals(5, States.number(world.read("Pond/Pond 1.state")));
		assertEquals("Pond 1 saved", world.said());
	}

	@Test
	public void aTurnBeforeTheFrameSavesWithTheNextScreen()
			throws Exception {
		world.start("Pond/main.frag");
		world.states().save();
		var before = world.view;
		world.turn();
		// Its view goes with nothing to give.
		before.gives(null);
		world.work();
		assertEquals("", world.said());
		world.library().onFrame();
		world.library().onFrame();
		assertEquals(1, world.view.asked.size());
		world.view.gives(States.of(5));
		world.work();
		assertEquals(5, States.number(world.read("Pond/Pond 1.state")));
		assertEquals("Pond 1 saved", world.said());
	}

	@Test
	public void aFrameThatCameJustBeforeTheTurnIsSavedOnce()
			throws Exception {
		world.start("Pond/main.frag");
		world.states().save();
		world.view.gives(States.of(5));
		world.turn();
		world.library().onFrame();
		world.work();
		world.library().onFrame();
		world.work();
		assertEquals(List.of("Pond 1.state"), world.named("Pond", STATE));
		assertEquals(5, States.number(world.read("Pond/Pond 1.state")));
	}

	@Test
	public void theStateOfAnotherShaderDoesNotGetThisOnesName() {
		world.start("Pond/main.frag");
		world.states().save();
		world.open("Sea/main.frag");
		world.view.gives(States.of(5));
		world.work();
		assertEquals(List.of(), world.named("Pond", STATE));
		assertEquals(List.of(), world.named("Sea", STATE));
		assertEquals("Not saved: main.frag is not running", world.said());
		// And the next can be saved.
		world.states().save();
		world.view.gives(States.of(6));
		world.work();
		assertEquals(List.of("Sea 1.state"), world.named("Sea", STATE));
	}

	// Whatever runs then, or it would be saved when none thinks of it.
	@Test
	public void aSaveCutByATurnEndsOverAShaderWithoutAPast()
			throws Exception {
		world.write("Flat/main.frag", "void main() {}\n");
		world.start("Pond/main.frag");
		world.states().save();
		world.turn();
		world.view.remembers = false;
		world.open("Flat/main.frag");
		world.library().onFrame();
		assertEquals("Not saved: main.frag is not running", world.said());
		world.view.remembers = true;
		world.open("Pond/main.frag");
		world.library().onFrame();
		assertEquals(0, world.view.asked.size());
	}

	@Test
	public void aSaveCutByATurnEndsWhereItsShaderForgot() {
		world.start("Pond/main.frag");
		world.states().save();
		world.turn();
		world.view.remembers = false;
		world.library().onFrame();
		world.view.gives(null);
		world.work();
		assertEquals("Not saved: main.frag is not running", world.said());
	}

	// The copy is there, but no screen shows it with the state: the next
	// one says the answer again, with its Save a copy.
	@Test
	public void aTurnWhileACopyIsMadeOffersItAgain() {
		world.start("Pond/main.frag");
		world.copies();
		StateActions.Model model = StateWorld.field(world.states(), "model");
		model.answer(new StateActions.Answer(R.string.state_in_example, null,
				null, R.string.duplicate_shader,
				world.file().getProject().id(), null));
		world.work();
		world.activity().findViewById(
				com.google.android.material.R.id.snackbar_action)
				.performClick();
		world.view.gives(States.of(5));
		world.work();
		// Until the message is gone, which is told again by itself.
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		assertTrue(StateWorld.<Boolean>field(model, "told"));
		world.states().destroy();
		assertFalse(StateWorld.<Boolean>field(model, "told"));
		assertEquals(R.string.duplicate_shader, world.states().action());
	}

	// Megabytes, and the next copy is another's.
	@Test
	public void aFailedCopyLetsItsStateGo() {
		copy();
		world.view.gives(States.of(5));
		world.work();
		StateActions.Model model = StateWorld.field(world.states(), "model");
		assertNotNull(StateWorld.field(model, "carried"));
		StateWorld.<LibraryAdd>field(world.library(), "libraryAdd")
				.notCopied(Said.reason("the phone is full"));
		assertNull(StateWorld.field(model, "carried"));
	}

	@Test
	public void aCopyTakesTheStateAlong() throws Exception {
		int[] copies = copy();
		world.view.gives(States.of(5));
		world.work();
		assertEquals(1, copies[0]);
		copied();
		assertEquals(5, States.number(world.view.from.get(0)));
		world.view.started.get(0).onStarted(null);
		world.work();
		assertSaved();
	}

	@Test
	public void aTurnWhileTheCopyStartsStartsItAgain() throws Exception {
		copy();
		world.view.gives(States.of(5));
		world.work();
		copied();
		var before = world.view;
		world.turn();
		before.started.get(0).onStarted(States.overtaken());
		world.states().ran(world.file(), world.file().getProject().running());
		assertEquals(1, world.view.from.size());
		world.view.started.get(0).onStarted(null);
		world.work();
		assertSaved();
	}

	@Test
	public void aRefusedStateIsToldAndNothingIsCopied() {
		int[] copies = copy();
		world.view.refuses(States.tooLarge());
		world.work();
		assertEquals(0, copies[0]);
		assertEquals("This state is too large for the memory of this device.",
				world.said());
	}

	@Test
	public void aCopyWaitsForTheNextScreenToo() throws Exception {
		copy();
		world.turn();
		int[] copies = world.copies();
		world.library().onFrame();
		world.view.gives(States.of(5));
		world.work();
		assertEquals(1, copies[0]);
		copied();
		world.view.started.get(0).onStarted(null);
		world.work();
		assertSaved();
	}

	@Test
	public void theNextCopyDoesNotTakeTheStateOfTheLast() {
		copy();
		world.view.gives(States.of(5));
		world.work();
		world.states().copying();
		copied();
		assertEquals(List.of(), world.view.from);
	}

	// As the answer for an example does.
	// A copy is offered where nothing can be put beside what runs, which
	// is never in the library.
	private int[] copy() {
		world.start("Sea/main.frag");
		library = world.file().getProject().id();
		File pond = new File(elsewhere.getRoot(), "Lake/Pond");
		assertTrue(pond.mkdirs());
		try {
			Files.write(new File(pond, "main.frag").toPath(),
					StateWorld.PAST.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		world.open(world.openFolder(pond.getParentFile()), "Pond/main.frag");
		int[] copies = world.copies();
		ReflectionHelpers.callInstanceMethod(world.states(), "copy",
				ClassParameter.from(String.class,
						world.file().getProject().id()));
		return copies;
	}

	// Sea is the copy, which was told to run before it is shown.
	private void copied() {
		StateWorld.<ProjectHolds>field(world.library(), "holds").look(library,
				opened -> opened.project().runThisFile(
						ProjectPath.of("Sea/main.frag")));
		world.work();
		world.states().copied(library, ProjectPath.of("Sea/main.frag"));
		world.open(library, "Sea/main.frag");
	}

	private void assertSaved() throws Exception {
		assertEquals(5, States.number(world.read("Sea/Sea 1.state")));
		assertEquals(List.of(), world.named("Pond", STATE));
		assertEquals("Sea 1 saved", world.said());
	}
}
