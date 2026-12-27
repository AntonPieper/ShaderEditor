package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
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
import org.robolectric.util.ReflectionHelpers.ClassParameter;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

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
		FakeDocuments documents = new FakeDocuments();
		File notes = new File(app.getNoBackupFilesDir(), "unfinished");
		Unzip.Unfinished unfinished = new Unzip.Unfinished(notes,
				sessions.open(new ProjectSessions.Locator(
						ProjectSessions.Kind.TREE, tree.toString())));
		assertTrue(unfinished.noting(new SafProjectFiles(documents,
						documents.root.id, true).newFolder(
						ProjectPath.of("Low tide")),
				Said.Kind.NO_ROOM_TO_UNPACK).begin()
				instanceof ProjectStore.Done);
		try {
			projects.sweepUnzips(why -> {
			});
			boolean[] opened = {false};
			projects.openLibrary(library -> opened[0] = true);
			until("the library opened", () -> opened[0]);
			awaitAsked(ASKED);
		} finally {
			ANSWER.countDown();
		}
		// It gave nothing, so what is there is not known to be gone.
		assertEquals(1, Unzip.Unfinished.notes(notes).size());
	}

	// Nor does a ZIP that is cancelled.
	@Test
	public void whatIsTakenBackHoldsUpNothing() throws Exception {
		CountDownLatch answer = new CountDownLatch(1);
		CountDownLatch asked = new CountDownLatch(1);
		boolean[] hangs = {false};
		FakeDocuments documents = new FakeDocuments() {
			@Override
			public List<Document> children(String id) throws IOException {
				if (hangs[0]) {
					asked.countDown();
					try {
						answer.await();
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				}
				return super.children(id);
			}
		};
		Application app = RuntimeEnvironment.getApplication();
		Unzip unzip = new Unzip(new File(app.getCacheDir(), "taken-back"));
		assertNull(unzip.read(new ByteArrayInputStream(new Zips()
				.add("Low tide/main.frag", "main").end()), "x.zip", "u"));
		Unzip.Writing writing = unzip.into(new SafProjectFiles(documents,
						documents.root.id, true), null, List.of(), () -> null,
				null, new Unzip.Unfinished(new File(app.getCacheDir(),
						"notes"), "key"));
		assertNull(writing.step());
		assertNull(writing.step());
		unzip.cancel();
		hangs[0] = true;
		Projects projects = new Projects(app);
		Unzip.Result[] result = {null};
		Executor queue = ReflectionHelpers.getStaticField(Projects.class,
				"QUEUE");
		queue.execute(() -> ReflectionHelpers.callInstanceMethod(projects,
				"step", ClassParameter.from(Unzip.Writing.class, writing),
				ClassParameter.from(FileTexts.Callback.class,
						(FileTexts.Callback<Integer>) count -> {
						}),
				ClassParameter.from(FileTexts.Callback.class,
						(FileTexts.Callback<Unzip.Result>) done ->
								result[0] = done)));
		try {
			awaitAsked(asked);
			boolean[] opened = {false};
			projects.openLibrary(library -> opened[0] = true);
			until("the library opened", () -> opened[0]);
		} finally {
			answer.countDown();
		}
		until("it is taken back", () -> result[0] != null);
		assertEquals(new Unzip.Result(null, null, false), result[0]);
		assertEquals(List.of(), documents.children(documents.root));
	}

	// Counted down on the thread that asks, which tells the main thread
	// nothing: until() would sleep its whole time and only then look.
	private static void awaitAsked(CountDownLatch asked)
			throws InterruptedException {
		assertTrue("the provider was not asked",
				asked.await(2, TimeUnit.MINUTES));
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
