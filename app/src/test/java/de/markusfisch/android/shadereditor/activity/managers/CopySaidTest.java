package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.database.DataSource;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

// Every way to copy says which copy it saved, and the list, where it is
// in sight, scrolls to it.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w411dp-h891dp-xhdpi")
public class CopySaidTest extends DrawerOnScreen {
	private static final String SHADER = "void main() {}\n";

	@Test
	public void theOpenShadersCopyIsSaid() throws IOException {
		start();
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		ProjectPath example = ExamplesTest.shaders().stream()
				.filter(path -> path.getFileName().equals("main.frag"))
				.findFirst().orElseThrow(AssertionError::new);
		drawer.openFile(key, example, null);
		Object world = ReflectionHelpers.getField(screen, "screen");
		Screens.until("the example open", () -> ReflectionHelpers
				.<Object>getField(world, "open") instanceof ProjectFile shown &&
				shown.getPath().equals(example) &&
				shown.can(OpenItem.Action.SAVE_COPY) &&
				example.equals(shown.getProject().running()));

		ReflectionHelpers.<ShaderScreen>getField(screen, "screen").saveCopy();

		awaitSaid("Copy saved: " + example.getFolder()
				.substring(example.getFolder().lastIndexOf('/') + 1));
	}

	// One the database still holds is copied into the library.
	@Test
	public void theCopyOfAShaderNotMovedIsSaid() throws IOException {
		start();
		Object world = ReflectionHelpers.getField(screen, "screen");
		DataSource data = ReflectionHelpers.getField(world, "dataSource");
		long id = data.shader.insertShader(SHADER, "Old one", null, 1f);
		ShaderManager shaders = ReflectionHelpers.getField(world,
				"shaderManager");
		shaders.selectShader(id);
		Screens.until("the shader open", () -> {
			work();
			return ReflectionHelpers.getField(world, "open") == shaders &&
					shaders.can(OpenItem.Action.SAVE_COPY);
		});

		((ShaderScreen) world).saveCopy();

		awaitSaid("Copy saved: Old one.frag");
	}

	@Test
	public void theListScrollsToTheCopyBeside() throws IOException {
		start();
		// The copy sorts to the end of a list longer than the screen.
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		file("Box/z.frag", SHADER, 1);
		enter("Box");
		open("Box/a0.frag");
		enter("Box");
		NavigationDrawer list = drawer;
		FolderActions folders = ReflectionHelpers.getField(list,
				"folderActions");
		ProjectFile edited = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open");

		folders.saveCopyOf(edited.getProject().id(), edited.getProject(),
				ProjectPath.of("Box/z.frag"));

		awaitSaid("Copy saved: z copy.frag");
		Screens.until("the copy in sight", () -> {
			work();
			return inSight("z copy.frag");
		});
	}

	// Who drags the list after the copy is made stays where that leads.
	@Test
	public void aDraggedListStays() throws IOException {
		start();
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		enter("Box");
		browser.comes("Box/z copy.frag");
		file("Box/z copy.frag", SHADER, 0);
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int state : new int[]{RecyclerView.SCROLL_STATE_DRAGGING,
				RecyclerView.SCROLL_STATE_IDLE}) {
			ReflectionHelpers.callInstanceMethod(RecyclerView.class, list,
					"setScrollState", ReflectionHelpers.ClassParameter.from(
							int.class, state));
		}

		drawer.reread(new Projects(screen).libraryKey(),
				ProjectPath.of("Box/z copy.frag"));
		work();

		assertTrue(names().contains("z copy.frag"));
		assertFalse(inSight("z copy.frag"));
	}

	// Nor the one dragged while the copy was still being made.
	@Test
	public void aListDraggedWhileCopyingStays() throws IOException {
		start();
		for (int i = 0; i < 30; ++i) {
			file("Box/a" + i + ".frag", SHADER, 1);
		}
		file("Box/z.frag", SHADER, 1);
		enter("Box");
		open("Box/a0.frag");
		enter("Box");
		FolderActions folders = ReflectionHelpers.getField(drawer,
				"folderActions");
		ProjectFile edited = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open");

		folders.saveCopyOf(edited.getProject().id(), edited.getProject(),
				ProjectPath.of("Box/z.frag"));
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int state : new int[]{RecyclerView.SCROLL_STATE_DRAGGING,
				RecyclerView.SCROLL_STATE_IDLE}) {
			ReflectionHelpers.callInstanceMethod(RecyclerView.class, list,
					"setScrollState", ReflectionHelpers.ClassParameter.from(
							int.class, state));
		}

		awaitSaid("Copy saved: z copy.frag");
		work();
		assertFalse(inSight("z copy.frag"));
	}

	private void open(String path) {
		drawer.openFile(new Projects(screen).libraryKey(), ProjectPath.of(path), null);
		Object world = ReflectionHelpers.getField(screen, "screen");
		Screens.until(path + " open", () -> ReflectionHelpers
				.<Object>getField(world, "open") instanceof ProjectFile shown &&
				shown.getPath().equals(ProjectPath.of(path)));
	}

	private void awaitSaid(String said) {
		Screens.until(said, () -> {
			work();
			TextView text = screen.findViewById(
					com.google.android.material.R.id.snackbar_text);
			return text != null && said.contentEquals(text.getText());
		});
	}

	private boolean inSight(String name) {
		RecyclerView list = ReflectionHelpers.getField(browser, "list");
		for (int i = 0; i < list.getChildCount(); ++i) {
			TextView said = list.getChildAt(i)
					.findViewById(R.id.navigation_name);
			if (said != null && String.valueOf(said.getText())
					.replace("\n", "").equals(Naming.shown(name))) {
				return true;
			}
		}
		return false;
	}
}
