package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.lifecycle.LifecycleOwner;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.hardware.FakeSensors;
import de.markusfisch.android.shadereditor.hardware.SensorRegistry;

// screen, screenTurn and wallpaper: what the whole picture is shown on.
public class ScreenUniformsTest {
	// A wallpaper on a screen that can be turned.
	private static final class Host extends FakeSensors implements EngineHost {
		final List<ScreenTurn> watching = new ArrayList<>();
		int turn = Surface.ROTATION_90;

		@NonNull
		@Override
		public Runnable watchScreenTurn(@NonNull ScreenTurn onTurn) {
			watching.add(onTurn);
			onTurn.onTurn(Surface.ROTATION_0);
			return () -> watching.remove(onTurn);
		}

		@NonNull
		@Override
		public SensorRegistry sensors() {
			return this;
		}

		@Override
		public int screenTurn() {
			return turn;
		}

		@Override
		public boolean isWallpaper() {
			return true;
		}

		@NonNull
		@Override
		public Context context() {
			throw new UnsupportedOperationException();
		}

		@Override
		public boolean onPermissionNeeded(@NonNull String permission,
				@NonNull Runnable granted, @NonNull Runnable denied) {
			return false;
		}

		@Override
		public boolean onNotificationAccessNeeded() {
			return false;
		}

		@Override
		public LifecycleOwner cameraOwner() {
			return null;
		}
	}

	@Test
	public void aSmallerPassReadsTheWholePictureAndItsScreen() {
		var host = new Host();
		var engine = new FakeEngine(new FakeGlDevice(), prepare(
				"main.frag", lines("#pragma se input \"small.frag\"",
						"uniform sampler2D small;",
						"void main() { gl_FragColor = texture2D(small, vec2(0.0)); }"),
				"small.frag", lines("#pragma se pass size=2x2",
						"uniform vec2 resolution;",
						"uniform vec2 pictureResolution;",
						"uniform int screenTurn;",
						"uniform int wallpaperMode;",
						"void main() { gl_FragColor = vec4(pictureResolution / resolution, " +
								"float(screenTurn), float(wallpaperMode)); }")),
				TargetFormats.of(3, ""), List.of(), host);
		engine.frame.width = engine.frame.screenWidth = 8;
		engine.frame.height = engine.frame.screenHeight = 4;
		engine.runtime.createTargets(8, 4, null, new ArrayList<>());

		engine.draw(0);
		var uniforms = engine.draws("small.frag").get(0).uniforms();
		assertArrayEquals(new float[]{2, 2}, uniforms.get("resolution"), 0f);
		assertArrayEquals(new float[]{8, 4}, uniforms.get("pictureResolution"), 0f);
		assertEquals(1f, uniforms.get("screenTurn")[0], 0f);
		assertEquals(1f, uniforms.get("wallpaperMode")[0], 0f);
	}

	// No target has another size then, and the file draws the same as ever but
	// for this number.
	@Test
	public void aStandingFileOfAFixedSizeReadsANewScreen() {
		var engine = new FakeEngine(prepare(
				"main.frag", lines("#pragma se pass size=4x4",
						"#pragma se input \"small.frag\"",
						"uniform sampler2D small;",
						"void main() { gl_FragColor = texture2D(small, vec2(0.0)); }"),
				"small.frag", lines("#pragma se pass size=2x2",
						"uniform vec2 pictureResolution;",
						"void main() { gl_FragColor = vec4(pictureResolution, 0.0, 1.0); }")),
				3);
		engine.resize(8, 4);
		engine.frame.screenWidth = 8;
		engine.draw(0);
		engine.draw(1);
		assertEquals(1, engine.draws("small.frag").size());

		assertEquals(ShaderSwap.Allocation.KEPT, engine.resize(16, 4));
		engine.frame.screenWidth = 16;
		engine.draw(2);
		engine.draw(3);
		var draws = engine.draws("small.frag");
		assertEquals(2, draws.size());
		assertEquals(16f, draws.get(1).uniforms().get("pictureResolution")[0], 0f);
	}

	// Half a turn changes no size, so only the source can ask for a frame.
	@Test
	public void halfATurnAsksForAFrame() {
		var host = new Host();
		var sources = new UniformSources(host);
		var asked = new int[1];
		sources.setOnChange(change -> ++asked[0]);
		var screen = sources.start(SystemSources.Screen.KEY);
		assertEquals(Surface.ROTATION_90, screen.turn);

		host.turn = Surface.ROTATION_270;
		host.watching.get(0).onTurn(Surface.ROTATION_270);
		assertEquals(Surface.ROTATION_270, screen.turn);
		assertEquals(1, asked[0]);

		// Another thing about the display changed.
		host.watching.get(0).onTurn(Surface.ROTATION_270);
		assertEquals(1, asked[0]);
	}
}
