package de.markusfisch.android.shadereditor.git;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.ListView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.eclipse.jgit.api.Git;
import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.managers.GitDrawer;
import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.widget.CodeView;

/** A pull that stops names all the files. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class, sdk = 35,
		qualifiers = "de-w360dp-h740dp-xhdpi")
public class ConflictNamesTest {
	@Rule
	public final Screens screens = new Screens();

	@Rule
	public final TemporaryFolder temporary = new TemporaryFolder();

	private AppCompatActivity activity;
	private DrawerGit git;
	private boolean opened;

	@After
	public void end() {
		EndedProcess.end();
	}

	@Test
	public void oneFileIsNamed() throws Exception {
		pull(List.of("a.frag"));
		assertEquals("Kein Pull, hier auch geändert: a.frag", message());
		assertEquals("Commit…", action().getText().toString());
		picture("one");
		lines();
	}

	@Test
	public void twoFilesAreBothNamed() throws Exception {
		pull(List.of("a.frag", "b.frag"));
		assertEquals("Kein Pull, hier auch geändert: a.frag und b.frag",
				message());
		picture("two");
		lines();
	}

	@Test
	public void threeFilesAreCountedAndListed() throws Exception {
		pull(List.of("a.frag", "b.frag", "c.frag"));
		assertEquals("Kein Pull, 3 Dateien sind hier auch geändert", message());
		list(3);
	}

	@Test
	public void fortyFilesAreCountedAndListed() throws Exception {
		List<String> names = new ArrayList<>();
		for (int i = 0; i < 40; ++i) {
			names.add("shader" + (i < 10 ? "0" : "") + i + ".frag");
		}
		pull(names);
		assertEquals("Kein Pull, 40 Dateien sind hier auch geändert", message());
		picture("forty");
		lines();
		ListView list = list(40);
		picture("forty-list", ShadowDialog.getLatestDialog().getWindow()
				.getDecorView());
		View first = list.getChildAt(0);
		assertEquals("shader00.frag", text(first, R.id.git_row_title));
		until("what happened to it", () -> !text(list.getChildAt(0),
				R.id.git_row_below).isEmpty());
		list.getChildAt(0).performClick();
		until("its lines", () -> git.diff.dialog != null &&
				git.diff.dialog.list().getAdapter() != null);
	}

	@Test
	public void aNameTooLongForThreeLinesIsCountedAndListed()
			throws Exception {
		String name = "a".repeat(55) + ".frag";
		pull(List.of(name));
		until("the count", () -> message()
				.equals("Kein Pull, 1 Datei ist hier auch geändert"));
		picture("long");
		lines();
		assertEquals(name, text(list(1).getChildAt(0), R.id.git_row_title));
	}

	// At 360 dp and font 2.0 at most three.
	private void lines() {
		int lines = ((TextView) activity.findViewById(
				com.google.android.material.R.id.snackbar_text))
				.getLineCount();
		assertTrue(lines + " lines", lines <= 3);
	}

	private ListView list(int files) {
		assertEquals("Zeigen", action().getText().toString());
		action().performClick();
		idle();
		ListView list = git.inTheWay.dialog.list();
		assertEquals(files, list.getAdapter().getCount());
		assertNotNull(list.getChildAt(0));
		return list;
	}

	private static String text(View row, int id) {
		return ((TextView) row.findViewById(id)).getText().toString();
	}

	private String message() {
		return ((TextView) activity.findViewById(
				com.google.android.material.R.id.snackbar_text))
				.getText().toString();
	}

	private TextView action() {
		return activity.findViewById(
				com.google.android.material.R.id.snackbar_action);
	}

	private static void idle() {
		ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS);
	}

	private void picture(String name) throws Exception {
		picture(name, activity.getWindow().getDecorView());
	}

	private void picture(String name, View view) throws Exception {
		String to = System.getenv("CONFLICT_PICTURES");
		if (to == null) {
			return;
		}
		idle();
		Bitmap picture = Bitmap.createBitmap(view.getWidth(),
				view.getHeight(), Bitmap.Config.ARGB_8888);
		view.draw(new Canvas(picture));
		try (OutputStream out = new FileOutputStream(
				new File(to, name + ".png"))) {
			picture.compress(Bitmap.CompressFormat.PNG, 100, out);
		}
	}

	private void pull(List<String> names) throws Exception {
		RuntimeEnvironment.setFontScale(2);
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().visible().get();
		Projects projects = new Projects(activity);
		git = DrawerGit.attach(activity,
				new ProjectHolds(new ProjectHolds.Shared(projects, 0)),
				new GitDrawer.Host() {
					@Override
					public void goTo(Level level) {
					}

					@Override
					public void relist() {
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
		projects.openLibrary(library -> {
			library.project().close();
			opened = true;
		});
		until("the library", () -> opened);
		File there = temporary.newFolder("there");
		File here = new File(git.library, "sky");
		try (Git author = Git.init().setDirectory(there).call()) {
			commit(author, there, names, "a");
			Git.cloneRepository().setURI(there.getPath()).setDirectory(here)
					.call().close();
			commit(author, there, names, "there");
		}
		for (String name : names) {
			Files.writeString(new File(here, name).toPath(), "here");
		}
		git.pull.start("sky");
		until("the message", () -> activity.findViewById(
				com.google.android.material.R.id.snackbar_text) != null &&
				message().startsWith("Kein Pull"));
		idle();
	}

	private static void commit(Git author, File folder, List<String> names,
			String text) throws Exception {
		for (String name : names) {
			Files.writeString(new File(folder, name).toPath(), text);
		}
		author.add().addFilepattern(".").call();
		author.commit().setMessage("change").setSign(false)
				.setAuthor("a", "a@example.org")
				.setCommitter("a", "a@example.org").call();
	}
}
