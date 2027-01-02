package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import android.app.Application;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// A folder goes out with what every shader in it was tuned to (SPEC 3.3
// rule 7).
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ZipValuesTest {
	private static final String SIZE =
			"#pragma se control min=0 max=1\nconst float SIZE = 0.25;\n";
	private static final String OWN = SIZE +
			"void main() { gl_FragColor = vec4(SIZE); }\n";
	private static final String READS = "#include \"size.glsl\"\n" +
			"void main() { gl_FragColor = vec4(SIZE); }\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();

	private File root;
	private PictureStore store;

	@Before
	public void setUp() throws IOException {
		root = temp.newFolder("root");
		store = Previews.store(temp.newFolder("store"));
	}

	@Test
	public void eachShaderGoesWithItsOwnNumbers() throws IOException {
		write("Ink/main.frag", OWN);
		write("Ink/a.frag", OWN);
		write("Ink/b.frag", OWN);
		choose("Ink/main.frag", "Ink/main.frag", 0.5);
		choose("Ink/a.frag", "Ink/a.frag", 0.75);
		choose("Ink/b.frag", "Ink/b.frag", 1);

		Map<String, String> sent = send("Ink", "Ink/a.frag", "Ink/b.frag");

		assertEquals(with("0.5", OWN), sent.get("Ink/main.frag"));
		assertEquals(with("0.75", OWN), sent.get("Ink/a.frag"));
		assertEquals(with("1.0", OWN), sent.get("Ink/b.frag"));
	}

	@Test
	public void aSharedFileHasANumberOnlyWhereAllItsReadersAgree()
			throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		write("Ink/b.frag", READS);
		choose("Ink/a.frag", "Ink/size.glsl", 0.75);

		// One reader alone, then one more that has the author's.
		assertEquals(with("0.75", SIZE),
				send("Ink", "Ink/a.frag", "Ink/size.glsl")
						.get("Ink/size.glsl"));
		assertEquals(SIZE, send("Ink", "Ink/a.frag", "Ink/b.frag",
				"Ink/size.glsl").get("Ink/size.glsl"));

		choose("Ink/b.frag", "Ink/size.glsl", 0.75);
		assertEquals(with("0.75", SIZE), send("Ink", "Ink/a.frag",
				"Ink/b.frag", "Ink/size.glsl").get("Ink/size.glsl"));
		choose("Ink/b.frag", "Ink/size.glsl", 1);
		assertEquals(SIZE, send("Ink", "Ink/a.frag", "Ink/b.frag",
				"Ink/size.glsl").get("Ink/size.glsl"));
	}

	@Test
	public void theSharedShaderWinsInAFileItReads() throws IOException {
		write("Ink/main.frag", READS);
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		choose("Ink/a.frag", "Ink/size.glsl", 0.75);

		// It shows the author's.
		assertEquals(SIZE,
				send("Ink", "Ink/a.frag").get("Ink/size.glsl"));
		choose("Ink/main.frag", "Ink/size.glsl", 0.5);
		assertEquals(with("0.5", SIZE),
				send("Ink", "Ink/a.frag").get("Ink/size.glsl"));
	}

	@Test
	public void aPassThatIsNeededHasItsNumbersWhereItAloneReadsThem()
			throws IOException {
		String main = "#pragma se input \"a.frag\"\n" +
				"uniform sampler2D a;\nvoid main() {}\n";
		write("Ink/main.frag", main);
		write("Ink/a.frag", OWN);
		choose("Ink/a.frag", "Ink/a.frag", 0.75);

		// Main reads that file too, and shows the author's.
		assertEquals(OWN, send("Ink").get("Ink/a.frag"));
	}

	@Test
	public void aShaderThatDoesNotBuildStillReads() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		write("Ink/broken.frag", "#include \"size.glsl\"\n" +
				"#include \"gone.glsl\"\nvoid main() { nonsense }\n");
		choose("Ink/a.frag", "Ink/size.glsl", 0.75);

		assertEquals(SIZE, send("Ink", "Ink/a.frag", "Ink/broken.frag",
				"Ink/size.glsl").get("Ink/size.glsl"));
	}

	@Test
	public void aNumberTypedOverSinceGoesNowhere() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/a.frag", OWN);
		choose("Ink/a.frag", "Ink/a.frag", 0.75);
		write("Ink/a.frag", OWN.replace("0.25", "0.125"));

		assertEquals(OWN.replace("0.25", "0.125"),
				send("Ink", "Ink/a.frag").get("Ink/a.frag"));
	}

	@Test
	public void aVertexShaderAndALibraryGoWithThem() throws IOException {
		String vert = SIZE + "void main() { gl_Position = vec4(SIZE); }\n";
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/shader-project.json", "{\"libraries\":"
				+ "{\"rain\":\"a/rain@1\"}}");
		write("Ink/lib/rain/size.glsl", SIZE);
		write("Ink/form.frag", "void main() {}\n");
		write("Ink/form.vert", vert);
		write("Ink/a.frag", "#include \"lib/rain/size.glsl\"\n" +
				"void main() { gl_FragColor = vec4(SIZE); }\n");
		choose("Ink/form.frag", "Ink/form.vert", 0.75);
		choose("Ink/a.frag", "Ink/lib/rain/size.glsl", 1);

		Map<String, String> sent = send("Ink", "Ink/a.frag", "Ink/form.frag",
				"Ink/form.vert", "Ink/lib/rain/size.glsl");

		assertEquals(with("0.75", vert), sent.get("Ink/form.vert"));
		assertEquals(with("1.0", SIZE), sent.get("Ink/lib/rain/size.glsl"));
	}

	@Test
	public void severalMarkedFoldersGoTheSameWay() throws IOException {
		write("common/size.glsl", SIZE);
		write("Ink/main.frag", OWN);
		write("Sea/main.frag", "#include \"../common/size.glsl\"\n" +
				"void main() {}\n");
		write("Sky/main.frag", "#include \"../common/size.glsl\"\n" +
				"void main() {}\n");
		choose("Ink/main.frag", "Ink/main.frag", 0.75);
		choose("Sea/main.frag", "common/size.glsl", 0.5);

		Map<String, String> one = entries(all("Ink", "Sea"));
		assertEquals(with("0.75", OWN), one.get("Ink/main.frag"));
		assertEquals(with("0.5", SIZE), one.get("common/size.glsl"));
		assertEquals(SIZE, entries(all("Sea", "Sky"))
				.get("common/size.glsl"));
		// A marked file as in a folder.
		assertEquals(SIZE, entries(all("Sea/main.frag", "Sky/main.frag"))
				.get("common/size.glsl"));
	}

	// A pass has a main of its own, but nobody runs it: it does not count
	// against the shader that draws it.
	@Test
	public void markedShadersKeepWhatWasTunedInTheirPasses()
			throws IOException {
		write("Sea/main.frag", draws("wave.frag"));
		write("Sea/wave.frag", OWN);
		write("Sky/main.frag", draws("cloud.frag"));
		write("Sky/cloud.frag", OWN);
		choose("Sea/main.frag", "Sea/wave.frag", 0.5);
		choose("Sky/main.frag", "Sky/cloud.frag", 0.75);

		Map<String, String> sent = entries(all("Sea/main.frag",
				"Sky/main.frag"));

		assertEquals(with("0.5", OWN), sent.get("Sea/wave.frag"));
		assertEquals(with("0.75", OWN), sent.get("Sky/cloud.frag"));
	}

	@Test
	public void anotherShaderKeepsWhatWasTunedInItsPass() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/other.frag", draws("blur.frag"));
		write("Ink/blur.frag", OWN);
		write("Sea/main.frag", draws("wave.frag"));
		write("Sea/wave.frag", OWN);
		choose("Ink/other.frag", "Ink/blur.frag", 0.5);
		choose("Sea/main.frag", "Sea/wave.frag", 0.75);

		assertEquals(with("0.5", OWN), send("Ink", "Ink/other.frag",
				"Ink/blur.frag").get("Ink/blur.frag"));
		assertEquals(with("0.75", OWN), entries(all("Ink", "Sea"))
				.get("Sea/wave.frag"));
		// Tuned by itself too, it is somebody's shader, and they differ.
		choose("Ink/blur.frag", "Ink/blur.frag", 1);
		assertEquals(OWN, send("Ink", "Ink/other.frag", "Ink/blur.frag")
				.get("Ink/blur.frag"));
	}

	@Test
	public void markedShadersWinAndTwoThatDifferLeaveTheAuthors()
			throws IOException {
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		write("Ink/b.frag", READS);
		write("Ink/c.frag", READS);
		choose("Ink/a.frag", "Ink/size.glsl", 0.5);
		choose("Ink/c.frag", "Ink/size.glsl", 1);

		// c goes along in no list of marked files, so a alone decides.
		assertEquals(with("0.5", SIZE),
				entries(all("Ink/a.frag")).get("Ink/size.glsl"));
		assertEquals(SIZE, entries(all("Ink/a.frag", "Ink/b.frag"))
				.get("Ink/size.glsl"));
		choose("Ink/b.frag", "Ink/size.glsl", 0.5);
		assertEquals(with("0.5", SIZE), entries(all("Ink/a.frag",
				"Ink/b.frag")).get("Ink/size.glsl"));
		// A marked folder's shader does not count against them.
		assertEquals(with("0.5", SIZE), entries(all("Ink/a.frag", "Ink"))
				.get("Ink/size.glsl"));
	}

	@Test
	public void noNumbersWithoutTheMemoryToKnowEveryReader()
			throws IOException {
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		write("Ink/z.frag", READS);
		choose("Ink/a.frag", "Ink/size.glsl", 0.75);
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		ProjectFiles full = path -> path.toString().equals("Ink/z.frag")
				? new ProjectFiles.Failed(ProjectFiles.NO_MEMORY)
				: files.read(path);

		assertEquals(SIZE, numbered(full, () -> true));
		// Nor with a file that cannot be read.
		assertEquals(SIZE, numbered(path ->
				path.toString().equals("Ink/z.frag")
						? new ProjectFiles.Failed("lost")
						: files.read(path), () -> true));
		assertEquals(with("0.75", SIZE), numbered(path ->
				path.toString().equals("Ink/z.frag") ? null
						: files.read(path), () -> true));
	}

	@Test
	public void whatIsNotWantedIsNotWalked() throws IOException {
		write("Ink/size.glsl", SIZE);
		write("Ink/a.frag", READS);
		write("Ink/z.frag", "void main() {}\n");
		choose("Ink/a.frag", "Ink/size.glsl", 0.75);
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		ProjectFiles watched = path -> {
			assertFalse(path.toString().equals("Ink/z.frag"));
			return files.read(path);
		};

		assertEquals(SIZE, numbered(watched, () -> false));
	}

	// A file changed elsewhere since the list: a number goes only into the
	// bytes it was read from.
	@Test
	public void aNumberGoesIntoTheTextItWasReadFrom() throws IOException {
		write("Ink/main.frag", OWN + "// one\n");
		write("Ink/x.txt", "x");
		choose("Ink/main.frag", "Ink/main.frag", 0.5);
		ShareList list = ShareList.of(new DirectoryProjectFiles(root),
				ProjectPath.of("Ink"), null, null, Set.of(), numbers(),
				BuiltinNames.ALL);
		write("Ink/main.frag", OWN + "// two\n");

		assertEquals(with("0.5", OWN) + "// one\n", entries(list.write(
				List.of("Ink/x.txt"), temp.newFolder(), "Ink", null, null,
				1f, "1", 1794751402000L, () -> true, BuiltinNames.ALL))
				.get("Ink/main.frag"));
	}

	// Changed elsewhere while the list stands: the text is the one first
	// read, and so are its numbers.
	@Test
	public void theNumbersAreThoseOfTheTextThatGoes() throws IOException {
		write("Ink/main.frag", OWN);
		write("Ink/x.txt", "x");
		choose("Ink/main.frag", "Ink/main.frag", 0.5);
		ShareList one = ShareList.of(new DirectoryProjectFiles(root),
				ProjectPath.of("Ink"), null, null, Set.of(), numbers(),
				BuiltinNames.ALL);
		ShareList marked = ShareList.ofAll(new DirectoryProjectFiles(root),
				List.of(ProjectPath.of("Ink/main.frag"),
						ProjectPath.of("Ink/x.txt")), numbers(),
				BuiltinNames.ALL);
		write("Ink/main.frag", OWN.replace("0.25", "0.125"));

		for (ShareList list : List.of(one, marked)) {
			assertEquals(with("0.5", OWN), entries(list.write(
					List.of("Ink/x.txt"), temp.newFolder(), "Ink", null, null,
					1f, "1", 1794751402000L, () -> true, BuiltinNames.ALL))
					.get("Ink/main.frag"));
		}
	}

	// A picture hides no reader of a number, of a marked shader or another.
	@Test
	public void aPictureThatIsNotReadTakesNoNumber() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/a.frag", OWN);
		write("Ink/z.frag", "#pragma se input \"p.png\"\n" +
				"uniform sampler2D a;\n" + OWN);
		write("Ink/p.png", "not read");
		choose("Ink/a.frag", "Ink/a.frag", 0.5);
		ProjectStore full = withoutPictures(new DirectoryProjectFiles(root),
				ProjectFiles.NO_MEMORY);

		ShareList marked = ShareList.ofAll(full, List.of(
				ProjectPath.of("Ink/a.frag"), ProjectPath.of("Ink/z.frag")),
				numbers(), BuiltinNames.ALL);
		assertEquals(with("0.5", OWN), new String(marked.needed().files()
				.get("Ink/a.frag"), StandardCharsets.UTF_8));

		ShareList folder = ShareList.of(full, ProjectPath.of("Ink"), null,
				null, Set.of(), numbers(), BuiltinNames.ALL);
		assertEquals(with("0.5", OWN), entries(folder.write(
				List.of("Ink/a.frag", "Ink/z.frag"), temp.newFolder(), "Ink",
				null, null, 1f, "1", 1794751402000L, () -> true,
				BuiltinNames.ALL)).get("Ink/a.frag"));
	}

	// files, but no picture can be read.
	private static ProjectStore withoutPictures(ProjectStore files,
			Said why) {
		return (ProjectStore) Proxy.newProxyInstance(
				ProjectStore.class.getClassLoader(),
				new Class<?>[]{ProjectStore.class}, (proxy, method, args) -> {
			if (method.getName().equals("walk")) {
				return proxy;
			} else if (method.getName().equals("read") &&
					args[0].toString().endsWith(".png")) {
				return new ProjectFiles.Failed(why);
			}
			try {
				return method.invoke(files, args);
			} catch (InvocationTargetException e) {
				throw e.getCause();
			}
		});
	}

	@Test
	public void aSharedShaderKeepsItsNumberWhateverItsFileIsCalled()
			throws IOException {
		write("Ink/shader-project.json", "{\"entry\":\"ink.glsl\"}");
		write("Ink/ink.glsl", OWN);
		write("Ink/x.txt", "x");
		choose("Ink/ink.glsl", "Ink/ink.glsl", 0.5);

		assertEquals(with("0.5", OWN),
				send("Ink", "Ink/x.txt").get("Ink/ink.glsl"));
	}

	// Nothing about another shader takes the shared one's number. Another's
	// own goes too, but where reading that shader itself fails.
	@Test
	public void noMemoryForAnothersPictureDropsNoSharedNumber()
			throws IOException {
		write("Ink/main.frag", OWN);
		write("Ink/t.frag", OWN);
		write("Ink/z.frag", "#pragma se input \"p.png\"\n" +
				"uniform sampler2D a;\n" + OWN);
		write("Ink/p.png", "not read");
		choose("Ink/main.frag", "Ink/main.frag", 0.5);
		DirectoryProjectFiles files = new DirectoryProjectFiles(root);
		ProjectStore full = withoutPictures(files, ProjectFiles.NO_MEMORY);
		for (int tuned = 0; tuned < 3; ++tuned) {
			if (tuned == 1) {
				choose("Ink/t.frag", "Ink/t.frag", 0.75);
			} else if (tuned == 2) {
				choose("Ink/z.frag", "Ink/z.frag", 0.75);
			}
			ShareList list = ShareList.of(full, ProjectPath.of("Ink"),
					null, null, Set.of(), numbers(), BuiltinNames.ALL);
			Map<String, String> sent = entries(list.write(
					List.of("Ink/t.frag", "Ink/z.frag"),
					temp.newFolder(), "Ink", null, null, 1f, "1",
					1794751402000L, () -> true, BuiltinNames.ALL));

			assertEquals(with("0.5", OWN), sent.get("Ink/main.frag"));
			assertEquals(tuned == 1 ? with("0.75", OWN) : OWN,
					sent.get("Ink/t.frag"));
		}
	}

	@Test
	public void aPassWithOnlyASpeedOfItsOwnIsUntuned() throws IOException {
		String pass = "#pragma se control min=0 max=2\nuniform float time;\n" +
				OWN.replace("vec4(SIZE)", "vec4(SIZE * time)");
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/a.frag", draws("blur.frag"));
		write("Ink/blur.frag", pass);
		choose("Ink/a.frag", "Ink/blur.frag", 0.5);
		List<Control> controls = PassGraph.discover(new CapturedFiles(
				new DirectoryProjectFiles(root), ProjectLimits.DEFAULT),
				ProjectPath.of("Ink/blur.frag"), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).controls;
		Control time = controls.stream().filter(one -> one.constant()
				.equals(Control.TIME)).findFirst().get();
		assertNull(ChosenValues.keep(store, ProjectPath.of("Ink/blur.frag"),
				List.of(time), Map.of(time.key(), Control.Value.of(2))));

		assertEquals(with("0.5", pass), send("Ink", "Ink/a.frag",
				"Ink/blur.frag").get("Ink/blur.frag"));
	}

	@Test
	public void aPassMarkedWithTheShaderThatDrawsItDoesNotCount()
			throws IOException {
		write("Ink/main.frag", draws("blur.frag"));
		write("Ink/blur.frag", OWN);
		choose("Ink/main.frag", "Ink/blur.frag", 0.5);

		for (File zip : new File[]{all("Ink/main.frag"),
				all("Ink/blur.frag", "Ink/main.frag"),
				all("Ink/main.frag", "Ink/blur.frag")}) {
			assertEquals(with("0.5", OWN),
					entries(zip).get("Ink/blur.frag"));
		}
	}

	// b has a tile of its own, and no text can hold both.
	@Test
	public void anUntunedPassFollowsItsOneUser() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/a.frag", draws("b.frag"));
		write("Ink/b.frag", OWN);
		write("Ink/c.frag", draws("b.frag"));
		choose("Ink/a.frag", "Ink/b.frag", 0.5);

		assertEquals(with("0.5", OWN),
				send("Ink", "Ink/a.frag", "Ink/b.frag").get("Ink/b.frag"));
		assertEquals(OWN, send("Ink", "Ink/a.frag", "Ink/b.frag",
				"Ink/c.frag").get("Ink/b.frag"));
	}

	// Two that draw each other are left as they are: neither counts.
	@Test
	public void oneOfACircleAloneCounts() throws IOException {
		write("Ink/main.frag", "void main() {}\n");
		write("Ink/size.glsl", SIZE);
		write("Ink/x.frag", "#pragma se input \"y.frag\"\n" +
				"uniform sampler2D y;\n" + READS);
		write("Ink/y.frag", "#pragma se input \"x.frag\" frame=previous\n" +
				"uniform sampler2D x;\n" + READS);
		write("Ink/z.frag", READS);
		choose("Ink/z.frag", "Ink/size.glsl", 0.5);
		// Without y going, x is a shader of its own.
		Files.delete(new File(root, "Ink/y.frag").toPath());

		assertEquals(SIZE, send("Ink", "Ink/z.frag", "Ink/x.frag",
				"Ink/size.glsl").get("Ink/size.glsl"));
	}

	// Ink/size.glsl as among Ink/a.frag and Ink/z.frag.
	private String numbered(ProjectFiles files, ShareList.Wanted wanted) {
		return new String(OwnNumbers.among(numbers(), files, Set.of(),
				List.of("Ink/a.frag", "Ink/z.frag"), BuiltinNames.ALL, wanted)
				.into(ProjectPath.of("Ink/size.glsl"),
						SIZE.getBytes(StandardCharsets.UTF_8)),
				StandardCharsets.UTF_8);
	}

	private static String draws(String pass) {
		return "#pragma se input \"" + pass + "\"\nuniform sampler2D a;\n" +
				"void main() {}\n";
	}

	// Sent with its other files at the paths of more.
	private Map<String, String> send(String folder, String... more)
			throws IOException {
		ShareList list = ShareList.of(new DirectoryProjectFiles(root),
				ProjectPath.of(folder), null, null, Set.of(), numbers(),
				BuiltinNames.ALL);
		Map<String, String> sent = more.length == 0
				? entries(list.needed().write(temp.newFolder(), "Ink", null,
						null, 1f, "1", 1794751402000L))
				: entries(list.write(List.of(more), temp.newFolder(), "Ink",
						null, null, 1f, "1", 1794751402000L, () -> true,
						BuiltinNames.ALL));
		asItsOwn(new DirectoryProjectFiles(root), list.needed().entry(), sent);
		return sent;
	}

	// The one shared shader has in the ZIP what it has alone: in every file
	// it reads, the numbers that are its own, whatever else goes along.
	private void asItsOwn(ProjectStore files, ProjectPath entry,
			Map<String, String> sent) throws IOException {
		Sharing alone = Sharing.of(files, null, entry, BuiltinNames.ALL);
		alone = alone.with(numbers().of(files, alone.entry()));
		for (Map.Entry<String, byte[]> file : alone.files().entrySet()) {
			if (!Sharing.isManifest(file.getKey())) {
				assertEquals(file.getKey(), new String(file.getValue(),
						StandardCharsets.UTF_8), sent.get(file.getKey()));
			}
		}
	}

	private File all(String... paths) throws IOException {
		List<ProjectPath> marked = new ArrayList<>();
		for (String path : paths) {
			marked.add(ProjectPath.of(path));
		}
		ShareList list = ShareList.ofAll(new DirectoryProjectFiles(root),
				marked, numbers(), BuiltinNames.ALL);
		File zip = list.write(list.others().get(0).files(), temp.newFolder(),
				"All", null, null, 1f, "1", 1794751402000L, () -> true,
				BuiltinNames.ALL);
		if (paths.length == 1 && Naming.namesShader(paths[0])) {
			asItsOwn(new DirectoryProjectFiles(root), marked.get(0),
					entries(zip));
		}
		return zip;
	}

	private OwnNumbers.Source numbers() {
		return (files, entry) -> OwnNumbers.of(store, files, entry, true,
				Set.of(), BuiltinNames.ALL);
	}

	private void choose(String shader, String file, double value) {
		List<Control> controls = PassGraph.discover(new CapturedFiles(
				new DirectoryProjectFiles(root), ProjectLimits.DEFAULT),
				ProjectPath.of(shader), ProjectLimits.DEFAULT,
				BuiltinNames.ALL).controls;
		Control control = controls.stream().filter(one -> one.file().equals(
				ProjectPath.of(file)) && !one.constant().equals(Control.TIME))
				.findFirst().get();
		Map<Control.Key, Control.Value> values = new HashMap<>();
		values.put(control.key(), Control.Value.of(value));
		assertNull(ChosenValues.keep(store, ProjectPath.of(shader),
				List.of(control), values));
	}

	private void write(String path, String text) throws IOException {
		File file = new File(root, path);
		file.getParentFile().mkdirs();
		Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
	}

	private static String with(String value, String text) {
		return text.replace("0.25", value);
	}

	private static Map<String, String> entries(File zip) throws IOException {
		Map<String, String> texts = new HashMap<>();
		try (InputStream in = new FileInputStream(zip);
				ZipInputStream entries = new ZipInputStream(in)) {
			ZipEntry entry;
			while ((entry = entries.getNextEntry()) != null) {
				ByteArrayOutputStream bytes = new ByteArrayOutputStream();
				byte[] buffer = new byte[4096];
				for (int n; (n = entries.read(buffer)) > 0; ) {
					bytes.write(buffer, 0, n);
				}
				texts.put(entry.getName(), new String(bytes.toByteArray(),
						StandardCharsets.UTF_8));
			}
		}
		return texts;
	}
}
