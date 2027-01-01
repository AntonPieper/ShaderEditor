package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Application;
import android.os.Looper;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.LinkedHashMap;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.opengl.UniformTable;

// A shader of Community that was painted in, set as the wallpaper from the
// list, has its state.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class WallpaperOfFetchedTest {
	private static final ProjectPath MAIN = ProjectPath.of("main.frag");
	private static final String NAME = "main.frag\nc 4x2 RGBA8";

	@Test
	public void theWallpaperOfAFetchedShaderHasItsState() throws Exception {
		var projects = new Projects(RuntimeEnvironment.getApplication());
		var opened = ZipProjectFiles.of(new Zips().add("main.frag",
				"#pragma se pass size=4x2\n#pragma se output keep=yes\n" +
				"precision mediump float;\n" +
				"#pragma se input self frame=previous\n" +
				"uniform sampler2D self;\nvoid main() {\n" +
				"gl_FragColor = texture2D(self, vec2(0.0));\n}\n").end());
		var whole = new Projects.Whole("sum/a/pond", opened, MAIN, "Pond",
				"");
		String id = projects.sessions().open(new ProjectSessions.Locator(
				ProjectSessions.Kind.COMMUNITY, whole.key()));
		var kept = projects.kept(id);
		var values = new LinkedHashMap<String, KeptStore.Value>();
		values.put(NAME, KeptStore.Value.of(new byte[32]));
		kept.write(kept.open(MAIN), values, value -> new byte[32]);
		boolean[] done = {false};
		projects.setWallpaper(Copies.On.BOTH,
				whole, 1f, 0, UniformTable.builtins(),
				problem -> {
					assertNull(problem);
					done[0] = true;
				});
		// Answered on the main thread, from the queue.
		long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
		while (!done[0] && System.nanoTime() < end) {
			Shadows.shadowOf(Looper.getMainLooper()).idle();
			Thread.onSpinWait();
		}
		var snapshot = projects.wallpaper().current();
		assertNotNull(snapshot);
		var copy = snapshot.kept();
		assertEquals(1, copy.read(copy.open(MAIN)).values().size());
	}
}
