package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What Open lists, and which shader a state is from.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class StateOpeningTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();

	@Test
	public void theStatesBesideTheShaderTheNewestFirst() throws IOException {
		folder.newFolder("Pond", "folder.state");
		file("Pond/Pond 1.state", 3000);
		file("Pond/Castle.state", 9000);
		file("Pond/Pond 2.state", 6000);
		file("Pond/.hidden.state", 7000);
		file("Pond/main.frag", 8000);
		file("Rain.state", 9000);
		assertEquals(List.of("Pond/Castle.state", "Pond/Pond 2.state",
				"Pond/Pond 1.state"), saved(POND));
		assertEquals(List.of("Rain.state"),
				saved(ProjectPath.of("Rain.frag")));
		assertEquals(List.of(), saved(ProjectPath.of("Gone/main.frag")));
	}

	// Two loose shaders with the same targets fit each other, and only the
	// name in the state tells them apart.
	@Test
	public void theStateOfAnotherShaderIsNotListed() throws Exception {
		file("Sand.frag", 1);
		file("Trails.frag", 1);
		state("Sand 1.state", "Sand.frag");
		state("Trails 1.state", "Trails.frag");
		state("mine.state", "Trails.frag");
		state("theirs.state", "Sand.frag");
		assertEquals(List.of("Trails 1.state", "mine.state"),
				sorted(ProjectPath.of("Trails.frag")));
		assertEquals(List.of("Sand 1.state", "theirs.state"),
				sorted(ProjectPath.of("Sand.frag")));
		// Sand is Dunes now, and has its own.
		assertTrue(new File(folder.getRoot(), "Sand.frag").renameTo(
				new File(folder.getRoot(), "Dunes.frag")));
		assertEquals(List.of("Sand 1.state", "theirs.state"),
				sorted(ProjectPath.of("Dunes.frag")));
	}

	@Test
	public void aStateCopiedIntoAnotherFolderIsOfTheOther()
			throws IOException {
		folder.newFolder("Sand");
		folder.newFolder("Trails");
		folder.newFolder("Art", "Sand");
		file("Sand/main.frag", 1);
		file("Trails/main.frag", 1);
		file("Trails/rain.frag", 1);
		assertTrue(other("Sand/main.frag", "Trails/main.frag"));
		assertTrue(other("Trails/rain.frag", "Trails/main.frag"));
		assertFalse(other("Sand/main.frag", "Sand/main.frag"));
		// Moved, and renamed since.
		assertFalse(other("Sand/main.frag", "Art/Sand/main.frag"));
		assertFalse(other("Dunes/main.frag", "Sand/main.frag"));
		assertFalse(other("Dunes.frag", "Trails/main.frag"));
		assertFalse(other(null, "Trails/main.frag"));
		assertFalse(other("..", "Trails/main.frag"));
	}

	@Test
	public void inAFolderFromElsewhereItsNameStandsBefore()
			throws IOException {
		folder.newFolder("Sand");
		file("main.frag", 1);
		file("rain.frag", 1);
		file("Sand/main.frag", 1);
		var files = new DirectoryProjectFiles(folder.getRoot());
		var main = ProjectPath.of("main.frag");
		assertFalse(StateOpening.isOther(files, "Pond/main.frag", main,
				"Pond"));
		assertFalse(StateOpening.isOther(files, "Pond/main.frag", main,
				"Lake"));
		assertTrue(StateOpening.isOther(files, "Pond/rain.frag", main,
				"Pond"));
		assertTrue(StateOpening.isOther(files, "Pond/Sand/main.frag", main,
				"Pond"));
	}

	@Test
	public void aStateIsOpenedInTheShaderItIsFrom() throws IOException {
		folder.newFolder("Pond");
		file("Pond/main.frag", 1000);
		file("Pond/rain.frag", 1000);
		var state = ProjectPath.of("Pond/Pond 1.state");
		var rain = ProjectPath.of("Pond/rain.frag");
		// The folder was renamed since.
		assertEquals(POND, shaderOf(state, "Lake/main.frag", rain));
		assertEquals(POND, shaderOf(state, "Lake/main.frag", null));
		// The file was: what runs beside it may be it.
		assertEquals(rain, shaderOf(state, "Pond/old.frag", rain));
		assertNull(shaderOf(state, "Pond/old.frag",
				ProjectPath.of("Sea/main.frag")));
		assertNull(shaderOf(state, null, null));
		assertNull(shaderOf(state, "Pond/..", null));
	}

	private ProjectPath shaderOf(ProjectPath state, String from,
			ProjectPath running) {
		return StateOpening.shaderOf(
				new DirectoryProjectFiles(folder.getRoot()), state, from,
				running);
	}

	private boolean other(String from, String running) {
		return StateOpening.isOther(
				new DirectoryProjectFiles(folder.getRoot()), from,
				ProjectPath.of(running), null);
	}

	private List<String> sorted(ProjectPath running) {
		List<String> names = saved(running);
		Collections.sort(names);
		return names;
	}

	private List<String> saved(ProjectPath running) {
		List<String> names = new ArrayList<>();
		for (var one : StateOpening.saved(
				new DirectoryProjectFiles(folder.getRoot()), running, null,
				false)) {
			names.add(one.path().toString());
		}
		return names;
	}

	private void state(String path, String from) throws Exception {
		Files.write(new File(folder.getRoot(), path).toPath(),
				States.file(1, from));
	}

	private void file(String path, long modified) throws IOException {
		assertTrue(folder.newFile(path).setLastModified(modified));
	}
}
