package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.View;
import android.widget.TextView;

import com.google.android.material.snackbar.Snackbar;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;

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
	}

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
		world.write("Pond/main.frag", "#include \"part.glsl\"\n" +
				"void main() { gl_FragColor = vec4(part()); }\n");
		world.write("Pond/part.glsl", "float part() { return 1.0; }\n");
		wallpaper();
		ProjectFileManager files = StateWorld.field(world.library(), "files");
		files.open(world.file().getProject().id(),
				ProjectPath.of("Pond/part.glsl"), false);
		world.until(() -> "Pond/part.glsl".equals(world.shown()));
		world.work();
		type("Pond/part.glsl", "// x\n");
		drawn();
		assertEquals(said(), message());
	}

	@Test
	public void theSheetsButtonSaysIt() {
		wallpaper();
		// As the sheet asks when it opens.
		ShaderSheet sheet = StateWorld.field(StateWorld.field(
				world.activity(), "frame"), "sheet");
		sheet.content().refresh();
		TextView button = world.activity().findViewById(R.id.sheet_wallpaper);
		assertEquals(world.activity().getString(R.string.update_wallpaper),
				button.getText().toString());
		assertEquals(View.GONE, world.activity()
				.findViewById(R.id.sheet_wallpaper_of).getVisibility());
	}

	private void wallpaper() {
		world.start("Pond/main.frag");
		world.library().updateWallpaper();
		world.until(() -> world.library().isWallpaper());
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

	// A frame of what runs, and what it asks of the files.
	private void drawn() {
		world.library().onFrame();
		ExecutorService reading = StateWorld.field(StateWorld.field(
				world.library(), "looks"), "reading");
		try {
			reading.submit(() -> {
			}).get();
		} catch (InterruptedException | ExecutionException e) {
			throw new AssertionError(e);
		}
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
