package de.markusfisch.android.shadereditor.git;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Rect;
import android.os.Looper;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.transport.URIish;
import org.eclipse.jgit.util.FS;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowPausedLooper;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.Projects;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 35)
public class RepoLineTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private boolean opened;

	// At large text the address takes more than one line: all of it shows,
	// the repository's name at its end too.
	@Test
	public void theAddressShowsWhole() {
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)), null);
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until(() -> opened);
		View drawer = LayoutInflater.from(activity)
				.inflate(R.layout.navigation_drawer, null);
		TextView line = drawer.findViewById(R.id.navigation_subtitle);

		RepoLines.put("sky", "https://github.com/AntonPieper/pocket-shaders");
		Listing listing = git.decorate(Level.folder(projects.libraryKey(),
				"sky"), new Listing("sky", null, false, false,
				Listing.Bar.NEW, null, List.of(), null), line,
				drawer.findViewById(R.id.navigation_line_action));
		line.setText(listing.subtitle());
		int width = Math.round(280 * activity.getResources()
				.getDisplayMetrics().density);
		drawer.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(width * 2,
						View.MeasureSpec.EXACTLY));
		drawer.layout(0, 0, width, width * 2);

		Layout shown = line.getLayout();
		int last = shown.getLineCount() - 1;
		assertTrue("it fits one line", last > 0);
		for (int i = 0; i <= last; ++i) {
			assertEquals("cut in line " + i, 0, shown.getEllipsisCount(i));
		}
		assertEquals(line.getText().length(), shown.getLineEnd(last));
		assertTrue(line.getText().toString().endsWith("pocket-shaders"));
	}

	// What is to be done stands beside the address, or under it where there
	// is no room.
	@Test
	public void theLineSaysWhatIsToBeDone() throws Exception {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		int[] relisted = {0};
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
						++relisted[0];
					}

					@Override
					public void readAgain() {
					}
				});
		FS.DETECTED.setUserHome(temporary.newFolder("home"));
		opened = false;
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until(() -> opened);
		File here = new File(git.library, "sea");
		Repo.delete(here);
		String url = "https://github.com/anna/sea";
		try (Git repository = Git.init().setDirectory(here).call()) {
			repository.remoteAdd().setName("origin")
					.setUri(new URIish(url)).call();
		}
		Files.writeString(new File(here, "a.frag").toPath(), "a");
		Files.writeString(new File(here, "b.frag").toPath(), "b");
		Changes.commit(here, Changes.look(here, Set.of()).files(), "First",
				new Changes.Author("anna", "anna@example.org"));
		Files.writeString(new File(here, "a.frag").toPath(), "other");

		View drawer = LayoutInflater.from(activity)
				.inflate(R.layout.navigation_drawer, null);
		TextView line = drawer.findViewById(R.id.navigation_subtitle);
		TextView action = drawer.findViewById(R.id.navigation_line_action);
		RepoLines.put("sea", url);
		Level level = Level.folder(projects.libraryKey(), "sea");
		Listing empty = new Listing("sea", null, false, false,
				Listing.Bar.NEW, null, List.of(), null);
		git.decorate(level, empty, line, action);
		assertEquals("its room is kept", View.INVISIBLE,
				action.getVisibility());
		until(() -> relisted[0] > 0);
		assertEquals("github.com/anna/sea",
				git.decorate(level, empty, line, action).subtitle());
		assertEquals(View.VISIBLE, action.getVisibility());
		assertEquals("Commit 1 file", action.getText().toString());

		line.setText("github.com/anna/sea");
		assertTrue("beside it", bottomOf(line, drawer, activity) >
				topOf(action, drawer));
		line.setText("github.com/anna/a-repository-with-a-long-name");
		assertTrue("under it", bottomOf(line, drawer, activity) <=
				topOf(action, drawer) + action.getPaddingTop());

		Files.writeString(new File(here, "a.frag").toPath(), "a");
		int before = relisted[0];
		git.decorate(level, empty, line, action);
		until(() -> relisted[0] > before);
		assertEquals("github.com/anna/sea",
				git.decorate(level, empty, line, action).subtitle());
		assertEquals(View.VISIBLE, action.getVisibility());
		assertEquals("Push", action.getText().toString());
		assertEquals("Push, 1 commit not pushed",
				action.getContentDescription());

		git.decorate(Level.TOP, empty, line, action);
		assertEquals(View.GONE, action.getVisibility());
	}

	private static int bottomOf(View view, View drawer,
			AppCompatActivity activity) {
		int width = Math.round(280 * activity.getResources()
				.getDisplayMetrics().density);
		drawer.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(width * 2,
						View.MeasureSpec.EXACTLY));
		drawer.layout(0, 0, width, width * 2);
		return topOf(view, drawer) + view.getHeight();
	}

	private static int topOf(View view, View drawer) {
		Rect at = new Rect();
		((ViewGroup) drawer).offsetDescendantRectToMyCoords(view, at);
		return at.top;
	}

	private static void until(BooleanSupplier happened) {
		ShadowPausedLooper main = (ShadowPausedLooper)
				shadowOf(Looper.getMainLooper());
		while (!happened.getAsBoolean()) {
			main.poll(20_000);
			assertFalse("nothing comes any more", main.isIdle());
			main.runOneTask();
		}
	}
}
