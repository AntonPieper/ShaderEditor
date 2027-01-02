package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.WallpaperManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.OwnNumbers;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.WallpaperSnapshots;
import de.markusfisch.android.shadereditor.service.TwoScreens;
import de.markusfisch.android.shadereditor.service.TwoScreens.On;

// One shader for home and another for the lock screen, chosen at the shader:
// Pond is home's, Sea the lock screen's, Hill a third.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = TwoScreens.class)
public class WallpaperScreensTest {
	private static final String POND = "Pond/main.frag";
	private static final String SEA = "Sea/main.frag";
	private static final String HILL = "Hill/main.frag";

	@Rule
	public final StateWorld world = new StateWorld();

	private Projects projects;

	@Before
	public void ours() throws IOException {
		shadowOf(RuntimeEnvironment.getApplication().getPackageManager())
				.setSystemFeature(PackageManager.FEATURE_LIVE_WALLPAPER, true);
		TwoScreens.show(On.OURS, On.SAME);
		world.write(HILL, StateWorld.PAST);
		projects = new Projects(RuntimeEnvironment.getApplication());
	}

	@Test
	@Config(sdk = {23, 35})
	public void whoWantsOneForBothTapsOnce() {
		world.start(POND);
		assertEquals(text(R.string.wallpaper), button());
		tap();
		assertCopies(POND, null);
		assertEquals(text(R.string.wallpaper_set), message());
		assertEquals(text(R.string.update_wallpaper), button());
		assertFalse(offered());

		world.open(SEA);
		assertEquals(text(R.string.wallpaper), button());
		tap();
		assertCopies(SEA, null);
		assertNull(popup());
	}

	@Test
	public void useOnLockScreenSaysWhoStaysAtHomeAndCanBeUndone() {
		atHome(POND);
		world.open(SEA);
		assertTrue(offered());
		use();
		assertCopies(POND, SEA);
		assertEquals(keeps(R.string.on_lock_screen), message());
		assertFalse("it runs there", offered());

		undo();
		assertCopies(POND, null);
		assertTrue(offered());
	}

	// Home runs a copy that is no file of the library, as of an example.
	@Test
	public void whatStaysAtHomeIsNamedWhenTheLibraryHasNoSuchFile() {
		atHome(POND);
		String[] said = {"unsaid"};
		projects.setWallpaper(Copies.On.HOME, projects.library().prepareSaved(
						ProjectPath.of(POND), UniformTable.builtins()),
				ProjectPath.of(POND), 1f, 0, null, "Examples",
				(files, entry) -> OwnNumbers.NONE, null,
				problem -> said[0] = problem == null ? null : "failed");
		world.until(() -> said[0] == null);
		world.comeBack();
		world.open(SEA);
		use();
		assertEquals(keeps(R.string.on_lock_screen), message());
	}

	// Home got it only just now, so the screens do not differ.
	@Test
	public void anExampleSetWhereOursWasNowhereKeepsNothingElse() {
		TwoScreens.show(On.OTHER, On.OTHER);
		world.start(POND);
		openExample();
		use();
		TwoScreens.show(On.OURS, On.SAME);
		world.comeBack();
		world.work();
		assertEquals(text(R.string.on_lock_screen), message());
	}

	@Test
	public void theExampleAtHomeRunsOnTheLockScreenToo() {
		world.start(POND);
		openExample();
		assertTrue(offered());
		tap();
		assertFalse("it runs there", offered());
	}

	private void openExample() {
		String[] key = {null};
		projects.examples("Examples", id -> key[0] = id);
		world.until(() -> key[0] != null);
		world.open(key[0], "Wallpapers/Ink/main.frag");
	}

	@Test
	public void undoBringsTheOneBeforeBack() {
		two();
		world.open(HILL);
		use();
		assertCopies(POND, HILL);
		undo();
		assertCopies(POND, SEA);
	}

	// Nobody can know there whether it is shown.
	@Test
	@Config(sdk = 23)
	public void android6SaysThatItIsChosen() {
		atHome(POND);
		world.open(SEA);
		use();
		assertCopies(POND, SEA);
		assertEquals(keeps(R.string.for_lock_screen), message());
		assertNull(android());
	}

	@Test
	public void anotherPictureThereOpensAndroidsScreen() {
		atHome(POND);
		TwoScreens.show(On.OURS, On.OTHER);
		world.open(SEA);
		use();
		assertNotNull(android());
		assertCopies(POND, SEA);
		// Chosen there.
		world.leave();
		TwoScreens.show(On.OURS, On.OURS);
		world.comeBack();
		world.work();
		assertEquals(keeps(R.string.on_lock_screen), message());
		assertFalse(offered());
	}

	@Test
	public void backWithoutChoosingItSaysWhatIsTrue() {
		atHome(POND);
		TwoScreens.show(On.OURS, On.OTHER);
		world.open(SEA);
		use();
		assertNotNull(android());
		world.leave();
		world.comeBack();
		world.work();
		assertEquals(world.activity().getString(
				R.string.lock_screen_not_shown, "Sea"), message());
		assertTrue(offered());
		assertEquals(text(R.string.wallpaper), button());
		// Said once.
		bar().dismiss();
		world.until(() -> message().isEmpty());
		world.leave();
		world.comeBack();
		world.work();
		assertEquals("", message());
	}

	// Android's screen for it shows home's copy, and may set both.
	@Test
	@Config(sdk = {23, 35})
	public void whereOursIsNowhereHomesCopyIsSetToo() {
		TwoScreens.show(On.OTHER, On.SAME);
		world.start(SEA);
		use();
		assertCopies(SEA, SEA);
		assertNotNull(android());
	}

	@Test
	@Config(sdk = {23, 35})
	public void whereOneOfTwoIsOpenTheButtonRenewsThatOne() {
		two();
		assertEquals(text(R.string.update_lock_screen), button());
		File home = projects.wallpaper().current().folder();
		File lock = projects.lockScreen().current().folder();
		tap();
		assertNull(popup());
		assertCopies(POND, SEA);
		assertEquals(home, projects.wallpaper().current().folder());
		assertFalse(lock.equals(projects.lockScreen().current().folder()));

		world.open(POND);
		assertEquals(text(R.string.update_wallpaper), button());
		lock = projects.lockScreen().current().folder();
		tap();
		assertNull(popup());
		assertCopies(POND, SEA);
		assertEquals(lock, projects.lockScreen().current().folder());
	}

	@Test
	public void theRenewedOneIsSaidWithoutUndo() {
		atHome(POND);
		world.open(SEA);
		use();
		assertEquals(keeps(R.string.on_lock_screen), message());
		// A touch: the Undo before it does not stay for the copy after it.
		world.activity().onUserInteraction();
		tap();
		world.until(() -> text(R.string.lock_screen_updated).equals(
				message()));
		assertFalse(shown(com.google.android.material.R.id.snackbar_action));
	}

	@Test
	@Config(sdk = {23, 35})
	public void aThirdAsksForWhichScreen() {
		two();
		world.open(HILL);
		assertTrue(button().startsWith(text(R.string.wallpaper)));
		assertTrue("an arrow", button().length() >
				text(R.string.wallpaper).length());
		tap();
		assertEquals(List.of("Home screen", "Lock screen", "Both"), entries());
		assertCopies(POND, SEA);
		pick(1);
		assertCopies(POND, HILL);
		assertEquals(text(R.string.update_lock_screen), button());
		assertEquals(keeps(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
				? R.string.on_lock_screen : R.string.for_lock_screen),
				message());
	}

	// Under each other while "Update lock screen" needs the whole width.
	@Test
	@Config(qualifiers = "w360dp-h740dp-xhdpi")
	public void withShorterWordsTheButtonsStandSideBySideAgain() {
		two();
		world.activity().findViewById(R.id.sheet_wallpaper).getRootView()
				.requestLayout();
		world.work();
		LinearLayout row = (LinearLayout) view().getParent();
		assertEquals(LinearLayout.VERTICAL, row.getOrientation());
		world.open(HILL);
		assertEquals(LinearLayout.HORIZONTAL, row.getOrientation());
	}

	@Test
	public void aThirdGoesToTheHomeScreenOrToBoth() {
		two();
		world.open(HILL);
		tap();
		pick(0);
		assertCopies(HILL, SEA);
		assertEquals(text(R.string.update_wallpaper), button());

		world.open(POND);
		tap();
		pick(2);
		assertCopies(POND, null);
		assertEquals(text(R.string.update_wallpaper), button());
		world.open(HILL);
		assertEquals(text(R.string.wallpaper), button());
	}

	@Test
	public void afterARenameItFollows() {
		two();
		boolean[] done = {false};
		world.file().getProject().rename(ProjectPath.of(SEA),
				ProjectPath.of("Sea/tide.frag"), moved -> done[0] = true);
		world.until(() -> done[0] && "Sea/tide.frag".equals(world.shown()));
		world.leave();
		world.comeBack();
		world.work();
		assertEquals(text(R.string.update_lock_screen), button());
		assertFalse(offered());
	}

	@Test
	public void afterARenameTheButtonIsRightAtOnce() {
		two();
		boolean[] done = {false};
		world.file().getProject().rename(ProjectPath.of(SEA),
				ProjectPath.of("Sea/tide.frag"), moved -> done[0] = true);
		world.until(() -> done[0] && "Sea/tide.frag".equals(world.shown()));
		world.work();
		assertEquals(text(R.string.update_lock_screen), button());
		assertFalse(offered());
	}

	@Test
	public void turnedInAndroidsScreenItStillSaysWhatIsTrue() {
		atHome(POND);
		TwoScreens.show(On.OURS, On.OTHER);
		world.open(SEA);
		use();
		assertNotNull(android());
		world.turn();
		world.work();
		assertEquals(world.activity().getString(
				R.string.lock_screen_not_shown, "Sea"), message());
	}

	// The phone's colours are the new wallpaper's then.
	@Test
	public void theLineOutlastsAScreenMadeAnewAndIsSaidOnce() {
		atHome(POND);
		TwoScreens.show(On.OURS, On.OTHER);
		world.open(SEA);
		use();
		world.leave();
		TwoScreens.show(On.OURS, On.OURS);
		world.comeBack();
		world.work();
		assertEquals(keeps(R.string.on_lock_screen), message());
		world.turn();
		world.work();
		assertEquals(keeps(R.string.on_lock_screen), message());
		bar().dismiss();
		world.until(() -> message().isEmpty());
		world.turn();
		world.work();
		assertEquals("", message());
	}

	@Test
	public void undoGoesOnceTheSettingsChoseAnother() {
		atHome(POND);
		world.open(SEA);
		use();
		assertTrue(shown(com.google.android.material.R.id.snackbar_action));
		world.leave();
		ProjectPath hill = ProjectPath.of(HILL);
		projects.setCopy(projects.lockScreen(), projects.library()
				.prepareSaved(hill, UniformTable.builtins()), hill, 1f, 0,
				projects.savedNumbers(UniformTable.builtins()),
				problem -> assertNull(problem));
		world.work();
		assertCopies(POND, HILL);
		world.comeBack();
		world.until(() -> message().isEmpty());
		assertCopies(POND, HILL);
	}

	// A photo at home: what was chosen for the lock screen stays until it is
	// said where the third goes.
	@Test
	public void wallpaperForHomeKeepsTheLockScreensOwn() {
		two();
		TwoScreens.show(On.OTHER, On.OURS);
		world.open(HILL);
		tap();
		assertEquals(List.of(text(R.string.home_screen),
				text(R.string.the_lock_screen), text(R.string.both_screens)),
				entries());
		assertCopies(POND, SEA);
		pick(0);
		assertCopies(HILL, SEA);
		assertNotNull(android());
	}

	private void atHome(String path) {
		world.start(path);
		tap();
		assertCopies(path, null);
	}

	private void two() {
		atHome(POND);
		world.open(SEA);
		use();
		assertCopies(POND, SEA);
		bar().dismiss();
		world.work();
	}

	private void assertCopies(String home, String lock) {
		world.work();
		assertEquals(home, entry(projects.wallpaper()));
		assertEquals(lock, entry(projects.lockScreen()));
	}

	private static String entry(WallpaperSnapshots of) {
		return of.current() == null ? null
				: of.current().origin().toString();
	}

	private String text(int id) {
		return world.activity().getString(id);
	}

	private String keeps(int id) {
		return world.activity().getString(R.string.home_screen_keeps,
				text(id), "Pond");
	}

	private TextView view() {
		return world.activity().findViewById(R.id.sheet_wallpaper);
	}

	private String button() {
		return view().getText().toString();
	}

	private void tap() {
		view().performClick();
		world.work();
	}

	private Act use(List<List<Act>> groups) {
		String title = text(R.string.use_on_lock_screen);
		for (List<Act> group : groups) {
			for (Act act : group) {
				if (title.contentEquals(act.title())) {
					return act;
				}
			}
		}
		return null;
	}

	private OpenShader subject() {
		return StateWorld.field(StateWorld.field(StateWorld.field(
				StateWorld.field(world.activity(), "frame"), "sheet"),
				"content"), "subject");
	}

	private boolean offered() {
		return use(subject().acts()) != null;
	}

	private void use() {
		use(subject().acts()).run().run();
		world.work();
	}

	// Android's own screen, if it was opened since it was asked last.
	private Intent android() {
		Intent opened = shadowOf(world.activity()).getNextStartedActivity();
		if (opened != null) {
			assertEquals(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER,
					opened.getAction());
		}
		return opened;
	}

	private static PopupWindow popup() {
		PopupWindow popup = shadowOf(RuntimeEnvironment.getApplication())
				.getLatestPopupWindow();
		return popup != null && popup.isShowing() ? popup : null;
	}

	private static List<String> entries() {
		ListView list = list(popup().getContentView());
		List<String> titles = new ArrayList<>();
		for (int i = 0; i < list.getAdapter().getCount(); ++i) {
			titles.add(((MenuItem) list.getAdapter().getItem(i)).getTitle()
					.toString());
		}
		return titles;
	}

	private void pick(int at) {
		ListView list = list(popup().getContentView());
		list.performItemClick(list.getChildAt(at), at, at);
		world.work();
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

	private void undo() {
		part(com.google.android.material.R.id.snackbar_action).performClick();
		world.work();
	}

	private Snackbar bar() {
		return (Snackbar) world.activity().getWindow().getDecorView()
				.getTag(R.id.message_kept);
	}

	private TextView part(int id) {
		return ReflectionHelpers.<View>callInstanceMethod(bar(), "getView")
				.findViewById(id);
	}

	private boolean shown(int id) {
		return part(id).getVisibility() == View.VISIBLE;
	}

	private String message() {
		return bar() == null || !bar().isShownOrQueued() ? "" : part(
				com.google.android.material.R.id.snackbar_text).getText()
				.toString();
	}
}
