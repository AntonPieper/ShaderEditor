package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;

// The app is left for long: what of a picture goes, and that it comes back.
public class LetGoTest extends StateFixture {
	// plain.frag reads a file as an image; sim.frag has a past.
	private static Preparation project(@NonNull String text) {
		return prepare("main.frag", lines("#version 300 es",
						"#pragma se input \"plain.frag\"",
						"uniform highp sampler2D plain;",
						"#pragma se input \"sim.frag\"",
						"uniform highp sampler2D sim;",
						"out highp vec4 color;", "void main() {}"),
				"plain.frag", lines("#version 300 es",
						"#pragma se input \"words.txt\"",
						"uniform highp usampler2D words;",
						"uniform highp float time;",
						"uniform highp int frame;",
						"uniform vec4 touchEvents[4];",
						"uniform int touchEventCount;",
						"out highp vec4 color;", "void main() {}"),
				"sim.frag", past("#pragma se pass size=4x2"),
				"words.txt", text);
	}

	private void hide() {
		engine.keepState();
		engine.onHidden();
		now += 60 * SECOND;
	}

	// In sight, until it runs again.
	private void back() {
		engine.onSurfaceChanged(8, 4);
		if (shownAlone()) {
			awaitImages();
			frame();
		}
	}

	// Draws; whether that was the last picture, and no pass was drawn.
	private boolean shownAlone() {
		int from = device.draws.size();
		frame();
		var draws = device.draws.subList(from, device.draws.size());
		if (draws.size() != 1 || draws.get(0).target() != 0 ||
				unit(draws.get(0), "frame") < 0) {
			return false;
		}
		int picture = draws.get(0).units().get(unit(draws.get(0), "frame"));
		assertTrue(device.live.contains(picture));
		return true;
	}

	private void leave() {
		hide();
		engine.letGo();
	}

	private int image() {
		return device.wholes.get(device.wholes.size() - 1).texture();
	}

	private FakeGlDevice.Draw lastOf(@NonNull String sampler) {
		for (int i = device.draws.size() - 1; i >= 0; --i) {
			if (unit(device.draws.get(i), sampler) > -1) {
				return device.draws.get(i);
			}
		}
		throw new AssertionError(sampler);
	}

	private void showProject() {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(project("abc"), 1f, "main.frag", null);
		frame();
		awaitImages();
		frames(3);
	}

	private static void awaitImages() {
		for (var thread : Thread.getAllStackTraces().keySet()) {
			if (thread.getName().equals("PlanImageDecoder")) {
				try {
					thread.join();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			}
		}
	}

	@Test
	public void imagesAndPicturesGoAndAPastAndProgramsStay() {
		showProject();
		int image = image();
		int plain = lastOf("words").target();
		var past = Set.of(completed(), readBySim());
		var before = new HashSet<>(device.live);
		int programs = device.programs.size();
		assertTrue(before.containsAll(Set.of(image, plain)));
		hide();
		engine.letGo();
		assertFalse(device.live.contains(image));
		assertFalse(device.live.contains(plain));
		assertTrue(device.live.containsAll(past));
		float time = value("time");
		float frame = last("")[2];
		back();
		assertEquals(before.size(), device.live.size());
		assertEquals(programs, device.programs.size());
		assertEquals(2, device.wholes.size());
		assertEquals(device.wholes.get(0).numbers(),
				device.wholes.get(1).numbers());
		assertEquals(image(), readBy("words"));
		assertEquals(lastOf("words").target(), readBy("plain"));
		assertEquals(time + .25f, value("time"), 1e-4f);
		assertEquals(frame + 1, last("")[2], 0f);
	}

	@Test
	public void inSightNothingGoes() {
		showProject();
		var live = new HashSet<>(device.live);
		engine.letGo();
		assertEquals(live, device.live);
		hide();
		back();
		engine.letGo();
		assertEquals(live, device.live);
	}

	// Twice is once, and a second Home before a frame came changes nothing.
	@Test
	public void leftAgainBeforeAFrame() {
		showProject();
		int live = device.live.size();
		leave();
		int kept = device.live.size();
		assertTrue(kept < live);
		engine.letGo();
		engine.onSurfaceChanged(8, 4);
		leave();
		assertEquals(kept, device.live.size());
		back();
		assertEquals(live, device.live.size());
	}

	@Test
	public void aPausedPictureIsTheSame() {
		showProject();
		engine.setPaused(true);
		frame();
		var plain = lastOf("words");
		hide();
		engine.letGo();
		device.draws.clear();
		back();
		for (var name : List.of("time", "frame")) {
			assertArrayEquals(plain.uniforms().get(name),
					lastOf("words").uniforms().get(name), 0f);
		}
		// Neither its past nor the picture was drawn again.
		assertEquals(0, drawsOf("self", 0));
		assertEquals(0, drawsOf("plain", 0));
		assertEquals(image(0), image(device.draws.size() - 1));
	}

	// A thumbnail waits for the first frame back and is taken of a texture
	// that is there.
	@Test
	public void aThumbnailAskedForAwayIsOfThePicture() {
		showProject();
		engine.setPaused(true);
		frame();
		hide();
		engine.letGo();
		var read = new ArrayList<Runnable>();
		encoder = read::add;
		engine.requestThumbnail(png -> {
		});
		back();
		// None that was not there would be handed on to be encoded.
		assertEquals(1, read.size());
	}

	@Test
	public void aScreenshotMeanwhileIsOfThePicture() {
		showProject();
		leave();
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		var got = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", got::add);
		assertNotNull(got.get(0));
		assertTrue(device.live.contains(image(device.draws.size() - 1)));
	}

	// What the surface shows first is the picture drawn last, alone; the
	// time it stands is none of the shader's.
	@Test
	public void theLastPictureStandsUntilTheImagesAreBack() {
		showProject();
		int pictures = device.live.size();
		float time = value("time");
		float frame = last("")[2];
		leave();
		int kept = device.live.size();
		int[] asked = {0};
		engine.setRenderRequester(() -> ++asked[0]);
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		// Nothing more than what was held out of sight.
		assertEquals(kept, device.live.size());
		now += 10 * SECOND;
		awaitImages();
		assertEquals(1, asked[0]);
		assertFalse(shownAlone());
		assertEquals(pictures, device.live.size());
		assertEquals(time + .25f, value("time"), 1e-4f);
		assertEquals(frame + 1, last("")[2], 0f);
		assertEquals(image(), readBy("words"));
	}

	@Test
	public void leftAgainMeanwhileItStandsAgain() {
		showProject();
		int pictures = device.live.size();
		float time = value("time");
		leave();
		int kept = device.live.size();
		for (int i = 0; i < 3; ++i) {
			engine.onSurfaceChanged(8, 4);
			assertTrue(shownAlone());
			awaitImages();
			leave();
			assertEquals(kept, device.live.size());
		}
		back();
		assertEquals(pictures, device.live.size());
		assertEquals(time + .25f, value("time"), 1e-4f);
	}

	@Test
	public void aCallForMemoryMeanwhileLeavesNothingStanding() {
		showProject();
		leave();
		Keep.trimMemory();
		back();
		assertFalse(shownAlone());
		assertEquals(image(), readBy("words"));
	}

	// The pass looked at full size, not the running one, is what stands.
	@Test
	public void aPassShownFullSizeStands() {
		showProject();
		engine.showPass(ProjectPath.of("plain.frag"));
		frames(2);
		int plain = lastOf("words").target();
		leave();
		assertTrue(device.live.contains(plain));
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		assertEquals(plain, image(device.draws.size() - 1));
	}

	@Test
	public void aFileChangedMeanwhileIsShown() {
		showProject();
		hide();
		engine.letGo();
		engine.setPlan(project("xyz"), 1f, "main.frag", null);
		back();
		awaitImages();
		frames(2);
		assertEquals(List.of((int) 'x', (int) 'y', (int) 'z'),
				device.wholes.get(device.wholes.size() - 1).numbers());
		assertEquals(image(), readBy("words"));
	}

	// The one before runs again, and what is wrong is told.
	@Test
	public void aShaderThatFailsMeanwhileIsTold() {
		var told = told();
		showProject();
		leave();
		told.clear();
		device.failAt = "createProgram";
		engine.setPlan(prepare("main.frag", past("")), 1f, "main.frag", null);
		back();
		frames(2);
		assertTrue(told.toString(), told.contains(1));
		assertFalse(shownAlone());
	}

	// Paused in the frame of a touch: its rows are in the picture, and in
	// what is drawn of it again.
	@Test
	public void aPausedListHasItsRowsAgain() {
		showProject();
		var values = new float[Touch.AXES.size()];
		values[0] = 2;
		values[1] = 1;
		engine.pointer(new Touch(Touch.DOWN, new float[]{2, 1, 1}, 1, null,
				List.of(new Touch.Place(0, Touch.COMES, 0, values))));
		frame();
		var one = new float[]{1};
		assertArrayEquals(one, value(), 0f);
		engine.setPaused(true);
		frame();
		leave();
		device.draws.clear();
		back();
		assertArrayEquals(one, value(), 0f);
		device.draws.clear();
		engine.applyTuning();
		frame();
		assertArrayEquals(one, value(), 0f);
	}

	private float[] value() {
		return lastOf("words").uniforms().get("touchEventCount");
	}

	// Paused and changed while away: no room for the textures of the old
	// one, but for those of the new one.
	@Test
	public void pausedAndChangedWithoutRoomForTheOldOne() {
		showProject();
		engine.setPaused(true);
		frame();
		leave();
		engine.setPlan(project("xyz"), 1f, "main.frag", null);
		engine.onSurfaceChanged(8, 4);
		frame();
		awaitImages();
		device.failAt = "allocateTexture2D";
		frames(3);
		assertEquals(List.of((int) 'x', (int) 'y', (int) 'z'),
				device.wholes.get(device.wholes.size() - 1).numbers());
		assertEquals(image(), readBy("words"));
	}

	// The screen is made anew at the same size while the picture stands.
	@Test
	public void theNextScreenIsAskedForTheFrame() {
		showProject();
		engine.setPaused(true);
		frame();
		leave();
		int[] asked = {0, 0};
		var decoder = PlanRuntime.decoder;
		var held = new ArrayList<Runnable>();
		try {
			PlanRuntime.decoder = held::add;
			engine.setRenderRequester(() -> ++asked[0]);
			engine.onSurfaceChanged(8, 4);
			assertTrue(shownAlone());
			engine.endScreen();
			engine.leaveScreen();
			engine.setRenderRequester(() -> ++asked[1]);
			engine.onSurfaceChanged(8, 4);
			assertTrue(shownAlone());
			asked[0] = asked[1] = 0;
			assertEquals(1, held.size());
			held.get(0).run();
		} finally {
			PlanRuntime.decoder = decoder;
		}
		assertArrayEquals(new int[]{0, 1}, asked);
		assertFalse(shownAlone());
	}

	// What is missing are its images: no host is to say that it builds.
	@Test
	public void whatStandsIsSettled() {
		showProject();
		var settled = new ArrayList<Boolean>();
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}

			@Override
			public void onSettled(int request, boolean drew) {
				assertEquals(engine.requested(), request);
				settled.add(drew);
			}
		});
		leave();
		settled.clear();
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		assertEquals(List.of(true), settled);
	}

	// The exact values asked for while the last picture stands are of a pass
	// drawn with its images, and the frame that goes on is asked for.
	@Test
	public void exactValuesWaitForTheImages() {
		engine.onContextCreated(glesVersion);
		engine.onSurfaceChanged(8, 4);
		engine.setPlan(prepare("main.frag", lines("#version 300 es",
						"#pragma se input \"half.frag\"",
						"uniform highp sampler2D half_;",
						"out highp vec4 color;", "void main() {}"),
				"half.frag", lines("#version 300 es",
						"#pragma se output format=rgba16f",
						"#pragma se input \"words.txt\"",
						"uniform highp usampler2D words;",
						"out highp vec4 color;", "void main() {}"),
				"words.txt", "abc"), 1f, "main.frag", null);
		frame();
		awaitImages();
		frames(3);
		engine.setPaused(true);
		frame();
		leave();
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		var shots = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", shots::add);
		assertTrue(shots.get(0).rounded());
		awaitImages();
		int[] asked = {0};
		engine.setRenderRequester(() -> ++asked[0]);
		device.draws.clear();
		var read = new ArrayList<PassValues>();
		engine.readValues("main.frag", null, read::add);
		assertEquals(null, read.get(0).problem());
		assertTrue(device.live.contains(readBy("words")));
		assertEquals(1, asked[0]);
	}

	// Of another size the old picture is not shown at all.
	@Test
	public void turnedMeanwhileItIsDrawnAtOnce() {
		showProject();
		leave();
		engine.onSurfaceChanged(4, 8);
		assertFalse(shownAlone());
		assertEquals(image(), readBy("words"));
		assertEquals("4x8", lastOf("words").viewport());
	}

	// Nor where it is turned while the old one stands.
	@Test
	public void turnedWhileItStands() {
		showProject();
		leave();
		engine.onSurfaceChanged(8, 4);
		assertTrue(shownAlone());
		engine.onSurfaceChanged(4, 8);
		assertFalse(shownAlone());
		assertEquals("4x8", lastOf("words").viewport());
	}

	@Test
	public void aContextLostMeanwhileIsBuiltAnew() {
		showProject();
		hide();
		float frame = last("")[2];
		engine.letGo();
		resume();
		awaitImages();
		frame();
		assertEquals(image(), readBy("words"));
		assertTrue(last("")[2] > frame);
	}

	@Test
	public void withoutRoomItSaysWhy() {
		withoutRoom(8);
	}

	@Test
	public void withoutRoomTurnedItSaysWhy() {
		withoutRoom(4);
	}

	private void withoutRoom(int width) {
		var told = told();
		showProject();
		leave();
		told.clear();
		device.failAt = "allocateTexture2D";
		engine.onSurfaceChanged(width, 4);
		frame();
		awaitImages();
		frame();
		assertTrue(told.toString(), told.contains(1));
		// Black, not the old picture.
		int from = device.draws.size();
		frame();
		assertEquals(from, device.draws.size());
	}

	// How many diagnostics it was told, each time.
	private List<Integer> told() {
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
		return told;
	}

	// The texture the surface's draw at index shows.
	private int image(int index) {
		var draw = device.draws.get(index);
		return draw.units().get(unit(draw, "frame"));
	}

	// As ShaderView does for a film drawn picture by picture: the film
	// begins anew, and what ran goes on where it was, however that ended.
	@Test
	public void itGoesOnAfterAFilm() throws Exception {
		showProject();
		engine.setSpeed(2);
		frames(2);
		for (var end : new ExactRun.End[]{ExactRun.End.WHOLE,
				ExactRun.End.ENDED, ExactRun.End.LOST}) {
			var shader = engine.again();
			assertNotNull(shader);
			float time = value("time");
			float frame = last("")[2];
			int programs = device.programs.size();
			leave();
			var run = new ExactRun(host(), new ExactRun.Start(SECOND, 0, .5f),
					30, 1);
			var screen = device;
			var films = new FakeGlDevice();
			films.extensions = screen.extensions;
			var film = new ShaderEngine(run, films);
			film.onContextCreated(3);
			film.onSurfaceChanged(8, 4);
			shader.accept(film);
			var times = new ArrayList<Float>();
			var ended = run.run(film, 30, (n, nanos) -> {
				for (int i = films.draws.size() - 1; i >= 0; --i) {
					var at = films.draws.get(i).uniforms().get("time");
					if (at != null) {
						times.add(at[0]);
						break;
					}
				}
				if (n == 9 && end == ExactRun.End.ENDED) {
					run.end();
				}
				return n < 9 || end != ExactRun.End.LOST;
			});
			assertEquals(end == ExactRun.End.WHOLE ? end : ExactRun.End.ENDED,
					ended);
			assertEquals(end == ExactRun.End.WHOLE ? 30 : 10, times.size());
			for (int n = 0; n < times.size(); ++n) {
				assertEquals(2 * n / 30f, times.get(n), 1e-5f);
			}
			run.end();
			film.onDetached();
			back();
			assertEquals(programs, device.programs.size());
			assertEquals(time + .5f, value("time"), 1e-4f);
			assertEquals(frame + 1, last("")[2], 0f);
			frames(2);
		}
	}
}
