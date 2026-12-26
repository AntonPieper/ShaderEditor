package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.NavigationDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectFile;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// What a shader keeps goes with its files, as the app moves them, also what
// is found while the engine does not know yet.
@RunWith(RobolectricTestRunner.class)
public class KeepFollowsTest {
	private static final ProjectPath SAND = ProjectPath.of("Sun/main.frag");
	private static final String NAME = "Sun/main.frag\n 2x2 RGBA8";
	private static final byte[] OLD = {1, 2, 3};
	private static final byte[] NEW = {4, 5, 6};

	@Rule
	public final Screens screens = new Screens();

	private NavigationDrawer drawer;
	private ProjectHolds holds;
	private OpenProject project;
	private Keep keep;

	@Before
	public void open() throws Exception {
		var controller = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(controller);
		Object screen = ReflectionHelpers.getField(controller.get(), "screen");
		drawer = ReflectionHelpers.getField(screen, "drawer");
		holds = ReflectionHelpers.getField(drawer, "holds");
		ProjectFile file = ReflectionHelpers.getField(screen, "open");
		project = file.getProject();
		boolean[] written = {false};
		projects().change(project.id(), store -> store.write(SAND,
				"void main() {}\n".getBytes(StandardCharsets.UTF_8), null),
				done -> written[0] = true);
		until("the shader", () -> written[0]);
		keep = holds.picture(project, SAND).keep();
		keep.load(List.of(NAME));
		look(NAME, OLD);
	}

	private Projects projects() {
		return holds.projects();
	}

	private void look(String name, byte[] bytes) throws Exception {
		keep.take(keep.nextLook(), keep.era(), Map.of(name, bytes), false);
		settle();
	}

	private static void settle() throws Exception {
		for (int i = 0; i < 3; ++i) {
			var done = new CountDownLatch(1);
			Keep.later(done::countDown);
			done.await();
		}
	}

	// What the storage alone has at path.
	private byte[] kept(String path) throws Exception {
		settle();
		var shader = ProjectPath.of(path);
		var store = projects().kept(project.id());
		var value = store.read(shader).values().get(path + "\n 2x2 RGBA8");
		return value != null ? store.bytes(shader, value) : null;
	}

	@Test(timeout = 60000)
	public void aRenameTakesItAlong() throws Exception {
		boolean[] done = {false};
		project.rename(ProjectPath.of("Sun"), ProjectPath.of("Moon"),
				moved -> done[0] = true);
		until("the rename", () -> done[0]);
		holds.picture(project, ProjectPath.of("Moon/main.frag"));
		look("Moon/main.frag\n 2x2 RGBA8", NEW);
		assertArrayEquals(NEW, kept("Moon/main.frag"));
		assertNull(kept("Sun/main.frag"));
	}

	// The engine draws the deleted shader until another one runs.
	@Test(timeout = 60000)
	public void undoOfADeletionBringsBackWhatItDrewLast() throws Exception {
		drawer.delete(project.id(), project, SAND);
		until("Undo", () -> offered() != null);
		look(NAME, NEW);
		assertNull(kept("Sun/main.frag"));
		List<OpenProject.Undo> undos = ReflectionHelpers.callInstanceMethod(
				offered(), "undos");
		boolean[] done = {false};
		project.restore(undos.get(0), moved -> done[0] = true);
		until("it is back", () -> done[0]);
		assertArrayEquals(NEW, kept("Sun/main.frag"));
	}

	private Object offered() {
		return ReflectionHelpers.callInstanceMethod(holds, "offered");
	}
}
