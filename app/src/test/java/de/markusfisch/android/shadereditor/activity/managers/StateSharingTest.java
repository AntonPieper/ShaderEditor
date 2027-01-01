package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Process;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import androidx.preference.PreferenceManager;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.Leftovers;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.project.Worlds;
import de.markusfisch.android.shadereditor.project.Zips;

// A state is given away by its button and comes in again.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateSharingTest {
	private static final String KEEPS = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" + StateWorld.PAST;
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final String NAME = "Pond/main.frag\ngl_FragColor 4x2 RGBA8";
	private static final String THERE =
			"Pond was there already and stayed as it is";

	@Rule
	public final StateWorld world = new StateWorld();
	// The tile of the state that is sent.
	private byte[] shot;

	@Test
	public void itJoinsTheShaderItCameFromAndUndoTakesItBack()
			throws Exception {
		File zip = shared();
		// Painted on since.
		keep(new byte[]{2});
		takeIn(zip);
		assertEquals(2, states().size());
		assertEquals("State added: Pond 2", message());
		assertEquals(2, kept().running(open()));
		assertEquals(Map.of(NAME, KeptStore.Value.of(new byte[]{1})),
				kept().values(open(), 2));
		action().performClick();
		settle();
		assertEquals(1, states().size());
		assertEquals(1, kept().running(open()));
		assertEquals(Map.of(NAME, KeptStore.Value.of(new byte[]{2})),
				kept().values(open(), 1));
	}

	@Test
	public void theOneThatRanHasItsPictureOfThen() throws Exception {
		File zip = shared();
		keep(new byte[]{2});
		world.view.thumbnail = png(8);
		takeIn(zip);
		assertEquals(2, kept().running(open()));
		assertArrayEquals(png(8), kept().picture(open(), 1));
	}

	@Test
	public void theSameAsAnEarlierStateIsGoneBackToWithUndo()
			throws Exception {
		File zip = shared();
		press(0);
		keep(new byte[]{2});
		kept().name(open(), 1, "Calm");
		takeIn(zip);
		assertEquals(1, kept().running(open()));
		assertEquals(2, states().size());
		assertEquals("Back to Calm", message());
		action().performClick();
		settle();
		assertEquals(2, kept().running(open()));
		assertEquals(2, states().size());
	}

	@Test
	public void ofTwoThatHoldItTheOneThatRunsStays() throws Exception {
		File zip = shared();
		press(0);
		keep(new byte[]{1});
		takeIn(zip);
		assertEquals(2, kept().running(open()));
		assertEquals(THERE, message());
	}

	@Test
	public void theSameOverTheSameSaysThatItIsThere() throws Exception {
		File zip = shared();
		takeIn(zip);
		assertEquals(1, states().size());
		assertEquals(THERE, message());
	}

	@Test
	public void itBringsItsShaderWhereThatIsNotThere() throws Exception {
		File zip = shared();
		world.open("Sea/main.frag");
		File main = new File(world.library, "Pond/main.frag");
		main.delete();
		main.getParentFile().delete();
		takeIn(zip);
		until(() -> "Pond/main.frag".equals(world.shown()));
		assertEquals(KEEPS, new String(Files.readAllBytes(main.toPath())));
		assertEquals(Map.of(NAME, KeptStore.Value.of(new byte[]{1})),
				kept().values(open(), 1));
		assertEquals("Shader added with its state: Pond", message());
	}

	@Test
	public void theSheetOfAppsSaysWhatGoesAlong() throws Exception {
		shared();
		Intent chooser = Shadows.shadowOf(world.activity())
				.getNextStartedActivity();
		String says = "Shader with the state “Pond”";
		assertEquals(says, chooser.getStringExtra(Intent.EXTRA_TITLE));
		assertEquals(says, chooser.getStringExtra(
				Intent.EXTRA_METADATA_TEXT));
	}

	// The list would draw it at each opening, and end the app each time.
	@Test
	public void aTileLargerThanAnyIsLeftOut() throws Exception {
		shot = png(1025);
		File large = shared();
		keep(new byte[]{2});
		takeIn(large);
		assertEquals(2, kept().running(open()));
		assertNull(kept().picture(open(), 2));
	}

	@Test
	public void aTileGoesAlong() throws Exception {
		shot = png(144);
		File zip = shared();
		keep(new byte[]{2});
		takeIn(zip);
		assertArrayEquals(shot, kept().picture(open(), 2));
	}

	// It is a ZIP like any other then: a folder is chosen for it.
	@Test
	public void aStateThatOnlyTheListNamesIsNone() throws Exception {
		world.start("Pond/main.frag");
		String list = ".shadereditor/state/list";
		byte[] zip = new Zips().add("Lake/main.frag", KEEPS)
				.add(list, "x").end();
		// The entry itself has another name than the list at the end says.
		int at = new String(zip, StandardCharsets.ISO_8859_1).indexOf(list);
		zip[at + list.length() - 1] = 'x';
		File file = File.createTempFile("state", ".zip");
		Files.write(file.toPath(), zip);
		send(file);
		ZipOpening opening = StateWorld.field(StateWorld.field(
				world.library(), "drawer"), "zips");
		// The ZIP is looked into, and its name looked up, on threads no round
		// waits for.
		world.until(opening::isChoosing);
	}

	@Test
	public void whereTheStateCannotBeWrittenItSaysThatTheShaderIsThere()
			throws Exception {
		File zip = shared();
		world.open("Sea/main.frag");
		File main = new File(world.library, "Pond/main.frag");
		main.delete();
		main.getParentFile().delete();
		KeptStore store = kept();
		File kept = StateWorld.<File>field(StateWorld.field(store, "places"),
				"folder");
		remove(kept);
		Files.write(kept.toPath(), new byte[0]);
		takeIn(zip);
		until(() -> "Pond/main.frag".equals(world.shown()));
		assertEquals("The shader was added without its state. The phone may " +
				"be full.", message());
	}

	private static void remove(File file) {
		File[] inside = file.listFiles();
		for (File one : inside != null ? inside : new File[0]) {
			remove(one);
		}
		file.delete();
	}

	private static byte[] png(int side) {
		var out = new ByteArrayOutputStream();
		Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).compress(
				Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}

	// Pond with one state, sent by its button.
	private File shared() throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep(new byte[]{1});
		if (shot != null) {
			kept().setPicture(open(), 1, shot);
		}
		world.view.marked = Set.of(NAME);
		press(2);
		File shared = new File(world.activity().getCacheDir(), "share");
		File copy = File.createTempFile("state", ".zip");
		Files.write(copy.toPath(), Files.readAllBytes(
				zipIn(shared).toPath()));
		return copy;
	}

	// Named with its size, with nothing made, and the shader goes alone.
	@Test
	public void aWorldTooLargeIsSaidAndItsShaderGoesAlone() throws Exception {
		large(5, 210 << 20);
		var before = kept().values(open(), 1);
		press(2);
		var sheet = latest();
		assertEquals(List.of("Share Pond", "Shader with the state “Pond”\n" +
				"1.1 GB, too much for one file"), lines(sheet));
		assertNothingMade();
		assertEquals("Share without the state", button(sheet).getText()
				.toString());
		button(sheet).performClick();
		settle();
		Intent chooser = Shadows.shadowOf(world.activity())
				.getNextStartedActivity();
		assertNull(chooser.getStringExtra(Intent.EXTRA_METADATA_TEXT));
		assertEquals(KEEPS, chooser.<Intent>getParcelableExtra(
				Intent.EXTRA_INTENT).getStringExtra(Intent.EXTRA_TEXT));
		assertEquals(before, kept().values(open(), 1));
		assertEquals(1, states().size());
		assertFalse(sheet.isShowing());
	}

	// Small ones, but more than can arrive.
	@Test
	public void tooManyPagesAreTooMuchToo() throws Exception {
		large((1 << 14) + 1, 3);
		press(2);
		assertEquals("Shader with the state “Pond”\n" +
				"The world has too many parts", lines(latest()).get(1));
		assertNothingMade();
	}

	@Test
	public void theSheetStaysThroughATurnUntilItIsPutAway() throws Exception {
		large(5, 210 << 20);
		press(2);
		var first = latest();
		world.turn();
		settle();
		var again = latest();
		assertNotSame(first, again);
		assertTrue(again.isShowing());
		assertEquals(lines(first), lines(again));
		button(again).performClick();
		settle();
		assertEquals(KEEPS, Shadows.shadowOf(world.activity())
				.getNextStartedActivity()
				.<Intent>getParcelableExtra(Intent.EXTRA_INTENT)
				.getStringExtra(Intent.EXTRA_TEXT));
		press(2);
		again = latest();
		again.cancel();
		settle();
		world.turn();
		settle();
		assertSame(again, latest());
		assertFalse(again.isShowing());
	}

	@Test
	public void noSheetComesOverAShaderThatTookOver() throws Exception {
		large(5, 210 << 20);
		world.view.hold = true;
		press(2);
		var done = world.view.done;
		world.view.hold = false;
		var before = latest();
		world.open("Sea/main.frag");
		done.run();
		settle();
		assertSame(before, latest());
	}

	@Test
	public void theSheetClosesWhenAnotherShaderTakesOver() throws Exception {
		large(5, 210 << 20);
		press(2);
		var sheet = latest();
		world.open("Sea/main.frag");
		settle();
		assertFalse(sheet.isShowing());
		world.turn();
		settle();
		assertSame(sheet, latest());
	}

	@Test
	public void aTapWhileSomethingElseIsSharedKeepsTheSheet()
			throws Exception {
		large(5, 210 << 20);
		press(2);
		var sheet = latest();
		Object share = StateWorld.field(world.library(), "share");
		ReflectionHelpers.setField(share, "sharing", true);
		button(sheet).performClick();
		settle();
		assertTrue(sheet.isShowing());
		ReflectionHelpers.setField(share, "sharing", false);
		button(sheet).performClick();
		settle();
		assertFalse(sheet.isShowing());
		assertEquals(Intent.ACTION_CHOOSER, Shadows.shadowOf(world.activity())
				.getNextStartedActivity().getAction());
	}

	// It says something, and there is nothing to do with it.
	@Test
	public void theRowIsReadAsALine() throws Exception {
		large(5, 210 << 20);
		press(2);
		lines(latest());
		RecyclerView list = latest().findViewById(R.id.share_list);
		var info = list.getChildAt(1).createAccessibilityNodeInfo();
		assertFalse(info.isClickable());
		assertFalse(info.isCheckable());
		assertEquals("android.widget.TextView", info.getClassName().toString());
	}

	// While it is written the dialog stands; Cancel sends and leaves nothing.
	@Test
	public void cancelledWhileItIsWrittenNothingIsSentOrLeft()
			throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep(new byte[]{1});
		world.view.marked = Set.of(NAME);
		world.view.hold = true;
		press(2);
		cancel("Writing the state…");
		world.view.done.run();
		settle();
		assertNothingMade();
	}

	@Test
	public void cancelledWhileItIsTakenInNoStateComesOfIt() throws Exception {
		File zip = shared();
		keep(new byte[]{2});
		world.view.hold = true;
		send(zip);
		world.until(() -> world.view.done != null);
		var done = world.view.done;
		cancel("Taking in the state…");
		world.view.hold = false;
		done.run();
		settle();
		assertEquals(1, states().size());
		assertEquals(Map.of(NAME, KeptStore.Value.of(new byte[]{2})),
				kept().values(open(), 1));
		assertNothingUnpacked();
	}

	// The shader is whole by then and stays, without a state.
	@Test
	public void cancelledAfterTheShaderWasAddedItHasNoState()
			throws Exception {
		File zip = shared();
		world.open("Sea/main.frag");
		File main = new File(world.library, "Pond/main.frag");
		main.delete();
		main.getParentFile().delete();
		remove(StateWorld.<File>field(StateWorld.field(kept(), "places"),
				"folder"));
		world.view.hold = true;
		send(zip);
		world.until(() -> world.view.done != null);
		var done = world.view.done;
		cancel("Taking in the state…");
		world.view.hold = false;
		done.run();
		settle();
		until(() -> "Pond/main.frag".equals(world.shown()));
		assertEquals("The shader was added without its state.", message());
		assertStays();
		assertTrue(kept().isEmpty(open()));
		assertNothingUnpacked();
	}

	// A page that takes more than any phone has: only its length is asked.
	@Test
	public void withoutRoomItSaysHowMuchAndSendsNothing() throws Exception {
		startPond();
		var page = new File(StateWorld.<File>field(StateWorld.field(
				kept(), "places"), "folder").listFiles()[0],
				KeptStore.Value.of(new byte[]{1}).content());
		long length = 1L << 42;
		try (var file = new RandomAccessFile(page, "rw")) {
			file.setLength(length);
		}
		press(2);
		assertEquals("Not shared: it needs " +
				(length + 512 + 999_999) / 1_000_000 +
				" MB of free space", message());
		assertStays();
		assertNothingMade();
	}

	// Home while it is written: nothing is said where nobody looks, and it is
	// sent as one comes back.
	@Test
	public void leftWhileItIsWrittenItIsSentAsOneComesBack()
			throws Exception {
		var done = startSending();
		done.run();
		assertTrue(isWriting());
		world.leave();
		settle();
		assertNull(Shadows.shadowOf(world.activity())
				.peekNextStartedActivity());
		world.comeBack();
		settle();
		assertSent();
	}

	// Also before what runs was written; and why it failed is told, too.
	@Test
	public void leftBeforeItIsPinnedItIsSentOrToldAsOneComesBack()
			throws Exception {
		var done = startSending();
		world.leave();
		done.run();
		settle();
		world.comeBack();
		settle();
		assertSent();
		world.view.fail = true;
		world.view.hold = true;
		press(2);
		done = world.view.done;
		world.leave();
		done.run();
		settle();
		world.comeBack();
		settle();
		assertEquals("The states cannot be changed now. " +
				"The phone may be full.", message());
	}

	// Dark mode, a new window size: the new screen waits on, with Cancel.
	@Test
	public void theScreenMadeAgainWaitsOnAndSends() throws Exception {
		var done = startSending();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		var first = ShadowDialog.getLatestDialog();
		world.turn();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		var second = ShadowDialog.getLatestDialog();
		assertNotSame(first, second);
		assertFalse(first.isShowing());
		assertTrue(second.isShowing());
		done.run();
		settle();
		assertFalse(second.isShowing());
		assertSent();
	}

	// Given up while the ZIP is written, and at once another begins.
	@Test
	public void cancelledOnTheScreenMadeAgainNothingStays()
			throws Exception {
		var done = startSending();
		world.turn();
		world.view.marked = Set.of(NAME);
		done.run();
		assertTrue(isWriting());
		((StateSending.Job) job()).cancel();
		assertNothingMade();
		press(2);
		assertSent();
	}

	@Test
	public void twoWaitsGiveTheOrientationBack() throws Exception {
		world.start("Pond/main.frag");
		var activity = world.activity();
		int before = activity.getRequestedOrientation();
		LongWait[] waits = new LongWait[2];
		for (int i = 0; i < 2; ++i) {
			waits[i] = new LongWait(activity, R.string.states_writing, () -> {
			});
			waits[i].show();
			ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		}
		waits[0].end();
		waits[1].end();
		assertEquals(before, activity.getRequestedOrientation());
	}

	// Android ends the screen but not the process ("Don't keep activities"):
	// it goes on as over a turn.
	@Test
	public void theScreenEndedByAndroidWhileItIsWrittenItIsSent()
			throws Exception {
		var done = startSending();
		done.run();
		assertTrue(isWriting());
		world.restore();
		settle();
		assertSent();
	}

	// The same before it is measured: the next screen says why not.
	@Test
	public void tooLargeIsSaidAfterAndroidEndedTheScreen() throws Exception {
		large(5, 210 << 20);
		world.view.hold = true;
		press(2);
		var done = world.view.done;
		world.restore();
		done.run();
		settle();
		assertEquals("Not shared: 1.10 GB, too much for one file", message());
		assertStays();
		assertNothingMade();
	}

	// The usual order: the answer comes before Android has ended the screen
	// that is left.
	@Test
	public void tooLargeSaidToAScreenThatIsLeft() throws Exception {
		large(5, 210 << 20);
		world.view.hold = true;
		press(2);
		var done = world.view.done;
		world.leave();
		done.run();
		StateWorld.<org.robolectric.android.controller.ActivityController<?>>
				field(world, "screen").destroy();
		world.start("Pond/main.frag");
		settle();
		assertEquals("Not shared: 1.10 GB, too much for one file", message());
		assertStays();
	}

	// In its last step there is no more Cancel.
	@Test
	public void theLastStepHasNoCancel() throws Exception {
		File zip = shared();
		keep(new byte[]{2});
		goingToIt(zip);
		assertNoDialog();
		var went = world.view.done;
		world.view.hold = false;
		went.run();
		settle();
		assertEquals("State added: Pond 2", message());
	}

	// Dark mode just as the state is in the store: the new screen says and
	// offers what the one before would have, and has no Cancel for it.
	@Test
	public void turnedAsItArrivedUndoTakesItBack() throws Exception {
		File zip = shared();
		keep(new byte[]{2});
		goingToIt(zip);
		world.turn();
		world.until(() -> world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text) != null);
		settle();
		assertNoDialog();
		assertEquals("State added: Pond 2", message());
		action().performClick();
		settle();
		assertEquals(1, states().size());
		assertEquals(1, kept().running(open()));
	}

	// The state of zip is in the store; going to it is held.
	private void goingToIt(File zip) {
		world.view.hold = true;
		send(zip);
		world.until(() -> world.view.done != null);
		var settled = world.view.done;
		world.view.done = null;
		settled.run();
		world.until(() -> world.view.done != null);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
	}

	private static void assertNoDialog() {
		var dialog = ShadowDialog.getLatestDialog();
		assertTrue(dialog == null || !dialog.isShowing());
	}

	@Test
	public void neverWrittenWithoutRoomItSaysHowMuch() throws Exception {
		startPond();
		world.view.noRoom = 4_600_000;
		press(2);
		assertEquals("Not shared: it needs 5 MB of free space", message());
		assertStays();
	}

	@Test
	public void whatAKilledProcessLeftGoesAtTheNextStart() throws Exception {
		var app = RuntimeEnvironment.getApplication();
		File cache = app.getCacheDir();
		File old = new File(cache, "share/1000");
		File half = new File(app.getFilesDir(), "film/2000");
		File made = new File(app.getFilesDir(), "film/3000");
		File fresh = new File(cache, "share/2000");
		File unzip = new File(Leftovers.staging(app), "x-library");
		for (File each : new File[]{old, fresh, unzip}) {
			assertTrue(each.mkdirs());
			Files.write(new File(each, "x").toPath(), new byte[9]);
		}
		File photo = new File(cache, "photo/x-photo");
		assertTrue(photo.getParentFile().mkdirs() && photo.createNewFile());
		assertTrue(half.mkdirs() && new File(half, "1.part").createNewFile());
		assertTrue(made.mkdirs() && new File(made, Process.myPid() + ".part")
				.createNewFile());
		assertTrue(old.setLastModified(1000));
		ReflectionHelpers.setStaticField(Leftovers.class, "swept", false);
		world.start("Pond/main.frag");
		world.until(() -> !old.exists() && !unzip.exists() &&
				!half.exists() && !photo.exists());
		assertTrue(fresh.exists() && made.exists());
	}

	// Until OK is tapped, and nothing comes over it.
	private void assertStays() {
		ShadowLooper.idleMainLooper(1, TimeUnit.MINUTES);
		assertTrue(Message.isHeld());
		assertEquals("OK", ((TextView) action()).getText().toString());
		action().performClick();
		world.until(() -> !Message.isHeld());
	}

	private void startPond() throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep(new byte[]{1});
		world.view.marked = Set.of(NAME);
	}

	// Share was tapped; what this returns tells that what runs is written.
	private Runnable startSending() throws Exception {
		startPond();
		world.view.hold = true;
		press(2);
		var done = world.view.done;
		world.view.done = null;
		world.view.hold = false;
		return done;
	}

	private void assertSent() {
		Intent sent = Shadows.shadowOf(world.activity())
				.getNextStartedActivity();
		assertEquals("Shader with the state “Pond”",
				sent.getStringExtra(Intent.EXTRA_TITLE));
		assertNull(job());
	}

	private void cancel(String title) {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		var dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertTrue(dialog.isShowing());
		assertEquals(title, ((TextView) dialog.findViewById(
				androidx.appcompat.R.id.alertTitle)).getText().toString());
		dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
		settle();
		assertFalse(dialog.isShowing());
	}

	private void assertNothingUnpacked() {
		File folder = Leftovers.staging(world.activity());
		world.until(() -> {
			// It goes on a thread that tells nobody.
			Screens.finish(ReflectionHelpers.getStaticField(Projects.class,
					"OPENING"));
			File[] left = folder.listFiles();
			return left == null || left.length == 0;
		});
	}

	// A world of pages of length bytes, in the state that runs.
	private void large(int pages, int length) throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		Map<KeptStore.Value, byte[]> bytes = new HashMap<>();
		String name = Worlds.put(values, bytes, "Pond/main.frag", pages,
				length);
		kept().write(open(), values, bytes::get);
		world.view.marked = Set.of(name);
	}

	private void assertNothingMade() {
		// One given up while it is written goes on its own thread.
		File share = new File(world.activity().getCacheDir(), "share");
		world.until(() -> {
			File[] made = share.listFiles();
			return made == null || made.length == 0;
		});
		assertNull(Shadows.shadowOf(world.activity())
				.peekNextStartedActivity());
	}

	private static BottomSheetDialog latest() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private static TextView button(BottomSheetDialog sheet) {
		return sheet.findViewById(R.id.share_send);
	}

	private static List<String> lines(BottomSheetDialog sheet) {
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		RecyclerView list = sheet.findViewById(R.id.share_list);
		List<String> lines = new ArrayList<>();
		for (int i = 0; i < list.getChildCount(); ++i) {
			lines.add(((TextView) list.getChildAt(i)).getText().toString());
		}
		return lines;
	}

	// A button above the states: New, Duplicate, Share.
	private void press(int button) {
		ShaderStates states = StateWorld.field(world.library(), "keptStates");
		states.look(() -> {
		});
		settle();
		states.show();
		settle();
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		var dialog = (BottomSheetDialog) ShadowDialog.getLatestDialog();
		((ViewGroup) dialog.findViewById(R.id.states_buttons))
				.getChildAt(button).performClick();
		settle();
	}

	private static File zipIn(File shared) {
		File[] folders = shared.listFiles();
		for (File folder : folders != null ? folders : new File[0]) {
			File zip = new File(folder, "Pond.zip");
			if (zip.length() > 0) {
				return zip;
			}
		}
		return null;
	}

	private void takeIn(File zip) {
		String before = takenIn();
		send(zip);
		// The ZIP is read on threads no round waits for: the app notes it
		// once its state is in.
		world.until(() -> !Objects.equals(takenIn(), before));
		settle();
	}

	private static String takenIn() {
		return PreferenceManager.getDefaultSharedPreferences(
				RuntimeEnvironment.getApplication())
				.getString("unpacked_zip", null);
	}

	private void send(File zip) {
		Intent intent = new Intent(Intent.ACTION_SEND)
				.setType("application/zip")
				.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(zip));
		world.library().onNewIntent(intent);
	}

	private KeptStore kept() {
		return new Projects(world.activity()).kept(
				world.file().getProject().id());
	}

	private KeptStore.Open open() {
		return kept().open(POND);
	}

	private List<KeptStore.State> states() throws IOException {
		return kept().states(open());
	}

	private void keep(byte[] picture) throws IOException {
		kept().write(open(), Map.of(NAME, KeptStore.Value.of(picture)),
				value -> picture);
	}

	private void until(BooleanSupplier done) {
		for (int i = 0; i < 20 && !done.getAsBoolean(); ++i) {
			settle();
		}
		assertEquals(true, done.getAsBoolean());
	}

	// What is done on the threads of the app, one after the other.
	private void settle() {
		rounds();
		// Written on a thread of its own.
		world.until(() -> !isWriting());
		rounds();
	}

	private boolean isWriting() {
		Object job = job();
		return job != null && StateWorld.<Boolean>field(job, "writing") &&
				!StateWorld.<Boolean>field(job, "ended");
	}

	private Object job() {
		return ReflectionHelpers.getStaticField(StateSending.class, "job");
	}

	private void rounds() {
		for (int i = 0; i < 3; ++i) {
			world.work();
			ExecutorService disk = StateWorld.field(
					StateWorld.field(world.library(), "keptStates"), "disk");
			try {
				disk.submit(() -> {
				}).get();
			} catch (InterruptedException | ExecutionException e) {
				throw new AssertionError(e);
			}
		}
		world.work();
	}

	private String message() {
		return ((TextView) world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text)).getText()
				.toString();
	}

	private android.view.View action() {
		return world.activity().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}
}
