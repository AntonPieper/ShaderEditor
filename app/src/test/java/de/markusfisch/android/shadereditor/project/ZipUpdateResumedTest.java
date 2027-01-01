package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import static de.markusfisch.android.shadereditor.Screens.until;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import de.markusfisch.android.shadereditor.Screens;

/** An update the process ended within, at the start of the next. */
@RunWith(RobolectricTestRunner.class)
public class ZipUpdateResumedTest {
	private static final String MAIN = "float tide(float x) {\n" +
			"\treturn sin(x);\n}\n";
	private static final String[] ONE = {"main.frag", MAIN, "old.glsl", "o\n"};
	private static final String[] TWO = {"main.frag", MAIN + "// two\n",
			"new.glsl", "n\n"};

	private static final class Killed extends Error {
	}

	@Rule
	public final Screens screens = new Screens();
	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private final Context context = RuntimeEnvironment.getApplication();
	private final Projects projects = new Projects(context);
	private final Runnable stepped = StateFile.stepped;
	private final File updates = new File(context.getNoBackupFilesDir(),
			"zip-updates");
	private String key;
	private File folder;

	@Before
	public void unpack() throws IOException {
		projects.openLibrary(opened -> key = opened.id());
		until("the library is open", () -> key != null);
		folder = new File(projects.library().folder(), "One");
		Unzip zip = read(ONE);
		ProjectPath[] into = {null};
		projects.unpack(zip, key, null, List.of(), written -> {
		}, result -> into[0] = result.folder());
		until("it is unpacked", () -> into[0] != null);
		assertEquals("One", into[0].toString());
	}

	@After
	public void goOn() {
		StateFile.stepped = stepped;
	}

	private Unzip read(String... files) throws IOException {
		Unzip zip = new Unzip(temp.newFolder());
		assertNull(zip.read(new ByteArrayInputStream(ZipRecordTest.zip(0,
				files)), "One.zip", "Untitled"));
		return zip;
	}

	// As it is left where the process ends after the plan is written.
	private void cut() throws Exception {
		PictureStore store = projects.library().store();
		ProjectStore files = projects.files(key);
		ZipFound found = ZipFound.of(key, store, files, read(TWO).record(),
				BuiltinNames.ALL);
		ZipWriting writing = ZipWriting.of(new File(updates, "1-0"), key,
				store, files, found.update(), found.came(), read(TWO),
				Long.MAX_VALUE / 2);
		StateFile.stepped = () -> {
			if (writing.isHalf()) {
				throw new Killed();
			}
		};
		assertThrows(Killed.class, () -> writing.write(files, store));
		StateFile.stepped = stepped;
		assertTrue(writing.isHalf());
		assertTrue(new File(folder, "old.glsl").exists());
	}

	// What is asked for last is done last, and says so.
	private void awaitQueue() {
		boolean[] done = {false};
		projects.openLibrary(opened -> done[0] = true);
		until("the queue is done", () -> done[0]);
	}

	private void assertWhole() throws IOException {
		assertEquals(TWO[1], Files.readString(new File(folder, "main.frag")
				.toPath()));
		assertTrue(new File(folder, "new.glsl").exists());
		assertFalse(new File(folder, "old.glsl").exists());
	}

	@Test
	public void theNextStartFinishesIt() throws Exception {
		cut();
		ReflectionHelpers.setStaticField(Projects.class, "swept", false);
		String[] stays = {null};
		projects.sweepUnzips(BuiltinNames.ALL, why -> stays[0] = why.english());
		awaitQueue();
		assertNull(stays[0]);
		assertFalse(new File(updates, "1-0").exists());
		assertWhole();
	}

	// Where the start could not, as of a storage that was away.
	@Test
	public void theNextZipIsLookedAtAfterItIsFinished() throws Exception {
		cut();
		assertTrue(find().same());
		assertWhole();
	}

	// Compared with what is half there it would all look changed.
	@Test
	public void whileItCannotBeFinishedTheNextZipIsRefused()
			throws Exception {
		cut();
		assertTrue(folder.setWritable(false));
		try {
			ZipFound found = find();
			assertNotNull(found.why());
			assertNull(found.update());
			assertFalse(found.same());
		} finally {
			assertTrue(folder.setWritable(true));
		}
		assertTrue(find().same());
		assertWhole();
	}

	private ZipFound find() throws IOException {
		ZipFound[] found = {null};
		projects.find(read(TWO), BuiltinNames.ALL, is -> found[0] = is);
		until("it is found", () -> found[0] != null);
		return found[0];
	}

	// What this process wrote can be taken back still, whatever is looked at.
	@Test
	public void anUpdateThatCanBeTakenBackIsNotSweptAway() throws Exception {
		Unzip zip = read(TWO);
		ZipFound[] found = {null};
		projects.find(zip, BuiltinNames.ALL, is -> found[0] = is);
		until("it is found", () -> found[0] != null);
		Projects.Updated[] updated = {null};
		projects.update(zip, found[0], false, BuiltinNames.ALL,
				is -> updated[0] = is);
		until("it is written", () -> updated[0] != null);
		assertNull(updated[0].why());
		assertWhole();
		found[0] = null;
		projects.find(zip, BuiltinNames.ALL, is -> found[0] = is);
		until("it is found again", () -> found[0] != null);

		boolean[] undone = {false};
		projects.undo(updated[0], why -> undone[0] = why == null);
		until("it is taken back", () -> undone[0]);
		assertTrue(new File(folder, "old.glsl").exists());
		awaitQueue();
		assertEquals(0, updates.list().length);
	}
}
