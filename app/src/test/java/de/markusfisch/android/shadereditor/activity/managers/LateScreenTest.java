package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Intent;
import android.os.Looper;
import android.provider.DocumentsContract;

import androidx.activity.result.ActivityResult;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;

/** What a screen still does once the next one has the same project. */
@RunWith(RobolectricTestRunner.class)
public class LateScreenTest {
	@Rule
	public final Screens screens = new Screens();
	private ActivityController<MainActivity> before;

	@Before
	public void start() {
		before = screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(before);
	}

	private static <T> T part(ActivityController<?> screen, String name) {
		return ReflectionHelpers.getField(ReflectionHelpers.getField(
				screen.get(), "screen"), name);
	}

	private static ProjectFile open(ActivityController<?> screen) {
		return LateScreenTest.<ProjectFileManager>part(screen, "files")
				.file();
	}

	private static File file(ProjectPath path) {
		return new File(UserFilesProvider.getUserFilesDir(
				RuntimeEnvironment.getApplication()), path.toString());
	}

	// Nothing of a project is read until it is counted down.
	private static CountDownLatch holdQueue() {
		CountDownLatch go = new CountDownLatch(1);
		ReflectionHelpers.<Executor>getStaticField(Projects.class, "QUEUE")
				.execute(() -> {
					try {
						go.await();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				});
		return go;
	}

	// Android may destroy the screen left with Back only then.
	@Test
	public void whatIsTypedIsSavedThoughTheScreenBeforeGoesLate()
			throws IOException {
		before.pause().stop();
		ActivityController<MainActivity> next =
				screens.build(MainActivity.class).setup();
		Screens.awaitFirstFile(next);
		ProjectFile shown = open(next);
		assertSame(open(before).getProject(), shown.getProject());
		before.destroy();
		Document document = shown.getProject().document(shown.getPath());
		int end = document.text().length();
		document.replace(end, end, Text.of("// typed\n"));
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(5));
		Screens.settle(next.get());
		assertTrue(Files.readString(file(shown.getPath()).toPath())
				.endsWith("// typed\n"));
	}

	@Test
	public void aFolderPickedBeforeATurnStaysOpen() {
		CountDownLatch go = holdQueue();
		ReflectionHelpers.callInstanceMethod(
				LateScreenTest.<Object>part(before, "drawer"), "onPicked",
				ClassParameter.from(ActivityResult.class, new ActivityResult(
						Activity.RESULT_OK, new Intent().setData(
						DocumentsContract.buildTreeDocumentUri(
								UserFilesProvider.AUTHORITY, "root")))),
				ClassParameter.from(boolean.class, true));
		before.recreate();
		go.countDown();
		Screens.awaitFirstFile(before);
		Screens.settle(before.get());
		assertFalse(open(before).getProject().closed());
	}

	// What the screen before made is shown by the next, though that one's
	// last reading ends while the library is read again.
	@Test
	public void aShaderAddedBeforeIsShown() throws IOException {
		OpenProject library = open(before).getProject();
		ProjectHolds holds = part(before, "holds");
		LibraryAdd adding = part(before, "libraryAdd");
		holds.hold(library);
		before.pause().stop().destroy();
		ProjectPath added = ProjectPath.of("Added.frag");
		Files.writeString(file(added).toPath(), "void main() {}\n");
		adding.added(added);
		CountDownLatch go = holdQueue();
		ActivityController<MainActivity> next =
				screens.build(MainActivity.class).setup();
		go.countDown();
		Screens.untilJust("the library is read again", () ->
				ReflectionHelpers.<Integer>getField(library,
						"refreshing") > 0);
		holds.release(library);
		assertFalse(library.closed());
		Screens.awaitFirstFile(next);
		assertEquals(added, open(next).getPath());
	}
}
