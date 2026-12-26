package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Intent;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// A state is given away by its button and comes in again.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class StateSharingTest {
	private static final String KEEPS = "#pragma se pass size=4x2\n" +
			"#pragma se output keep=yes\n" + StateWorld.PAST;
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final String NAME = "Pond/main.frag\ngl_FragColor 4x2 RGBA8";

	@Rule
	public final StateWorld world = new StateWorld();

	@Test
	public void itJoinsTheShaderItCameFromAndUndoTakesItBack()
			throws Exception {
		File zip = shared();
		// Painted on since.
		keep(new byte[]{2});
		takeIn(zip);
		assertEquals(2, states().size());
		assertEquals("Added Pond 2", message());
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
	public void theSameOnceMoreIsOnlyOpened() throws Exception {
		File zip = shared();
		press(0);
		keep(new byte[]{2});
		takeIn(zip);
		assertEquals(1, kept().running(open()));
		assertEquals(2, states().size());
		assertNull(world.activity().findViewById(
				com.google.android.material.R.id.snackbar_text));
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
	}

	// Pond with one state, sent by its button.
	private File shared() throws Exception {
		world.write("Pond/main.frag", KEEPS);
		world.start("Pond/main.frag");
		keep(new byte[]{1});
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
		Intent intent = new Intent(Intent.ACTION_SEND)
				.setType("application/zip")
				.putExtra(Intent.EXTRA_STREAM, Uri.fromFile(zip));
		world.library().onNewIntent(intent);
		settle();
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
