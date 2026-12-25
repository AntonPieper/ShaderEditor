package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Looper;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.recyclerview.widget.LinearLayoutManager;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.FirstSteps;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// A folder with a main shader is that shader, on the real screen.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "en-rUS-w360dp-h640dp")
public class DrawerProjectTest extends DrawerOnScreen {
	private static final String TEXT = "void main() {\n" +
			"\tgl_FragColor = vec4(1.0);\n}\n";

	private void water() throws IOException {
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"wide.frag\"}", 3);
		file("Water/Pond/wide.frag", TEXT, 3);
		file("Water/Pond/waves.frag", TEXT, 2);
		file("Water/Glow/main.frag", TEXT, 4);
		file("Water/Studies/a.frag", TEXT, 5);
		file("Water/Lost/shader-project.json",
				"{\"entry\": \"gone.frag\"}", 6);
		file("Water/Lost/a.frag", TEXT, 6);
	}

	private String open() {
		Item.Place open = ReflectionHelpers.getField(drawer, "open");
		return open != null ? open.key() : null;
	}

	// What a long press on the tile named name offers.
	private ListView menu(String name) {
		shown(name).performLongClick();
		return list(Shadows.shadowOf((Application) screen
				.getApplicationContext()).getLatestPopupWindow()
				.getContentView());
	}

	private static ListView list(View in) {
		if (in instanceof ListView list) {
			return list;
		}
		ViewGroup group = (ViewGroup) in;
		for (int i = 0; i < group.getChildCount(); ++i) {
			ListView list = group.getChildAt(i) instanceof ViewGroup
					? list(group.getChildAt(i))
					: null;
			if (list != null) {
				return list;
			}
		}
		return null;
	}

	private static CharSequence title(ListView menu, int at) {
		return ((MenuItem) menu.getAdapter().getItem(at)).getTitle();
	}

	private void showFiles(String name) {
		ListView menu = menu(name);
		assertEquals("Show files", title(menu, 0));
		menu.performItemClick(null, 0, 0);
		work();
	}

	private List<String> row() {
		ExtraKeysManager keys = ReflectionHelpers.getField(
				ReflectionHelpers.<Object>getField(screen, "screen"),
				"extraKeysManager");
		List<String> names = new ArrayList<>();
		for (FileRow.Entry entry : ReflectionHelpers
				.<List<FileRow.Entry>>getField(ReflectionHelpers
						.<Object>getField(keys, "files"), "entries")) {
			names.add(entry.selected() ? "*" + entry.name() : entry.name());
		}
		return names;
	}

	// Back from Home the folder is read again. A screen reader looks for
	// its line in the list then, which a line that comes and goes disturbs.
	@Test
	public void comingBackChangesNothingInTheList() throws IOException {
		start();
		water();
		enter("Water");
		List<String> changes = new ArrayList<>();
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		list.getAdapter().registerAdapterDataObserver(
				new RecyclerView.AdapterDataObserver() {
					@Override
					public void onItemRangeInserted(int at, int count) {
						changes.add("inserted at " + at);
					}

					@Override
					public void onItemRangeRemoved(int at, int count) {
						changes.add("removed at " + at);
					}

					@Override
					public void onChanged() {
						changes.add("all");
					}
				});

		controller.pause().stop();
		work();
		controller.restart().start().resume();
		work();

		assertEquals(List.of(), changes);
	}

	@Test
	public void aTapRunsItAndItsFilesAreInTheRow() throws IOException {
		start();
		water();
		file("Water/Pond/deep/noise.glsl", "", 3);
		file("Water/Pond/README.md", "# Pond", 3);
		enter("Water");
		assertEquals(List.of("Glow", "Lost", "Pond", "Studies"),
				names());
		shown("Pond").performClick();
		work();
		assertEquals("Water/Pond/wide.frag", open());
		assertEquals(List.of("*wide.frag", "waves.frag", "noise.glsl",
				"README.md", "shader-project.json"), row());
		enter("Water");
		shown("Glow").performClick();
		work();
		assertEquals("Water/Glow/main.frag", open());
		assertEquals(List.of("*main.frag"), row());
		enter("Water");
		shown("Studies").performClick();
		work();
		assertEquals("Water/Studies", browser.level().path());
	}

	// What a README links orders no folder of mine, but it says its first
	// words over the list, and a look or an order chosen before is gone.
	@Test
	public void mineIsAlwaysPicturesFromAToZ() throws IOException {
		start();
		ShaderEditorApp.preferences.getSharedPreferences().edit()
				.putBoolean("drawer_pictures", false).commit();
		file("Air/Wind 10.frag", TEXT, 1);
		file("Air/Wind 2.frag", TEXT, 5);
		file("Air/Storm/main.frag", TEXT, 9);
		file("Air/README.md", """
				What moves.

				## Best
				- [Two](Wind%202.frag) The best
				""", 2);
		enter("Air");
		assertEquals(List.of("Storm", "Wind 2.frag", "Wind 10.frag",
				"README.md"), names());
		assertEquals(1, browser.listing().sections().size());
		assertNull(browser.listing().sections().get(0).heading());
		assertEquals("What moves.", browser.listing().intro().text());
		assertNotNull(shown("Wind 2.frag").findViewById(
				R.id.navigation_tile));
		shown("README.md");
	}

	// To rename one, or to delete it.
	@Test
	public void itsFolderIsALongPressAway() throws IOException {
		start();
		water();
		enter("Water");
		showFiles("Pond");
		assertEquals("Water/Pond", browser.level().path());
		assertEquals(Set.of("wide.frag", "waves.frag",
				"shader-project.json"), new HashSet<>(names()));
		enter("Water");
		assertEquals("Rename", title(menu("Studies"), 0));
	}

	// The drawer opens where the project's picture is, whichever of its
	// files is in the editor.
	@Test
	public void aFileOfAProjectLeadsBackToThePicture() throws IOException {
		start();
		water();
		enter("Water");
		shown("Pond").performClick();
		work();
		RowFiles files = ReflectionHelpers.getField(drawer, "rowFiles");
		files.open(ProjectPath.of("Water/Pond/waves.frag"));
		work();
		assertEquals("Water/Pond/waves.frag", open());
		assertEquals(List.of("wide.frag", "*waves.frag",
				"shader-project.json"), row());
		assertEquals("Water", browser.level().path());
	}

	@Test
	public void aProjectWithoutItsMainShaderIsAFolderThatSaysWhy()
			throws IOException {
		start();
		water();
		enter("Water");
		var lost = rows().get(names().indexOf("Lost"));
		assertNull(lost.main());
		assertEquals("No main shader", lost.picture().under());
		shown("Lost").performClick();
		work();
		assertEquals("Water/Lost", browser.level().path());
		assertEquals(List.of("a.frag", "shader-project.json"), names());
		assertEquals("Runs gone.frag", rows().get(1).detail());
		// The file is there again.
		file("Water/Lost/gone.frag", TEXT, 1);
		enter("Water");
		assertEquals("Water/Lost/gone.frag",
				rows().get(names().indexOf("Lost")).main());
	}

	// One file that cannot be read takes nothing from the others.
	@Test
	public void aProjectWithAFileThatCannotBeReadIsOnePicture()
			throws IOException {
		start();
		water();
		File closed = new File(library, "Water/Pond/waves.frag");
		assertTrue(closed.setReadable(false));
		assertFalse(closed.canRead());
		enter("Water");
		assertEquals(List.of("Glow", "Lost", "Pond", "Studies"), names());
		shown("Pond").performClick();
		work();
		assertEquals("Water/Pond/wide.frag", open());
		assertEquals(List.of("*wide.frag", "waves.frag",
				"shader-project.json"), row());
		RowFiles files = ReflectionHelpers.getField(drawer, "rowFiles");
		files.open(ProjectPath.of("Water/Pond/waves.frag"));
		work();
		assertEquals("Water/Pond/wide.frag", open());
	}

	// What is read late changes what a tile shows, not where any stands.
	@Test
	public void allTilesAreAsHigh() throws IOException {
		start();
		water();
		file("Water/Loose.frag", TEXT, 7);
		enter("Water");
		for (String name : new String[]{"Loose.frag", "Pond", "Studies",
				"Lost"}) {
			View tile = shown(name).findViewById(R.id.navigation_tile);
			assertEquals(name, tile.getWidth() * 43 / 50, tile.getHeight());
		}
	}

	// Another app wrote another name into the manifest.
	@Test
	public void aManifestIsReadAgainWhenItChanged() throws IOException {
		start();
		water();
		enter("Water");
		file("Water/Pond/shader-project.json",
				"{\"entry\": \"waves.frag\"}", 1);
		enter("Water");
		assertEquals("Water/Pond/waves.frag",
				rows().get(names().indexOf("Pond")).main());
		new File(library, "Water/Pond/shader-project.json").delete();
		enter("Water");
		assertNull(rows().get(names().indexOf("Pond")).main());
	}

	private Object sheet() {
		return ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(drawer, "imageSheets"), "sheet");
	}

	// The drawer may have been left anywhere, and stays there.
	@Test
	public void aPictureInTheRowShowsWhereverTheDrawerIs()
			throws IOException {
		start();
		file("Water/Pond/main.frag", TEXT, 3);
		file("Water/Pond/leaf.png", "", 3);
		Files.write(new File(library, "Water/Pond/leaf.png").toPath(),
				new byte[]{(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a,
						'\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'});
		enter("Water");
		shown("Pond").performClick();
		work();
		Level examples = Level.root(ReflectionHelpers.getField(drawer,
				"examplesKey"));
		browser.go(examples);
		work();
		RowFiles row = ReflectionHelpers.getField(drawer, "rowFiles");
		row.open(ProjectPath.of("Water/Pond/leaf.png"));
		work();
		assertNotNull(sheet());
		assertEquals(examples, browser.level());
	}

	@Test
	public void theWallpapersMarkIsOnItsProject() throws IOException {
		start();
		water();
		enter("Water");
		ReflectionHelpers.setField(browser.folder(), "wallpaper",
				"Water/Pond/wide.frag");
		browser.refresh();
		for (Row row : rows()) {
			assertEquals(row.name(), row.name().equals("Pond"),
					row.marks().contains(Row.Mark.WALLPAPER));
		}
	}

	@Test
	public void aProjectRunsAtATapBeforeTheFoldersAreRead()
			throws IOException {
		lastOfTwoTaps(false);
	}

	// The files tapped are read side by side: the first may end last.
	@Test
	public void theLastTapCountsAlsoWhenTheFirstIsReadLater()
			throws IOException {
		lastOfTwoTaps(true);
	}

	// As after the process ended: the names are there without a look into
	// any folder, and neither the walk of all nor a file tapped is read.
	private void lastOfTwoTaps(boolean backwards) throws IOException {
		start();
		water();
		openDrawer();
		enter("Water");
		Kept kept = Kept.of(browser.folder().key());
		Executor looks = ReflectionHelpers.getStaticField(FolderSource.class,
				"LOOKS");
		List<Runnable> held = new ArrayList<>();
		List<Runnable> walk;
		ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
				(Executor) held::add);
		try {
			kept.known = null;
			ReflectionHelpers.<Map<?, ?>>getField(kept.holdings, "held")
					.clear();
			ReflectionHelpers.callInstanceMethod(browser.folder(), "read",
					ReflectionHelpers.ClassParameter.from(String.class,
							"Water"));
			work();
			browser.refresh();
			assertEquals(List.of("Glow", "Lost", "Pond", "Studies"), names());
			for (Row row : rows()) {
				assertNull(row.name(), row.main());
			}
			shown("Studies").performClick();
			work();
			assertEquals("Water/Studies", browser.level().path());
			browser.go(browser.level().up());
			work();
			walk = List.copyOf(held);
			held.clear();
			// The last tap counts.
			shown("Glow").performClick();
			work();
			shown("Pond").performClick();
			work();
		} finally {
			ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
					looks);
		}
		if (backwards) {
			Collections.reverse(held);
		}
		held.forEach(Runnable::run);
		work();
		assertEquals("Water/Pond/wide.frag", open());
		// Closed, it goes to where the file in the editor is listed.
		drawer.gone();
		assertEquals("Water", browser.level().path());
		walk.forEach(Runnable::run);
		work();
		assertEquals("Water", browser.level().path());
	}

	@Test
	public void anotherLevelLetsTheFileTappedGo() throws IOException {
		String[] before = new String[1];
		afterASlowTap(() -> {
			before[0] = open();
			browser.go(browser.level().up());
		});
		assertEquals(before[0], open());
	}

	@Test
	public void enterInTheSearchLetsTheFileTappedGo() throws IOException {
		afterASlowTap(() -> browser.tap(rows().get(
				names().indexOf("Loose.frag"))));
		assertEquals("Water/Loose.frag", open());
	}

	@Test
	public void aFileInTheRowLetsTheFileTappedGo() throws IOException {
		afterASlowTap(() -> row("Loose.frag"));
		assertEquals("Loose.frag", open());
	}

	@Test
	public void newLetsTheFileTappedGo() throws IOException {
		afterASlowTap(() -> {
			drawer.showNewShader();
			ReflectionHelpers.<NavigationDrawer.Host>getField(drawer, "host")
					.onOpenMade(browser.level().key(),
							ProjectPath.of("Water/Loose.frag"));
		});
		assertEquals("Water/Loose.frag", open());
	}

	@Test
	public void backLetsTheFileTappedGo() throws IOException {
		String[] before = new String[1];
		afterASlowTap(() -> {
			before[0] = open();
			screen.getOnBackPressedDispatcher().onBackPressed();
			shut();
		});
		assertEquals(before[0], open());
	}

	// Sideways it closes the drawer.
	@Test
	public void backThatClosesTheDrawerLetsTheFileTappedGo()
			throws IOException {
		RuntimeEnvironment.setQualifiers("+land");
		inWater();
		openAtOnce();
		String before = open();
		afterPond(() -> {
			screen.getOnBackPressedDispatcher().onBackPressed();
			// Its slide needs drawn frames.
			for (int i = 0; i < 60; ++i) {
				Shadows.shadowOf(Looper.getMainLooper()).idleFor(
						Duration.ofMillis(16));
				screen.findViewById(R.id.drawer_layout).computeScroll();
			}
			assertFalse(shaders().isShown());
		});
		assertEquals(before, open());
	}

	// As the app's settings ask for it. The drawer stays open.
	@Test
	public void firstStepsAskedForLetTheFileTappedGo() throws IOException {
		afterASlowTap(() -> {
			int asked = asked();
			controller.newIntent(new Intent(FirstSteps.ACTION));
			Screens.until("First steps", () -> asked() > asked);
		});
		assertEquals("First steps.frag", open());
	}

	@Test
	public void undoLetsTheFileTappedGo() throws IOException {
		inWater();
		File loose = new File(library, "Water/Loose.frag");
		shown("Loose.frag").performClick();
		work();
		openDrawer();
		enter("Water");
		browser.folder().at(browser.level()).act(rows().get(
				names().indexOf("Loose.frag")), Row.Action.DELETE);
		work();
		((AlertDialog) ShadowDialog.getLatestDialog())
				.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
		Screens.until("Undo", () -> !loose.exists() && undo() != null);
		work();
		afterPond(() -> {
			int asked = asked();
			undo().performClick();
			Screens.until("Loose.frag again", () -> asked() > asked);
		});
		assertEquals("Water/Loose.frag", open());
	}

	private View undo() {
		return screen.getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	private int asked() {
		return ReflectionHelpers.<ProjectFileManager>getField(
				ReflectionHelpers.<Object>getField(screen, "screen"),
				"files").asked();
	}

	@Test
	public void aTapInTheDrawerLetsTheFileOfTheRowGo() throws IOException {
		inWater();
		slowly(() -> row("Loose.frag"),
				() -> shown("Loose.frag").performClick());
		assertEquals("Water/Loose.frag", open());
	}

	// Closed, it goes to another level by itself: nobody tapped anything.
	@Test
	public void aClosedDrawerThatMovesKeepsTheFileOfTheRow()
			throws IOException {
		inWater();
		shut();
		slowly(() -> row("Loose.frag"),
				() -> browser.go(browser.level().up()));
		assertEquals("Loose.frag", open());
	}

	private void row(String path) {
		ReflectionHelpers.<RowFiles>getField(drawer, "rowFiles")
				.open(ProjectPath.of(path));
	}

	private void inWater() throws IOException {
		start();
		water();
		file("Water/Loose.frag", TEXT, 7);
		file("Loose.frag", TEXT, 7);
		openDrawer();
		enter("Water");
	}

	private void afterASlowTap(Runnable then) throws IOException {
		inWater();
		afterPond(then);
	}

	private void afterPond(Runnable then) {
		slowly(() -> shown("Pond").performClick(), then);
	}

	// A file is tapped, then happens while it is still being read, and that
	// read ends last.
	private void slowly(Runnable tap, Runnable then) {
		Executor looks = ReflectionHelpers.getStaticField(FolderSource.class,
				"LOOKS");
		List<Runnable> held = new ArrayList<>();
		ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
				(Executor) held::add);
		try {
			tap.run();
			work();
			assertFalse(held.isEmpty());
			then.run();
			work();
		} finally {
			ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
					looks);
		}
		Collections.reverse(held);
		held.forEach(Runnable::run);
		work();
	}

	@Test
	public void aClosedDrawerLeavesTheProjectOnceTheFoldersAreRead()
			throws IOException {
		startedInAProject(() -> {
		});
		assertEquals("Water", browser.level().path());
	}

	@Test
	public void anOpenDrawerStaysWhenTheFoldersAreRead() throws IOException {
		startedInAProject(this::openAtOnce);
		assertEquals("Water/Pond", browser.level().path());
	}

	// Also where the person went away and came back.
	@Test
	public void aDrawerThePersonMovedStaysWhenTheFoldersAreRead()
			throws IOException {
		startedInAProject(() -> {
			Level pond = browser.level();
			browser.go(pond.up());
			browser.go(pond);
		});
		assertEquals("Water/Pond", browser.level().path());
	}

	// The root is the top: it is home already.
	@Test
	public void aDrawerScrolledAtTheRootStaysAfterATurn()
			throws IOException {
		start();
		for (int i = 10; i < 60; ++i) {
			file("S" + i + ".frag", TEXT, 3);
		}
		browser.folder().forget();
		work();
		int[] before = new int[1];
		startedAgain(() -> {
			controller.recreate();
			on(controller);
			work();
			openAtOnce();
			work();
			browser.list().scrollToPosition(FolderBrowser.adapter(
					browser.list()).getItemCount() - 1);
			work();
			before[0] = first();
			shut();
		});
		// Closed, the page stands at the shader.
		openDrawer();
		assertTrue(before[0] > 0);
		assertEquals(before[0], first());
	}

	// The library comes after the screen is made again: a closed drawer
	// does not go home for that.
	@Test
	public void aDrawerClosedBeforeATurnOpensAtItsPlace() throws IOException {
		scrolledInAFolder("Many");
		int before = first();
		shut();
		turn();
		openAtOnce();
		work();
		assertEquals("Many", browser.level().path());
		assertEquals(before, first());
	}

	@Test
	public void anotherFolderOpenedBetweenKeepsItsOwnPlace()
			throws IOException {
		scrolledInAFolder("Many");
		many("More", 40);
		enter("More");
		browser.list().scrollToPosition(20);
		work();
		int before = first();
		assertTrue(before > 0);
		shut();
		turn();
		openAtOnce();
		work();
		assertEquals("More", browser.level().path());
		assertEquals(before, first());
	}

	@Test
	public void aListThatGotShorterStandsAtItsEnd() throws IOException {
		scrolledInAFolder("Many");
		shut();
		for (int i = 20; i < 60; ++i) {
			assertTrue(new File(library, "Many/S" + i + ".frag").delete());
		}
		turn();
		openAtOnce();
		work();
		LinearLayoutManager layout =
				(LinearLayoutManager) browser.list().getLayoutManager();
		assertEquals("Many", browser.level().path());
		assertEquals(layout.getItemCount() - 1,
				layout.findLastVisibleItemPosition());
		assertTrue(first() > 0);
	}

	private void many(String folder, int count) throws IOException {
		for (int i = 10; i < 10 + count; ++i) {
			file(folder + "/S" + i + ".frag", TEXT, 3);
		}
	}

	private void scrolledInAFolder(String folder) throws IOException {
		start();
		many(folder, 50);
		enter(folder);
		openAtOnce();
		work();
		browser.list().scrollToPosition(FolderBrowser.adapter(
				browser.list()).getItemCount() - 1);
		work();
		assertTrue(first() > 0);
	}

	private void turn() {
		work();
		RuntimeEnvironment.setQualifiers("+land");
		controller.recreate();
		on(controller);
		work();
	}

	// Of the list's own rows.
	private int first() {
		return ((LinearLayoutManager) browser.list().getLayoutManager())
				.findFirstVisibleItemPosition() -
				(shaders() instanceof PagePanel ? SheetPage.HEADS : 0);
	}

	// The drawer's slide needs drawn frames.
	private void openAtOnce() {
		if (shaders() instanceof PagePanel) {
			shaders().open();
		} else {
			screen.<DrawerLayout>findViewById(R.id.drawer_layout)
					.openDrawer(GravityCompat.START, false);
		}
	}

	private void shut() {
		shaders().close();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		assertFalse(shaders().isShown());
	}

	private ListHolder shaders() {
		return ReflectionHelpers.<BarFrame>getField(screen, "frame")
				.shaders();
	}

	// The app starts on a project's file after its process ended; before
	// happens while no folder has been read yet.
	private void startedInAProject(Runnable before) throws IOException {
		start();
		water();
		enter("Water");
		shown("Pond").performClick();
		work();
		startedAgain(() -> {
			assertEquals("Water/Pond", browser.level().path());
			before.run();
		});
	}

	private void startedAgain(Runnable before) {
		Kept kept = Kept.of(browser.folder().key());
		screen.finish();
		Executor looks = ReflectionHelpers.getStaticField(FolderSource.class,
				"LOOKS");
		List<Runnable> held = new ArrayList<>();
		ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
				(Executor) held::add);
		try {
			kept.known = null;
			for (String map : List.of("held", "mains")) {
				ReflectionHelpers.<Map<?, ?>>getField(kept.holdings, map)
						.clear();
			}
			on(screens.build(MainActivity.class).setup());
			work();
			before.run();
			work();
		} finally {
			ReflectionHelpers.setStaticField(FolderSource.class, "LOOKS",
					looks);
		}
		held.forEach(Runnable::run);
		work();
		assertNotNull(kept.known);
	}
}
