package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Rect;
import android.text.Layout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.StoredConfig;
import org.eclipse.jgit.transport.URIish;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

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
		until("the library", () -> opened);
		View drawer = LayoutInflater.from(activity)
				.inflate(R.layout.navigation_path, null);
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

	// What is to be done stands beside the branch, whose name is cut short
	// for it, and what comes does not move the list.
	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi")
	public void theLineSaysWhatIsToBeDone() throws Exception {
		theLineSaysWhatIsToBeDone("github.com/anna/sea", "main");
	}

	@Test
	@Config(qualifiers = "w360dp-h640dp-xhdpi")
	public void underALongBranchNameItsRoomIsKeptToo() throws Exception {
		theLineSaysWhatIsToBeDone("github.com/anna/pocket-shaders",
				"feature/sunset-with-many-clouds");
	}

	private void theLineSaysWhatIsToBeDone(String address, String branch)
			throws Exception {
		// What was counted is kept by the process, so each has its own.
		String name = address.substring(address.lastIndexOf('/') + 1);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		Projects projects = new Projects(activity);
		Runnable[] lists = {() -> {
		}};
		DrawerGit git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
						lists[0].run();
					}

					@Override
					public void readAgain() {
					}

					@Override
					public void edit(ProjectPath path) {
					}

					@Override
					public boolean isCodeCovered() {
						return false;
					}

					@Override
					public void buildAgain() {
					}

					@Override
					public CodeView code() {
						return null;
					}
				});
		ChangesTest.home(temporary.newFolder("home"));
		opened = false;
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until("the library", () -> opened);
		File here = new File(git.library, name);
		Repo.delete(here);
		String url = "https://" + address;
		try (Git repository = Git.init().setInitialBranch(branch)
				.setDirectory(here).call()) {
			repository.remoteAdd().setName("origin")
					.setUri(new URIish(url)).call();
		}
		Files.writeString(new File(here, "a.frag").toPath(), "a");
		Files.writeString(new File(here, "b.frag").toPath(), "b");
		Changes.commit(here, Changes.look(here, Set.of()).files(), "First",
				new Changes.Author("anna", "anna@example.org"));
		Files.writeString(new File(here, "a.frag").toPath(), "other");

		View drawer = LayoutInflater.from(activity)
				.inflate(R.layout.navigation_path, null);
		TextView line = drawer.findViewById(R.id.navigation_subtitle);
		TextView action = drawer.findViewById(R.id.navigation_line_action);
		// As in the library, which can be written.
		drawer.findViewById(R.id.navigation_read_only)
				.setVisibility(View.GONE);
		line.setText(address);
		RepoLines.put(name, url);
		Level level = Level.folder(projects.libraryKey(), name);
		Listing empty = new Listing(name, null, false, false,
				Listing.Bar.NEW, null, List.of(), null);
		// As the drawer does when it is told to list again.
		lists[0] = () -> git.decorate(level, empty, line, action);
		git.decorate(level, empty, line, action);
		assertEquals("its room is kept", View.INVISIBLE,
				action.getVisibility());
		int room = roomOf(action, drawer, activity);
		// It does not wait for the projects.
		CountDownLatch wait = new CountDownLatch(1);
		projects.onLibrary(files -> {
			try {
				wait.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return null;
		}, problem -> null, done -> {
		});
		// Listing again alone says nothing: a push that ends asks for it too.
		until("the count of one file", () -> "Commit 1 file".contentEquals(action.getText()));
		wait.countDown();
		assertEquals(branch,
				git.decorate(level, empty, line, action).subtitle());
		assertEquals(View.VISIBLE, action.getVisibility());
		assertEquals("Commit 1 file", action.getText().toString());

		assertEquals("the list moves", room, roomOf(action, drawer, activity));
		assertTrue(bottomOf(line, drawer, activity) >
				topOf(action, drawer) + action.getPaddingTop());

		Files.writeString(new File(here, "a.frag").toPath(), "a");
		git.decorate(level, empty, line, action);
		until("the count of one commit to push", () -> "Push".contentEquals(action.getText()));
		assertEquals(branch,
				git.decorate(level, empty, line, action).subtitle());
		assertEquals("Branch " + branch + ", Repository, " + address,
				line.getContentDescription());
		assertEquals("Push", action.getText().toString());
		assertEquals(View.VISIBLE, action.getVisibility());
		assertEquals("the list moves", room, roomOf(action, drawer, activity));
		// A button, for TalkBack too.
		assertTrue(action.isClickable() && action.isFocusable());
		assertTrue(action.isImportantForAccessibility());
		assertEquals("Push, 1 commit not pushed",
				action.getContentDescription());
		// To where nothing is, not to the host; and it ends here, not in
		// the next test.
		try (Git repository = Git.open(here)) {
			StoredConfig config = repository.getRepository().getConfig();
			config.setString("remote", "origin", "url",
					new File(temporary.getRoot(), "gone").getPath());
			config.save();
		}
		action.performClick();
		assertNotNull(git.pull.bar);
		until("the push ended", () -> git.pull.bar == null);

		git.decorate(Level.TOP, empty, line, action);
		assertEquals(View.GONE, action.getVisibility());
	}

	private static int bottomOf(View view, View drawer,
			AppCompatActivity activity) {
		int width = Math.round(328 *
				activity.getResources().getDisplayMetrics().density);
		drawer.measure(View.MeasureSpec.makeMeasureSpec(width,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(width * 2,
						View.MeasureSpec.EXACTLY));
		drawer.layout(0, 0, width, width * 2);
		return topOf(view, drawer) + view.getHeight();
	}

	// How high the address and what is to be done are together.
	private static int roomOf(View action, View drawer,
			AppCompatActivity activity) {
		View both = (View) action.getParent();
		return bottomOf(both, drawer, activity) - topOf(both, drawer);
	}

	private static int topOf(View view, View drawer) {
		Rect at = new Rect();
		((ViewGroup) drawer).offsetDescendantRectToMyCoords(view, at);
		return at.top;
	}
}
