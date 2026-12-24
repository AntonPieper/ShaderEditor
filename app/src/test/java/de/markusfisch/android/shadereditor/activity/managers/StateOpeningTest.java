package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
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
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.opengl.ShaderState;
import de.markusfisch.android.shadereditor.opengl.States;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// What Open lists, which shader a state is opened in, and what ran before.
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

	@Test
	public void whatRanBeforeStaysOverTheProcessUntilTheNextStarts()
			throws Exception {
		var before = new KeptBefore(folder.getRoot());
		assertFalse(before.has("key", POND));
		before.put(States.of(1), "Pond", new byte[]{7});
		// Not before the other has started.
		assertFalse(before.has("key", POND));
		before.take("key", POND);

		before = new KeptBefore(folder.getRoot());
		assertTrue(before.has("key", POND));
		assertTrue(before.left("key", POND) > 0);
		assertArrayEquals(new byte[]{7}, before.picture("key", POND));
		assertEquals(States.bytes(1), States.bytes(before.read("key", POND)));
		assertFalse(before.has("other", POND));

		// One that is refused leaves it.
		before.put(States.of(2), "Pond", null);
		before.drop();
		assertEquals(States.bytes(1), States.bytes(before.read("key", POND)));

		// Before is opened: what ran takes its place.
		before.put(States.of(2), "Pond", null);
		ShaderState first = before.read("key", POND);
		before.take("key", POND);
		assertEquals(States.bytes(1), States.bytes(first));
		assertEquals(States.bytes(2), States.bytes(before.read("key", POND)));
		assertNull(before.picture("key", POND));
	}

	@Test
	public void ofManyShadersThoseOpenedInLastAreKept() throws Exception {
		var before = new KeptBefore(folder.getRoot());
		for (int i = 0; i < 13; ++i) {
			var shader = ProjectPath.of(i + ".frag");
			before.put(States.of(i), "Pond", null);
			before.take("key", shader);
			File[] kept = new File(folder.getRoot(), "before").listFiles();
			for (File file : kept) {
				// So that each is older than the next.
				assertTrue(file.setLastModified(file.lastModified() - 10000));
			}
		}
		assertFalse(before.has("key", ProjectPath.of("2.frag")));
		assertTrue(before.has("key", ProjectPath.of("3.frag")));
		assertTrue(before.has("key", ProjectPath.of("12.frag")));
	}

	@Test
	public void whereNothingCanBeKeptItSaysSo() throws IOException {
		var none = new KeptBefore(folder.newFile("file"));
		assertThrows(IOException.class,
				() -> none.put(States.of(1), "Pond", null));
		assertFalse(none.has("key", POND));
		assertNull(none.picture("key", POND));
	}

	private ProjectPath shaderOf(ProjectPath state, String from,
			ProjectPath running) {
		return StateOpening.shaderOf(
				new DirectoryProjectFiles(folder.getRoot()), state, from,
				running);
	}

	private List<String> saved(ProjectPath running) {
		List<String> names = new ArrayList<>();
		for (var one : StateOpening.saved(
				new DirectoryProjectFiles(folder.getRoot()), running)) {
			names.add(one.path().toString());
		}
		return names;
	}

	private void file(String path, long modified) throws IOException {
		assertTrue(folder.newFile(path).setLastModified(modified));
	}
}
