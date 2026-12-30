package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.TextView;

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

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
