package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.File;
import java.util.List;
import java.util.concurrent.CountDownLatch;

// What a process that ended left in a provider's folder is removed beside
// everything else: the library opens although the provider never answers.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class SweepUnzipsTest {
	private static final CountDownLatch ASKED = new CountDownLatch(1);
	private static final CountDownLatch ANSWER = new CountDownLatch(1);

	@Test
	public void aProviderThatDoesNotAnswerHoldsUpNothing()
			throws Exception {
		Application app = RuntimeEnvironment.getApplication();
		Robolectric.buildContentProvider(Hanging.class).create("hanging");
		Uri tree = Uri.parse("content://hanging/tree/root");
		app.getContentResolver().takePersistableUriPermission(tree,
				Intent.FLAG_GRANT_READ_URI_PERMISSION |
						Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		ReflectionHelpers.setStaticField(Projects.class, "swept", false);
		Projects projects = new Projects(app);
		ProjectSessions sessions = ReflectionHelpers.getField(projects,
				"sessions");
		File notes = new File(app.getNoBackupFilesDir(), "unfinished");
		assertTrue(new Unzip.Unfinished(notes, sessions.open(
				new ProjectSessions.Locator(ProjectSessions.Kind.TREE,
						tree.toString())))
				.note(ProjectPath.of("Low tide"), List.of("main.frag")));
		try {
			projects.sweepUnzips();
			boolean[] opened = {false};
			projects.openLibrary(library -> opened[0] = true);
			until("the library opened", () -> opened[0]);
			until("the provider was asked", () -> ASKED.getCount() == 0);
		} finally {
			ANSWER.countDown();
		}
		// It gave nothing, so what is there is not known to be gone.
		assertEquals(1, Unzip.Unfinished.notes(notes).size());
	}

	public static final class Hanging extends ContentProvider {
		@Override
		public boolean onCreate() {
			return true;
		}

		@Override
		public Cursor query(Uri uri, String[] projection, String selection,
				String[] arguments, String order) {
			ASKED.countDown();
			try {
				ANSWER.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}

		@Override
		public String getType(Uri uri) {
			return null;
		}

		@Override
		public Uri insert(Uri uri, ContentValues values) {
			return null;
		}

		@Override
		public int delete(Uri uri, String selection, String[] arguments) {
			return 0;
		}

		@Override
		public int update(Uri uri, ContentValues values, String selection,
				String[] arguments) {
			return 0;
		}
	}
}
