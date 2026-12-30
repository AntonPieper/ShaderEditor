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
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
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
		until(opening::isChoosing);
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
		until(() -> zipIn(shared) != null);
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
		assertTrue(kept().isEmpty(open()));
		assertNothingUnpacked();
	}

	@Test
	public void withoutRoomItSaysHowMuchAndSendsNothing() throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep(new byte[]{1});
		world.view.marked = Set.of(NAME);
		world.view.refusal = ReflectionHelpers.callConstructor(
				KeptStore.NoRoom.class, ReflectionHelpers.ClassParameter.from(
						long.class, 600_000_000L));
		press(2);
		assertEquals("Not shared: it needs 600 MB of free space", message());
		assertNothingMade();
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
		File folder = new File(world.activity().getCacheDir(), "unzip");
		world.until(() -> {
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
		File[] made = new File(world.activity().getCacheDir(), "share")
				.listFiles();
		assertTrue(made == null || made.length == 0);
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
