package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.SheetPage;

// What comes once the sheet is closed leaves the bar where it is.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w360dp-h1000dp-xxhdpi")
public class ClosedSheetStaysTest extends DrawerOnScreen {
	// The list guesses the copy's folder until the library is read, then goes
	// up from it and to its row, which peeks out over so high a system bar.
	@Test
	public void afterSaveACopyFromTheSheet() {
		start();
		bottom(140);
		ProjectPath example = example();
		openExample(example);
		view(R.id.bar_names).performClick();
		work();
		view(R.id.sheet_more).performClick();
		work();
		// As after a start that went straight to Community.
		Kept.of(libraryKey()).known = null;
		act(R.string.duplicate_shader).performClick();
		Screens.until("the copy open", () -> open() != null &&
				open().getProject().id().equals(libraryKey()));
		work();
		assertEquals(libraryKey(), browser.level().key());
		assertTrue(browser.isTop());
		assertBar("after the copy");
	}

	@Test
	public void asWhatTheSheetSaysChanges() {
		start();
		openExample(example());
		SheetPage page = page();
		TextView name = page.find(R.id.sheet_name);
		TextView about = page.find(R.id.sheet_wallpaper_of);
		View seen = page.find(R.id.sheet_seen_scroll);
		for (int lines : new int[]{1, 12, 2, 0}) {
			name.setText("name\n".repeat(lines) + "end");
			work();
			assertBar("name " + lines);
			about.setVisibility(lines > 0 ? View.VISIBLE : View.GONE);
			about.setText("word\n".repeat(lines));
			work();
			assertBar("description " + lines);
			seen.setVisibility(lines > 1 ? View.VISIBLE : View.GONE);
			work();
			assertBar("last opened " + lines);
		}
	}

	private void bottom(int height) {
		float dp = screen.getResources().getDisplayMetrics().density;
		WindowInsets made = OverviewPageTest.bars(0, Math.round(24 * dp), 0,
				Math.round(height * dp), 0);
		View content = screen.findViewById(android.R.id.content);
		content.setOnApplyWindowInsetsListener((v, insets) -> made);
		content.dispatchApplyWindowInsets(made);
		work();
	}

	private static ProjectPath example() {
		for (ProjectPath path : ExamplesTest.shaders()) {
			String[] files = new File(ExamplesTest.folder(),
					path.getFolder()).list();
			if (path.getFileName().equals("main.frag") && files != null &&
					files.length > 1) {
				return path;
			}
		}
		throw new AssertionError("no example of several files");
	}

	private void openExample(ProjectPath path) {
		String key = ReflectionHelpers.getField(drawer, "examplesKey");
		drawer.openFile(key, path, null);
		Screens.until(path + " open", () -> open() != null &&
				open().getProject().id().equals(key) &&
				open().getPath().equals(path) &&
				open().can(OpenItem.Action.SAVE_COPY) &&
				path.equals(open().getProject().running()));
		work();
	}

	private String libraryKey() {
		return new Projects(screen).libraryKey();
	}

	private ProjectFile open() {
		return ReflectionHelpers.<Object>getField(ReflectionHelpers
				.<Object>getField(screen, "screen"), "open")
				instanceof ProjectFile file ? file : null;
	}

	private SheetPage page() {
		return screen.findViewById(R.id.shader_sheet);
	}

	private View view(int id) {
		return page().find(id) != null ? page().find(id)
				: screen.findViewById(id);
	}

	private View act(int title) {
		ViewGroup acts = (ViewGroup) view(R.id.list_acts);
		for (int i = 0; i < acts.getChildCount(); ++i) {
			TextView said = acts.getChildAt(i).findViewById(R.id.act_title);
			if (said.getText().toString().equals(screen.getString(title))) {
				return acts.getChildAt(i);
			}
		}
		throw new AssertionError("not offered");
	}

	private void assertBar(String when) {
		assertFalse(when, ReflectionHelpers.<BarFrame>getField(screen,
				"frame").isSheetOpen());
		assertEquals(when, 0, page().scrolled());
		assertTrue(when, view(R.id.shader_bar).isShown());
	}
}
