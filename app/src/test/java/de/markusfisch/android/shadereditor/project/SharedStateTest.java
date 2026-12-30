package de.markusfisch.android.shadereditor.project;

import android.app.Application;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.runner.RunWith;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

// One state in the ZIP of a shader, there and back.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class SharedStateTest {
	private static final ProjectPath POND = ProjectPath.of("Pond/main.frag");
	private static final String SAND = "Pond/sand.frag\nc 4x4 RGBA8";
	private static final String WAITING = "Pond/sand.frag\nold 2x2 RGBA8";
	private static final byte[] PICTURE = "sand".getBytes();

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private int made;

	@Test
	public void theMarkedOnesGoAlongWithNameAndPicture() throws Exception {
		SharedState state = read(shared(pond("main", "sand"))).state();
		assertEquals(POND, state.entry());
		assertEquals(Set.of(SAND), state.values().keySet());
		assertArrayEquals(PICTURE, state.bytes(state.values().get(SAND)));
		assertEquals("Dunes", state.name());
		assertArrayEquals("tile".getBytes(), state.shot());
	}

	// What shares the shader itself takes no state.
	@Test
	public void theShaderAloneHasNone() throws Exception {
		File zip = new Sharing(POND, files("main", "sand"), List.of()).write(
				temp.newFolder(), "Pond", null, null, 1f, "1", 1);
		assertNull(read(zip).state());
	}

	@Test
	public void itArrivesAsANewShaderAndIsKnownAgain() throws Exception {
		File zip = shared(pond("main", "sand"));
		Library library = library();
		StateArrival.Place first = place(zip, library, null);
		assertTrue(first.added());
		assertEquals(POND, first.entry());
		assertEquals(Set.of(SAND), first.values().keySet());
		StateArrival.Place again = place(zip, library, null);
		assertFalse(again.added());
		assertEquals(POND, again.entry());
		assertEquals(List.of("Pond"), names(library));
	}

	// Another version is no problem, and the same again is found under the
	// number it got.
	@Test
	public void anotherVersionArrivesBesideTheOwnOne() throws Exception {
		File zip = shared(pond("main", "sand"));
		Library library = library();
		write(library, "Pond/main.frag", "mine");
		StateArrival.Place first = place(zip, library, null);
		assertTrue(first.added());
		assertEquals("Pond 2/main.frag", first.entry().toString());
		assertEquals(Set.of("Pond 2/sand.frag\nc 4x4 RGBA8"),
				first.values().keySet());
		StateArrival.Place again = place(zip, library, null);
		assertFalse(again.added());
		assertEquals("Pond 2/main.frag", again.entry().toString());
		assertEquals(List.of("Pond", "Pond 2"), names(library));
		assertEquals("mine", new String(Files.readAllBytes(new File(
				library.folder(), "Pond/main.frag").toPath())));
	}

	// A file beside the shader that is another here: the shader would read
	// that one, so it goes into a folder of its own, and is found there.
	@Test
	public void anotherFileBesideItMakesANewShader() throws Exception {
		Map<String, byte[]> files = files("main", "sand");
		files.put("noise.glsl", "theirs".getBytes());
		File zip = new Sharing(POND, files, List.of()).write(temp.newFolder(),
				"Pond", null, null, 1f, "1", ++made, pond("main", "sand"), () -> true);
		Library library = library();
		write(library, "Pond/main.frag", "main");
		write(library, "Pond/sand.frag", "sand");
		write(library, "noise.glsl", "mine");
		StateArrival.Place first = place(zip, library, null);
		assertTrue(first.added());
		assertEquals("Pond 2/Pond/main.frag", first.entry().toString());
		assertEquals(Set.of("Pond 2/Pond/sand.frag\nc 4x4 RGBA8"),
				first.values().keySet());
		StateArrival.Place again = place(zip, library, null);
		assertFalse(again.added());
		assertEquals(first.entry(), again.entry());
		assertEquals(List.of("Pond", "Pond 2", "noise.glsl"),
				names(library));
	}

	// A folder's number is at its end, also after a dot; a long name is cut.
	@Test
	public void aFolderWithADotIsFoundAgain() throws Exception {
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put("Pond v1.2/main.frag", "main".getBytes());
		files.put("Pond v1.2/sand.frag", "sand".getBytes());
		var path = ProjectPath.of("Pond v1.2/main.frag");
		SharedState.Outgoing state = pond("main", "sand");
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		values.put("Pond v1.2/sand.frag\nc", state.values().get(SAND));
		File zip = new Sharing(path, files, List.of()).write(temp.newFolder(),
				"Pond", null, null, 1f, "1", ++made, new SharedState.Outgoing(
						values, state.pinned(), "n".repeat(5000), null), () -> true);
		Library library = library();
		write(library, "Pond v1.2/main.frag", "mine");
		assertEquals("Pond v1.2 2/main.frag",
				place(zip, library, null).entry().toString());
		assertFalse(place(zip, library, null).added());
		assertEquals(80, read(zip).state().name().length());
	}

	// A shader of one file that its folder's manifest names, with a state.
	@Test
	public void aShaderNamedByItsManifestArrivesAsOne() throws Exception {
		File from = temp.newFolder();
		new File(from, "Pond").mkdirs();
		Files.write(new File(from, "Pond/wide.frag").toPath(),
				"void main() {}\n".getBytes());
		Files.write(new File(from, "Pond/shader-project.json").toPath(),
				"{\"entry\": \"wide.frag\"}".getBytes());
		var wide = ProjectPath.of("Pond/wide.frag");
		SharedState.Outgoing pond = pond("main", "sand");
		File zip = Sharing.of(new DirectoryProjectFiles(from), null, wide,
				BuiltinNames.ALL).write(temp.newFolder(), "Pond", null, null,
				1f, "1", ++made, new SharedState.Outgoing(Map.of(
						"Pond/wide.frag\nc", pond.values().get(SAND)),
						pond.pinned(), "Dunes", null), () -> true);
		Library library = library();
		write(library, "Pond/main.frag", "mine");
		StateArrival.Place first = place(zip, library, null);
		assertEquals("Pond 2/wide.frag", first.entry().toString());
		assertTrue(new File(library.folder(),
				"Pond 2/shader-project.json").exists());
		assertFalse(place(zip, library, null).added());
	}

	@Test
	public void theExampleOfTheSameFilesTakesIt() throws Exception {
		File zip = shared(pond("main", "sand"));
		File examples = temp.newFolder();
		new File(examples, "Pond").mkdirs();
		Files.writeString(new File(examples, "Pond/main.frag").toPath(),
				"main");
		Files.writeString(new File(examples, "Pond/sand.frag").toPath(),
				"sand");
		Library library = library();
		StateArrival.Place place = place(zip, library,
				new DirectoryProjectFiles(examples));
		assertTrue(place.examples());
		assertFalse(place.added());
		assertEquals(List.of(), names(library));
	}

	@Test
	public void aStateThatIsNotWholeIsRefused() throws Exception {
		byte[] good = PICTURE;
		String content = content(good);
		byte[] list = list("sand.frag\nc", content, good.length);
		assertNull(refusal(state("sand.frag", list, content, good)));
		// Another picture than the name says, a list of junk, a name outside,
		// one of a file that is not there, a length that is not the picture's,
		// no entry.
		assertDamaged(state("sand.frag", list, content, "mud!".getBytes()));
		assertDamaged(state("sand.frag", "junk".getBytes(), content, good));
		assertDamaged(state("sand.frag",
				list("../sand.frag\nc", content, good.length), content, good));
		assertDamaged(state("sand.frag",
				list("/etc/passwd\nc", content, good.length), content, good));
		assertDamaged(state("sand.frag",
				list("mud.frag\nc", content, good.length), content, good));
		assertDamaged(state("sand.frag",
				list("sand.frag\nc", content, 1 << 30), content, good));
		assertDamaged(state("../sand.frag", list, content, good));
		assertDamaged(new Zips().add("sand.frag", "sand")
				.add(SharedState.LIST.getBytes(), list, 0x800, 0, -1).end());
		assertDamaged(new Zips().add("sand.frag", "sand")
				.add(SharedState.ENTRY, "sand.frag")
				.add(SharedState.ENTRY, "sand.frag").end());
	}

	// Sizes are counted as they come.
	@Test
	public void aPassTakesAtMostSixteenMegabytes() throws Exception {
		byte[] large = new byte[SharedState.MOST_PASS + 1];
		assertDamaged(state("sand.frag",
				list("sand.frag\nc", content(large), large.length),
				content(large), large));
		byte[] half = new byte[SharedState.MOST_PASS / 2 + 1];
		Map<String, KeptStore.Value> two = new LinkedHashMap<>();
		two.put("sand.frag\na", new KeptStore.Value(content(half),
				half.length));
		two.put("sand.frag\nb", new KeptStore.Value(content(half),
				half.length));
		assertDamaged(state("sand.frag", KeptStore.serialize(two),
				content(half), half));
	}

	@Test
	public void aNameKeepsItsEmojisAndLosesWhatTurnsALine() {
		String family = "\uD83D\uDC68\u200D\uD83D\uDC67";
		assertEquals(family, SharedState.called(family));
		assertEquals("a gpj.b", SharedState.called("a\u202Egpj.b\n"));
		assertNull(SharedState.called("\u2066\n"));
	}

	@Test
	public void addingLeavesWhatWasThereWhenItFails() throws Exception {
		PictureStore store = Previews.store(temp.newFolder());
		KeptStore kept = new KeptStore(store.folder(), store);
		var shader = kept.open(POND);
		Map<String, KeptStore.Value> one = Map.of(SAND,
				KeptStore.Value.of(PICTURE));
		kept.write(shader, one, value -> PICTURE);
		assertThrows(IOException.class, () -> kept.add(shader, 2,
				Map.of(SAND, KeptStore.Value.of("gone".getBytes())),
				value -> null, "Dunes", new byte[1]));
		assertEquals(1, kept.states(shader).size());
		assertEquals(one, kept.values(shader, 1));
		assertEquals(2, kept.next(shader));
	}

	// A sender: what the state of Pond keeps, sent with the files.
	private File shared(SharedState.Outgoing state) throws IOException {
		return new Sharing(POND, files("main", "sand"), List.of()).write(
				temp.newFolder(), "Pond", null, null, 1f, "1", ++made, state,
				() -> true);
	}

	private SharedState.Outgoing pond(String main, String sand)
			throws IOException {
		PictureStore store = Previews.store(temp.newFolder());
		KeptStore kept = new KeptStore(store.folder(), store);
		var shader = kept.open(POND);
		Map<String, KeptStore.Value> values = new LinkedHashMap<>();
		values.put(SAND, KeptStore.Value.of(PICTURE));
		values.put(WAITING, KeptStore.Value.of("old".getBytes()));
		kept.write(shader, values, value -> value.equals(
				KeptStore.Value.of(PICTURE)) ? PICTURE : "old".getBytes());
		kept.setPicture(shader, 1, "tile".getBytes());
		return kept.pin(shader, 1, Set.of(SAND), "Dunes");
	}

	private static Map<String, byte[]> files(String main, String sand) {
		Map<String, byte[]> files = new LinkedHashMap<>();
		files.put("Pond/main.frag", main.getBytes());
		files.put("Pond/sand.frag", sand.getBytes());
		return files;
	}

	private Unzip read(File zip) throws IOException {
		Unzip unzip = new Unzip(temp.newFolder());
		try (var in = new FileInputStream(zip)) {
			Said problem = unzip.read(in, "Pond.zip", "Untitled");
			assertNull(problem != null ? problem.english() : null, problem);
		}
		return unzip;
	}

	private String refusal(byte[] zip) throws IOException {
		Said problem = new Unzip(temp.newFolder()).read(
				new ByteArrayInputStream(zip), "a.zip", "Untitled");
		return problem != null ? problem.english() : null;
	}

	private void assertDamaged(byte[] zip) throws IOException {
		assertEquals("the state in it is damaged", refusal(zip));
	}

	private static byte[] state(String entry, byte[] list, String content,
			byte[] picture) {
		return new Zips().add("sand.frag", "sand")
				.add(SharedState.ENTRY, entry)
				.add(SharedState.LIST.getBytes(), list, 0x800, 0, -1)
				.add((SharedState.FOLDER + content).getBytes(), picture,
						0x800, 0, -1).end();
	}

	private static byte[] list(String name, String content, int length)
			throws IOException {
		return KeptStore.serialize(Map.of(name,
				new KeptStore.Value(content, length)));
	}

	private static String content(byte[] bytes) {
		return KeptStore.Value.of(bytes).content();
	}

	private Library library() throws IOException {
		return new Library(temp.newFolder(), temp.newFolder());
	}

	private StateArrival.Place place(File zip, Library library,
			ProjectFiles examples) throws IOException {
		Unzip unzip = read(zip);
		StateArrival.Place place = StateArrival.place(unzip.archive(),
				library, examples);
		assertNull(place.problem() != null ? place.problem().english() : null,
				place.problem());
		return place;
	}

	private static void write(Library library, String path, String text)
			throws IOException {
		File file = new File(library.folder(), path);
		file.getParentFile().mkdirs();
		Files.writeString(file.toPath(), text, StandardCharsets.UTF_8);
	}

	private static List<String> names(Library library) {
		String[] names = library.folder().list((folder, name) ->
				!name.startsWith("."));
		java.util.Arrays.sort(names);
		return List.of(names);
	}
}
