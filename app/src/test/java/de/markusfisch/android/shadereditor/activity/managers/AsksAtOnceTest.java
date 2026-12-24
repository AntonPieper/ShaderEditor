package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.DialogInterface;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPausedLooper;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;

// What Delete, Rename and Move show while who uses the file is not yet
// read, on the main screen, the reading held on the projects' queue.
@RunWith(RobolectricTestRunner.class)
public class AsksAtOnceTest {
	private static final String USER =
			"#include \"common.glsl\"\nvoid main() {}\n";
	private static final ProjectPath COMMON = path("Sun/common.glsl");

	@Rule
	public final Screens screens = new Screens();

	private final CountDownLatch held = new CountDownLatch(1);
	private Projects projects;
	private NavigationDrawer drawer;
	private FolderActions actions;
	private OpenProject project;
	private String key;

	@Before
	public void open() {
		var controller = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(controller);
		Object screen = ReflectionHelpers.getField(controller.get(), "screen");
		drawer = ReflectionHelpers.getField(screen, "drawer");
		actions = ReflectionHelpers.getField(drawer, "folderActions");
		ProjectFile file = ReflectionHelpers.getField(screen, "open");
		project = file.getProject();
		key = project.id();
		projects = ReflectionHelpers.<ProjectHolds>getField(drawer, "holds")
				.projects();
		write("Sun/main.frag", USER);
		write("Sun/common.glsl", "float one;\n");
	}

	@After
	public void release() {
		held.countDown();
	}

	@Test
	public void aFileIsAskedAboutAtOnceAndMayBeDeletedBeforeItIsRead() {
		drawer.delete(key, project, COMMON);
		AlertDialog question = latest();
		hold();
		assertEquals(text(R.string.nav_reading_by), used(question));

		View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
		until(delete::isEnabled);
		assertEquals(text(R.string.nav_reading_by), used(question));
		delete.performClick();
		held.countDown();

		awaitStored("Sun/common.glsl", false);
	}

	@Test
	public void theAnswerComesInTheSameDialog() {
		drawer.delete(key, project, COMMON);
		AlertDialog question = latest();
		hold();
		held.countDown();

		String used = activity(R.string.nav_read_by, "main.frag");
		until(() -> used.equals(used(question)));
		assertEquals(question, latest());
		TextView line = question.findViewById(R.id.used_by);
		assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE,
				line.getAccessibilityLiveRegion());
		assertEquals(3, line.getMinLines());
	}

	@Test
	public void aFolderWaitsUntilWhoUsesItIsTold() {
		drawer.delete(key, project, path("Sun"));
		AlertDialog question = latest();
		hold();
		View delete = question.getButton(DialogInterface.BUTTON_POSITIVE);
		main().idle();
		assertFalse(delete.isEnabled());
		assertTrue(question.getButton(DialogInterface.BUTTON_NEGATIVE)
				.isEnabled());

		held.countDown();

		until(delete::isEnabled);
		assertEquals("", used(question));
	}

	@Test
	public void renameTakesTheNameAtOnceAndWaitsWithIt() {
		List<String> names = new ArrayList<>(List.of("common.glsl"));
		ReflectionHelpers.callInstanceMethod(actions, "rename",
				ClassParameter.from(String.class, key),
				ClassParameter.from(OpenProject.class, project),
				ClassParameter.from(ProjectPath.class, COMMON),
				ClassParameter.from(List.class, names));
		AlertDialog asked = latest();
		hold();
		EditText name = asked.findViewById(R.id.name);
		assertNotNull(name);
		name.setText("base.glsl");
		View rename = asked.getButton(DialogInterface.BUTTON_POSITIVE);
		rename.performClick();
		assertFalse(rename.isEnabled());
		assertEquals(text(R.string.nav_reading_by), ((TextView)
				asked.findViewById(android.R.id.message)).getText()
				.toString());

		held.countDown();

		awaitStored("Sun/base.glsl", true);
		assertNull(read("Sun/common.glsl"));
		// The line that named it followed.
		until(() -> project.unsaved().contains(path("Sun/main.frag")));
		assertFalse(asked.isShowing());
	}

	@Test
	public void moveListsTheFoldersAndWaitsAfterTheChoice() {
		ReflectionHelpers.callInstanceMethod(actions, "move",
				ClassParameter.from(String.class, key),
				ClassParameter.from(OpenProject.class, project),
				ClassParameter.from(ProjectPath.class, COMMON),
				ClassParameter.from(Level.class, Level.folder(key, "Sun")));
		FolderChooser chooser = ReflectionHelpers.getField(drawer, "chooser");
		assertNotNull(chooser);
		chooser.browser().go(Level.folder(key, null));
		View view = ReflectionHelpers.getField(chooser, "view");
		View use = view.findViewById(R.id.chooser_use);
		until(use::isEnabled);
		hold();
		use.performClick();
		assertEquals(text(R.string.nav_reading_by), ((TextView)
				view.findViewById(R.id.chooser_refused)).getText().toString());

		held.countDown();

		awaitStored("common.glsl", true);
	}

	private void hold() {
		projects.change(key, store -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return new ProjectStore.Done(null);
		}, done -> {
		});
	}

	// Each look is a task of the queue, so it waits for what is before it.
	private void awaitStored(String path, boolean there) {
		while ((read(path) != null) != there) {
			main().idle();
		}
	}

	private static ShadowPausedLooper main() {
		return (ShadowPausedLooper)
				Shadows.shadowOf(Looper.getMainLooper());
	}

	private static void until(BooleanSupplier done) {
		for (main().idle(); !done.getAsBoolean(); main().idle()) {
			main().poll(0);
		}
	}

	private static AlertDialog latest() {
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}

	private static String used(AlertDialog question) {
		return ((TextView) question.findViewById(R.id.used_by)).getText()
				.toString();
	}

	private String text(int id) {
		return RuntimeEnvironment.getApplication()
				.getString(id);
	}

	private String activity(int id, Object argument) {
		return RuntimeEnvironment.getApplication()
				.getString(id, argument);
	}

	private <T> T queued(java.util.function.Function<ProjectStore, T> task) {
		List<T> made = new ArrayList<>();
		boolean[] ran = {false};
		projects.change(key, store -> {
			made.add(task.apply(store));
			return new ProjectStore.Done(null);
		}, done -> ran[0] = true);
		until(() -> ran[0]);
		return made.get(0);
	}

	private void write(String path, String text) {
		queued(store -> store.write(path(path),
				text.getBytes(StandardCharsets.UTF_8), null));
	}

	@Nullable
	private String read(String path) {
		return queued(store -> store.read(path(path))
				instanceof ProjectFiles.Content content
				? new String(content.bytes(), StandardCharsets.UTF_8)
				: null);
	}

	private static ProjectPath path(String path) {
		return ProjectPath.of(path);
	}
}
