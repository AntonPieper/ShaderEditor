package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;

// The wallpaper has a copy of the state that ran when it was set.
public class WallpaperKeepsTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final String NAME = "main.frag\nc 4x2 RGBA8";

	@Rule
	public final TemporaryFolder folder = new TemporaryFolder();
	private KeptStore kept;
	private File root;
	private Preparation preparation;

	@Before
	public void open() throws IOException {
		var store = Previews.store(folder.newFolder());
		kept = new KeptStore(store.folder(), store);
		root = folder.newFolder();
		File files = folder.newFolder();
		Files.write(new File(files, "main.frag").toPath(),
				("#pragma se pass size=4x2\n" +
						"#pragma se output keep=yes\n" +
						"precision mediump float;\n" +
						"#pragma se input self frame=previous\n" +
						"uniform sampler2D self;\n" +
						"void main() {\n" +
						"gl_FragColor = texture2D(self, vec2(0.0));\n" +
						"}\n")
						.getBytes(StandardCharsets.UTF_8));
		preparation = Preparation.prepare(new DirectoryProjectFiles(files),
				MAIN, ProjectLimits.DEFAULT, BuiltinNames.ALL);
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
	}

	@Test
	public void itStaysAsItWasSetWhileTheShaderGoesOn() throws IOException {
		write(1);
		var first = set();
		write(2);
		assertKept(1, first);

		// Set again, it has what runs now; the one before stays for who
		// reads it, and goes with the next.
		var second = set();
		assertKept(2, second);
		assertKept(1, first);
		set();
		assertEquals(List.of("2", "2.kept", "3", "3.kept"), installed());
	}

	@Test
	public void itHasTheStateThatRunsAndNoOther() throws IOException {
		write(1);
		kept.run(kept.open(MAIN), 2);
		write(2);
		var snapshot = set();
		assertKept(2, snapshot);
		var copy = snapshot.kept();
		assertEquals(1, copy.states(copy.open(MAIN)).size());
	}

	// Never a world half there: the one installed stays.
	@Test
	public void aCopyThatFailsInstallsNothing() throws IOException {
		write(1);
		var first = set();
		assertNotNull(new WallpaperSnapshots(root).install(preparation, MAIN,
				1f, 0, null, null, OwnNumbers.NONE, (to, entry) -> {
					throw new IOException("full");
				}));
		assertEquals(first.folder(),
				new WallpaperSnapshots(root).current().folder());
		assertEquals(List.of("1", "1.kept"), installed());
	}

	private WallpaperSnapshots.Snapshot set() {
		var snapshots = new WallpaperSnapshots(root);
		assertNull(snapshots.install(preparation, MAIN, 1f, 0, null, null,
				OwnNumbers.NONE, (to, entry) -> kept.copyRunning(
						kept.open(entry), to, to.open(entry), file -> file)));
		return snapshots.current();
	}

	private static byte[] bytes(int seed) {
		var bytes = new byte[32];
		Arrays.fill(bytes, (byte) seed);
		return bytes;
	}

	private void write(int seed) throws IOException {
		var values = new LinkedHashMap<String, KeptStore.Value>();
		values.put(NAME, KeptStore.Value.of(bytes(seed)));
		kept.write(kept.open(MAIN), values, value -> bytes(seed));
	}

	private void assertKept(int seed, WallpaperSnapshots.Snapshot snapshot)
			throws IOException {
		var store = snapshot.kept();
		var shader = store.open(MAIN);
		assertArrayEquals(bytes(seed), store.bytes(shader,
				store.read(shader).values().get(NAME)));
	}

	private List<String> installed() {
		var names = root.list((dir, name) -> name.matches("[0-9].*"));
		Arrays.sort(names);
		return Arrays.asList(names);
	}
}
