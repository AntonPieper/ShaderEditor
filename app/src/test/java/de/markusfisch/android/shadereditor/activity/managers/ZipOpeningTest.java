package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.app.Dialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.fakes.RoboCursor;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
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

	// Holds the storage's queue until what it returns is counted down.
	private static CountDownLatch holdStorage() {
		CountDownLatch go = new CountDownLatch(1);
		storage().execute(() -> await(go));
		return go;
	}

	private static Executor storage() {
		return ReflectionHelpers.getStaticField(Projects.class, "QUEUE");
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await();
		} catch (InterruptedException e) {
			throw new IllegalStateException(e);
		}
	}

	private static BottomSheetDialog chooser() {
		return (BottomSheetDialog) ShadowDialog.getLatestDialog();
	}

	private static void backAndSwipe() {
		chooser().onBackPressed();
		chooser().getBehavior().setState(BottomSheetBehavior.STATE_HIDDEN);
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	@Test
	public void onlyCancelEndsARunningUnpack() {
		CountDownLatch go = new CountDownLatch(1);
		byte[] zip = tide();
		try {
			// Chosen before the ZIP is read, so that it stays busy.
			share(uri, () -> {
				await(go);
				return new ByteArrayInputStream(zip);
			});
			awaitChooser();
			inChooser(R.id.chooser_use).performClick();
			backAndSwipe();
			assertTrue(chooser().isShowing());
			// Collapsed it would be where it is.
			assertEquals(chooser().getBehavior().getMaxHeight(),
					chooser().getBehavior().getPeekHeight());
			screen.recreate();
			until("the chooser is back",
					() -> inChooser(R.id.chooser_cancel) != null);
			backAndSwipe();
			assertTrue(chooser().isShowing());
			inChooser(R.id.chooser_cancel).performClick();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			assertNull(inChooser(R.id.chooser_use));
		} finally {
			go.countDown();
		}
	}

	// A folder of the new one that takes nothing and gives nothing up.
	private static File stuck(File in) {
		File stuck = new File(in, "stuck");
		assertTrue(stuck.mkdirs());
		try {
			assertTrue(new File(stuck, "file").createNewFile());
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
		assertTrue(stuck.setWritable(false));
		return stuck;
	}

	private static String said() {
		Dialog dialog = ShadowDialog.getLatestDialog();
		TextView message = dialog != null && dialog.isShowing()
				? dialog.findViewById(android.R.id.message)
				: null;
		return message != null ? message.getText().toString() : null;
	}

	@Test
	public void cancelledItSaysThatAHalfFolderStays() {
		share(tide());
		awaitChooser();
		until("the ZIP is read", () -> ReflectionHelpers.getField(job(),
				"read"));
		CountDownLatch before = holdStorage();
		CountDownLatch between = null;
		File stuck = null;
		try {
			inChooser(R.id.chooser_use).performClick();
			// Held again after the first step, which makes the folder.
			between = holdStorage();
			before.countDown();
			until("the folder is begun", () -> half() != null);
			stuck = stuck(half());
			inChooser(R.id.chooser_cancel).performClick();
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			between.countDown();
			until("it is said", () -> said() != null);
			assertTrue(said(), said().startsWith(
					"tide.zip was not unpacked: .shadereditor-unpacking-"));
		} finally {
			before.countDown();
			if (between != null) {
				between.countDown();
			}
			if (stuck != null) {
				assertTrue(stuck.setWritable(true));
			}
		}
	}

	private static File half() {
		File[] files = library().listFiles(file -> file.getName()
				.startsWith(".shadereditor-unpacking-"));
		return files != null && files.length > 0 ? files[0] : null;
	}

	private static Object job() {
		return ReflectionHelpers.getStaticField(ZipOpening.class, "job");
	}

	// Cancelled after its last step, before that is heard of.
	@Test
	public void cancelledLateItSaysThatTheFolderStays() {
		share(tide());
		awaitChooser();
		until("the ZIP is read", () -> ReflectionHelpers.getField(job(),
				"read"));
		inChooser(R.id.chooser_use).performClick();
		while (!new File(library(), "Low tide").exists()) {
			Thread.yield();
		}
		CountDownLatch done = new CountDownLatch(1);
		storage().execute(done::countDown);
		await(done);
		File stuck = stuck(new File(library(), "Low tide"));
		try {
			ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
			until("it is said", () -> said() != null);
			assertTrue(said(), said().startsWith(
					"tide.zip was not unpacked: Low tide "));
		} finally {
			assertTrue(stuck.setWritable(true));
		}
	}

	@Test
	public void theReasonStaysOverATurn() {
		share(tide());
		awaitChooser();
		assertTrue(library().setWritable(false));
		try {
			inChooser(R.id.chooser_use).performClick();
			until("the chooser says why", () -> why() != null);
			String why = why();
			// What was wrong is put right.
			assertTrue(library().setWritable(true));
			screen.recreate();
			until("the chooser is back", () -> why() != null);
			// Listed again, it can be tried again and still says why.
			until("Use is offered",
					() -> inChooser(R.id.chooser_use).isEnabled());
			assertEquals(why, why());
		} finally {
			assertTrue(library().setWritable(true));
		}
	}

	private static String why() {
		TextView why = inChooser(R.id.chooser_refused);
		return why != null && why.getVisibility() == View.VISIBLE &&
				why.getText().toString().contains("was not unpacked")
				? why.getText().toString()
				: null;
	}

	@Test
	public void aFinishedUnpackIsNotAskedForAgain() {
		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();
		// Left before it is done: the state saved then has the ZIP.
		screen.pause().stop();
		android.os.Bundle state = new android.os.Bundle();
		screen.saveInstanceState(state);
		until("it is done", () -> job() != null &&
				ReflectionHelpers.getField(job(), "done") != null);
		screen.destroy();
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
		screen = screens.build(MainActivity.class).setup(state);
		until("the library is known", () -> ReflectionHelpers.getField(
				ReflectionHelpers.getField(drawer(), "zips"), "ready"));
		assertNull(job());
		assertNull(inChooser(R.id.chooser_use));
	}

	@After
	public void forget() {
		ReflectionHelpers.setStaticField(ZipOpening.class, "left", null);
		ReflectionHelpers.setStaticField(ZipOpening.class, "job", null);
	}

	// Shared while the drawer shows the files of a shader, as of the one
	// that was just shared.
	@Test
	public void theZipIsOfferedBesideTheShaderNotInItsFolder()
			throws IOException {
		File shader = new File(library(), "Aurora");
		assertTrue(shader.mkdirs());
		assertTrue(new File(shader, "main.frag").createNewFile());
		NavigationDrawer drawer = (NavigationDrawer) drawer();
		FolderBrowser browser = ReflectionHelpers.getField(drawer, "browser");
		until("the library is known", () -> ReflectionHelpers.getField(drawer,
				"libraryKey") != null);
		String key = ReflectionHelpers.getField(drawer, "libraryKey");
		ReflectionHelpers.callInstanceMethod(drawer, "reread",
				ClassParameter.from(String.class, key),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("Aurora/main.frag")));
		browser.go(Level.folder(key, "Aurora"));
		until("it is read", () -> browser.listing() != null &&
				Kept.of(key).known != null &&
				Kept.of(key).known.of("Aurora") != null);

		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();

		until("unpacked", () -> new File(library(), "Low tide").exists());
		assertFalse(new File(shader, "Low tide").exists());
	}

	// As in a folder of the system's picker, which nothing walks: only the
	// listings tell that a shader's folder is shown.
	@Test
	public void theZipIsOfferedBesideAShaderNoWalkKnows() throws IOException {
		File shader = new File(library(), "Aurora");
		assertTrue(new File(shader, "textures").mkdirs());
		assertTrue(new File(shader, "main.frag").createNewFile());
		NavigationDrawer drawer = (NavigationDrawer) drawer();
		FolderBrowser browser = ReflectionHelpers.getField(drawer, "browser");
		until("the library is known", () -> ReflectionHelpers.getField(drawer,
				"libraryKey") != null);
		String key = ReflectionHelpers.getField(drawer, "libraryKey");
		ReflectionHelpers.callInstanceMethod(drawer, "reread",
				ClassParameter.from(String.class, key),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("Aurora/main.frag")));
		Level shown = Level.folder(key, "Aurora");
		browser.go(shown);
		FolderSource source = browser.source(key);
		until("its files are listed", () -> Level.root(key).equals(
				source.besideShaders(shown, false)));
		browser.go(shown.enter("textures"));
		Kept.of(key).known = null;

		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();

		until("unpacked", () -> new File(library(), "Low tide").exists());
		assertFalse(new File(shader, "Low tide").exists());
		assertFalse(new File(shader, "textures/Low tide").exists());
	}

	// A main.frag at the library's root is one shader of many; a picked
	// folder with one is a shader, and nothing is beside it.
	@Test
	public void aPickedFolderThatIsAShaderHasNothingBesideIt()
			throws IOException {
		assertTrue(new File(library(), "main.frag").createNewFile());
		NavigationDrawer drawer = (NavigationDrawer) drawer();
		FolderBrowser browser = ReflectionHelpers.getField(drawer, "browser");
		until("the library is known", () -> ReflectionHelpers.getField(drawer,
				"libraryKey") != null);
		String key = ReflectionHelpers.getField(drawer, "libraryKey");
		ReflectionHelpers.callInstanceMethod(drawer, "reread",
				ClassParameter.from(String.class, key),
				ClassParameter.from(ProjectPath.class,
						ProjectPath.of("main.frag")));
		Level root = Level.root(key);
		browser.go(root);
		FolderSource source = browser.source(key);
		until("its files are listed",
				() -> source.besideShaders(root, true) == null);
		assertEquals(root, source.besideShaders(root, false));
	}

	private void share(byte[] zip) {
		share(uri, () -> new ByteArrayInputStream(zip));
	}

	private void share(Uri uri, Supplier<InputStream> zip) {
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).registerInputStreamSupplier(uri, zip);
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
		until("the chooser offers a folder",
				() -> inChooser(R.id.chooser_use) != null &&
						inChooser(R.id.chooser_use).isEnabled());
	}

	private void awaitFolder() {
		until("the drawer shows the new folder",
				() -> "Low tide".equals(level()));
	}

	private static String title() {
		TextView title = inChooser(R.id.chooser_title);
		return title != null ? title.getText().toString() : null;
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
		awaitFolder();
		assertTrue(new File(library(), "Low tide/main.frag").isFile());
		until("the chooser is gone",
				() -> inChooser(R.id.chooser_use) == null);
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
		awaitFolder();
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
		awaitFolder();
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
		awaitFolder();
	}

	// It is shown where to, whatever the other app takes to send the ZIP,
	// and the ZIP shared last is the one asked about.
	@Test
	public void aSlowZipIsAskedAboutAtOnceAndNotInPlaceOfTheNext() {
		CountDownLatch late = new CountDownLatch(1);
		CountDownLatch read = new CountDownLatch(1);
		share(Uri.parse("content://cloud/1/slow.zip"), () -> {
			try {
				late.await();
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
			read.countDown();
			return new ByteArrayInputStream(new Zips()
					.add("Slow/main.frag", "void main() {}").end());
		});
		try {
			until("the chooser is there, before the ZIP is read",
					() -> "Unpack slow.zip".equals(title()));

			share(tide());
			awaitChooser();
			assertEquals("Unpack tide.zip", title());
		} finally {
			late.countDown();
		}
		until("the slow one answers", read);
		assertEquals("Unpack tide.zip", title());
		inChooser(R.id.chooser_use).performClick();
		awaitFolder();
		assertFalse(new File(library(), "Slow").exists());
	}

	// The provider's name comes later than the chooser.
	@Test
	public void theTitleIsTheNameTheOtherAppGives() {
		RoboCursor name = new RoboCursor();
		name.setColumnNames(List.of(OpenableColumns.DISPLAY_NAME));
		name.setResults(new Object[][]{{"Ebb.zip"}});
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getContentResolver()).setCursor(uri, name);
		share(new Zips().add("main.frag", "void main() {}").end());
		until("the chooser says the name",
				() -> "Unpack Ebb.zip".equals(title()));
		awaitChooser();
		inChooser(R.id.chooser_use).performClick();
		until("the folder is named after it", () -> "Ebb".equals(level()));
	}

	@Test
	public void cancelledItLeavesNothing() {
		share(tide());
		awaitChooser();
		inChooser(R.id.chooser_cancel).performClick();
		until("the ZIP is forgotten", () -> ReflectionHelpers.getStaticField(
				ZipOpening.class, "job") == null);
		assertFalse(new File(library(), "Low tide").exists());
	}

	@Test
	public void aRefusalAfterATapOnTheHandleStaysInSight() {
		share(tide());
		awaitChooser();
		until("the ZIP is read", () -> ReflectionHelpers.getField(job(),
				"read"));
		CountDownLatch go = holdStorage();
		assertTrue(library().setWritable(false));
		try {
			inChooser(R.id.chooser_use).performClick();
			// What the handle does where it cannot hide the sheet.
			chooser().getBehavior().setState(
					BottomSheetBehavior.STATE_COLLAPSED);
			until("the sheet is collapsed",
					() -> chooser().getBehavior().getState() ==
							BottomSheetBehavior.STATE_COLLAPSED);
			go.countDown();
			until("the unpack is refused", () -> {
				TextView why = inChooser(R.id.chooser_refused);
				return why.getText().toString().contains("was not unpacked");
			});
			until("the sheet is expanded",
					() -> chooser().getBehavior().getState() ==
							BottomSheetBehavior.STATE_EXPANDED);
		} finally {
			go.countDown();
			assertTrue(library().setWritable(true));
		}
	}

	@Test
	public void whatCannotBeUnpackedSaysWhy() {
		share(new Zips().add("holiday.jpg", "sea").end());
		until("a dialog says why", () -> {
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
