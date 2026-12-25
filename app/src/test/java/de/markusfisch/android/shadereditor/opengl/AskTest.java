package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// se ask: what a tap asks for, from the finger to the one pixel read
// (SPEC 3.4). The surface is 8x4; the fake ask pass says Save left of x 4
// and Open from there, of the finger its frame saw.
public class AskTest extends StateFixture {
	private static final float SLOP = 2f;
	private static final String SAVE = "Save";
	private static final String OPEN = "Open";

	private final List<String> asked = new ArrayList<>();

	@Before
	public void answer() {
		device.onePixel = target -> {
			for (int i = device.draws.size() - 1; i >= 0; --i) {
				var draw = device.draws.get(i);
				if (draw.target() != target) {
					continue;
				} else if (draw.uniforms().get("pointerCount")[0] == 0) {
					return 0;
				}
				// touch in a pass of one pixel is a share of it.
				return draw.uniforms().get("touch")[0] < .5f ? 0x0000ff
						: 0x00ff00;
			}
			throw new AssertionError("read of what nothing drew");
		};
	}

	@Test
	public void aTapAsksForWhatLiesUnderIt() {
		start(game());
		tap(1, 1);
		frame();
		assertEquals(List.of(SAVE), asked);
		tap(6, 1);
		frame();
		assertEquals(List.of(SAVE, OPEN), asked);
	}

	@Test
	public void aTapOverBeforeAFrameIsNotLost() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.pointer(touch(Touch.UP, 1, 1));
		assertEquals(List.of(), asked);
		frame();
		assertEquals(List.of(SAVE), asked);
	}

	@Test
	public void theFrameAfterTheReadHasNoFinger() {
		start(game());
		tap(1, 1);
		frame();
		assertEquals(1f, value("pointerCount"), 0f);
		frame();
		assertEquals(0f, value("pointerCount"), 0f);
	}

	@Test
	public void onePixelIsReadForATapAndNoneForAFrame() {
		start(game());
		frames(20);
		engine.pointer(touch(Touch.DOWN, 1, 1));
		frames(20);
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(20);
		assertEquals(1, device.pixelReads);
		assertEquals(List.of(SAVE), asked);
	}

	@Test
	public void aFingerThatSlidesOffAsksNothing() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.pointer(touch(2, 6, 1));
		engine.pointer(touch(2, 1, 1));
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		// Also one that only lifts far from where it went down.
		engine.pointer(touch(Touch.DOWN, 6, 1));
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		assertEquals(List.of(), asked);
		assertEquals(0, device.pixelReads);
	}

	@Test
	public void aCancelledOrNeverBegunTouchAsksNothing() {
		start(game());
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.pointer(touch(Touch.CANCEL, 1, 1));
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		assertEquals(List.of(), asked);
	}

	@Test
	public void twoFingersAskNothing() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.pointer(new Touch(5, new float[]{1, 1, 1, 6, 1, 1}, 2));
		engine.pointer(new Touch(6, new float[]{1, 1, 1, 6, 1, 1}, 2));
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		assertEquals(List.of(), asked);
		tap(1, 1);
		frame();
		assertEquals(List.of(SAVE), asked);
	}

	@Test
	public void aNewFingerBeforeTheFrameTakesTheTapsPlace() {
		start(game());
		tap(1, 1);
		engine.pointer(touch(Touch.DOWN, 6, 1));
		frame();
		assertEquals(List.of(), asked);
		engine.pointer(touch(Touch.UP, 6, 1));
		frame();
		assertEquals(List.of(OPEN), asked);
	}

	// The first frame of a context is when framed is still of none.
	@Test
	public void aFingerThatComesDownInTheFirstFrameIsLetGo() {
		engine.setTapSlop(SLOP);
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(game(), 1f, "main.frag", null);
		listen();
		assertLetGoAfterDownInTheNext(this::frame);
		pause();
		// And the first one after the app was away.
		assertLetGoAfterDownInTheNext(this::resume);
	}

	private void assertLetGoAfterDownInTheNext(@NonNull Runnable frame) {
		device.whileDrawing = () ->
				engine.pointer(touch(Touch.DOWN, 1, 1));
		frame.run();
		frames(3);
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(3);
		assertEquals(0f, value("pointerCount"), 0f);
	}

	@Test
	public void aSecondTapWhileTheFirstIsDrawnIsAskedToo() {
		start(game());
		tap(1, 1);
		device.whileDrawing = () -> {
			engine.pointer(touch(Touch.DOWN, 6, 1));
			engine.pointer(touch(Touch.UP, 6, 1));
		};
		frames(3);
		assertEquals(List.of(SAVE, OPEN), asked);
	}

	@Test
	public void aPausedPictureAsksNothing() {
		start(game());
		engine.setPaused(true);
		frame();
		tap(1, 1);
		frames(2);
		// Also one paused between the lift and its frame.
		engine.setPaused(false);
		frame();
		tap(1, 1);
		engine.setPaused(true);
		frames(2);
		engine.setPaused(false);
		frames(2);
		assertEquals(List.of(), asked);
		assertEquals(0f, value("pointerCount"), 0f);
	}

	@Test
	public void aBuildThatChangedUnderTheFingerAsksNothing() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.setPlan(game(), 1f, "main.frag", null);
		frames(2);
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		assertEquals(List.of(), asked);
		tap(1, 1);
		frame();
		assertEquals(List.of(SAVE), asked);
	}

	@Test
	public void aBuildThatFailedLeavesTheButtonsThatAreSeen() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.setPlan(prepare("main.frag", "#pragma se ask \"ask.frag\"\n"),
				1f, "main.frag", null);
		frame();
		engine.pointer(touch(Touch.UP, 1, 1));
		frame();
		assertEquals(List.of(SAVE), asked);
	}

	@Test
	public void aTurnUnderTheFingerAsksNothing() {
		start(game());
		engine.pointer(touch(Touch.DOWN, 1, 1));
		engine.onSurfaceChanged(4, 8);
		frame();
		engine.pointer(touch(Touch.UP, 1, 1));
		frames(2);
		assertEquals(List.of(), asked);
	}

	@Test
	public void canSaveIsOneWhereATapCanAsk() {
		start(game());
		assertEquals(1f, value("canSave"), 0f);
	}

	// A wallpaper, the preview and the legacy screen: nothing offers it.
	@Test
	public void withoutAScreenThatSavesNothingIsAsked() {
		show(game(), 3);
		listen();
		assertEquals(0f, value("canSave"), 0f);
		tap(1, 1);
		frames(2);
		assertEquals(List.of(), asked);
		assertEquals(0, device.pixelReads);
		assertEquals(0f, value("pointerCount"), 0f);
	}

	@Test
	public void aShaderWithNothingToSaveIsAskedNothing() {
		start(project(""));
		assertEquals(0f, value("canSave"), 0f);
		tap(1, 1);
		frames(2);
		assertEquals(List.of(), asked);
		assertEquals(0, device.pixelReads);
	}

	@Test
	public void anAskPassOfMoreThanOnePixelIsNotRead() {
		var more = project("#pragma se pass size=2x1",
				"#pragma se input self frame=previous");
		assertEquals(List.of(ProjectDiagnostic.Severity.WARNING),
				more.diagnostics().stream().map(ProjectDiagnostic::severity)
						.toList());
		start(more);
		tap(1, 1);
		frames(2);
		assertEquals(0, device.pixelReads);
	}

	// The game has a past, main.frag, and draws canSave.
	@NonNull
	private Preparation game() {
		return project("#pragma se pass size=1x1",
				"#pragma se input self frame=previous");
	}

	@NonNull
	private static Preparation project(@NonNull String askPass,
			@NonNull String past) {
		return prepare("main.frag", lines("#pragma se ask \"ask.frag\"",
						past, "uniform sampler2D self;",
						"uniform int canSave;",
						"void main() { gl_FragColor = texture2D(self, vec2(0.0))" +
								" + vec4(canSave); }"),
				"ask.frag", lines(askPass, "uniform vec2 touch;",
						"uniform int pointerCount;",
						"void main() { gl_FragColor = vec4(touch.x, " +
								"float(pointerCount), 0, 1); }"));
	}

	// Without a past.
	@NonNull
	private static Preparation project(@NonNull String past) {
		return prepare("main.frag", lines("#pragma se ask \"ask.frag\"",
						past, "uniform int canSave;",
						"void main() { gl_FragColor = vec4(canSave); }"),
				"ask.frag", lines("#pragma se pass size=1x1",
						"uniform vec2 touch;",
						"void main() { gl_FragColor = vec4(touch, 0, 1); }"));
	}

	private void start(@NonNull Preparation preparation) {
		engine.setTapSlop(SLOP);
		show(preparation, 3);
		listen();
	}

	private void listen() {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onAsk(boolean save) {
				asked.add(save ? SAVE : OPEN);
			}
		});
	}

	private void tap(float x, float y) {
		engine.pointer(touch(Touch.DOWN, x, y));
		frame();
		engine.pointer(touch(Touch.UP, x, y));
	}

	@NonNull
	private static Touch touch(int action, float x, float y) {
		return new Touch(action, new float[]{x, y, 1}, 1);
	}
}
