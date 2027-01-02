package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.content.Context;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.tuning.Adjusting;
import de.markusfisch.android.shadereditor.widget.Message;

// What is typed saves itself: the home screen keeps the old picture, and
// the screen says so once.
@RunWith(RobolectricTestRunner.class)
@Config(shadows = WallpaperBehindTest.Shown.class)
public class WallpaperBehindTest {
	@Implements(ShaderWallpaperService.class)
	public static class Shown {
		static boolean ours = true;

		@Implementation
		protected static boolean isActive(Context context) {
			return ours;
		}

		@Implementation
		protected static boolean isAtHome(Context context) {
			return ours;
		}
	}

	private static final String CONTROL = "#pragma se control min=0 max=1\n" +
			"const float SIZE = 0.5;\n" +
			"void main() { gl_FragColor = vec4(SIZE); }\n";

	@Rule
	public final StateWorld world = new StateWorld();

	@After
	public void end() {
		Shown.ours = true;
	}

	@Test
	public void saidOnceWithTheWayToRenewIt() {
		wallpaper();
		type("Pond/main.frag", "// x\n");
		drawn();
		assertEquals(said(), message());
		assertEquals(world.activity().getString(R.string.update_wallpaper),
				action());
		((Snackbar) bar()).dismiss();
		world.work();
		type("Pond/main.frag", "// y\n");
		drawn();
		assertEquals("", message());
	}

	@Test
	public void notWhereAnotherAppsWallpaperIsShown() {
		wallpaper();
		Shown.ours = false;
		type("Pond/main.frag", "// x\n");
		drawn();
		assertEquals("", message());
	}

	@Test
	public void notWhereTheTextIsAsItWas() {
		wallpaper();
		var document = document("Pond/main.frag");
		document.replace(0, 0, Text.of("// x\n"));
		document.replace(0, 5, Text.of(""));
		run();
		drawn();
		assertEquals("", message());
	}

	@Test
	public void alsoForAFileItReads() throws IOException {
		two();
		wallpaper();
		show("Pond/part.glsl");
		type("Pond/part.glsl", "// x\n");
		drawn();
		assertEquals(said(), message());
	}

	@Test
	public void notRightAfterItWasSetWithAChosenNumber() throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		type("Pond/main.frag", "// x\n");
		drawn();
		choose(0.25);
		set();
		drawn();
		assertEquals("", message());
	}

	// The wallpaper has the number in its text, the editor does not.
	@Test
	public void aChosenNumberInTheWallpaperIsNoDifference()
			throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		choose(0.25);
		set();
		var document = document("Pond/main.frag");
		document.replace(0, 0, Text.of("// x\n"));
		document.replace(0, 5, Text.of(""));
		run();
		drawn();
		assertEquals("", message());
	}

	// Turned in the panel over the wallpaper, which the app knows nothing of.
	@Test
	public void aNumberTurnedOverTheWallpaperIsNoDifference()
			throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		choose(0.25);
		set();
		turn(0.75);
		turn(0.5);
		var document = document("Pond/main.frag");
		document.replace(0, 0, Text.of("// x\n"));
		document.replace(0, 5, Text.of(""));
		run();
		drawn();
		assertEquals("", message());
		type("Pond/main.frag", "// y\n");
		drawn();
		assertEquals(said(), message());
	}

	@Test
	public void notForANumberChosenSinceWithNothingTyped()
			throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		type("Pond/main.frag", "// x\n");
		set();
		choose(0.75);
		// A new build, with no key typed since.
		run();
		drawn();
		assertEquals("", message());
	}

	@Test
	public void saidOnceTheFingerIsOffASliderOfAdjust() throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		set();
		Adjusting adjusting = adjust();
		adjusting.move(adjusting.controls().get(0), new double[]{0.25});
		world.work();
		assertEquals("", message());
		adjusting.rest();
		world.work();
		assertEquals(said(), message());
		bar().dismiss();
		world.work();
		adjusting.choose(adjusting.controls().get(0), new double[]{0.75});
		world.work();
		assertEquals("once for each opening", "", message());
	}

	@Test
	public void adjustDoesNotTakeThePlaceOfAnUndo() throws IOException {
		world.write("Pond/main.frag", CONTROL);
		world.start("Pond/main.frag");
		set();
		Adjusting adjusting = adjust();
		Message.hold(Message.make(world.activity(), "Deleted",
				Snackbar.LENGTH_LONG).setAction("Undo", v -> {
		}));
		world.work();
		adjusting.choose(adjusting.controls().get(0), new double[]{0.25});
		world.work();
		assertEquals("Deleted", message());
	}

	private Adjusting adjust() {
		world.until(() -> {
			ReflectionHelpers.callInstanceMethod(world.library(), "openAdjust");
			Adjusting adjusting = ReflectionHelpers.getField(world.library(),
					"adjusting");
			return adjusting.isOpen();
		});
		world.work();
		return ReflectionHelpers.getField(world.library(), "adjusting");
	}

	@Test
	public void anUndoOfferStaysAlsoWhenTouched() {
		wallpaper();
		Snackbar undo = Message.make(world.activity(), "Deleted",
				Snackbar.LENGTH_LONG).setAction("Undo", v -> {
		});
		Message.hold(undo);
		world.activity().onUserInteraction();
		type("Pond/main.frag", "// x\n");
		drawn();
		assertEquals("Deleted", message());
	}

	@Test
	public void onceForTheTabsOfOneShader() throws IOException {
		two();
		wallpaper();
		type("Pond/main.frag", "// x\n");
		drawn();
		assertEquals(said(), message());
		bar().dismiss();
		world.work();
		show("Pond/part.glsl");
		type("Pond/part.glsl", "// y\n");
		drawn();
		assertEquals("", message());
	}

	@Test
	public void saidWhenRunFromAnotherTabThanTheTypedOne()
			throws IOException {
		two();
		wallpaper();
		show("Pond/part.glsl");
		document("Pond/part.glsl").replace(0, 0, Text.of("// x\n"));
		show("Pond/main.frag");
		run();
		drawn();
		assertEquals(said(), message());
	}

	@Test
	public void theSheetsButtonSaysIt() {
		// Without it there is no button, and no line under it.
		Shadows.shadowOf(RuntimeEnvironment.getApplication()
				.getPackageManager()).setSystemFeature(
				PackageManager.FEATURE_LIVE_WALLPAPER, true);
		wallpaper();
		TextView button = world.activity().findViewById(R.id.sheet_wallpaper);
		assertEquals(world.activity().getString(R.string.update_wallpaper),
				button.getText().toString());
		assertEquals(View.GONE, world.activity()
				.findViewById(R.id.sheet_wallpaper_of).getVisibility());
	}

	// Set where another wallpaper is shown: Android's preview comes over
	// the app, and ours is the wallpaper when one is back.
	@Test
	public void theButtonSaysItBackFromAndroidsPreview() {
		Shown.ours = false;
		wallpaper();
		TextView button = world.activity().findViewById(R.id.sheet_wallpaper);
		assertEquals(world.activity().getString(R.string.wallpaper),
				button.getText().toString());
		world.leave();
		Shown.ours = true;
		world.comeBack();
		world.work();
		assertEquals(world.activity().getString(R.string.update_wallpaper),
				button.getText().toString());
	}

	private void two() throws IOException {
		world.write("Pond/main.frag", "#include \"part.glsl\"\n" +
				"void main() { gl_FragColor = vec4(part()); }\n");
		world.write("Pond/part.glsl", "float part() { return 1.0; }\n");
	}

	private void show(String path) {
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.open(world.file().getProject().id(), ProjectPath.of(path),
				false);
		world.until(() -> path.equals(world.shown()));
		world.work();
	}

	// The control of CONTROL is set to value, as Adjust keeps it.
	private void choose(double value) {
		Projects projects = StateWorld.field(StateWorld.field(
				world.library(), "looks"), "projects");
		List<Control> controls = new java.util.ArrayList<>();
		world.file().getProject().prepare(UniformTable.builtins(),
				build -> controls.addAll(
						build.preparation().plan().controls()));
		world.until(() -> !controls.isEmpty());
		boolean[] done = {false};
		projects.setChosen(world.file().getProject().id(),
				ProjectPath.of("Pond/main.frag"), controls,
				Map.of(controls.get(0).key(), new double[]{value}),
				problem -> done[0] = true);
		world.until(() -> done[0]);
	}

	private void turn(double value) {
		Projects projects = StateWorld.field(StateWorld.field(
				world.library(), "looks"), "projects");
		boolean[] done = {false};
		projects.turnWallpaper(projects.wallpaper(),
				projects.wallpaper().current(), Map.of(
				new Control.Key(ProjectPath.of("Pond/main.frag"), "SIZE"),
				new double[]{value}), UniformTable.builtins(), problem -> {
			assertNull(problem);
			done[0] = true;
		});
		world.until(() -> done[0]);
	}

	private void wallpaper() {
		world.start("Pond/main.frag");
		set();
	}

	private void set() {
		Projects projects = StateWorld.field(StateWorld.field(
				world.library(), "looks"), "projects");
		var before = projects.wallpaper().current();
		world.library().updateWallpaper();
		// The copy is another: whether Android shows it is not asked here.
		world.until(() -> {
			var now = projects.wallpaper().current();
			return now != null && (before == null ||
					!now.folder().equals(before.folder()));
		});
		world.work();
		if (bar() != null) {
			bar().dismiss();
		}
		world.work();
	}

	private de.markusfisch.android.shadereditor.editor.Document document(
			String path) {
		return world.file().getProject().document(ProjectPath.of(path));
	}

	private void type(String path, String text) {
		document(path).replace(0, 0, Text.of(text));
		run();
	}

	private void run() {
		world.library().run();
		world.work();
	}

	// A frame of what runs, and what it asks of the files, on the queue
	// that work() waits for.
	private void drawn() {
		world.library().onFrame();
		world.work();
	}

	private String said() {
		return world.activity().getString(R.string.wallpaper_unchanged);
	}

	private Snackbar bar() {
		return (Snackbar) world.activity().getWindow().getDecorView()
				.getTag(R.id.message_kept);
	}

	private String message() {
		return text(com.google.android.material.R.id.snackbar_text);
	}

	private String action() {
		return text(com.google.android.material.R.id.snackbar_action);
	}

	private String text(int id) {
		Snackbar bar = bar();
		return bar == null || !bar.isShownOrQueued() ? "" : ((TextView)
				ReflectionHelpers.<View>callInstanceMethod(bar, "getView")
						.findViewById(id)).getText().toString();
	}
}
