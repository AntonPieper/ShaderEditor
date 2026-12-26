package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;

// Every finger that went down is in a frame where it lifted, and gone in
// the one after (SPEC 7). The surface is 8x4, a frame is a quarter of a
// second.
public class TapSeenTest extends StateFixture {
	private static final int POINTER_DOWN = 5;
	private static final int POINTER_UP = 6;
	private static final int MOVE = 2;

	@Test
	public void aTapBetweenTwoFramesIsInTheNext() {
		show(shader(""), 2);
		tap(2, 1);
		frame();
		assertFingers("main", 2);
		frame();
		assertFingers("main");
	}

	// The finger down now stays pointers[0].
	@Test
	public void twoTapsOfOneFingerBetweenTwoFramesAreBothThere() {
		show(shader(""), 2);
		tap(2, 1);
		down(6, 1);
		frame();
		assertFingers("main", 6, 2);
		frame();
		assertFingers("main", 6);
	}

	@Test
	public void aShortTapBesideARestingFingerIsSeen() {
		show(shader(""), 2);
		down(1, 1);
		frame();
		engine.pointer(two(POINTER_DOWN, 1, 6));
		engine.pointer(new Touch(POINTER_UP, new float[]{1, 1, 1}, 1,
				new float[]{6, 1, 1}));
		frame();
		assertFingers("main", 1, 6);
		frame();
		assertFingers("main", 1);
	}

	// Also one that moved and lifted before a frame.
	@Test
	public void aLiftIsSeenWhereItWas() {
		show(shader(""), 2);
		down(1, 1);
		frame();
		engine.pointer(one(MOVE, 3, 1));
		engine.pointer(one(Touch.UP, 5, 1));
		frame();
		assertFingers("main", 5);
		frame();
		assertFingers("main");
	}

	// Android says a cancelled touch was none; a tap before it was one.
	@Test
	public void aCancelTakesItsFingerAlone() {
		show(shader(""), 2);
		tap(2, 1);
		down(6, 1);
		engine.pointer(one(Touch.CANCEL, 6, 1));
		frame();
		assertFingers("main", 2);
		down(6, 1);
		engine.pointer(one(Touch.CANCEL, 6, 1));
		frame();
		assertFingers("main");
	}

	// A picture that stands sees no tap, and keeps none for later.
	@Test
	public void aPausedPictureKeepsNoTap() {
		show(shader(""), 2);
		engine.setPaused(true);
		tap(2, 1);
		engine.setPaused(false);
		frame();
		assertFingers("main");
		tap(2, 1);
		engine.setPaused(true);
		frame();
		engine.setPaused(false);
		frame();
		assertFingers("main");
	}

	// A running picture is drawn at its own pace, whatever is tapped.
	@Test
	public void aTapAsksForNoFrameOfItsOwn() {
		var asked = new int[1];
		show(shader("#pragma se pass fps=1"), 2);
		engine.setRenderRequester(() -> ++asked[0]);
		tap(2, 1);
		frame();
		assertEquals(0, asked[0]);
	}

	@Test
	public void aShaderThatIsNotTouchedKeepsNoTapForTheNext() {
		show(prepare("main.frag", "void main() { gl_FragColor = vec4(1); }"),
				2);
		tap(2, 1);
		engine.setPlan(shader(""), 1f, "main.frag", null);
		frames(2);
		assertFingers("main");
	}

	@Test
	public void aLiftAfterTheViewWasHiddenIsNotKept() {
		show(shader(""), 2);
		down(2, 1);
		pause();
		engine.pointer(one(Touch.UP, 2, 1));
		resume();
		assertFingers("main");
	}

	@Test
	public void aResizeDropsTheTapThatWasElsewhere() {
		show(shader(""), 2);
		tap(2, 1);
		engine.onSurfaceChanged(4, 8);
		frame();
		assertFingers("main");
	}

	// As on a low battery: it is not drawn for a touch.
	@Test
	public void aWallpaperThatStandsKeepsNoTap() {
		show(shader(""), 2);
		engine.setStands(true);
		tap(2, 1);
		engine.setStands(false);
		frame();
		assertFingers("main");
	}

	// A sound is made from the fingers down, at its own pace.
	@Test
	public void theSoundHasNoLiftedFinger() {
		var inputs = new EngineInputs();
		inputs.resize(8, 4);
		inputs.post(one(Touch.DOWN, 2, 1));
		inputs.post(one(Touch.UP, 2, 1));
		var sound = new FrameInputs();
		inputs.copyTo(sound);
		assertEquals(0, sound.pointerCount);
		assertEquals(1, inputs.capture(0L, 3f).pointerCount);
	}

	@Test
	public void aBuildThatSwapsMeanwhileSeesTheTap() {
		show(shader(""), 2);
		tap(2, 1);
		engine.setPlan(shader(""), 1f, "main.frag", null);
		frame();
		assertFingers("main", 2);
	}

	// Its own draws are its frames: what lifted since the last of them is
	// in the next, the finger still down first.
	@Test
	public void aPassWithFpsHasTheTapsInItsNextDraw() {
		show(shader("#pragma se pass fps=1"), 1);
		tap(2, 1);
		frame();
		tap(6, 1);
		frame();
		assertFingers("main", 6);
		int before = draws("side");
		down(4, 1);
		while (draws("side") == before) {
			frame();
		}
		assertFingers("side", 4, 2, 6);
		before = draws("side");
		while (draws("side") == before) {
			frame();
		}
		assertFingers("side", 4);
	}

	@Test
	public void aPassWithStepsHasTheTapInEveryRun() {
		show(shader("#pragma se pass steps=3"), 2);
		int from = device.draws.size();
		tap(2, 1);
		frame();
		int runs = 0;
		for (var draw : device.draws.subList(from, device.draws.size())) {
			if (draw.uniforms().containsKey("side")) {
				assertEquals(1f, draw.uniforms().get("pointerCount")[0], 0f);
				++runs;
			}
		}
		assertEquals(3, runs);
	}

	@Test
	public void aTapWakesAShaderAtRestAndItsLiftToo() {
		var rests = new boolean[1];
		var due = new ArrayList<Long>();
		engine.setPacer(new ShaderEngine.Pacer() {
			@Override
			public void onPace(int fps, boolean resting) {
				rests[0] = resting;
			}

			@Override
			public void onFrameDue(long at) {
				due.add(at);
			}
		});
		for (String head : new String[]{"", "#pragma se pass fps=1"}) {
			show(resting(head), 8);
			assertTrue(rests[0]);
			due.clear();
			tap(2, 1);
			assertTrue(!due.isEmpty());
			// Frames as they are asked for, until none is.
			for (int i = 0; i < 20 && !due.isEmpty() &&
					due.get(due.size() - 1) != Change.NEVER; ++i) {
				now = Math.max(now, due.get(due.size() - 1));
				due.clear();
				frame();
			}
			assertFingers("side");
		}
	}

	// The running pass and one beside it, told apart by their own uniform.
	@NonNull
	private static Preparation shader(@NonNull String head) {
		return prepare("main.frag", lines("#pragma se input \"side.frag\"",
						"uniform sampler2D s;", "uniform float time;",
						"uniform int main;", "uniform int pointerCount;",
						"uniform vec3 pointers[10];",
						"void main() { gl_FragColor = texture2D(s, vec2(0.0))" +
								" + vec4(time + pointers[0].x +" +
								" float(pointerCount + main)); }"),
				"side.frag", lines(head, "uniform float side;",
						"uniform float time;", "uniform int pointerCount;",
						"uniform vec3 pointers[10];",
						"void main() { gl_FragColor = vec4(time + side +" +
								" pointers[0].x + float(pointerCount)); }"));
	}

	// Reads nothing that changes but the fingers.
	@NonNull
	private static Preparation resting(@NonNull String head) {
		return prepare("main.frag", lines("#pragma se input \"side.frag\"",
						"uniform sampler2D s;",
						"void main() { gl_FragColor = texture2D(s, vec2(0.0)); }"),
				"side.frag", lines(head, "uniform float side;",
						"uniform int pointerCount;", "uniform vec3 pointers[10];",
						"void main() { gl_FragColor = vec4(side +" +
								" pointers[0].x + float(pointerCount)); }"));
	}

	private int draws(@NonNull String pass) {
		int count = 0;
		for (var draw : device.draws) {
			count += draw.uniforms().containsKey(pass) ? 1 : 0;
		}
		return count;
	}

	// The x of the fingers the last draw of the pass had, in this order.
	private void assertFingers(@NonNull String pass, float... at) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			var uniforms = device.draws.get(i).uniforms();
			if (uniforms.containsKey(pass)) {
				List<Float> found = new ArrayList<>();
				int count = (int) uniforms.get("pointerCount")[0];
				for (int finger = 0; finger < count; ++finger) {
					found.add(uniforms.get("pointers[0]")[finger * 3]);
				}
				List<Float> wanted = new ArrayList<>();
				for (float x : at) {
					wanted.add(x);
				}
				assertEquals(wanted, found);
				return;
			}
		}
		throw new AssertionError("nothing drew " + pass);
	}

	private void tap(float x, float y) {
		down(x, y);
		engine.pointer(one(Touch.UP, x, y));
	}

	private void down(float x, float y) {
		engine.pointer(one(Touch.DOWN, x, y));
	}

	@NonNull
	private static Touch one(int action, float x, float y) {
		return new Touch(action, new float[]{x, y, 1}, 1);
	}

	@NonNull
	private static Touch two(int action, float a, float b) {
		return new Touch(action, new float[]{a, 1, 1, b, 1, 1}, 2);
	}
}
