package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.project.Zips;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** A ZIP another app shares, over the screen that opens it. */
@RunWith(RobolectricTestRunner.class)
public class ZipOpeningTest {
	@Rule
	public final Screens screens = new Screens();

	private final Uri uri = Uri.parse("content://mail/7/tide.zip");
	private ActivityController<MainActivity> screen;

	@Before
	public void start() {
		screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
	}

	@After
	public void forget() {
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
	}

	private static void until(BooleanSupplier done) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		for (main.idle(); !done.getAsBoolean(); main.idle()) {
			main.poll(0);
		}
	}

	private void share(byte[] zip) {
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri,
				() -> new ByteArrayInputStream(zip));
		screen.newIntent(new Intent(Intent.ACTION_SEND)
				.setType("application/zip")
				.putExtra(Intent.EXTRA_STREAM, uri));
	}

	private static byte[] tide() {
		return new Zips().add("Low tide/main.frag", "void main() {}").end();
	}

	private static File library() {
		return UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication());
	}

	private static <T extends View> T inChooser(int id) {
		Dialog dialog = ShadowDialog.getLatestDialog();
		return dialog != null && dialog.isShowing()
				? dialog.findViewById(id)
				: null;
	}

	private static void awaitChooser() {
		until(() -> inChooser(R.id.chooser_use) != null &&
				inChooser(R.id.chooser_use).isEnabled());
	}

	private Object drawer() {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), "drawer");
	}

	private String level() {
		FolderBrowser browser = ReflectionHelpers.getField(drawer(),
				"browser");
		return browser.level().path();
	}

	@Test
	public void itAsksWhereAndShowsTheNewFolder() {
		share(tide());
		awaitChooser();
		TextView title = inChooser(R.id.chooser_title);
		assertEquals("Unpack tide.zip", title.getText().toString());
		inChooser(R.id.chooser_use).performClick();
		until(() -> "Low tide".equals(level()));
		assertTrue(new File(library(), "Low tide/main.frag").isFile());
		until(() -> inChooser(R.id.chooser_use) == null);
	}

	@Test
	public void aTurnKeepsTheQuestionAndTheAnswer() {
		share(tide());
		awaitChooser();
		screen.recreate();
		awaitChooser();
		// Turned before a file of it is written.
		inChooser(R.id.chooser_use).performClick();
		screen.recreate();
		until(() -> "Low tide".equals(level()));
		assertTrue(new File(library(), "Low tide/main.frag").isFile());
		assertFalse(new File(library(), "Low tide 2").exists());
	}

	// The library says late that it has no shader yet, while the drawer is
	// still sliding in.
	@Test
	public void theNewFolderStaysWhenTheLibraryIsEmpty() {
		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();
		until(() -> "Low tide".equals(level()));
		((NavigationDrawer) drawer()).setFirst(true);
		assertEquals("Low tide", level());
	}

	@Test
	public void anEndedProcessAsksAgain() {
		share(tide());
		awaitChooser();
		// What a new process knows is what was saved.
		screen.pause().stop();
		android.os.Bundle state = new android.os.Bundle();
		screen.saveInstanceState(state);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		screen = screens.build(MainActivity.class).setup(state);
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();
		until(() -> "Low tide".equals(level()));
	}

	@Test
	public void cancelledItLeavesNothing() {
		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_cancel).performClick();
		until(() -> ReflectionHelpers.getStaticField(ZipOpening.class,
				"job") == null);
		assertFalse(new File(library(), "Low tide").exists());
	}

	@Test
	public void whatCannotBeUnpackedSaysWhy() {
		share(new Zips().add("holiday.jpg", "sea").end());
		until(() -> {
			Dialog dialog = ShadowDialog.getLatestDialog();
			return dialog != null && dialog.isShowing() &&
					dialog.findViewById(android.R.id.message) != null;
		});
		TextView message = ShadowDialog.getLatestDialog().findViewById(
				android.R.id.message);
		assertNotNull(message);
		assertEquals("tide.zip was not unpacked: there is no shader in it",
				message.getText().toString());
	}
}
