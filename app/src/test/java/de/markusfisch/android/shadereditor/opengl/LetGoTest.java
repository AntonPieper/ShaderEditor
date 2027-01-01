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
						"out highp vec4 color;", "void main() {}"),
				"sim.frag", past("#pragma se pass size=4x2"),
				"words.txt", text);
	}

	private void hide() {
		engine.keepState();
		engine.onHidden();
		now += 60 * SECOND;
	}

	private void back() {
		engine.onSurfaceChanged(8, 4);
		frame();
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
		hide();
		engine.letGo();
		engine.letGo();
		engine.onSurfaceChanged(8, 4);
		assertEquals(live, device.live.size());
		hide();
		engine.letGo();
		assertTrue(device.live.size() < live);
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
		// Its past did not go on, and the surface shows the new texture.
		assertEquals(0, drawsOf("self", 0));
		int shown = lastOf("plain").target();
		var last = device.draws.get(device.draws.size() - 1);
		assertEquals(0, last.target());
		if (shown != 0) {
			assertTrue(last.units().containsValue(shown));
		}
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
	public void noScreenshotIsTakenBeforeItIsBack() {
		showProject();
		hide();
		engine.letGo();
		var got = new ArrayList<ShaderEngine.Screenshot>();
		engine.takePicture("main.frag", got::add);
		assertEquals(1, got.size());
		assertEquals(null, got.get(0));
		back();
		engine.takePicture("main.frag", got::add);
		assertNotNull(got.get(1));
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

	@Test
	public void atAnotherSizeTheImagesAreBackToo() {
		showProject();
		hide();
		engine.letGo();
		engine.onSurfaceChanged(4, 8);
		frame();
		assertEquals(image(), readBy("words"));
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
		showProject();
		hide();
		engine.letGo();
		told.clear();
		device.failAt = "allocateTexture2D";
		back();
		assertTrue(told.toString(), told.contains(1));
	}
}
