package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import android.app.Application;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// Save a copy from the long press, in the app's library (SPEC 3.3 rule 7).
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class CopyBesideTest {
	private static final String SHADER = """
			#version 300 es
			precision mediump float;
			#pragma se control min=0 max=1
			const float SIZE = 0.25;
			out vec4 color;
			void main() { color = vec4(SIZE); }
			""";

	private Projects projects;
	private OpenProject project;

	// The library's id outlives the storage of the test that read it.
	@Before
	public void open() throws ReflectiveOperationException {
		Field field = Projects.class.getDeclaredField("libraryId");
		field.setAccessible(true);
		field.set(null, null);
		projects = new Projects(RuntimeEnvironment.getApplication());
		projects.openLibrary(library -> project = library.project());
		until("the project opened", () -> project != null);
	}

	private void change(ProjectStore.Change[] done,
			Projects.Change change) {
		done[0] = null;
		projects.change(projects.libraryKey(), change,
				made -> done[0] = made);
		until("the answer", () -> done[0] != null);
	}

	private String read(String path) {
		String[] text = {null};
		change(new ProjectStore.Change[1], store -> {
			if (store.read(ProjectPath.of(path))
					instanceof ProjectFiles.Content content) {
				text[0] = new String(content.bytes(), StandardCharsets.UTF_8);
			}
			return new ProjectStore.Done(null);
		});
		return text[0];
	}

	// The copy at to, of what draws small and slow with SIZE chosen at from.
	private void copy(String from, String to, String entry, boolean folder)
			throws ReflectiveOperationException {
		ProjectStore.Change[] done = new ProjectStore.Change[1];
		change(done, store -> {
			store.write(ProjectPath.of(entry),
					SHADER.getBytes(StandardCharsets.UTF_8), null);
			PictureStore pictures = (PictureStore) storeOf();
			List<Control> controls = PassGraph.discover(new CapturedFiles(
					store, ProjectLimits.DEFAULT), ProjectPath.of(entry),
					ProjectLimits.DEFAULT, UniformTable.builtins()).controls;
			ChosenValues.keep(pictures, ProjectPath.of(entry), controls,
					Map.of(controls.get(0).key(), Control.Value.of(0.75)));
			return new ProjectStore.Done(null);
		});
		boolean[] kept = {false, false};
		projects.setQuality(ProjectPath.of(entry), 0.5f,
				problem -> kept[0] = true);
		projects.setFrameRateLimit(ProjectPath.of(entry), 30,
				problem -> kept[1] = true);
		until("both kept", () -> kept[0] && kept[1]);

		Projects.Beside[] told = {null};
		projects.copyBeside(project.moment(), projects.libraryKey(),
				ProjectPath.of(from), ProjectPath.of(to), folder,
				UniformTable.builtins(), beside -> told[0] = beside);
		until("what is told", () -> told[0] != null);
		assertNull(told[0].problem());
	}

	private Object storeOf() {
		try {
			java.lang.reflect.Method store = Projects.class
					.getDeclaredMethod("store", String.class);
			store.setAccessible(true);
			return store.invoke(projects, projects.libraryKey());
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	private void isAsTuned(String entry) {
		assertEquals(SHADER.replace("0.25", "0.75"), read(entry));
		Projects.Looks[] looks = {null};
		projects.looks(ProjectPath.of(entry), got -> looks[0] = got);
		until("the looks", () -> looks[0] != null);
		assertEquals(new Projects.Looks(0.5f, 30), looks[0]);
	}

	// One test: the library of a process is opened once.
	@Test
	public void aCopyKeepsWhatWasTunedAndHowItDraws() throws Exception {
		copy("Sun", "Sun copy", "Sun/main.frag", true);

		isAsTuned("Sun copy/main.frag");

		copy("Sun.frag", "Sun copy.frag", "Sun.frag", false);

		isAsTuned("Sun copy.frag");

		aFolderCopyHasTheValuesOfEveryShaderInIt();
		theCopyHasTheStateOfWhatItIsACopyOf();
		aStateThatCannotBeCopiedStopsNoOther();
		aCopyOfACommunityShaderHasTheValuesOfEveryShaderInIt();
	}

	// Each shader of a folder has its own values, also one that is not the
	// folder's main shader, chosen for a file it reads; the others that read
	// that file, and a copy of the copy, show what the original shows.
	private void aFolderCopyHasTheValuesOfEveryShaderInIt()
			throws Exception {
		String size = "#pragma se control min=1 max=30\n" +
				"const float SIZE = 19.8;\n";
		String vert = "#version 300 es\n" +
				"#pragma se draw points vertices=4\n" +
				"#include \"size.glsl\"\n" +
				"void main() { gl_Position = vec4(0.0);\n" +
				"gl_PointSize = SIZE; }\n";
		String frag = "#version 300 es\n" +
				"precision mediump float;\n" +
				"out vec4 color;\nvoid main() { color = vec4(1.0); }\n";
		ProjectStore.Change[] done = new ProjectStore.Change[1];
		change(done, store -> {
			write(store, "Rings/main.frag", SHADER);
			write(store, "Rings/size.glsl", size);
			write(store, "Rings/Form.vert", vert);
			write(store, "Rings/Form.frag", frag);
			write(store, "Rings/Other.vert", vert);
			write(store, "Rings/Other.frag", frag);
			PictureStore pictures = (PictureStore) storeOf();
			choose(store, pictures, "Rings/Form.frag", 5.4);
			choose(store, pictures, "Rings/main.frag", 0.75);
			return new ProjectStore.Done(null);
		});
		taken("Rings", "Rings copy", true);
		assertEquals(SHADER.replace("0.25", "0.75"),
				read("Rings copy/main.frag"));
		// Only the main shader's values are written into the text: what
		// another chose would change who reads the same file.
		assertEquals(size, read("Rings copy/size.glsl"));
		assertEquals(5.4, drawn("Rings copy/Form.frag"), 1e-6);
		assertEquals(19.8, drawn("Rings copy/Other.frag"), 1e-6);

		change(done, store -> {
			choose(store, (PictureStore) storeOf(), "Rings/Other.frag", 7);
			return new ProjectStore.Done(null);
		});
		taken("Rings", "Rings both", true);
		taken("Rings both", "Rings again", true);
		for (String copy : new String[]{"Rings both", "Rings again"}) {
			assertEquals(size, read(copy + "/size.glsl"));
			assertEquals(5.4, drawn(copy + "/Form.frag"), 1e-6);
			assertEquals(7, drawn(copy + "/Other.frag"), 1e-6);
		}

		// One file alone: what it reads is not copied, so the copy keeps
		// what was chosen for it.
		String reads = "#include \"size.glsl\"\n" + SHADER
				.replace("#version 300 es\n", "")
				.replaceFirst("#pragma se control.*\nconst.*\n", "")
				.replace("out vec4 color;\n", "")
				.replace("color = vec4", "gl_FragColor = vec4");
		change(done, store -> {
			write(store, "Rings/Dot.frag", reads);
			choose(store, (PictureStore) storeOf(), "Rings/Dot.frag", 3);
			return new ProjectStore.Done(null);
		});
		taken("Rings/Dot.frag", "Rings/Dot copy.frag", false);
		assertEquals(3, drawn("Rings/Dot copy.frag"), 1e-6);
	}

	// From the list and from the open one: what the running file chose is
	// its text, what another chose is kept beside the copy.
	private void aCopyOfACommunityShaderHasTheValuesOfEveryShaderInIt()
			throws Exception {
		byte[] bytes = new Zips().add("main.frag", SHADER)
				.add("other.frag", SHADER).end();
		String sum = ProjectFiles.revision(bytes).substring(7);
		projects.shelf().putShader(sum, bytes);
		String key = sum + "/main.frag";
		String session = projects.sessions().open(new ProjectSessions.Locator(
				ProjectSessions.Kind.COMMUNITY, key));
		var zip = ZipProjectFiles.of(bytes);
		var store = projects.getClass().getDeclaredMethod("store",
				String.class);
		store.setAccessible(true);
		var pictures = (PictureStore) store.invoke(projects, session);
		choose(zip, pictures, "main.frag", 0.75);
		choose(zip, pictures, "other.frag", 0.5);

		ProjectPath listed = copy(new Projects.Whole(key, zip,
				ProjectPath.of("main.frag"), "Listed", ""));

		Projects.Opened[] opened = {null};
		projects.open(session, got -> opened[0] = got);
		until("the session", () -> opened[0] != null);
		Library.Copied[] made = {null};
		projects.saveWhole(opened[0].project().moment(),
				ProjectPath.of("main.frag"), ProjectPath.of("main.frag"), "",
				"Shown", new Projects.Looks(1f, 0), UniformTable.builtins(),
				copied -> made[0] = copied);
		until("the second copy", () -> made[0] != null);
		assertNull(made[0].problem());

		for (ProjectPath runs : new ProjectPath[]{listed, made[0].runs()}) {
			assertEquals(SHADER.replace("0.25", "0.75"),
					read(runs.toString()));
			assertEquals(0.5, drawn(runs.getFolder() + "/other.frag"), 1e-6);
		}
	}

	// What the first control of shader shows.
	private double drawn(String shader) {
		double[] drawn = {0};
		change(new ProjectStore.Change[1], store -> {
			ProjectPath path = ProjectPath.of(shader);
			List<Control> controls = controls(store, path);
			Control.Value chosen = ChosenValues.take((PictureStore) storeOf(), path,
					controls, true, Set.of()).get(controls.get(0).key());
			drawn[0] = chosen != null ? chosen.number()
					: controls.get(0).safe(null).number();
			return new ProjectStore.Done(null);
		});
		return drawn[0];
	}

	private static void write(ProjectStore store, String path, String text) {
		store.write(ProjectPath.of(path),
				text.getBytes(StandardCharsets.UTF_8), null);
	}

	private static List<Control> controls(ProjectStore store,
			ProjectPath shader) {
		return PassGraph.discover(new CapturedFiles(store,
				ProjectLimits.DEFAULT), shader, ProjectLimits.DEFAULT,
				UniformTable.builtins()).controls;
	}

	private static void choose(ProjectStore store, PictureStore pictures,
			String shader, double value) {
		List<Control> controls = controls(store, ProjectPath.of(shader));
		ChosenValues.keep(pictures, ProjectPath.of(shader), controls,
				Map.of(controls.get(0).key(), Control.Value.of(value)));
	}

	// Every copy of a shader goes on with what the state that runs keeps.
	private void theCopyHasTheStateOfWhatItIsACopyOf() throws Exception {
		String library = projects.libraryKey();

		write("Pond.frag");
		keep(library, "Pond.frag", "Pond.frag");
		taken("Pond.frag", "Pond copy.frag", false);
		has("Pond copy.frag", "Pond copy.frag");

		write("Sea/main.frag");
		write("Sea/sand.frag");
		keep(library, "Sea/main.frag", "Sea/sand.frag");
		taken("Sea", "Sea copy", true);
		has("Sea copy/main.frag", "Sea copy/sand.frag");

		// One of a list, not open: an example, and a fetched one.
		write("Ink/main.frag");
		keep(library, "Ink/main.frag", "Ink/main.frag");
		ProjectPath made = copy(new Projects.Whole(library, null,
				ProjectPath.of("Ink/main.frag"), "Rain", null));
		has(made.toString(), made.toString());

		var zip = ZipProjectFiles.of(new Zips().add("main.frag", SHADER)
				.end());
		var fetched = new Projects.Whole("sum/a/pond", zip,
				ProjectPath.of("main.frag"), "Fetched", "");
		String session = projects.sessions().open(new ProjectSessions.Locator(
				ProjectSessions.Kind.COMMUNITY, fetched.key()));
		keep(session, "main.frag", "main.frag");
		made = copy(fetched);
		has(made.toString(), made.toString());
	}

	// The files are copied by then: it is told as the state's, and the other
	// shaders of the folder have theirs.
	private void aStateThatCannotBeCopiedStopsNoOther() throws Exception {
		String library = projects.libraryKey();
		String[] shaders = {"a", "b"};
		for (String name : shaders) {
			write("Lake/" + name + ".frag");
			keep(library, "Lake/" + name + ".frag", "Lake/" + name + ".frag");
		}
		for (int i = 0; i < 2; ++i) {
			KeptStore kept = projects.kept(library);
			File now = new File(place(kept, "Lake/" + shaders[i] + ".frag"),
					"now");
			// Which state runs cannot be read.
			Files.write(now.toPath(), "?".getBytes());
			Projects.Beside[] told = {null};
			String to = "Lake copy " + i;
			projects.copyBeside(project.moment(), library,
					ProjectPath.of("Lake"), ProjectPath.of(to), true,
					UniformTable.builtins(), beside -> told[0] = beside);
			until("what is told", () -> told[0] != null);
			assertNull(told[0].problem());
			assertEquals(Said.of(Said.Kind.STATE_NOT_KEPT),
					told[0].unkept());
			has(to + "/" + shaders[1 - i] + ".frag",
					to + "/" + shaders[1 - i] + ".frag");
			assertTrue(now.delete());
		}
	}

	private static File place(KeptStore kept, String shader) {
		ShaderPlaces places = ReflectionHelpers.getField(kept, "places");
		return places.stored(ProjectPath.of(shader));
	}

	private void write(String path) {
		boolean[] done = {false};
		projects.change(projects.libraryKey(), store -> {
			store.write(ProjectPath.of(path),
					SHADER.getBytes(StandardCharsets.UTF_8), null);
			return new ProjectStore.Done(null);
		}, change -> done[0] = true);
		until("the file", () -> done[0]);
	}

	private void keep(String id, String shader, String pass)
			throws IOException {
		KeptStore kept = projects.kept(id);
		var values = new LinkedHashMap<String, KeptStore.Value>();
		values.put(pass + "\nc 4x2 RGBA8", KeptStore.Value.of(new byte[32]));
		kept.write(kept.open(ProjectPath.of(shader)), values,
				value -> new byte[32]);
	}

	private void has(String shader, String pass) throws IOException {
		KeptStore kept = projects.kept(projects.libraryKey());
		assertEquals(Set.of(pass + "\nc 4x2 RGBA8"),
				kept.read(kept.open(ProjectPath.of(shader))).values()
						.keySet());
	}

	private void taken(String from, String to, boolean folder) {
		Projects.Beside[] told = {null};
		projects.copyBeside(project.moment(), projects.libraryKey(),
				ProjectPath.of(from), ProjectPath.of(to), folder,
				UniformTable.builtins(), beside -> told[0] = beside);
		until("what is told", () -> told[0] != null);
		assertNull(told[0].problem());
		assertNull(told[0].unkept());
	}

	private ProjectPath copy(Projects.Whole whole) {
		Library.Created[] made = {null};
		projects.copy(whole, UniformTable.builtins(),
				created -> made[0] = created);
		until("the copy", () -> made[0] != null);
		assertNull(made[0].problem());
		return made[0].path();
	}

}
