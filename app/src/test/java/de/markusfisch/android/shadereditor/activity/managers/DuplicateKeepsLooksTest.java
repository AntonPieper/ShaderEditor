package de.markusfisch.android.shadereditor.activity.managers;

import static de.markusfisch.android.shadereditor.Screens.until;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.nio.charset.StandardCharsets;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

// The drawer's Save a copy: the copy draws as large and as often.
@RunWith(RobolectricTestRunner.class)
public class DuplicateKeepsLooksTest {

	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theCopyKeepsQualityAndLimit() {
		var screen = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(screen);
		MainActivity activity = screen.get();
		Object library = ReflectionHelpers.getField(activity, "screen");
		Projects projects = new Projects(activity);
		until("the library", () -> projects.libraryKey() != null);
		String key = projects.libraryKey();
		ProjectPath path = ProjectPath.of("fx/Glow.frag");
		boolean[] written = {false};
		projects.change(key, store -> {
			store.write(path,
					"void main() {}\n".getBytes(StandardCharsets.UTF_8),
					null);
			return new ProjectStore.Done(null);
		}, done -> written[0] = true);
		until("the file", () -> written[0]);
		String[] kept = {"?", "?"};
		projects.setQuality(path, .5f, problem -> kept[0] = problem == null ? null : problem.english());
		projects.setFrameRateLimit(path, 9, problem -> kept[1] = problem == null ? null : problem.english());
		until("the looks", () -> kept[0] == null && kept[1] == null);

		NavigationDrawer drawer =
				ReflectionHelpers.getField(library, "drawer");
		FolderBrowser browser =
				ReflectionHelpers.getField(drawer, "browser");
		drawer.reread(key);
		browser.go(Level.folder(key, "fx"));
		until("the row", () -> browser.listing() != null &&
				browser.folder().project() != null &&
				browser.rows().stream()
						.anyMatch(row -> row.name().equals("Glow.frag")));
		Row row = browser.rows().stream()
				.filter(one -> one.name().equals("Glow.frag"))
				.findFirst().get();
		FolderActions actions =
				ReflectionHelpers.getField(drawer, "folderActions");
		actions.act(browser.folder(), browser.level(), row,
				Row.Action.SAVE_COPY);
		File copy = new File(UserFilesProvider.getUserFilesDir(activity),
				"fx/Glow copy.frag");
		until("the copy", copy::isFile);

		Projects.Looks[] looks = {null};
		// They are kept after the file is there, in a task of their own.
		until("its looks", () -> {
			projects.looks(ProjectPath.of("fx/Glow copy.frag"),
					found -> looks[0] = found);
			return looks[0] != null && looks[0].quality() == .5f &&
					looks[0].frameRateLimit() == 9;
		});
	}
}
