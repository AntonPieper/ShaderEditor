package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.adapter.Samples;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectSessions;
import de.markusfisch.android.shadereditor.project.Projects;

// What counts as opened, by the screen itself.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "w640dp-h360dp-land")
public class LastOpenedScreenTest {
	private static final int ROUNDS = 100;
	private static final String CODE = "void main() {}\n";

	@Rule
	public final Screens screens = new Screens();

	private ActivityController<MainActivity> screen;
	private File folder;

	@Before
	public void start() throws IOException {
		autoSave(false);
		Shadows.shadowOf(RuntimeEnvironment.getApplication())
				.grantPermissions(Manifest.permission.INTERNET);
		folder = ReflectionHelpers.callInstanceMethod(new Projects(
				RuntimeEnvironment.getApplication()).library(), "folder");
		folder.mkdirs();
		write("main.frag", CODE);
		write("a.frag", CODE);
		write("notes.frag", "// not yet a shader\n");
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		work();
	}

	@After
	public void end() {
		autoSave(true);
	}

	@Test
	public void theStartASaveABuildAndATurnDoNotCount() {
		assertEquals(List.of(), opened());
		ProjectFile file = files().file();
		file.getProject().document(file.getPath())
				.replace(0, 0, Text.of("// typed\n"));
		file.save(true);
		work();
		files().run();
		work();
		screen.recreate();
		work();
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		work();
		assertEquals(List.of(), opened());
	}

	@Test
	public void aTapInTheDrawerCounts() {
		tap("a.frag");
		assertEquals(List.of("a.frag"), opened());
	}

	@Test
	public void aShaderLeftBeforeItRanCountsAndATextDoesNot()
			throws IOException {
		write("new.frag", CODE);
		write("text.frag", "// not yet a shader\n");
		leftUndecided("main.frag", "text.frag", "new.frag");
		assertEquals(List.of("main.frag", "new.frag"), opened());
	}

	// Each pass of a shader brings one: its rows show it, and what was
	// opened is not read again for it.
	@Test
	public void aKeptPictureReachesLastOpenedWithoutReadingIt() {
		tap("a.frag");
		StorageRoot root = ReflectionHelpers.getField(drawer(), "storageRoot");
		assertEquals("a.frag", root.opened().get(0).path());
		String key = files().key();
		Projects projects = new Projects(screen.get());
		// Behind the screen: a reading would find it.
		projects.noteOpened(key, ProjectPath.of("main.frag"), null);
		boolean[] kept = {false};
		projects.setPreview(key, ProjectPath.of("a.frag"), "r",
				new byte[]{1, 2}, problem -> kept[0] = true);
		until("the picture kept", () -> kept[0]);

		drawer().setPicture(key, ProjectPath.of("a.frag"));
		work();

		assertEquals(1, root.opened().size());
		assertEquals("a.frag", root.opened().get(0).path());
		Assert.assertArrayEquals(new byte[]{1, 2},
				root.opened().get(0).shot().read());
		assertEquals(List.of("main.frag", "a.frag"), opened());
	}

	// As when it is decided: it is only shown.
	@Test
	public void aFileOfWhatRunsDoesNotCountLeftOrDecided()
			throws IOException {
		write("inc.frag", "void mainImage(out vec4 c, in vec2 p) {}\n");
		write("whole.frag", "#include \"inc.frag\"\n" + CODE);
		asTapped(files().key(), ProjectPath.of("whole.frag"));
		leftUndecided("whole.frag", "inc.frag");
		assertEquals(List.of("whole.frag"), opened());
		asTapped(files().key(), ProjectPath.of("inc.frag"));
		assertEquals(List.of("whole.frag"), opened());
	}

	// Each is tapped and left for the next, at the end for last, while the
	// thread that reads whether a text runs is held. They are files written
	// since the start, which shows the newest: an answer once given stays.
	private void leftUndecided(String last, String... names) {
		OpenProject project = files().file().getProject();
		Executor worker = ReflectionHelpers.getField(project, "worker");
		List<Runnable> held = new ArrayList<>();
		ReflectionHelpers.setField(project, "worker",
				(Executor) held::add);
		for (String name : names) {
			project.load(ProjectPath.of(name), 0, loaded -> {
			});
		}
		work();
		for (String name : names) {
			show(name);
			assertEquals(ProjectPath.of(name),
					ReflectionHelpers.getField(files(), "deciding"));
		}
		show(last);
		ReflectionHelpers.setField(project, "worker", worker);
		held.forEach(worker::execute);
		work();
	}

	private void show(String name) {
		drawer().openFile(files().key(), ProjectPath.of(name), null);
		Screens.untilJust(name + " is shown", () -> name.equals(
				files().file().getPath().toString()));
	}

	// Nor does what was asked for then count when the app opens it later.
	@Test
	public void aFileThatDoesNotRunDoesNotCountThenOrLater() {
		tap("notes.frag");
		assertEquals(List.of(), opened());
		ProjectFile notes = files().file();
		notes.getProject().document(notes.getPath())
				.replace(0, 0, Text.of(CODE));
		work();
		open("main.frag");
		open("notes.frag");
		assertEquals(List.of(), opened());
	}

	@Test
	public void anExampleAndACommunityShaderOpenAgainFromLastOpened()
			throws Exception {
		until("the examples' key", () -> ReflectionHelpers.getField(drawer(),
				"examplesKey") != null);
		String examples = ReflectionHelpers.getField(drawer(), "examplesKey");
		String sample = Samples.ALL.get(0).path();
		asTapped(examples, ProjectPath.of(sample));
		Projects.Shown tide = community();
		asTapped(tide.id(), tide.path());
		asTapped(new Projects(screen.get()).libraryKey(),
				ProjectPath.of("a.frag"));
		assertEquals(List.of("a.frag", tide.path().toString(), sample),
				opened());

		// A shader with parts is called as its folder is.
		String[] parts = sample.split("/");
		tap(parts[parts.length - 2]);
		assertEquals(examples, files().key());
		assertEquals(sample, files().file().getPath().toString());
		tap("Low tide");
		assertEquals(tide.id(), files().key());
		assertEquals(tide.path(), files().file().getPath());
		assertEquals(List.of(tide.path().toString(), sample, "a.frag"),
				opened());
	}

	@Test
	public void aFileOfAnotherFolderThatIsGoneLeavesTheListWhenTapped()
			throws IOException {
		File dir = new File(RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null), "elsewhere");
		String key = elsewhere(dir);
		File theirs = new File(dir, "theirs.frag");
		asTapped(key, ProjectPath.of("theirs.frag"));
		asTapped(new Projects(screen.get()).libraryKey(),
				ProjectPath.of("a.frag"));
		assertEquals(List.of("a.frag", "theirs.frag"), opened());
		assertTrue(theirs.delete());

		tap("theirs.frag");
		// Nothing else came in its place.
		assertEquals("a.frag", files().file().getPath().toString());
		assertEquals(List.of("a.frag"), opened());
	}

	@Test
	public void aFolderAwayForAMomentKeepsItsPlace() throws IOException {
		File base = RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null);
		File dir = new File(base, "elsewhere");
		String key = elsewhere(dir);
		asTapped(key, ProjectPath.of("theirs.frag"));
		asTapped(libraryKey(), ProjectPath.of("a.frag"));
		File away = new File(base, "away");
		assertTrue(dir.renameTo(away));
		tap("theirs.frag");
		assertTrue(away.renameTo(dir));
		assertEquals(List.of("a.frag", "theirs.frag"), opened());
	}

	@Test
	public void aClockSetBackKeepsTheOrderOfOpening() throws IOException {
		File last = new File(RuntimeEnvironment.getApplication()
				.getFilesDir(), "opening");
		// The opening before was at a time that is now to come.
		Files.write(last.toPath(), ByteBuffer.allocate(8)
				.putLong(Long.MAX_VALUE / 2).array());
		String key = elsewhere(new File(RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null), "elsewhere"));
		asTapped(key, ProjectPath.of("theirs.frag"));
		asTapped(libraryKey(), ProjectPath.of("a.frag"));
		asTapped(libraryKey(), ProjectPath.of("main.frag"));
		assertEquals(List.of("main.frag", "a.frag", "theirs.frag"), opened());
	}

	// What a build runs on does not wait for the reading of all folders.
	@Test
	public void theListIsNotReadOnTheThreadTheBuildsRunOn() throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "READER")
				.execute(() -> {
					try {
						held.await();
					} catch (InterruptedException e) {
						throw new AssertionError(e);
					}
				});
		List<?>[] got = {null};
		new Projects(screen.get()).lastOpened(read -> got[0] = read);
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
		assertNull(got[0]);
		held.countDown();
		until("last opened read", () -> got[0] != null);
	}

	@Test
	public void aSingleFileOpensFromTheListAsOne() {
		Projects projects = new Projects(screen.get());
		ProjectSessions sessions =
				ReflectionHelpers.getField(projects, "sessions");
		String key = sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DOCUMENT, "content://docs/theirs"));
		sessions.remember(key, "theirs.frag", "", 1);
		projects.noteOpened(key, ProjectPath.of("theirs.frag"), null);
		work();
		drawer().loadShadersAsync();
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer(), "host");
		Boolean[] single = {null};
		ReflectionHelpers.setField(drawer(), "host", Proxy.newProxyInstance(
				host.getClass().getClassLoader(),
				new Class<?>[]{NavigationDrawer.Host.class},
				(proxy, method, args) -> {
					if (method.getName().equals("onOpenFile")) {
						single[0] = (Boolean) args[2];
						return true;
					}
					return method.invoke(host, args);
				}));
		// The places, which say what is a single file, are read besides.
		StorageRoot places =
				ReflectionHelpers.getField(drawer(), "storageRoot");
		until("the place found", () -> places.find(key) != null);
		tap("theirs.frag");
		assertEquals(Boolean.TRUE, single[0]);
	}

	// A folder leaves the list on the queue while READER reads.
	@Test
	public void aFolderRemovedWhileTheListIsReadEndsNothing()
			throws Exception {
		File base = RuntimeEnvironment.getApplication()
				.getExternalFilesDir(null);
		List<Throwable> died = Collections.synchronizedList(
				new ArrayList<>());
		Thread.UncaughtExceptionHandler was =
				Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((t, e) -> died.add(e));
		try {
			for (int round = 0; round < 15 && died.isEmpty(); ++round) {
				List<String> keys = new ArrayList<>();
				for (int i = 0; i < 20; ++i) {
					String key = elsewhere(new File(base,
							"r" + round + "f" + i));
					new Projects(screen.get()).noteOpened(key,
							ProjectPath.of("theirs.frag"), null);
					keys.add(key);
				}
				work();
				new Projects(screen.get()).lastOpened(read -> {
				});
				for (String key : keys) {
					new Projects(screen.get()).remove(key, gone -> {
					});
				}
				work();
			}
		} finally {
			Thread.setDefaultUncaughtExceptionHandler(was);
		}
		assertEquals(List.of(), died);
	}

	// Renamed in the drawer, which stays open: walk row 3.
	@Test
	public void aRenamedShaderKeepsItsPlaceWhileTheDrawerIsOpen()
			throws Exception {
		new File(folder, "a.frag").setLastModified(1000000);
		for (String name : new String[]{"b.frag", "c.frag", "d.frag"}) {
			write(name, CODE);
		}
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		work();
		tap("a.frag");
		tap("b.frag");
		((DrawerLayout) screen.get().findViewById(R.id.drawer_layout))
				.openDrawer(screen.get().findViewById(
						R.id.navigation_drawer), false);
		work();
		boolean[] done = {false};
		files().file().getProject().rename(ProjectPath.of("a.frag"),
				ProjectPath.of("renamed.frag"), moved -> done[0] = true);
		until("the rename", () -> done[0]);
		drawer().reread(libraryKey());
		work();
		List<String> now = first();
		assertEquals("renamed.frag", now.get(1));
	}

	// By the row's menu, which reads the folder again more than once.
	@Test
	@Config(sdk = {23, 35})
	public void aShaderRenamedByItsMenuShowsAtOnce()
			throws IOException {
		threeInTheDrawer();
		act("b.frag", Row.Action.RENAME);
		until("the dialog", () -> dialog() != null);
		((EditText) find(dialog().getWindow().getDecorView(),
				EditText.class)).setText("renamed.frag");
		((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		until("renamed.frag on disk", () -> new File(folder, "renamed.frag").exists());
		listed();
		assertEquals(List.of("main.frag", "renamed.frag", "a.frag"),
				first());
	}

	@Test
	@Config(sdk = {23, 35})
	public void aDeletedShaderGoesAtOnceAndUndoBringsItBackToItsPlace()
			throws IOException {
		threeInTheDrawer();
		act("b.frag", Row.Action.DELETE);
		until("the dialog", () -> dialog() != null);
		((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		until("b.frag gone and Undo", () -> !new File(folder, "b.frag").exists() && undo() != null);
		listed();
		// One never opened takes the place that is free.
		assertEquals(List.of("main.frag", "a.frag"), first().subList(0, 2));
		assertFalse(first().contains("b.frag"));

		undo().performClick();
		until("b.frag back", () -> new File(folder, "b.frag").exists());
		listed();
		assertEquals(List.of("main.frag", "b.frag", "a.frag"), first());
	}

	@Test
	@Config(sdk = {23, 35})
	public void aRenamedFolderShowsAtOnceWithAllInIt() throws IOException {
		folderInTheDrawer();
		act("kit", Row.Action.RENAME);
		until("the dialog", () -> dialog() != null);
		((EditText) find(dialog().getWindow().getDecorView(),
				EditText.class)).setText("box");
		((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		until("box/one.frag on disk", () -> new File(folder, "box/one.frag").exists());
		listed();
		assertEquals(List.of("a.frag", "box/one.frag", "box/sub/main.frag"),
				keys());
		assertEquals(keys(), opened());
	}

	@Test
	@Config(sdk = {23, 35})
	public void aDeletedFolderLeavesTheListUntilUndo() throws IOException {
		folderInTheDrawer();
		act("kit", Row.Action.DELETE);
		until("the dialog with OK enabled", () -> dialog() != null &&
				((AlertDialog) dialog()).getButton(
						AlertDialog.BUTTON_POSITIVE).isEnabled());
		((AlertDialog) dialog()).getButton(AlertDialog.BUTTON_POSITIVE)
				.performClick();
		until("kit gone and Undo", () -> !new File(folder, "kit").exists() && undo() != null);
		listed();
		// Set aside, its files are still there, and not listed.
		assertEquals(List.of("a.frag"), opened());
		assertEquals("a.frag", keys().get(0));
		assertFalse(keys().contains("kit/one.frag"));
		assertFalse(keys().contains("kit/sub/main.frag"));

		undo().performClick();
		until("kit back", () -> new File(folder, "kit/one.frag").exists());
		listed();
		assertEquals(List.of("a.frag", "kit/one.frag", "kit/sub/main.frag"),
				keys());
		assertEquals(keys(), opened());
	}

	// Pictures put tiles before rows: whatever was opened is a tile, though
	// its name is not that of a shader, as .glsl names an include.
	@Test
	@Config(sdk = {23, 35})
	public void aSingleFileOpenedLastStandsFirst() throws IOException {
		threeInTheDrawer();
		ProjectSessions sessions = ReflectionHelpers.getField(
				new Projects(screen.get()), "sessions");
		String key = sessions.open(new ProjectSessions.Locator(
				ProjectSessions.Kind.DOCUMENT, "content://docs/theirs"));
		sessions.remember(key, "theirs.glsl", "", 1);
		new Projects(screen.get()).noteOpened(key,
				ProjectPath.of("theirs.glsl"), null);
		drawer().loadRecent();
		listed();
		assertEquals("theirs.glsl", seen().get(0));
	}

	// Last opened has main.frag, b.frag and a.frag, and the drawer shows it.
	private void threeInTheDrawer() throws IOException {
		write("b.frag", CODE);
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		work();
		asTapped(libraryKey(), ProjectPath.of("a.frag"));
		asTapped(libraryKey(), ProjectPath.of("b.frag"));
		asTapped(libraryKey(), ProjectPath.of("main.frag"));
		((DrawerLayout) screen.get().findViewById(R.id.drawer_layout))
				.openDrawer(screen.get().findViewById(
						R.id.navigation_drawer), false);
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		browser.go(Level.root(libraryKey()));
		work();
		assertEquals(List.of("main.frag", "b.frag", "a.frag"), opened());
		assertEquals(List.of("main.frag", "b.frag", "a.frag"), first());
	}

	// Returns once the folders are walked and listed.
	private void listed() {
		for (int i = 0; i < 3; ++i) {
			work();
			Screens.finish((ExecutorService) FolderSource.LOOKS);
			Screens.finish(ReflectionHelpers.getField(drawer(), "listings"));
		}
		work();
	}

	private static ExecutorService reader() {
		return ReflectionHelpers.getStaticField(Projects.class, "READER");
	}

	// Last opened has a.frag and both files of the folder kit.
	private void folderInTheDrawer() throws IOException {
		new File(folder, "kit/sub").mkdirs();
		write("kit/sub/main.frag", CODE);
		write("kit/one.frag", CODE);
		screen.pause().stop().destroy();
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
		work();
		asTapped(libraryKey(), ProjectPath.of("kit/sub/main.frag"));
		asTapped(libraryKey(), ProjectPath.of("kit/one.frag"));
		asTapped(libraryKey(), ProjectPath.of("a.frag"));
		((DrawerLayout) screen.get().findViewById(R.id.drawer_layout))
				.openDrawer(screen.get().findViewById(
						R.id.navigation_drawer), false);
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		browser.go(Level.root(libraryKey()));
		listed();
		assertEquals(List.of("a.frag", "kit/one.frag", "kit/sub/main.frag"),
				keys());
	}

	// The first names under Last opened as the pictures show them.
	private List<String> seen() {
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		List<Item> items = ReflectionHelpers.getField(
				browser.list().getAdapter(), "items");
		List<String> names = new ArrayList<>();
		for (Item item : items) {
			if (item.row() != null && first().contains(item.row().name())) {
				names.add(item.row().name());
			}
		}
		return names;
	}

	// As the menu of the row does: a folder's, else that of Last opened.
	private void act(String name, Row.Action action) {
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		for (var section : browser.listing().sections()) {
			for (Row row : section.rows()) {
				if ((section.leadsToAll() || row.kind() == Row.Kind.FOLDER) &&
						row.name().equals(name)) {
					browser.folder().at(Level.root(libraryKey()))
							.act(row, action);
					return;
				}
			}
		}
		throw new AssertionError(name);
	}

	private static Dialog dialog() {
		Dialog dialog = ShadowDialog.getLatestDialog();
		return dialog != null && dialog.isShowing() ? dialog : null;
	}

	private static View find(View in, Class<?> kind) {
		if (kind.isInstance(in)) {
			return in;
		}
		for (int i = 0; in instanceof ViewGroup group &&
				i < group.getChildCount(); ++i) {
			View found = find(group.getChildAt(i), kind);
			if (found != null) {
				return found;
			}
		}
		return null;
	}

	private View undo() {
		View action = screen.get().getWindow().getDecorView().findViewById(
				com.google.android.material.R.id.snackbar_action);
		return action != null && action.getVisibility() == View.VISIBLE
				? action : null;
	}

	private List<String> keys() {
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		List<String> keys = new ArrayList<>();
		for (var section : browser.listing().sections()) {
			if (section.leadsToAll()) {
				for (var row : section.rows()) {
					keys.add(row.key());
				}
			}
		}
		return keys;
	}

	private List<String> first() {
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer(), "browser");
		List<String> names = new ArrayList<>();
		for (var section : browser.listing().sections()) {
			if (section.leadsToAll()) {
				for (var row : section.rows()) {
					names.add(row.name());
				}
			}
		}
		return names;
	}

	private String elsewhere(File dir) throws IOException {
		dir.mkdirs();
		Files.write(new File(dir, "theirs.frag").toPath(),
				CODE.getBytes(StandardCharsets.UTF_8));
		Projects.Opened[] got = {null};
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(dir,
				opened -> got[0] = opened);
		until("the project of the folder", () -> got[0] != null);
		String key = got[0].project().id();
		got[0].project().close();
		return key;
	}

	private String libraryKey() {
		return new Projects(screen.get()).libraryKey();
	}

	// As the drawer does for a row of a folder it is not showing.
	private void asTapped(String key, ProjectPath path) {
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer(), "host");
		host.onOpenFile(key, path, false, null, null);
		until("the file opened", () -> key.equals(files().key()) &&
				path.equals(files().file().getPath()));
		work();
	}

	private Projects.Shown community() throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
			zip.putNextEntry(new ZipEntry("Tide.frag"));
			zip.write(CODE.getBytes(StandardCharsets.UTF_8));
		}
		Index.Shader shader = new Index.Shader("mira/Tide", "Low tide", "",
				"mira", "MIT", null, List.of(), null, null, new Index.Zip(
				"https://a.test/z.zip", bytes.size(),
				sha256(bytes.toByteArray())), 0, 0, null, "", "", "", "",
				List.of(), "Tide.frag");
		Projects.Shown[] shown = {null};
		new Projects(screen.get()).community(
				new Site.Fetched(shader, bytes.toByteArray()),
				(kept, failure) -> shown[0] = kept);
		until("the shader kept", () -> shown[0] != null);
		return shown[0];
	}

	private static String sha256(byte[] bytes)
			throws NoSuchAlgorithmException {
		StringBuilder hex = new StringBuilder();
		for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) {
			hex.append(String.format("%02x", b & 255));
		}
		return hex.toString();
	}

	// The paths Last opened has, the last one first.
	private List<String> opened() {
		work();
		List<?>[] got = {null};
		new Projects(screen.get()).lastOpened(read -> got[0] = read);
		until("last opened read", () -> got[0] != null);
		List<String> paths = new ArrayList<>();
		for (Object one : got[0]) {
			paths.add(((Projects.Seen) one).path().toString());
		}
		return paths;
	}

	// A tap on the row of the drawer's first level that says name, the
	// first of them: that of Last opened.
	private void tap(String name) {
		NavigationDrawer drawer = drawer();
		FolderBrowser browser = ReflectionHelpers.getField(drawer, "browser");
		Projects projects = new Projects(screen.get());
		until("the library", () -> projects.libraryKey() != null);
		Level root = Level.root(projects.libraryKey());
		((DrawerLayout) screen.get().findViewById(R.id.drawer_layout))
				.openDrawer(screen.get().findViewById(
						R.id.navigation_drawer), false);
		browser.go(root);
		Item[] found = {null};
		until("the row in the drawer", () -> {
			found[0] = Item.of(browser.listing(), root, null, null, Set.of())
					.stream().filter(item -> item.row() != null &&
							item.row().name().equals(name))
					.findFirst().orElse(null);
			return found[0] != null && found[0].tap() != Tap.NOTHING;
		});
		ReflectionHelpers.callInstanceMethod(drawer, "tap",
				ReflectionHelpers.ClassParameter.from(Item.class, found[0]));
		work();
	}

	private Object library() {
		return ReflectionHelpers.getField(screen.get(), "screen");
	}

	private NavigationDrawer drawer() {
		return ReflectionHelpers.getField(library(), "drawer");
	}

	private ProjectFileManager files() {
		return ReflectionHelpers.getField(library(), "files");
	}

	private void open(String name) {
		ProjectPath path = ProjectPath.of(name);
		files().open(files().key(), path, false);
		until("the file opened", () -> path.equals(files().file().getPath()));
		work();
	}

	private void write(String name, String text) throws IOException {
		Files.write(new File(folder, name).toPath(),
				text.getBytes(StandardCharsets.UTF_8));
	}

	private static void work() {
		for (int i = 0; i < ROUNDS; ++i) {
			round();
		}
	}

	// The app's other threads are waited for by the looper's poll.
	private static void round() {
		ShadowPausedLooper main = (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
		main.idle();
		try {
			ReflectionHelpers.<ExecutorService>getStaticField(Projects.class,
					"QUEUE").submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
		main.poll(1);
		main.idle();
	}

	private static void autoSave(boolean on) {
		var app = RuntimeEnvironment.getApplication();
		PreferenceManager.getDefaultSharedPreferences(app).edit()
				.putBoolean(Preferences.AUTO_SAVE, on).commit();
		ShaderEditorApp.preferences.update(app);
	}
}
