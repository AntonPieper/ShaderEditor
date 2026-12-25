package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.snackbar.Snackbar;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import org.robolectric.util.ReflectionHelpers;
import de.markusfisch.android.shadereditor.opengl.StateRefused;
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
		assertEquals(List.of(), world.kept().left(POND));
		started();
		assertEquals("Pond 1 opened", world.said());
		assertEquals(66, before());

		world.states().touched();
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
		world.states().touched();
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
		assertEquals(List.of(), world.kept().left(POND));
	}

	private static StateRefused sideways() {
		StateRefused refused = StateRefused.damaged();
		ReflectionHelpers.setField(refused, "turn",
				R.string.state_saved_upright);
		return refused;
	}

	@Test
	public void aStateOfTheOtherWayRoundSaysToTurn() throws Exception {
		open(SAVED, 66);
		world.view.started.get(0).onStarted(sideways());
		world.work();
		assertEquals("Pond 1 was saved upright. Turn the phone upright to " +
				"open it.", world.refusal());
	}

	@Test
	public void theUndoIsThereAgainOnceThePhoneIsTurnedBack()
			throws Exception {
		open(SAVED, 66);
		world.view.started.get(0).onStarted(null);
		world.work();
		world.turn();
		world.library().onFrame();
		world.work();
		// A tap on it, which takes the message away.
		Snackbar message = StateWorld.field(world.states(), "said");
		message.getView().findViewById(
				com.google.android.material.R.id.snackbar_action)
				.performClick();
		world.work();
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
		assertFalse(message.isShownOrQueued());
		world.view.gives(States.of(7));
		world.work();
		world.view.started.get(0).onStarted(sideways());
		world.work();
		assertEquals("Before was saved upright. Turn the phone upright to " +
				"open it.", world.refusal());

		world.turn();
		world.library().onFrame();
		world.work();
		assertNull(world.refusal());
		assertNotNull(StateWorld.field(world.states(), "said"));
		assertEquals(R.string.undo, world.states().action());
		world.states().act();
		world.view.gives(States.of(8));
		world.work();
		assertEquals(66, States.number(world.view.from.get(0)));
	}

	@Test
	public void aRefusalIsSaidUntilItIsRead() {
		open(ProjectPath.of("Pond/bad.state"), 66);
		String said = "This file holds no saved state of a shader.";
		assertEquals(said, world.refusal());
		assertEquals(List.of(), world.kept().left(POND));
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
	public void whatRunsIsSaidToBeTooLargeAndNotTheOther() {
		world.opening().open(SAVED);
		world.view.refuses(States.tooLarge());
		world.work();
		assertEquals("What runs could not be kept, so nothing was opened.",
				world.refusal());
		assertEquals(List.of(), world.view.from);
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

	@Test
	public void lookingThroughStatesLosesNothing() throws Exception {
		saveThree();
		world.states().touched();
		swap(1, 66);
		swap(2, 11);
		// It ran on for an hour, or by a tilt.
		swap(3, 50);
		assertEquals(List.of(50, 66), befores());
		assertEquals("Pond 3 opened", world.said());
		swapped(13, () -> world.states().act());
		assertEquals(50, last());
		assertEquals("Before opened", world.said());
		assertEquals(List.of(13, 50, 66), befores());
		swapped(14, () -> world.opening().openBefore(left(2)));
		assertEquals(66, last());
		assertEquals(List.of(14, 66), befores());
	}

	@Test
	public void ofWhatWasTouchedTheLastTwoAreKept() throws Exception {
		saveThree();
		world.states().touched();
		swap(1, 66);
		world.states().touched();
		swap(2, 11);
		assertEquals(List.of(11, 66), befores());
		// The app may end while the one opened runs: it stays.
		world.states().touched();
		swapped(12, () -> world.opening().openBefore(left(1)));
		assertEquals(66, last());
		assertEquals(List.of(12, 11, 66), befores());
		world.states().touched();
		swap(3, 67);
		assertEquals(List.of(67, 12), befores());
	}

	@Test
	public void whatHasJustBegunPushesOutNoTouchedOne() throws Exception {
		saveThree();
		world.states().touched();
		swap(1, 66);
		for (int i = 0; i < 3; ++i) {
			world.states().touched();
			world.open("Sea/main.frag");
			world.open(POND.toString());
			swap(1, 100 + i);
		}
		assertEquals(List.of(102, 66), befores());
	}

	@Test
	public void aTurnGoesOnWithATouchedOneAndAnEditBeginsAnew()
			throws Exception {
		saveThree();
		world.states().touched();
		world.turn();
		world.work();
		swap(1, 66);
		world.states().touched();
		world.states().ran(world.file(), POND);
		world.states().ran(world.file(), POND);
		swap(2, 11);
		swap(3, 12);
		assertEquals(List.of(12, 66), befores());
	}

	// Its Undo would do nothing there.
	@Test
	public void theAnswerGoesOnceAnotherShaderRuns() {
		open(SAVED, 66);
		started();
		Snackbar said = StateWorld.field(world.states(), "said");
		assertTrue(said.isShownOrQueued());
		world.open("Sea/main.frag");
		// The time it fades for.
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
		assertFalse(said.isShownOrQueued());
	}

	// Its shader was renamed or deleted, and which is not known.
	@Test
	public void theNameOfAShaderThatIsGoneIsSaid() throws Exception {
		world.write("Pond/Reef 1.state", States.file(4, "Pond/Reef.frag"));
		world.opening().choose(false);
		world.work();
		BottomSheetDialog sheet = StateWorld.field(world.opening(), "sheet");
		RecyclerView tiles = sheet.findViewById(R.id.states);
		List<String> names = new ArrayList<>();
		for (int i = 0; i < tiles.getChildCount(); ++i) {
			names.add(tiles.getChildAt(i).<TextView>findViewById(
					R.id.state_name).getText().toString());
		}
		Collections.sort(names);
		assertEquals(List.of("Pond 1", "Reef 1, saved from Reef", "bad"),
				names);
		swapped(66, () -> world.opening().open(
				ProjectPath.of("Pond/Reef 1.state")));
		assertEquals(4, last());
		assertEquals("Reef 1, saved from Reef", world.said());
	}

	@Test
	public void aTurnBeforeTheSwapEndsItWhereItsShaderForgot() {
		world.opening().open(SAVED);
		world.turn();
		world.view.remembers = false;
		world.library().onFrame();
		assertEquals(1, world.view.asked.size());
		world.turn();
		world.view.remembers = false;
		world.open("Sea/main.frag");
		world.library().onFrame();
		assertFalse(world.opening().isBusy());
		assertEquals(List.of(), world.view.asked);
	}

	private void saveThree() throws Exception {
		for (int i = 1; i < 4; ++i) {
			world.write("Pond/Pond " + i + ".state",
					States.file(i, POND.toString()));
		}
	}

	private long left(int i) {
		return world.kept().left(POND).get(i);
	}

	// The app ended while what ran was written.
	@Test
	public void aCutOneDoesNotTakeThePlaceOfAWholeOne() throws Exception {
		open(SAVED, 66);
		started();
		File place = new File(world.activity().getFilesDir(),
				"library/before").listFiles()[0];
		Files.write(new File(place, "aside.tmp").toPath(),
				new byte[]{0, 0, 0, 0, 1, 2});
		world.opening().look(() -> {
		});
		world.work();
		assertEquals(List.of(66), befores());
	}

	// The app ended between the swap and what follows it.
	@Test
	public void whatWasPutAsideIsBeforeAtTheNextStart() throws Exception {
		world.kept().put(POND, out -> ShaderStateFile.write(States.of(8),
				"", out), null, true);
		assertEquals(List.of(), world.kept().left(POND));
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
			world.opening().openBefore(world.kept().left(POND).get(0));
			world.view.gives(States.of(7));
			world.work();
			assertEquals(DAMAGED, world.refusal());
			AlertDialog says = StateWorld.field(world.opening(), "says");
			assertEquals(View.GONE, says.getButton(
					DialogInterface.BUTTON_NEGATIVE).getVisibility());
			says.dismiss();
			world.work();
		}
	}

	private static File file(File folder) {
		return folder.listFiles()[0].listFiles((place, name) ->
				name.matches("\\d+\\.idle"))[0];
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
		return befores().get(0);
	}

	private List<Integer> befores() throws Exception {
		List<Integer> numbers = new ArrayList<>();
		for (long left : world.kept().left(POND)) {
			try (var in = world.kept().read(POND, left)) {
				numbers.add(States.number(ShaderStateFile.read(in)));
			}
		}
		return numbers;
	}

	// Pond i starts while runs is what ran.
	private void swap(int i, int runs) {
		swapped(runs, () -> world.opening().open(
				ProjectPath.of("Pond/Pond " + i + ".state")));
	}

	private void swapped(int runs, Runnable open) {
		int started = world.view.started.size();
		open.run();
		world.view.gives(States.of(runs));
		world.work();
		world.view.started.get(started).onStarted(null);
		world.work();
	}

	private int last() {
		return States.number(world.view.from.get(
				world.view.from.size() - 1));
	}
}
