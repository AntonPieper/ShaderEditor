package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// Home and back where the context stays, as it mostly does.
public class ContextStaysTest extends StateFixture {
	private static final String CLOCK =
			"void main() { gl_FragColor = vec4(time, frame, 0, 1); }";

	private void hide() {
		engine.keepState();
		engine.onHidden();
		// The surface goes after the view paused: nothing is current then.
		engine.keepState();
		engine.answerThumbnails();
		now += 60 * SECOND;
	}

	private void back() {
		engine.onSurfaceChanged(8, 4);
		frame();
	}

	private void showClock(int frames) {
		show(prepare("main.frag", lines("uniform float time;",
				"uniform int frame;", CLOCK)), frames);
	}

	@Test
	public void theFirstFrameIsTheNextOneAndNothingIsCompiled() {
		show(sim(""), 3);
		int programs = device.programs.size();
		float random = value("startRandom");
		float time = value("time");
		int before = completed();
		for (int i = 3; i < 6; ++i) {
			hide();
			back();
			assertEquals(i, last("state")[2], 0f);
			assertEquals(random, value("startRandom"), 0f);
			// One frame's time, not the minute out of sight.
			assertEquals(time + .25f, value("time"), 1e-4f);
			assertEquals(before, readBySim());
			time = value("time");
			before = completed();
		}
		assertEquals(programs, device.programs.size());
	}

	@Test
	public void aShaderWithoutAPastGoesOnToo() {
		showClock(3);
		hide();
		back();
		assertEquals(3f, value("frame"), 0f);
		assertEquals(.75f, value("time"), 1e-4f);
	}

	@Test
	public void aPausedPictureIsPresented() {
		showClock(3);
		engine.setPaused(true);
		frame();
		hide();
		int from = device.draws.size();
		back();
		assertEquals(from + 1, device.draws.size());
		engine.setPaused(false);
		frame();
		assertEquals(3f, value("frame"), 0f);
	}

	// Home twice, the second before a frame came.
	@Test
	public void homeTwiceQuickly() {
		show(sim(""), 3);
		hide();
		hide();
		back();
		assertEquals(3f, last("state")[2], 0f);
		hide();
		engine.onSurfaceChanged(8, 4);
		hide();
		back();
		assertEquals(4f, last("state")[2], 0f);
	}

	// The state taken at the first Home is for the context it went with:
	// it must not turn back what ran on since.
	@Test
	public void aStateNotNeededIsNotUsedLater() {
		show(sim(""), 3);
		hide();
		back();
		frames(2);
		// A context that goes without a Home starts anew.
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// GLSurfaceView hears of a lost context from the swap after a frame,
	// and a picture that rests is drawn no second time by itself.
	@Test
	public void aContextFoundLostAfterTheFirstFrameGoesOn() {
		int[] asked = {0};
		engine.setRenderRequester(() -> ++asked[0]);
		show(sim(""), 3);
		hide();
		asked[0] = 0;
		back();
		assertTrue(asked[0] > 0);
		assertEquals(3f, last("state")[2], 0f);
		engine.onContextCreated(glesVersion);
		back();
		assertEquals(3f, last("state")[2], 0f);
	}

	// Another shader is set while away: nothing of the one before is told.
	@Test
	public void theErrorOfAShaderThatWasReplacedIsNotToldAgain() {
		var told = new ArrayList<Integer>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.add(diagnostics.size());
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		// Alone, and over a picture that still draws.
		for (int i = 0; i < 2; ++i) {
			engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
					"main.frag", null);
			frame();
			hide();
			told.clear();
			engine.setPlan(prepare("main.frag",
					"void main() { gl_FragColor = vec4(1.0); }"), 1f,
					"main.frag", null);
			back();
			assertEquals(List.of(0), told);
		}
	}

	@Test
	public void aTurnWhileAwayGoesOn() {
		show(sim("#pragma se pass size=4x2"), 3);
		hide();
		var drawn = engine.drawn("main.frag");
		assertNotNull(drawn);
		engine.onDetached();
		engine = engine();
		engine.setPlan(sim("#pragma se pass size=4x2"), 1f, "main.frag", drawn);
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(3f, last("state")[2], 0f);
	}

	// Split screen, or a wallpaper that turns: as where the context goes.
	@Test
	public void atAnotherSizeOnlyFixedSizesGoOn() {
		show(sim("#pragma se pass size=4x2"), 3);
		hide();
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(3f, last("state")[2], 0f);

		engine = engine();
		show(sim("#pragma se pass scale=0.5"), 3);
		hide();
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(0f, last("state")[2], 0f);
	}

	// The host drops what it was told right before it went, and waits to
	// be told that the picture is there.
	@Test
	public void theHostIsToldAgain() {
		var told = new ArrayList<String>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onLastPicture(boolean shown) {
				told.add("last " + shown);
			}

			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.add("diagnostics " + diagnostics.size());
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onPasses(@NonNull RunningPasses passes) {
				told.add("passes " + passes.rows().size());
			}

			@Override
			public void onSettled(int request, boolean drew) {
				told.add("settled " + request + " " + drew);
			}
		});
		showClock(3);
		told.clear();
		hide();
		assertEquals(List.of(), told);
		back();
		frame();
		assertTrue(told.toString(), told.containsAll(List.of("last false",
				"diagnostics 0", "passes 1", "settled 1 true")));

		// With an error in the text, the last picture stays and is said so.
		engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", null);
		frame();
		told.clear();
		hide();
		back();
		frame();
		assertTrue(told.toString(), told.contains("last true"));
		assertTrue(told.toString(), told.contains("settled 2 false"));
		assertEquals(7f, value("frame"), 0f);
	}

	// A text that never drew: its error comes again, and no picture.
	@Test
	public void anErrorAloneIsToldAgain() {
		var told = new ArrayList<Integer>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.add(diagnostics.size());
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(prepare("main.frag", "#include \"gone\"\n"), 1f,
				"main.frag", null);
		frame();
		assertEquals(List.of(1), told);
		hide();
		back();
		assertEquals(List.of(1, 1), told);
	}

	@Test
	public void aThumbnailAskedForOutOfSightIsAnswered() {
		showClock(3);
		engine.keepState();
		engine.onHidden();
		int[] answers = {0};
		engine.requestThumbnail(png -> ++answers[0]);
		engine.answerThumbnails();
		assertEquals(1, answers[0]);
	}
}
