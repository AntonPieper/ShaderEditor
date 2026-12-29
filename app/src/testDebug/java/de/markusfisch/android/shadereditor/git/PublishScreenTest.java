package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.os.Parcel;
import android.view.Menu;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.util.FS;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

/** From a folder to a repository on a host, by the screens. */
@RunWith(RobolectricTestRunner.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(application = Application.class, sdk = 35)
public class PublishScreenTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final FreshLines lines = new FreshLines();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	@Rule
	public final FakeKeyStore keys = new FakeKeyStore();

	private ActivityController<AppCompatActivity> controller;
	private AppCompatActivity activity;
	private Projects projects;
	private DrawerGit git;
	private File sky;
	private File served;
	private GitServer server;
	private String key;
	private TextView line;
	private TextView action;
	private Listing listed;

	@Before
	public void open() throws Exception {
		ReflectionHelpers.setStaticField(CommitSheet.class, "committing", null);
		ReflectionHelpers.setStaticField(PublishScreen.class, "last", null);
		FS.DETECTED.setUserHome(temporary.getRoot());
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		projects = new Projects(activity);
		git = attach();
		ChangesTest.home(temporary.newFolder("home"));
		sky = new File(git.library, "sky");
		Repo.delete(sky);
		sky.mkdirs();
		Files.writeString(new File(sky, "sky.glsl").toPath(), "sky");
		boolean[] opened = {false};
		projects.openLibrary(library -> {
			library.project().close();
			opened[0] = true;
		});
		until("the library", () -> opened[0]);
		key = projects.libraryKey();
		View drawer = activity.getLayoutInflater()
				.inflate(R.layout.navigation_path, null);
		line = drawer.findViewById(R.id.navigation_subtitle);
		action = drawer.findViewById(R.id.navigation_line_action);
		served = temporary.newFolder("served");
		server = new GitServer(served, true);
	}

	@After
	public void close() throws Exception {
		git.destroy();
		server.close();
	}

	@Test
	public void theQuestionAboutAHostThatIsNotEmptyWaitsForAScreen() {
		git.destroy();
		PublishScreen.held("sky", new Repo.Held("https://github.com/a/sky",
				"main", List.of("README.md")));
		git = attach();
		until("asked", () -> git.publish.dialog != null);
		assertEquals("Not empty", title().toString());
		assertTrue(((TextView) git.publish.dialog.findViewById(
				android.R.id.message)).getText().toString()
				.startsWith("a/sky "));
		git.publish.dialog.cancel();
		until("answered", () -> !git.publish.dialog.isShowing());
	}

	// Its pages of the hosts lead into the browser, too.
	@Test
	public void whereToPushOutlivesTheProcessWithoutAToken()
			throws Exception {
		Git.init().setDirectory(sky).call().close();
		git.publish.ask("sky");
		until("where", () -> git.publish.dialog != null);
		EditText address = find(R.id.git_where_address);
		address.setText("https://anna:hunter2");
		assertFalse(endTheProcess().contains("hunter2"));
		until("asked again", () -> git.publish.dialog != null);
		assertEquals("https://anna:", ((EditText)
				find(R.id.git_where_address)).getText().toString());

		address = find(R.id.git_where_address);
		address.setText("https://anna:hunter2@git.example.org/anna/sky");
		assertFalse(endTheProcess().contains("hunter2"));
		until("asked again", () -> git.publish.dialog != null);
		assertEquals("https://git.example.org/anna/sky", ((EditText)
				find(R.id.git_where_address)).getText().toString());

		// Answered, it does not come again.
		git.publish.dialog.cancel();
		until("answered", () -> !git.publish.dialog.isShowing());
		endTheProcess();
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(git.publish.dialog);
	}

	// What Android saves then, and the screen of the next process.
	private String endTheProcess() {
		Bundle state = new Bundle();
		controller.saveInstanceState(state);
		git.destroy();
		EndedProcess.end();
		controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup(state).get();
		git = attach();
		Parcel parcel = Parcel.obtain();
		parcel.writeBundle(state);
		String saved = new String(parcel.marshall(),
				StandardCharsets.UTF_16LE) + new String(parcel.marshall(),
				StandardCharsets.UTF_8);
		parcel.recycle();
		return saved;
	}

	private DrawerGit attach() {
		return DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
						if (line != null) {
							decorate();
						}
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
	}

	@Test
	public void theAddressKeptIsFilledInAsItIs() throws Exception {
		try (Git repository = Git.init().setDirectory(sky).call()) {
			repository.getRepository().getConfig().setString("remote",
					"origin", "url", "git@github.com:anna/sky.git");
			repository.getRepository().getConfig().save();
		}

		git.publish.ask("sky");
		until("where", () -> git.publish.dialog != null);

		assertEquals("git@github.com:anna/sky.git", ((EditText)
				find(R.id.git_where_address)).getText().toString());
		git.publish.dialog.cancel();
		until("answered", () -> !git.publish.dialog.isShowing());
	}

	@Test
	public void theEntryIsThereForAFolderOfNoRepositoryAndUndoTakesItBack()
			throws Exception {
		until("the folder read", () -> menu().contains("Initialize repository"));
		git.publish.init("sky");
		until("the message", () -> git.publish.bar != null);
		assertEquals("sky is now a Git repository", told(git.publish));
		until("the line", () -> {
			decorate();
			return action.getVisibility() == View.VISIBLE;
		});
		assertEquals("Commit 1 file", action.getText().toString());
		assertFalse(menu().contains("Initialize repository"));
		assertFalse("nothing to push to", menu().contains("Push"));
		assertFalse(menu().contains("Pull"));

		git.publish.bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_action)
				.performClick();
		until("no more repository", () -> !new File(sky, ".git").exists() &&
				menu().contains("Initialize repository"));
		assertTrue(new File(sky, "sky.glsl").isFile());
	}

	// What is read ahead of the folders in it comes back first.
	@Test
	public void theLineComesAfterInitInAFolderThatHoldsFolders()
			throws Exception {
		new File(sky, "lib").mkdirs();
		List<Row> rows = List.of(new Row("lib", Row.Kind.FOLDER,
				Row.Picture.of(Row.Picture.Icon.FOLDER), "lib", null, 0,
				Level.folder(key, "sky/lib"), Set.of(), Set.of()));
		listed = new Listing("sky", null, false, false, Listing.Bar.NEW,
				null, List.of(new Listing.Section(null, rows)), null);
		until("the folder read", () -> menu().contains("Initialize repository"));
		git.publish.init("sky");
		until("the line", () -> action.getVisibility() == View.VISIBLE);
	}

	@Test
	public void theFirstCommitThenWhereAndAHostThatIsNotEmpty()
			throws Exception {
		File source = temporary.newFolder("source");
		try (Git repository = Git.init().setDirectory(source)
				.setInitialBranch("main").call()) {
			Files.writeString(new File(source, "README.md").toPath(), "read");
			repository.add().addFilepattern(".").call();
			repository.commit().setMessage("theirs").setSign(false)
					.setAuthor("b", "b@example.org")
					.setCommitter("b", "b@example.org").call();
		}
		Git.cloneRepository().setBare(true).setURI(source.toURI().toString())
				.setDirectory(new File(served, "sky.git")).call().close();
		git.publish.init("sky");
		until("made", () -> new File(sky, ".git/HEAD").isFile());

		git.commit.start("sky");
		until("the sheet", () -> git.commit.dialog != null);
		assertEquals("First commit", ((TextView) git.commit.dialog
				.findViewById(R.id.git_message)).getText().toString());
		((TextView) git.commit.dialog.findViewById(R.id.git_name))
				.setText("anna");
		((TextView) git.commit.dialog.findViewById(R.id.git_mail))
				.setText("a@example.org");
		git.commit.dialog.findViewById(R.id.git_commit).performClick();
		until("committed", () -> git.commit.dialog == null);
		until("Push on the line", () -> {
			decorate();
			return "Push".contentEquals(action.getText());
		});
		assertTrue(menu().contains("Push"));
		assertFalse(menu().contains("Pull"));

		action.performClick();
		until("where", () -> git.publish.dialog != null);
		assertEquals("Push where?", title());
		assertFalse(positive().isEnabled());
		find(R.id.git_where_github).performClick();
		Intent page = Shadows.shadowOf(activity).getNextStartedActivity();
		assertEquals("https://github.com/new?name=sky", page.getDataString());
		EditText address = find(R.id.git_where_address);
		address.setText("not an address");
		positive().performClick();
		assertNotNull(((com.google.android.material.textfield.TextInputLayout)
				git.publish.dialog.findViewById(R.id.git_where_layout))
				.getError());
		address.setText(server.url("sky.git"));

		// A turn keeps what was typed.
		git.destroy();
		git = attach();
		until("asked again", () -> git.publish.dialog != null);
		assertEquals(server.url("sky.git"), ((EditText)
				find(R.id.git_where_address)).getText().toString());

		positive().performClick();
		until("not empty", () -> git.publish.dialog != null &&
				"Not empty".contentEquals(title()));
		assertEquals("sky is not empty: on 127.0.0.1 it already has " +
				"README.md.\n\nPull brings that into your folder, " +
				"then pushes.", ((TextView) git.publish
				.dialog.findViewById(android.R.id.message)).getText()
				.toString());
		assertNull("nothing kept before the answer", Repo.remote(sky));

		positive().performClick();
		until("joined and pushed", () -> pushed());
		assertEquals("read",
				Files.readString(new File(sky, "README.md").toPath()));
		assertEquals(server.url("sky.git"), Repo.remote(sky));
	}

	// Whether the host has what is checked out here, the README joined.
	private boolean pushed() {
		try (Git here = Git.open(sky);
				Git there = Git.open(new File(served, "sky.git"))) {
			return new File(sky, "README.md").exists() &&
					here.getRepository().resolve("HEAD").equals(
							there.getRepository().resolve("main"));
		} catch (IOException e) {
			return false;
		}
	}

	private void decorate() {
		git.decorate(Level.folder(key, "sky"), listed != null ? listed
				: new Listing("sky", null, false, false, Listing.Bar.NEW,
				null, List.of(), null), line, action);
	}

	// The titles of the entries for the level that shows sky.
	private List<String> menu() {
		decorate();
		Menu menu = new PopupMenu(activity, line).getMenu();
		git.addActions(menu, null, Level.folder(key, "sky"));
		List<String> titles = new ArrayList<>();
		for (int i = 0; i < menu.size(); ++i) {
			titles.add(menu.getItem(i).getTitle().toString());
		}
		return titles;
	}

	private String told(PublishScreen screen) {
		return ((TextView) screen.bar.getView().findViewById(
				com.google.android.material.R.id.snackbar_text)).getText()
				.toString();
	}

	private CharSequence title() {
		TextView title = git.publish.dialog.findViewById(
				androidx.appcompat.R.id.alertTitle);
		return title.getText();
	}

	private View positive() {
		return git.publish.dialog.getButton(DialogInterface.BUTTON_POSITIVE);
	}

	private <T extends View> T find(int id) {
		return git.publish.dialog.findViewById(id);
	}
}
