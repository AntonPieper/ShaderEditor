package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.os.Looper;

import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.function.BooleanSupplier;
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
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.preference.Preferences;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// What counts as opened, by the screen itself.
@RunWith(RobolectricTestRunner.class)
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
		String examples = ReflectionHelpers.getField(drawer(), "examplesKey");
		for (int i = 0; examples == null && i < ROUNDS; ++i) {
			round();
			examples = ReflectionHelpers.getField(drawer(), "examplesKey");
		}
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
		dir.mkdirs();
		File theirs = new File(dir, "theirs.frag");
		Files.write(theirs.toPath(), CODE.getBytes(StandardCharsets.UTF_8));
		Projects.Opened[] got = {null};
		new Projects(RuntimeEnvironment.getApplication()).openDirectory(dir,
				opened -> got[0] = opened);
		until(() -> got[0] != null);
		String key = got[0].project().id();
		got[0].project().close();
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

	// As the drawer does for a row of a folder it is not showing.
	private void asTapped(String key, ProjectPath path) {
		NavigationDrawer.Host host =
				ReflectionHelpers.getField(drawer(), "host");
		host.onOpenFile(key, path, false, null, null);
		until(() -> key.equals(files().key()) &&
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
		until(() -> shown[0] != null);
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
		until(() -> got[0] != null);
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
		until(() -> projects.libraryKey() != null);
		Level root = Level.root(projects.libraryKey());
		((DrawerLayout) screen.get().findViewById(R.id.drawer_layout))
				.openDrawer(screen.get().findViewById(
						R.id.navigation_drawer), false);
		browser.go(root);
		Item[] found = {null};
		until(() -> {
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
		until(() -> path.equals(files().file().getPath()));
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

	private static void until(BooleanSupplier done) {
		for (int i = 0; i < 30 * ROUNDS && !done.getAsBoolean(); ++i) {
			round();
		}
		assertTrue(done.getAsBoolean());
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
