package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ProjectStore;

// Where a saved state is put, what it is called and what is said of it.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class StateActionsTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private final ProjectPath[] made = {null};

	@Test
	public void itIsCalledAsTheShader() {
		assertEquals("Pond", StateActions.stem(POND, "Shaders"));
		assertEquals("Pond", StateActions.stem(
				ProjectPath.of("All/Pond/main.frag"), "Shaders"));
		assertEquals("rain", StateActions.stem(
				ProjectPath.of("Pond/rain.frag"), "Shaders"));
		assertEquals("Shaders", StateActions.stem(
				ProjectPath.of("main.frag"), "Shaders"));
		assertEquals("main", StateActions.stem(
				ProjectPath.of("main.frag"), null));
	}

	@Test
	public void eachIsAFileOfItsOwnBesideTheShader() throws IOException {
		File pond = folder.newFolder("Pond");
		Files.write(new File(pond, "pond 1.state").toPath(),
				new byte[]{9});
		assertTrue(put(POND, (byte) 1) instanceof ProjectStore.Done);
		assertEquals("Pond/Pond 2.state", made[0].toString());
		assertTrue(put(POND, (byte) 2) instanceof ProjectStore.Done);
		assertEquals("Pond/Pond 3.state", made[0].toString());
		assertArrayEquals(new byte[]{9}, Files.readAllBytes(
				new File(pond, "pond 1.state").toPath()));
		assertArrayEquals(new byte[]{1}, Files.readAllBytes(
				new File(pond, "Pond 2.state").toPath()));

		assertTrue(put(ProjectPath.of("main.frag"), (byte) 3)
				instanceof ProjectStore.Done);
		assertEquals("Pond 1.state", made[0].toString());
	}

	@Test
	public void whatFailsIsToldAndLeavesNothing() throws IOException {
		File pond = folder.newFolder("Pond");
		assertEquals("Not saved: the phone is full", said(put(out -> {
			out.write(1);
			throw new IOException(
					"write failed: ENOSPC (No space left on device)");
		})));
		assertEquals("Not saved: " + ProjectFiles.NO_MEMORY, said(put(out -> {
			throw new OutOfMemoryError();
		})));
		assertEquals(0, pond.list().length);

		assertTrue(pond.delete());
		assertTrue(put(POND, (byte) 1) instanceof ProjectStore.Refused);
		assertNull(made[0]);
	}

	@Test
	public void theAnswerNamesTheFileWithoutItsEnding() {
		assertEquals("Pond 2 saved", StateActions.Answer.saved("key",
				ProjectPath.of("Pond/Pond 2.state")).text(
				RuntimeEnvironment.getApplication()));
	}

	// The answer keeps no screen: its words are the one's that tells it.
	@Test
	public void aRefusalIsWordedWhereItIsTold() {
		var answer = StateActions.Answer.failed("key",
				Said.of(Said.Kind.FILE_EXISTS));
		RuntimeEnvironment.setQualifiers("+de");
		assertEquals("Nicht gespeichert: die Datei gibt es schon",
				answer.text(RuntimeEnvironment.getApplication()));
	}

	private ProjectStore.Change put(ProjectPath running, byte b) {
		return StateActions.put(new DirectoryProjectFiles(folder.getRoot()),
				running, "Pond", out -> out.write(b), made);
	}

	private ProjectStore.Change put(ProjectStore.Source source) {
		var change = StateActions.put(
				new DirectoryProjectFiles(folder.getRoot()), POND, "Pond",
				source, made);
		made[0] = null;
		return change;
	}

	private static String said(ProjectStore.Change change) {
		return StateActions.Answer.failed("key",
				((ProjectStore.Refused) change).said()).text(
				RuntimeEnvironment.getApplication());
	}
}
