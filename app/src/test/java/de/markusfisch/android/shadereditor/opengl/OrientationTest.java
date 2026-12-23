package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Orientation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// What the engine tells a host of how what draws wants the screen held.
public class OrientationTest {
	private static final String BROKEN =
			"#include \"gone.glsl\"\nvoid main() {}\n";
	private final List<Orientation> told = new ArrayList<>();
	private ShaderEngine engine;
	private final Object picture = new Object();

	@Before
	public void engine() {
		engine = new ShaderEngine(UniformSourcesTest.HOST, new FakeGlDevice());
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onOrientation(@Nullable Orientation orientation) {
				told.add(orientation);
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
	}

	@Test
	public void theRunningFileSaysItWithTheBuildThatDraws() {
		run(shader("portrait"), picture);
		run(shader("landscape"), picture);
		run(shader(null), picture);
		assertTold(Orientation.PORTRAIT, Orientation.LANDSCAPE, null);
	}

	@Test
	public void anotherPassSaysNothing() {
		run(picture, "main.frag",
				"#pragma se input \"pass.frag\"\n" +
						"uniform sampler2D pass;\n" + shader(null),
				"pass.frag", shader("portrait"));
		assertTold((Orientation) null);
	}

	@Test
	public void aBuildThatFailsLeavesWhatDrawsAsItWas() {
		run(shader("portrait"), picture);
		run(BROKEN, picture);
		assertTold(Orientation.PORTRAIT);
	}

	@Test
	public void nothingIsHeldOnceNothingDraws() {
		run(shader("portrait"), picture);
		run(BROKEN, new Object());
		assertTold(Orientation.PORTRAIT, null);
	}

	// A turn takes the context away: the wish stays until the new build.
	@Test
	public void aLostContextSaysNothing() {
		run(shader("portrait"), picture);
		engine.onContextLost();
		assertTold(Orientation.PORTRAIT);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(4, 8);
		engine.drawFrame();
		assertTold(Orientation.PORTRAIT, Orientation.PORTRAIT);
	}

	private static String shader(@Nullable String orientation) {
		return (orientation == null ? ""
				: "#pragma se target orientation=" + orientation + "\n") +
				"void main() { gl_FragColor = vec4(1.0); }\n";
	}

	private void run(String main, Object of) {
		run(of, "main.frag", main);
	}

	private void run(Object of, String... files) {
		engine.setPlan(TestProjects.prepare(files), 1f, of, null);
		for (int i = 0; i < 3; ++i) {
			engine.drawFrame();
		}
	}

	private void assertTold(Orientation... expected) {
		assertEquals(Arrays.asList(expected), told);
	}
}
