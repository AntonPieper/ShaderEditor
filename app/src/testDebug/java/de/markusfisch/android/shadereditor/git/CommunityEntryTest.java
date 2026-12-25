package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.transport.URIish;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.activity.managers.CommunityHold;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Shelf;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Level;

// From a repository in the drawer to its entry in the Community list.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, qualifiers = "w360dp-h640dp-xhdpi")
public class CommunityEntryTest {
	// .github/ISSUE_TEMPLATE/add.md of the list's repository, as it is.
	private static final String TEMPLATE = "---\n" +
			"name: Add your shaders\n" +
			"about: Put your repository on the list. Your README lists the " +
			"shaders, and there is a LICENSE.\n" +
			"title: 'Add OWNER/REPOSITORY'\n" +
			"---\n" +
			"https://github.com/OWNER/REPOSITORY\n\n" +
			"- [ ] Changed something? Tap this box. It is empty again when " +
			"the answer below is new.\n";
	private static final String LIST =
			"https://github.com/AntonPieper/shadereditor-community/issues";

	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private ActivityController<MainActivity> screen;
	private Catalog catalog;

	@Before
	public void open() throws Exception {
		ChangesTest.home(temporary.newFolder("home"));
		screen = screens.build(MainActivity.class).setup().visible();
		Screens.awaitFirstFile(screen);
	}

	@Test
	public void everyWayToWriteAnAddressOfGitHub() {
		for (String url : new String[]{
				"https://github.com/Anna/Sea.git",
				"https://github.com/Anna/Sea",
				"https://GitHub.com/Anna/Sea/",
				"git@github.com:Anna/Sea.git",
				"git@GitHub.com:Anna/Sea",
				"ssh://git@github.com/Anna/Sea.git",
				"ssh://git@ssh.github.com:443/Anna/Sea"}) {
			assertEquals(url, "Anna/Sea",
					CommunityEntry.gitHubOf(Address.shown(url)));
		}
		for (String url : new String[]{
				"https://gitlab.com/anna/sea.git",
				"git@codeberg.org:anna/sea.git",
				"https://github.com.example.org/anna/sea",
				"https://github.com/anna",
				"https://github.com/anna/sea/tree/main",
				"/sdcard/sea.git", "file:///sdcard/sea.git", ""}) {
			assertNull(url, CommunityEntry.gitHubOf(Address.shown(url)));
		}
		assertNull(CommunityEntry.gitHubOf(null));
	}

	@Test
	public void aRepositoryTheListDoesNotHaveGetsTheFilledInIssue()
			throws Exception {
		list("https://github.com/anna/filled-of-others");
		repository("filled", "git@github.com:Anna/Filled.git", true);
		Menu menu = menu("filled");
		assertNull(menu.findItem(R.string.git_community_mine));
		assertEquals("New Community entry on GitHub", menu
				.findItem(R.string.git_community_new).getTitle().toString());
		menu.performIdentifierAction(R.string.git_community_new, 0);
		Uri page = opened();
		assertEquals(LIST + "/new", page.buildUpon().clearQuery().toString());
		assertEquals(Set.of("title", "body"), page.getQueryParameterNames());
		String[] template = TEMPLATE.replace("OWNER/REPOSITORY", "Anna/Filled")
				.split("---\n");
		assertEquals(template[2], page.getQueryParameter("body"));
		assertEquals(template[1].split("title: ")[1].trim()
				.replace("'", ""), page.getQueryParameter("title"));
		assertNull("nothing to say", ShadowDialog.getLatestDialog());
	}

	@Test
	public void aListedRepositoryOpensItsIssue() throws Exception {
		list("https://github.com/Anna/Listed/tree/main/shaders");
		repository("listed", "https://github.com/anna/listed", true);
		Menu menu = menu("listed");
		assertNull(menu.findItem(R.string.git_community_new));
		assertEquals("My Community entry on GitHub", menu
				.findItem(R.string.git_community_mine).getTitle().toString());
		menu.performIdentifierAction(R.string.git_community_mine, 0);
		Uri page = opened();
		assertEquals(LIST, page.buildUpon().clearQuery().toString());
		assertEquals("is:issue \"anna/listed\"", page.getQueryParameter("q"));
	}

	@Test
	public void whatIsNotPushedIsSaidFirst() throws Exception {
		list();
		repository("unsent", "https://github.com/anna/unsent", false);
		assertEquals(screen.get().getString(
				R.string.git_community_never_pushed), tap("unsent"));

		File here = repository("ahead", "https://github.com/anna/ahead", true);
		Files.writeString(new File(here, "a.frag").toPath(), "changed");
		assertEquals(screen.get().getString(
				R.string.git_community_not_pushed), tap("ahead"));

		// Committed, and GitHub has the commit before.
		Changes.commit(here, Changes.look(here, Set.of()).files(), "Second",
				new Changes.Author("anna", "anna@example.org"));
		assertEquals(screen.get().getString(
				R.string.git_community_not_pushed), tap("ahead"));
	}

	@Test
	public void anotherHostHasNoEntry() throws Exception {
		list();
		repository("elsewhere", "https://gitlab.com/anna/elsewhere", true);
		Menu menu = menu("elsewhere");
		assertNull(menu.findItem(R.string.git_community_new));
		assertNull(menu.findItem(R.string.git_community_mine));
	}

	@Test
	public void aFolderWithinARepositoryNamesTheRepository()
			throws Exception {
		list();
		File here = repository("within", "https://github.com/anna/within", true);
		new File(here, "waves").mkdirs();
		menu("within/waves").performIdentifierAction(
				R.string.git_community_new, 0);
		// The new folder holds no file, so nothing is left to push.
		assertEquals("Add anna/within", opened().getQueryParameter("title"));
	}

	@Test
	public void withoutABrowserItIsSaid() throws Exception {
		list();
		repository("bare", "https://github.com/anna/bare", true);
		Shadows.shadowOf((Application) screen.get().getApplicationContext())
				.checkActivities(true);
		menu("bare").performIdentifierAction(R.string.git_community_new, 0);
		until("the message", () -> ShadowToast.getTextOfLatestToast() != null);
		assertEquals(screen.get().getString(R.string.about_no_browser),
				ShadowToast.getTextOfLatestToast());
	}

	// An author may list the address GitHub's Code button copies.
	@Test
	public void aListedAddressEndingInGitIsTheRepository() throws Exception {
		list("https://github.com/anna/dotgit.git");
		repository("dotgit", "https://github.com/anna/dotgit", true);
		assertNotNull(menu("dotgit").findItem(R.string.git_community_mine));
	}

	// The stored list has one shader of each of these repositories.
	private void list(String... repositories) throws IOException {
		Shelf shelf = new Shelf(temporary.newFolder("cache"),
				temporary.newFolder("kept"), 1 << 20,
				System::currentTimeMillis);
		List<String> rows = new ArrayList<>();
		for (String repository : repositories) {
			rows.add("[\"a/" + rows.size() + "\",\"x\",\"a\",\"x.zip\",9,\"" +
					String.format("%064x", rows.size()) + "\",\"" +
					repository + "\",\"x.frag\"]");
		}
		store(shelf, "index.json", "{\"version\":1}");
		store(shelf, "all.json", "{\"version\":1,\"fields\":[\"id\"," +
				"\"name\",\"author\",\"zip\",\"bytes\",\"sha256\"," +
				"\"talk\",\"entry\"],\"shaders\":[" +
				String.join(",", rows) + "]}");
		catalog = new Catalog(() -> new Catalog.Opened(new Site(
				CommunityHold.HOME, shelf, Runnable::run, null), shelf,
				Map::of), () -> false, Runnable::run,
				new Handler(Looper.getMainLooper())::post);
		ReflectionHelpers.setField(new ViewModelProvider(screen.get())
				.get(CommunityHold.class), "catalog", catalog);
	}

	private static void store(Shelf shelf, String file, String text)
			throws IOException {
		shelf.write(CommunityHold.HOME.resolve(file).toString(),
				text.getBytes(StandardCharsets.UTF_8), null);
	}

	// A repository of the library with one commit, which its remote has
	// where pushed.
	private File repository(String name, String url, boolean pushed)
			throws Exception {
		File here = new File(DrawerGit.screen.library, name);
		Repo.delete(here);
		try (Git git = Git.init().setDirectory(here).call()) {
			git.remoteAdd().setName("origin").setUri(new URIish(url)).call();
			Files.writeString(new File(here, "a.frag").toPath(), "a");
			Changes.commit(here, Changes.look(here, Set.of()).files(),
					"First", new Changes.Author("anna", "anna@example.org"));
			if (pushed) {
				RefUpdate ref = git.getRepository()
						.updateRef("refs/remotes/origin/main");
				ref.setNewObjectId(git.getRepository().resolve("HEAD"));
				ref.update();
			}
		}
		return here;
	}

	// The menu of the folder at path, once the drawer knows its repository.
	private Menu menu(String path) {
		String repository = path.split("/")[0];
		DrawerGit git = DrawerGit.screen;
		git.host.goTo(Level.folder(git.projects.libraryKey(), path));
		until("the repository and the list", () -> repository.equals(
				git.lines.repository(null, Level.folder(
						git.projects.libraryKey(), path))) &&
				(catalog.isKnown() || !catalog.isReading()));
		Object drawer = ReflectionHelpers.getField(ReflectionHelpers
				.<Object>getField(screen.get(), "screen"), "drawer");
		ReflectionHelpers.callInstanceMethod(drawer, "showLevelMenu");
		View content = Shadows.shadowOf((Application) screen.get()
				.getApplicationContext()).getLatestPopupWindow()
				.getContentView();
		MenuItem first = (MenuItem) list(content).getAdapter().getItem(0);
		return ReflectionHelpers.getField(first, "mMenu");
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

	private Uri opened() {
		List<Intent> started = new ArrayList<>();
		until("the page", () -> {
			Intent next = Shadows.shadowOf(screen.get())
					.getNextStartedActivity();
			if (next != null) {
				started.add(next);
			}
			return !started.isEmpty();
		});
		assertEquals(Intent.ACTION_VIEW, started.get(0).getAction());
		return started.get(0).getData();
	}

	// Taps the entry, reads what is said and goes on to the page.
	private String tap(String name) {
		ShadowDialog.reset();
		menu(name).performIdentifierAction(R.string.git_community_new, 0);
		until("what is said", () -> ShadowDialog.getLatestDialog() != null);
		AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
		assertNull("not before it was read", Shadows.shadowOf(screen.get())
				.getNextStartedActivity());
		String said = dialog.<TextView>findViewById(android.R.id.message)
				.getText().toString();
		dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
		assertEquals("Add anna/" + name, opened().getQueryParameter("title"));
		return said;
	}
}
