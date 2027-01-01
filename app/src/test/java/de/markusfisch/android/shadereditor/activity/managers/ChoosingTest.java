package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.material.button.MaterialButton;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.TwoScreens;
import de.markusfisch.android.shadereditor.widget.Message;

// One, ten and three hundred chosen in the list of all shaders, and what
// the buttons do with them.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class ChoosingTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	private final long answersMs = FolderActions.answersMs;

	@Before
	public void touched() {
		InstrumentationRegistry.getInstrumentation().setInTouchMode(true);
	}

	// A new screen's frames run the clock past how long Delete waits, however
	// fast storage is in real time; then it asks, and a turn drops what the
	// screen before asked. Here no Delete gives up on storage.
	@Before
	public void waitsForStorage() {
		FolderActions.answersMs = Long.MAX_VALUE / 2;
	}

	@After
	public void waitsAsTheAppDoes() {
		FolderActions.answersMs = answersMs;
	}

	private static final List<CountDownLatch> held = new ArrayList<>();

	// A test that fails while it holds the storage would leave the end of
	// the screens waiting for it for ever, and its failure untold.
	@After
	public void letsTheStorageGo() {
		for (CountDownLatch goesOn : held) {
			goesOn.countDown();
		}
		held.clear();
	}

	// Two folders and count loose shaders in one, which is entered.
	private void in(int count) throws IOException {
		start();
		file("Box/Reef/one.frag", TEXT, 1);
		file("Box/Reef/two.frag", TEXT, 1);
		file("Box/Deep/a/b.frag", TEXT, 1);
		for (int i = 0; i < count; ++i) {
			file("Box/s" + i + ".frag", TEXT, i + 2);
		}
		openDrawer();
		enter("Box");
	}

	private void hold(String name) {
		assertTrue(shown(name).performLongClick());
		work();
	}

	private void tap(String name) {
		shown(name).performClick();
		work();
	}

	private <T extends View> T view(int id) {
		return screen.findViewById(id);
	}

	private void press(int button) {
		Screens.until("the button", () -> view(button).isEnabled());
		assertTrue(view(button).isShown());
		view(button).performClick();
		work();
	}

	private String title() {
		return ((TextView) view(R.id.choosing_title)).getText().toString()
				.replace("\n", "");
	}

	private boolean isChoosing() {
		assertEquals(view(R.id.choosing_top).isShown(),
				view(R.id.choosing_foot).isShown());
		return view(R.id.choosing_foot).isShown();
	}

	private void assertOffers(boolean wallpaper, boolean share, boolean copy,
			boolean move, boolean delete) {
		work();
		int[] ids = {R.id.choosing_wallpaper, R.id.choosing_share,
				R.id.choosing_copy, R.id.choosing_move,
				R.id.choosing_delete};
		boolean[] wanted = {wallpaper, share, copy, move, delete};
		for (int i = 0; i < ids.length; ++i) {
			assertEquals(screen.getResources().getResourceEntryName(ids[i]),
					wanted[i], view(ids[i]).isEnabled());
		}
	}

	private boolean there(String path) {
		return new File(library, path).exists();
	}

	private String text(String path) throws IOException {
		return new String(Files.readAllBytes(new File(library, path)
				.toPath()), StandardCharsets.UTF_8);
	}

	private View undo() {
		return screen.getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	private void back() {
		screen.getOnBackPressedDispatcher().onBackPressed();
		work();
	}

	@Test
	public void oneThatIsHeldIsMarkedAndNotOpened() throws IOException {
		in(3);
		hold("s1.frag");
		assertTrue(isChoosing());
		assertEquals("s1.frag", title());
		assertEquals("1 chosen, s1.frag", view(R.id.choosing_title)
				.getContentDescription());
		assertFalse(view(R.id.navigation_header).isShown());
		assertFalse(view(R.id.shader_bar).isShown());
		assertFalse(view(R.id.navigation_new).isShown());
		assertTrue(view(R.id.choosing_rename).isShown());
		assertOffers(true, true, true, true, true);
		View mark = shown("s1.frag").findViewById(R.id.navigation_chosen);
		assertTrue(mark.isShown() && mark.isActivated());
		mark = shown("s2.frag").findViewById(R.id.navigation_chosen);
		assertTrue(mark.isShown() && !mark.isActivated());
		// The last one tapped again ends it.
		tap("s1.frag");
		assertFalse(isChoosing());
		assertTrue(view(R.id.navigation_header).isShown());
		assertTrue(view(R.id.shader_bar).isShown());
		assertFalse(shown("s2.frag").findViewById(R.id.navigation_chosen)
				.isShown());
	}

	@Test
	public void tenWithAFolderAreDeletedAndComeBackWithOneUndo()
			throws IOException {
		in(12);
		hold("Reef");
		assertOffers(false, true, true, true, true);
		for (int i = 0; i < 9; ++i) {
			tap("s" + i + ".frag");
		}
		assertEquals("10 chosen", title());
		assertFalse(view(R.id.choosing_rename).isShown());
		assertOffers(false, true, true, true, true);
		press(R.id.choosing_delete);
		AlertDialog asks = (AlertDialog) ShadowDialog.getLatestDialog();
		Screens.until("Delete", () -> asks.getButton(
				DialogInterface.BUTTON_POSITIVE).isEnabled());
		// Asked, and nothing else happened.
		assertTrue(isChoosing());
		asks.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		untilByFrames("they went", () -> !there("Box/Reef") &&
				!there("Box/s8.frag") && undo() != null &&
				// It closes when the storage said what is gone.
				!view(R.id.choosing_foot).isShown(), () -> {
			assertFalse(isChoosing());
			assertTrue(there("Box/s9.frag"));
			undo().performClick();
		});
		Screens.until("they are back", () -> there("Box/Reef/two.frag") &&
				there("Box/s0.frag") && there("Box/s8.frag"));
		work();
		assertEquals(14, names().size());
	}

	// The pencil once dropped a Delete that had not reached the folder.
	@Test
	public void whatIsTappedAfterDeleteWaitsForIt() throws IOException {
		int[] later = {R.id.choosing_rename, R.id.choosing_move,
				R.id.choosing_copy, R.id.choosing_share};
		in(later.length);
		for (int i = 0; i < later.length; ++i) {
			String name = "s" + i + ".frag";
			int before = names().size();
			hold(name);
			Screens.until("the button",
					() -> view(later[0]).isEnabled() &&
							view(R.id.choosing_delete).isEnabled());
			view(R.id.choosing_delete).performClick();
			view(later[i]).performClick();
			work();
			String path = "Box/" + name;
			Screens.until("Delete went on after " + i, () -> !there(path) &&
					!view(R.id.choosing_foot).isShown());
			work();
			Dialog dialog = ShadowDialog.getLatestDialog();
			assertFalse("a dialog after " + i,
					dialog != null && dialog.isShowing());
			assertEquals(before - 1, names().size());
		}
	}

	// What goes is what was marked at the tap.
	@Test
	public void whatIsMarkedAfterDeleteStays() throws IOException {
		in(3);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		View one = shown("s0.frag");
		View other = shown("s1.frag");
		view(R.id.choosing_delete).performClick();
		other.performClick();
		one.performClick();
		work();
		Screens.until("Delete went on", () -> !there("Box/s0.frag"));
		work();
		assertTrue(there("Box/s1.frag"));
	}

	// The answer to a Delete that was cancelled says nothing of the next.
	@Test
	public void theNextDeleteWaitsAsWell() throws IOException {
		in(3);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		View other = shown("s1.frag");
		view(R.id.choosing_delete).performClick();
		view(R.id.choosing_end).performClick();
		assertTrue(other.performLongClick());
		view(R.id.choosing_delete).performClick();
		Object choosing = ReflectionHelpers.getField(ReflectionHelpers
				.getField(ReflectionHelpers.getField(screen, "screen"),
						"drawer"), "choosing");
		ShadowPausedLooper main = (ShadowPausedLooper) Shadows.shadowOf(
				Looper.getMainLooper());
		// The pencil after each thing that is answered.
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (ReflectionHelpers.getField(choosing, "project") == null) {
			assertTrue("dropped", System.nanoTime() < end);
			main.runOneTask();
			view(R.id.choosing_rename).performClick();
		}
		Screens.until("the second went", () -> !there("Box/s1.frag"));
		work();
		assertTrue(there("Box/s0.frag"));
	}

	// While it looks for who uses the file.
	private void deleteThatWaits(String name) {
		hold(name);
		FolderActions actions = ReflectionHelpers.getField(ReflectionHelpers
				.getField(ReflectionHelpers.getField(screen, "screen"),
						"drawer"), "folderActions");
		ShadowPausedLooper main = (ShadowPausedLooper) Shadows.shadowOf(
				Looper.getMainLooper());
		view(R.id.choosing_delete).performClick();
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (!actions.deletionWaits()) {
			assertTrue("never waits", System.nanoTime() < end);
			main.runOneTask();
		}
	}

	@Test
	public void onlyTheCrossEndsADeleteThatWaits() throws IOException {
		in(2);
		View row = shown("s0.frag");
		deleteThatWaits("s0.frag");
		row.performClick();
		Screens.until("it goes", () -> !there("Box/s0.frag"));
		work();
		deleteThatWaits("s1.frag");
		view(R.id.choosing_end).performClick();
		work();
		assertFalse(isChoosing());
		assertTrue(there("Box/s1.frag"));
	}

	// Back ends the marking, not a Delete, as a row tapped does not.
	@Test
	public void backKeepsADeleteThatIsOnItsWay() throws IOException {
		in(2);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		view(R.id.choosing_delete).performClick();
		back();
		assertFalse(isChoosing());
		Screens.until("it goes", () -> !there("Box/s0.frag"));
		work();
		deleteThatWaits("s1.frag");
		back();
		assertFalse(isChoosing());
		Screens.until("it goes too", () -> !there("Box/s1.frag"));
	}

	// The folder is still looked at as the screen turns.
	@Test
	public void aTurnKeepsADeleteThatIsOnItsWay()
			throws IOException, InterruptedException {
		in(2);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		CountDownLatch turned = new CountDownLatch(1);
		ExecutorService storage = ReflectionHelpers.getStaticField(
				Projects.class, "QUEUE");
		storage.execute(() -> {
			try {
				turned.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		view(R.id.choosing_delete).performClick();
		RuntimeEnvironment.setQualifiers("+land");
		on(controller.recreate());
		turned.countDown();
		Screens.until("it goes", () -> !there("Box/s0.frag"));
	}

	// One goes the way of the open shader: no question while one runs on
	// both, and while two do, the button asks before the choosing ends.
	@Test
	@Config(shadows = TwoScreens.class)
	public void wallpaperAsksForWhichScreenWhileTwoRun() throws IOException {
		TwoScreens.show(TwoScreens.On.OURS, TwoScreens.On.SAME);
		in(3);
		Projects projects = new Projects(screen);
		choose("s0.frag");
		assertEquals("Box/s0.frag", entry(projects.wallpaper()));
		assertNull(projects.lockScreen().current());
		assertFalse(view(R.id.choosing_foot).isShown());

		boolean[] done = {false};
		projects.setCopy(projects.lockScreen(), Preparation.prepare(
				new DirectoryProjectFiles(library),
				ProjectPath.of("Box/s1.frag"), ProjectLimits.DEFAULT,
				UniformTable.builtins()), ProjectPath.of("Box/s1.frag"), 1f, 0,
				(read, entry) -> OwnNumbers.NONE, problem -> {
					assertNull(problem);
					done[0] = true;
				});
		Screens.until("the lock screen's", () -> done[0]);
		controller.pause().resume();
		work();

		choose("s2.frag");
		assertEquals("Box/s0.frag", entry(projects.wallpaper()));
		assertTrue(view(R.id.choosing_foot).isShown());
		var popup = Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.getLatestPopupWindow();
		assertTrue(popup.isShowing());
		var list = list(popup.getContentView());
		list.performItemClick(null, 1, 1);
		work();
		Screens.until("installed", () -> "Box/s2.frag".equals(
				entry(projects.lockScreen())));
		assertEquals("Box/s0.frag", entry(projects.wallpaper()));
		work();
		assertFalse(view(R.id.choosing_foot).isShown());

		// The one of the lock screen is renewed there, and nothing is asked.
		var before = projects.lockScreen().current().folder();
		choose("s2.frag");
		Screens.until("installed", () -> !before.equals(
				projects.lockScreen().current().folder()));
		assertEquals("Box/s0.frag", entry(projects.wallpaper()));
	}

	private void choose(String name) {
		hold(name);
		press(R.id.choosing_wallpaper);
		work();
	}

	private static String entry(WallpaperSnapshots of) {
		return of.current() == null ? null : of.current().origin().toString();
	}

	private static ListView list(View in) {
		if (in instanceof ListView list) {
			return list;
		} else if (in instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); ++i) {
				ListView list = list(group.getChildAt(i));
				if (list != null) {
					return list;
				}
			}
		}
		return null;
	}

	// Holds the storage until what is returned is counted down.
	private static CountDownLatch slowStorage() {
		CountDownLatch goesOn = new CountDownLatch(1);
		held.add(goesOn);
		ExecutorService storage = ReflectionHelpers.getStaticField(
				Projects.class, "QUEUE");
		storage.execute(() -> {
			try {
				goesOn.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		});
		return goesOn;
	}

	private void turn(String to) {
		RuntimeEnvironment.setQualifiers(to);
		on(controller.recreate());
	}

	// Turned twice, and tapped again on the new screen: a folder is asked
	// about once.
	@Test
	public void aDeleteThatTurnedIsAskedAboutOnce() throws IOException {
		in(2);
		hold("Reef");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		CountDownLatch goesOn = slowStorage();
		view(R.id.choosing_delete).performClick();
		turn("+land");
		view(R.id.choosing_delete).performClick();
		turn("+port");
		view(R.id.choosing_delete).performClick();
		int before = ShadowDialog.getShownDialogs().size();
		goesOn.countDown();
		Screens.until("it asks", () ->
				ShadowDialog.getShownDialogs().size() > before);
		work();
		assertEquals(before + 1, ShadowDialog.getShownDialogs().size());
		assertTrue(there("Box/Reef"));
	}

	// Storage that opens the folder for the new screen and then is slow.
	@Test
	public void aDeleteThatTurnedAsksWhereStorageIsSlow() throws IOException {
		FolderActions.answersMs = answersMs;
		in(2);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		CountDownLatch look = slowStorage();
		view(R.id.choosing_delete).performClick();
		turn("+land");
		CountDownLatch read = slowStorage();
		int before = ShadowDialog.getShownDialogs().size();
		look.countDown();
		// The clock goes to when Delete gives up on storage, which is not
		// known here: it counts from the answer that comes meanwhile.
		Screens.untilOnClock("it asks", () ->
				ShadowDialog.getShownDialogs().size() > before);
		assertTrue(there("Box/s0.frag"));
		read.countDown();
		View delete = ((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(DialogInterface.BUTTON_POSITIVE);
		Screens.until("Delete", delete::isEnabled);
		delete.performClick();
		Screens.until("it goes", () -> !there("Box/s0.frag"));
	}

	@Test
	public void theCrossAfterATurnEndsADelete() throws IOException {
		in(2);
		hold("s0.frag");
		Screens.until("the button",
				() -> view(R.id.choosing_delete).isEnabled());
		CountDownLatch goesOn = slowStorage();
		view(R.id.choosing_delete).performClick();
		turn("+land");
		view(R.id.choosing_end).performClick();
		goesOn.countDown();
		work();
		assertTrue(there("Box/s0.frag"));
	}

	// While it looks for who uses the file.
	@Test
	public void aTurnKeepsADeleteThatWaits() throws IOException {
		in(2);
		deleteThatWaits("s0.frag");
		turn("+land");
		Screens.until("it goes", () -> !there("Box/s0.frag"));
		work();
		assertTrue(there("Box/s1.frag"));
	}

	@Test
	public void threeHundredAreChosenAndCopied() throws IOException {
		in(300);
		hold("s0.frag");
		Choosing choosing = drawer.choosing();
		for (Row row : List.copyOf(rows())) {
			if (!choosing.has(row) && choosing.can(row)) {
				choosing.toggle(row);
			}
		}
		// Those behind Show more are not listed yet.
		int all = Integer.parseInt(title().split(" ")[0]);
		assertTrue(title(), all > 90);
		work();
		press(R.id.choosing_copy);
		File box = new File(library, "Box");
		Screens.until("all copies", () -> box.list().length == 302 + all);
		work();
		assertFalse(isChoosing());
	}

	@Test
	public void severalMoveTogetherWithTheLinesThatNameThem()
			throws IOException {
		in(2);
		file("Box/noise.glsl", "float n;\n", 1);
		file("Box/uses.frag", "#include \"noise.glsl\"\n" + TEXT, 1);
		file("Target/keep.frag", TEXT, 1);
		enter("Box");
		hold("Reef");
		tap("noise.glsl");
		tap("uses.frag");
		chosenToMove("Target").performClick();
		untilByFrames("they moved", () -> there("Target/Reef/one.frag") &&
				there("Target/noise.glsl") && there("Target/uses.frag") &&
				undo() != null &&
				!view(R.id.choosing_foot).isShown(), () -> {
			assertFalse(isChoosing());
			// What the move changed is in the files once a save has answered.
			// The line is read only then: before, the file has its old text.
			boolean[] saved = {false};
			ReflectionHelpers.<ProjectFile>getField(
					ReflectionHelpers.getField(screen, "screen"), "open")
					.getProject().save(false, outcomes -> saved[0] = true);
			untilByFrames("saved", () -> saved[0]);
			try {
				assertEquals("#include \"noise.glsl\"\n" + TEXT,
						text("Target/uses.frag"));
			} catch (IOException e) {
				throw new AssertionError(e);
			}
			assertFalse(there("Box/Reef"));
			undo().performClick();
		});
		Screens.until("they are back", () -> there("Box/Reef/one.frag") &&
				there("Box/noise.glsl") && there("Box/uses.frag"));
		work();
		assertFalse(there("Target/Reef"));
	}

	@Test
	public void noneMovesWhereANameIsTaken() throws IOException {
		in(3);
		file("Target/s1.frag", TEXT + "\n", 1);
		hold("s0.frag");
		tap("s1.frag");
		moveTo("Target");
		work();
		assertTrue(there("Box/s0.frag") && there("Box/s1.frag"));
		assertFalse(there("Target/s0.frag"));
		assertTrue(isChoosing());
	}

	// Delete in the sheet of a picture, turned while it looks for who uses
	// the file.
	@Test
	public void aTurnKeepsADeleteBegunInTheSheetOfAPicture()
			throws IOException {
		start();
		file("Box/p.png", TEXT, 1);
		try (var out = new FileOutputStream(new File(library, "Box/p.png"))) {
			Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
					.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
		file("Box/s0.frag", TEXT, 2);
		openDrawer();
		enter("Box");
		tap("p.png");
		Screens.until("its sheet", () -> {
			Dialog sheet = ShadowDialog.getLatestDialog();
			return sheet != null &&
					sheet.findViewById(R.id.image_delete) != null;
		});
		FolderActions actions = ReflectionHelpers.getField(ReflectionHelpers
				.getField(ReflectionHelpers.getField(screen, "screen"),
						"drawer"), "folderActions");
		ShadowPausedLooper main = (ShadowPausedLooper) Shadows.shadowOf(
				Looper.getMainLooper());
		ShadowDialog.getLatestDialog().findViewById(R.id.image_delete)
				.performClick();
		long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (!actions.deletionWaits()) {
			assertTrue("never waits", System.nanoTime() < end);
			main.runOneTask();
		}
		turn("+land");
		Screens.until("it goes", () -> !there("Box/p.png"));
		work();
		assertTrue(there("Box/s0.frag"));
	}

	private void moveTo(String folder) {
		chosenToMove(folder).performClick();
		work();
	}

	// The button that moves what is chosen into folder, not yet tapped.
	private View chosenToMove(String folder) {
		press(R.id.choosing_move);
		Screens.until("the chooser", () -> ReflectionHelpers.getField(drawer,
				"chooser") != null);
		FolderChooser chooser = ReflectionHelpers.getField(drawer, "chooser");
		chooser.browser().go(Level.folder(browser.level().key(), folder));
		work();
		View use = ReflectionHelpers.<View>getField(chooser, "use");
		Screens.until("Use", use::isEnabled);
		return use;
	}

	@Test
	public void thePencilRenamesTheOne() throws IOException {
		in(2);
		hold("s0.frag");
		press(R.id.choosing_rename);
		AlertDialog asks = (AlertDialog) ShadowDialog.getLatestDialog();
		((EditText) asks.findViewById(R.id.name)).setText("sea.frag");
		asks.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		Screens.until("renamed", () -> there("Box/sea.frag"));
		work();
		assertFalse(isChoosing());
		assertTrue(names().contains("sea.frag"));
	}

	@Test
	public void oneThatVanishedIsNoLongerChosen() throws IOException {
		in(3);
		hold("s0.frag");
		tap("s1.frag");
		assertTrue(new File(library, "Box/s0.frag").delete());
		drawer.loadShadersAsync();
		work();
		assertEquals("s1.frag", title());
		assertTrue(new File(library, "Box/s1.frag").delete());
		drawer.loadShadersAsync();
		work();
		assertFalse(isChoosing());
	}

	@Test
	public void aTurnAndHomeKeepThemAndBackEndsThatFirst()
			throws IOException {
		in(3);
		hold("s0.frag");
		tap("Reef");
		controller.pause().stop();
		controller.start().resume();
		work();
		assertEquals("2 chosen", title());
		RuntimeEnvironment.setQualifiers("+land");
		on(controller.recreate());
		work();
		assertTrue(isChoosing());
		assertEquals("2 chosen", title());
		assertTrue(shown("Reef").findViewById(R.id.navigation_chosen)
				.isActivated());
		assertOffers(false, true, true, true, true);
		back();
		assertFalse(isChoosing());
		assertEquals("Box", browser.level().path());
		back();
		assertTrue(browser.isTop());
	}

	@Test
	public void theEndOfTheProcessDropsThem() throws IOException {
		in(3);
		hold("s0.frag");
		Bundle state = new Bundle();
		controller.pause().saveInstanceState(state).stop().destroy();
		on(screens.build(MainActivity.class).setup(state));
		work();
		assertFalse(isChoosing());
	}

	@Test
	public void oneFoundBySearchIsChosenWhereItIs() throws IOException {
		in(3);
		view(R.id.navigation_search).performClick();
		((TextView) view(R.id.navigation_search_field)).setText("two");
		// First by name; the word stands in the code of some examples too.
		Screens.until("found", () -> {
			work();
			return !names().isEmpty() && names().get(0).startsWith("two");
		});
		hold(names().get(0));
		assertOffers(true, true, true, true, true);
		press(R.id.choosing_copy);
		Screens.until("the copy", () -> there("Box/Reef/two copy.frag"));
		work();
		assertFalse(isChoosing());
		assertTrue(browser.isSearching());
	}

	@Test
	public void anExampleOffersWhatCanBeDoneWithIt() {
		start();
		openDrawer();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		browser.go(Level.folder(key, Explore.EXAMPLES));
		work();
		Row shader = null;
		for (int down = 0; shader == null && down < 3; ++down) {
			Level into = null;
			for (Row row : rows()) {
				shader = drawer.choosing().can(row) ? row : shader;
				into = row.enters() != null ? row.enters() : into;
			}
			if (shader == null && into != null) {
				browser.go(into);
				work();
			}
		}
		assertNotNull(shader);
		drawer.choosing().toggle(shader);
		assertOffers(true, true, true, false, false);
		assertFalse(view(R.id.choosing_rename).isShown());
	}

	@Test
	public void onesOpenedLastAreHeldAtTheShader() throws IOException {
		in(3);
		for (String name : new String[]{"s0.frag", "s1.frag"}) {
			drawer.openFile(browser.level().key(), ProjectPath.of("Box/" +
					name), null);
			work();
		}
		ShaderSheet sheet = ReflectionHelpers.getField(ReflectionHelpers
				.<BarFrame>getField(screen, "frame"), "sheet");
		sheet.open();
		work();
		Screens.until("Last opened", () -> {
			work();
			return sheet.page().<android.view.ViewGroup>find(R.id.sheet_seen)
					.getChildCount() > 0;
		});
		android.view.ViewGroup seen = sheet.page().find(R.id.sheet_seen);
		assertTrue(seen.getChildAt(0).performLongClick());
		work();
		assertTrue(isChoosing());
		assertTrue(sheet.isAtList());
		assertEquals("s0.frag", title());
		assertTrue(seen.getChildAt(0).findViewById(R.id.seen_chosen)
				.isActivated());
		assertOffers(true, true, true, true, true);
	}

	@Test
	public void itBeginsAndGoesOnWithoutHolding() throws IOException {
		// With keys; a window takes this as it is made.
		InstrumentationRegistry.getInstrumentation().setInTouchMode(false);
		in(3);
		ShaderSheet sheet = ReflectionHelpers.getField(ReflectionHelpers
				.<BarFrame>getField(screen, "frame"), "sheet");
		sheet.openList();
		work();
		drawer.choosing().begin();
		work();
		assertEquals("Choose", title());
		assertOffers(false, false, false, false, false);
		View tile = shown("s1.frag");
		AccessibilityNodeInfo info = tile.createAccessibilityNodeInfo();
		assertTrue(info.isCheckable());
		assertFalse(info.isChecked());
		boolean named = false;
		for (AccessibilityNodeInfo.AccessibilityAction action :
				info.getActionList()) {
			named |= action.getId() == AccessibilityNodeInfo
					.ACTION_LONG_CLICK && "Choose".contentEquals(
					String.valueOf(action.getLabel()));
		}
		assertTrue(named);
		View focused = shown("s1.frag");
		assertTrue(focused.isFocusable());
		assertTrue(focused.requestFocus());
		for (int action : new int[]{KeyEvent.ACTION_DOWN,
				KeyEvent.ACTION_UP}) {
			focused.dispatchKeyEvent(new KeyEvent(action,
					KeyEvent.KEYCODE_SPACE));
		}
		work();
		assertEquals("s1.frag", title());
		assertTrue(shown("s1.frag").createAccessibilityNodeInfo()
				.isChecked());
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,
				KeyEvent.KEYCODE_ESCAPE));
		screen.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,
				KeyEvent.KEYCODE_ESCAPE));
		work();
		assertFalse(isChoosing());
		assertEquals("Box", browser.level().path());
	}

	@Test
	public void severalAreSharedInOneZipEachAtItsPlace() throws IOException {
		in(3);
		hold("s0.frag");
		tap("s2.frag");
		tap("Reef");
		press(R.id.choosing_share);
		assertFalse(isChoosing());
		List<File> zips = new ArrayList<>();
		Screens.until("the ZIP", () -> {
			work();
			zips.clear();
			find(screen.getCacheDir(), zips);
			return !zips.isEmpty();
		});
		List<String> names = new ArrayList<>();
		try (var zip = new java.util.zip.ZipFile(zips.get(0))) {
			for (var all = zip.entries(); all.hasMoreElements(); ) {
				names.add(all.nextElement().getName());
			}
		}
		for (String path : new String[]{"Box/s0.frag", "Box/s2.frag",
				"Box/Reef/one.frag"}) {
			assertTrue(names.toString(), names.stream().anyMatch(name ->
					name.endsWith(path)));
		}
		assertFalse(names.toString(), names.stream().anyMatch(name ->
				name.endsWith("s1.frag")));
	}

	private static void find(File folder, List<File> zips) {
		for (File file : folder.listFiles()) {
			if (file.isDirectory()) {
				find(file, zips);
			} else if (file.getName().endsWith(".zip")) {
				zips.add(file);
			}
		}
	}

	@Test
	public void oneOfSomebodyElseIsCopiedAndRemovedButNotMoved()
			throws IOException {
		in(1);
		Choosing choosing = drawer.choosing();
		choosing.toggle(seen("mira/Tide", "Low tide"));
		work();
		assertEquals("Low tide", title());
		assertOffers(true, true, true, false, true);
		MaterialButton delete = view(R.id.choosing_delete);
		assertEquals("Remove", delete.getText().toString());
		assertFalse(view(R.id.choosing_rename).isShown());
		// Two are not one ZIP, and one of mine is not removed with them.
		choosing.toggle(seen("ada/Dunes", "Dunes"));
		assertOffers(false, false, true, false, true);
		choosing.toggle(browser.rows().stream().filter(row -> row.name()
				.equals("s0.frag")).findFirst().orElseThrow());
		assertOffers(false, false, false, false, false);
		assertEquals("3 chosen", title());
	}

	private static Projects.Seen seen(String site, String name) {
		return new Projects.Seen("other", ProjectPath.of("main.frag"), 1, 1,
				ProjectSessions.Kind.COMMUNITY, name, site, null);
	}

	@Test
	public void whatLiesElsewhereIsOnlyTakenOffTheList() throws IOException {
		in(1);
		Row place = new Row("content://elsewhere/tree", Row.Kind.FOLDER,
				rows().get(0).picture(), "Elsewhere", null, 1, null,
				Set.of(), Set.of(Row.Action.REMOVE, Row.Action.SHARE));
		drawer.choosing().toggle(place);
		assertOffers(false, true, false, false, true);
		MaterialButton delete = view(R.id.choosing_delete);
		assertEquals("Remove", delete.getText().toString());
		assertEquals(screen.getString(R.string.nav_remove_from_list),
				delete.getContentDescription().toString());
	}

	private String typedCopy(String folder) throws IOException {
		List<String> texts = new ArrayList<>();
		Screens.until("the copy", () -> {
			work();
			texts.clear();
			try (var files = Files.walk(new File(library, folder)
					.toPath())) {
				for (var file : (Iterable<java.nio.file.Path>)
						files::iterator) {
					if (file.toString().endsWith(".frag")) {
						texts.add(new String(Files.readAllBytes(file),
								StandardCharsets.UTF_8));
					}
				}
			} catch (IOException e) {
				return false;
			}
			return !texts.isEmpty();
		});
		return texts.get(0);
	}

	private void openExampleAndType() {
		start();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		ProjectPath path = ProjectPath.of("First steps/GLES 3/main.frag");
		drawer.openFile(key, path, null);
		work();
		ProjectHolds holds = ReflectionHelpers.getField(drawer, "holds");
		OpenProject[] open = {null};
		holds.look(key, opened -> open[0] = opened.project());
		Screens.until("the example", () -> open[0] != null &&
				open[0].document(path) != null);
		open[0].document(path).replace(0, 0, Text.of("// mine\n"));
		work();
		openDrawer();
		browser.go(Level.folder(key, "First steps"));
		work();
	}

	private Row example(boolean open) {
		return browser.rows().stream().filter(row ->
				drawer.choosing().can(row) &&
						row.key().contains("GLES 3") == open)
				.findFirst().orElseThrow();
	}

	// The copy of the open one comes last: its message counts the others.
	@Test
	public void copiesWithTheOpenOneAreToldTogether() {
		openExampleAndType();
		List<Row> others = browser.rows().stream().filter(row ->
				drawer.choosing().can(row) &&
						!row.key().contains("GLES 3")).limit(2).toList();
		drawer.choosing().toggle(example(true));
		others.forEach(drawer.choosing()::toggle);
		// As a finger on the button does.
		Message.letGo();

		press(R.id.choosing_copy);

		String told = screen.getString(R.string.nav_copies_saved, 3);
		Screens.until(told, () -> {
			work();
			return told.equals(said());
		});
	}

	// The list has it as it was delivered, the editor as it is now.
	@Test
	public void theCopyOfTheOpenExampleHasWhatWasTyped()
			throws IOException {
		openExampleAndType();
		drawer.choosing().toggle(example(true));
		press(R.id.choosing_copy);
		assertTrue(typedCopy("GLES 3").startsWith("// mine\n"));
		assertFalse(isChoosing());
	}

	@Test
	public void aCopyOfTheOpenOneThatFailsIsNotCounted() {
		openExampleAndType();
		Object add = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "libraryAdd");
		ReflectionHelpers.setField(add, "copying", true);
		try {
			Set<String> before = Set.of(library.list());
			drawer.choosing().toggle(example(true));
			drawer.choosing().toggle(example(false));
			// As a finger on the button does.
			Message.letGo();
			press(R.id.choosing_copy);
			List<String> told = new ArrayList<>();
			// One message: the count, then why the open one is not.
			String why = screen.getString(R.string.nav_copies_saved, 1) +
					". " + screen.getString(R.string.copy_busy);
			Screens.untilJust("the reason", () -> {
				if (said() != null && !told.contains(said())) {
					told.add(said());
				}
				return told.contains(why);
			});
			List<String> made = new ArrayList<>(List.of(library.list()));
			made.removeAll(before);
			assertEquals(1, made.size());
			assertFalse(told.contains(screen.getString(
					R.string.nav_copies_saved, 2)));
		} finally {
			ReflectionHelpers.setField(add, "copying", false);
		}
	}

	// Taken off the site, or its list was never read: the site has nothing
	// to copy, the editor has it as typed.
	@Test
	public void theOpenShaderThatNoListHasIsCopiedFromTheEditor()
			throws IOException {
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(android.Manifest.permission.INTERNET);
		openExampleAndType();
		OtherShaders others = drawer.others();
		boolean[] read = {false};
		others.read(() -> read[0] = true);
		Screens.until("the site's list", () -> read[0]);
		assertNull(others.find("mira/Tide"));
		ReflectionHelpers.setField(drawer, "shown",
				new Others.Shown(null, "mira/Tide", "0".repeat(64)));
		drawer.choosing().toggle(seen("mira/Tide", "Low tide"));
		press(R.id.choosing_copy);
		assertTrue(typedCopy("GLES 3").startsWith("// mine\n"));
	}

	private void touch(View button) {
		View foot = view(R.id.choosing_foot);
		float x = button.getLeft() + button.getWidth() / 2f;
		float y = button.getTop() + button.getHeight() / 2f;
		long now = android.os.SystemClock.uptimeMillis();
		for (int action : new int[]{MotionEvent.ACTION_DOWN,
				MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(now, now, action, x, y, 0);
			foot.dispatchTouchEvent(event);
			event.recycle();
		}
		work();
	}

	private String said() {
		TextView text = screen.getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_text);
		return text != null ? text.getText().toString() : null;
	}

	private void assertWhy(int id, int why) {
		MaterialButton button = view(id);
		String says = screen.getString(why);
		assertFalse(button.isEnabled());
		assertEquals(button.getText() + ". " + says,
				String.valueOf(button.getContentDescription()));
		touch(button);
		assertEquals(says, said());
	}

	@Test
	public void aDimmedButtonSaysWhy() throws IOException {
		in(2);
		file("Box/noise.glsl", "float n;\n", 1);
		enter("Box");
		drawer.choosing().begin();
		work();
		assertWhy(R.id.choosing_wallpaper, R.string.nav_why_none);
		hold("noise.glsl");
		assertWhy(R.id.choosing_wallpaper, R.string.nav_why_runs);
		assertNull(view(R.id.choosing_move).getContentDescription());
		tap("s0.frag");
		assertWhy(R.id.choosing_wallpaper, R.string.nav_why_one);
		// One of mine with one of somebody else.
		drawer.choosing().toggle(seen("mira/Tide", "Low tide"));
		work();
		for (int id : new int[]{R.id.choosing_share, R.id.choosing_copy,
				R.id.choosing_move, R.id.choosing_delete}) {
			assertWhy(id, R.string.nav_why_mixed);
		}
		tap("noise.glsl");
		tap("s0.frag");
		assertWhy(R.id.choosing_move, R.string.nav_why_own);
		drawer.choosing().toggle(seen("ada/Dunes", "Dunes"));
		work();
		assertWhy(R.id.choosing_share, R.string.nav_why_one);
		assertEquals(3, chosenLeft());
	}

	// Asking why does nothing else.
	private int chosenLeft() {
		drawer.choosing().toggle(seen("ada/Reef", "Reef"));
		work();
		return Integer.parseInt(title().split(" ")[0]);
	}

	// Its word has all the width, below the icon, also as it first comes.
	private void assertWhole(int id) {
		MaterialButton button = view(id);
		assertEquals(button.getWidth() - button.getPaddingLeft() -
				button.getPaddingRight(), button.getLayout().getWidth());
	}

	// Nobody sees a button that never does anything.
	@Test
	public void gitHubIsThereOnlyForARepository() throws IOException {
		in(2);
		String[] repository = {null};
		ReflectionHelpers.setField(drawer.choosing(), "git",
				java.lang.reflect.Proxy.newProxyInstance(
						GitDrawer.class.getClassLoader(),
						new Class<?>[]{GitDrawer.class}, (proxy, method, with) -> {
			if (method.getName().equals("addActions") &&
					with[1].equals(repository[0])) {
				((android.view.Menu) with[0]).add("Commit");
			}
			return null;
		}));
		hold("s0.frag");
		assertEquals(View.GONE, view(R.id.choosing_git).getVisibility());
		int width = view(R.id.choosing_copy).getWidth();
		tap("s0.frag");
		repository[0] = "Box/Reef";
		hold("Reef");
		assertTrue(view(R.id.choosing_git).isShown());
		assertTrue(view(R.id.choosing_git).isEnabled());
		assertWhole(R.id.choosing_git);
		assertTrue(width > view(R.id.choosing_copy).getWidth());
		tap("s1.frag");
		assertEquals(View.GONE, view(R.id.choosing_git).getVisibility());
		assertEquals(width, view(R.id.choosing_copy).getWidth());
	}

	@Test
	public void someoneElsesAreHiddenFromTheListWithOneUndo()
			throws IOException {
		// Without it the list has no shaders of other people.
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(android.Manifest.permission.INTERNET);
		in(1);
		OtherShaders others = drawer.others();
		boolean[] read = {false};
		others.read(() -> read[0] = true);
		Screens.until("the site's list", () -> read[0]);
		hold("s0.frag");
		assertFalse(view(R.id.choosing_hide).isShown());
		tap("s0.frag");
		Choosing choosing = drawer.choosing();
		choosing.toggle(seen("mira/Tide", "Low tide"));
		choosing.toggle(seen("ada/Dunes", "Dunes"));
		work();
		assertEquals(View.GONE, view(R.id.choosing_git).getVisibility());
		assertWhole(R.id.choosing_hide);
		Screens.until("the button", () -> view(R.id.choosing_hide)
				.isEnabled());
		view(R.id.choosing_hide).performClick();
		// The same words for one and for several.
		String hidden = "2 items hidden";
		untilByFrames("the message", () -> hidden.equals(said()), () -> {
			assertFalse(isChoosing());
			assertTrue(others.isHidden("mira/Tide"));
			assertTrue(others.isHidden("ada/Dunes"));
			undo().performClick();
		});
		Screens.until("they are back", () -> !others.isHidden("mira/Tide") &&
				!others.isHidden("ada/Dunes"));
	}
}
