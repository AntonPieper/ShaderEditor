package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.activity.managers.ProjectHolds;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;

// What a file with an error shows: its own last picture, or nothing. The
// project, the engine and what is held are the real ones; the calls between
// them are those of ProjectFileManager and LibraryScreen, in their order.
public class LastPictureTest {
	private static final String BROKEN =
			"#include \"gone.glsl\"\nvoid main() {}\n";

	@Rule
	public final TemporaryFolder temp = new TemporaryFolder();
	private ProjectHolds.Shared shared = new ProjectHolds.Shared(null,
			1 << 20);
	private ProjectHolds holds;
	private ShaderEngine engine;
	private ProjectOnDisk disk;
	private OpenProject project;
	private ProjectHolds.Picture picture;
	private boolean lastPicture;

	@Test
	public void aFileOpenedAgainWithItsErrorShowsItsPicture()
			throws IOException {
		start("a.frag", good("a"), "b.frag", good("b"));
		open("a.frag");
		open("b.frag");
		write("a.frag", BROKEN);
		open("a.frag");
		assertShows("a", "a.frag");
		assertTrue(lastPicture);
	}

	// Leaving a file closes its project, and a turn makes the screen and
	// the engine again.
	@Test
	public void thePictureOutlivesItsProjectAndItsScreen()
			throws IOException {
		start("a.frag", good("a"));
		open("a.frag");
		leave();
		holds.release(project);
		assertNull(project.document(path("a.frag")));
		holds.end();
		project = disk.restart();
		screen();
		write("a.frag", BROKEN);
		open("a.frag");
		assertShows("a", "a.frag");
	}

	// a drew and is b now; the broken c becomes a.
	@Test
	public void aRenameTakesThePictureAlong() throws IOException {
		start("a.frag", good("a"), "c.frag", BROKEN, "d.frag", good("d"));
		open("a.frag");
		open("d.frag");
		rename("a.frag", "b.frag");
		rename("c.frag", "a.frag");
		open("a.frag");
		assertShowsNothing("a.frag");
		write("b.frag", BROKEN);
		open("b.frag");
		assertShows("a", "b.frag");
	}

	// Nor may it be missed when the project closes right after.
	@Test
	public void aMoveOfTheFolderTakesThePictureAlong() throws IOException {
		start("in/a.frag", good("a"), "d.frag", good("d"));
		open("in/a.frag");
		open("d.frag");
		rename("in", "to");
		leave();
		holds.release(project);
		project = disk.restart();
		holds.hold(project);
		write("to/a.frag", BROKEN);
		open("to/a.frag");
		assertShows("a", "to/a.frag");
	}

	@Test
	public void aFileRenamedWhileItShowsItsLastPictureKeepsIt()
			throws IOException {
		start("a.frag", good("a"));
		open("a.frag");
		write("a.frag", BROKEN);
		open("a.frag");
		rename("a.frag", "b.frag");
		open("b.frag");
		assertShows("a", "b.frag");
	}

	@Test
	public void aNewFileDoesNotShowTheDeletedOneOfItsName()
			throws IOException {
		start("a.frag", good("a"), "d.frag", good("d"));
		open("a.frag");
		delete("a.frag");
		// It was still shown.
		leave();
		open("d.frag");
		write("a.frag", BROKEN);
		open("a.frag");
		assertShowsNothing("a.frag");
	}

	// The project remembers only the last moves.
	@Test
	public void afterMoreMovesThanAreRememberedNoPictureIsGuessed()
			throws IOException {
		start("a.frag", good("a"), "c.frag", BROKEN, "d.frag", good("d"));
		open("a.frag");
		open("d.frag");
		rename("a.frag", "b.frag");
		rename("c.frag", "a.frag");
		for (int i = 0; i < 20; ++i) {
			rename("d.frag", "e.frag");
			rename("e.frag", "d.frag");
		}
		open("a.frag");
		assertShowsNothing("a.frag");
	}

	// What a needs to run is known only once b was asked for.
	@Test
	public void aPlanThatComesLateDoesNotLoseThePicture()
			throws IOException {
		start("a.frag", good("a"), "b.frag", good("b"), "d.frag", good("d"));
		open("a.frag");
		open("d.frag");
		write("a.frag", BROKEN);
		Preparation a = run("a.frag");
		var pictureOfA = picture;
		Preparation b = run("b.frag");
		setPlan(a, pictureOfA);
		setPlan(b, picture);
		frames();
		open("a.frag");
		assertShows("a", "a.frag");
	}

	// Back to a, whether it is left first, as when another file is shown, or
	// not, as by Run this file.
	@Test
	public void theBoundNeverTakesThePictureThatRunsNext()
			throws IOException {
		shared = new ProjectHolds.Shared(null, 1);
		start("a.frag", good("a"), "b.frag", good("b"));
		open("a.frag");
		open("b.frag");
		write("a.frag", BROKEN);
		open("a.frag");
		assertShows("a", "a.frag");
		write("b.frag", BROKEN);
		leave();
		open("b.frag");
		assertShows("b", "b.frag");
		leave();
		open("a.frag");
		assertShows("a", "a.frag");
	}

	// b alone is above the bound, a far below.
	@Test
	public void aSmallPictureOutlivesOneAboveTheBound() throws IOException {
		String large = "// " + "b".repeat(5000) + "\n" + good("b");
		shared = new ProjectHolds.Shared(null, 2000);
		start("a.frag", good("a"), "b.frag", large);
		open("a.frag");
		leave();
		open("b.frag");
		write("a.frag", BROKEN);
		leave();
		open("a.frag");
		assertShows("a", "a.frag");
	}

	// Each drew more than all may take together.
	@Test
	public void thePicturesAreBoundedByTheirBytesButForTheLast()
			throws IOException {
		shared = new ProjectHolds.Shared(null, 1);
		start("a.frag", good("a"), "b.frag", good("b"), "d.frag", good("d"));
		open("a.frag");
		open("b.frag");
		assertNotNull(of("a.frag").drawn());
		open("d.frag");
		assertNull(of("a.frag").drawn());
		assertNotNull(of("b.frag").drawn());
	}

	// Each line of a shader is a string of its own, however short.
	@Test
	public void thePicturesCountTheLinesOfTheirShaders() throws IOException {
		String lines = "\n".repeat(100);
		shared = new ProjectHolds.Shared(null, 3000);
		start("a.frag", lines + good("a"), "b.frag", lines + good("b"),
				"d.frag", good("d"));
		open("a.frag");
		open("b.frag");
		open("d.frag");
		assertNull(of("a.frag").drawn());
		assertNotNull(of("b.frag").drawn());
	}

	// The sound's lines are held like the picture's.
	@Test
	public void thePicturesCountTheLinesOfTheirSounds() throws IOException {
		shared = new ProjectHolds.Shared(null, 3000);
		String sounding = "#pragma se sound \"song.frag\"\n";
		start("a.frag", sounding + good("a"), "b.frag", sounding + good("b"),
				"d.frag", good("d"), "song.frag",
				"\n".repeat(100) + good("s"));
		open("a.frag");
		open("b.frag");
		open("d.frag");
		assertNull(of("a.frag").drawn());
		assertNotNull(of("b.frag").drawn());
	}

	private void start(String... files) throws IOException {
		disk = new ProjectOnDisk(temp.getRoot(), files);
		project = disk.project;
		screen();
	}

	private void screen() {
		holds = new ProjectHolds(shared);
		holds.hold(project);
		engine = new ShaderEngine(UniformSourcesTest.HOST,
				new FakeGlDevice());
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onLastPicture(boolean shown) {
				lastPicture = shown;
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	private void open(String name) {
		setPlan(run(name), picture);
		frames();
	}

	private Preparation run(String name) {
		project.runThisFile(path(name));
		setPicture(of(name));
		holds.trim(picture);
		Preparation[] prepared = {null};
		project.prepare(BuiltinNames.ALL,
				build -> prepared[0] = build.preparation());
		disk.settle();
		assertNotNull(prepared[0]);
		return prepared[0];
	}

	private void leave() {
		setPicture(null);
	}

	private void setPicture(ProjectHolds.Picture next) {
		var drawn = picture != null && picture != next
				? engine.drawn(picture) : null;
		if (drawn != null) {
			holds.keepDrawn(picture, drawn);
		}
		picture = next;
	}

	private void setPlan(Preparation preparation, ProjectHolds.Picture of) {
		engine.setPlan(preparation, 1f, of, of.drawn());
	}

	private void frames() {
		for (int i = 0; i < 3; ++i) {
			engine.drawFrame();
		}
	}

	private ProjectHolds.Picture of(String name) {
		return holds.picture(project, path(name));
	}

	private void write(String name, String text) throws IOException {
		Files.write(temp.getRoot().toPath().resolve("project").resolve(name),
				text.getBytes(StandardCharsets.UTF_8));
		project.refresh(reread -> {
		});
		disk.settle();
	}

	private void rename(String from, String to) {
		OpenProject.Moved[] said = {null};
		project.rename(path(from), path(to), moved -> said[0] = moved);
		disk.settle();
		assertEquals(OpenProject.Renamed.class, said[0].getClass());
	}

	private void delete(String name) {
		OpenProject.Moved[] said = {null};
		project.delete(path(name), Map.of(), true, moved -> said[0] = moved);
		disk.settle();
		assertEquals(OpenProject.Deleted.class, said[0].getClass());
	}

	// Each of another length, by which assertShows tells them apart.
	private static String good(String name) {
		return "// " + "a".repeat(name.charAt(0)) +
				"\nvoid main() { gl_FragColor = vec4(1.0); }\n";
	}

	// name draws what a file with the text good(text) drew.
	private void assertShows(String text, String name) {
		var drawn = engine.drawn(of(name));
		assertNotNull(drawn);
		// It has two lines.
		assertEquals(3L * good(text).length() + 2 * 64, drawn.bytes());
		assertFalse(engine.passes().rows().isEmpty());
	}

	private void assertShowsNothing(String name) {
		assertNull(engine.drawn(of(name)));
		assertTrue(engine.passes().rows().isEmpty());
	}
}
