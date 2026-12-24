package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// An edit of a shader whose passes take turns in textures: the programs it
// keeps draw into the textures of the new build, one that is stopped takes
// none of the old, and a build that lost its textures ends.
public class EditedTurnsTest {
	private final ProgramCounter device = new ProgramCounter();
	private final ShaderEngine engine = new ShaderEngine(
			UniformSourcesTest.HOST, device);
	private final List<String> told = new ArrayList<>();
	// What each pass reads: a to d take turns, p reads its own past.
	private final Map<String, List<String>> reads = new TreeMap<>(Map.of(
			"main", List.of("a", "p"), "a", List.of("b"), "b", List.of("c"),
			"c", List.of("d"), "d", List.of(), "p", List.of("p")));
	private final Map<String, String> sizes = new HashMap<>();
	private int number;
	private int contextObjects;

	@Before
	public void show() {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				told.clear();
				for (var diagnostic : diagnostics) {
					told.add(diagnostic.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		contextObjects = device.live.size();
		engine.onSurfaceChanged(8, 4);
		set(false);
		engine.drawFrame();
		assertDraws();
	}

	@Test
	public void keptProgramsDrawIntoTheTexturesOfTheNewBuild() {
		for (boolean goesOn : new boolean[]{false, true}) {
			// d is read once more, so its texture is free later.
			edit("a", List.of("b", "d"), goesOn, "a");
			edit("a", List.of("b"), goesOn, "a");
			// c and what is sized as it take turns with others.
			sizes.put("c", "16x16");
			sizes.put("b", "\"c.frag\" scale=0.5");
			edit("d", List.of(), goesOn, "b", "c");
			// A size is no text of the program: nothing is compiled.
			sizes.put("c", "32x16");
			edit("d", List.of(), goesOn);
			sizes.clear();
			edit("d", List.of(), goesOn, "b", "c");
		}
	}

	private void edit(@NonNull String pass, @NonNull List<String> inputs,
			boolean goesOn, @NonNull String... compiled) {
		reads.put(pass, inputs);
		device.compiled.clear();
		set(goesOn);
		engine.drawFrame();
		assertEquals(List.of(compiled), names(device.compiled));
		assertDraws();
	}

	// Replaced after each program, and as each texture is made, when the
	// new build has those of the old that stay.
	@Test
	public void aBuildThatIsStoppedLeavesTheTexturesToTheOneThatDraws() {
		for (boolean goesOn : new boolean[]{false, true}) {
			for (boolean compiling : new boolean[]{true, false}) {
				int stopped = 0;
				for (int at = 1; ; ++at) {
					var programs = new HashSet<>(device.there.keySet());
					var objects = new HashSet<>(device.live);
					var before = new TreeMap<>(reads);
					reads.put("a", List.of("b", "d"));
					++number;
					var left = new int[]{at};
					Runnable stop = () -> {
						if (--left[0] == 0) {
							engine.request();
						}
					};
					if (compiling) {
						device.meanwhile = stop;
					} else {
						device.allocating = stop;
					}
					set(goesOn);
					engine.drawFrame();
					device.meanwhile = device.allocating = () -> {
					};
					if (left[0] > 0) {
						// It has no more of them: it draws.
						assertDraws();
						reads.putAll(before);
						set(false);
						engine.drawFrame();
						assertDraws();
						break;
					}
					++stopped;
					reads.putAll(before);
					--number;
					assertEquals(programs, device.there.keySet());
					assertEquals(objects, device.live);
					assertDraws();
				}
				assertTrue("stopped " + stopped, stopped > 2);
				assertEquals(List.of(), told);
			}
		}
	}

	// The picture of d needs textures that are not to be had, nor are those
	// before, as the frame begins that builds an edit: whether that is
	// built, or stopped too, the next one draws.
	@Test
	public void anEditOfAShaderThatLosesItsTextures() {
		for (boolean stopped : new boolean[]{false, true}) {
			look("d");
			var full = new boolean[]{true};
			device.allocating = () -> device.failAt = full[0]
					? "allocateTexture2D" : null;
			device.meanwhile = () -> {
				full[0] = false;
				if (stopped) {
					engine.request();
				}
			};
			++number;
			set(true);
			engine.drawFrame();
			assertTrue("lost", !full[0]);
			device.allocating = device.meanwhile = () -> {
			};
			device.failAt = null;
			if (stopped) {
				assertEquals(List.of(), names(device.there.values()));
				assertEquals(contextObjects, device.live.size());
				set(true);
				engine.drawFrame();
			}
			assertDraws();
			assertEquals(List.of(), told);
		}
	}

	// The view pauses: its thumbnails are answered outside of a frame, and
	// then its state is kept, which reads the past of p.
	@Test
	public void texturesLostBetweenFramesEndTheShaderToo() {
		look("d");
		device.allocating = () -> device.failAt = "allocateTexture2D";
		engine.answerThumbnails();
		device.allocating = () -> {
		};
		device.failAt = null;
		engine.keepState();
		assertEquals(told.toString(), 1, told.size());
		assertEquals(List.of(), names(device.there.values()));
		assertEquals(contextObjects, device.live.size());
		engine.onSurfaceChanged(16, 8);
		engine.drawFrame();
		assertEquals(told.toString(), 1, told.size());
		set(false);
		engine.drawFrame();
		assertDraws();
		assertEquals(List.of(), told);
	}

	private void look(@NonNull String pass) {
		engine.requestThumbnail(path(pass + ".frag"),
				png -> assertNull("no picture", png));
	}

	private void set(boolean goesOn) {
		if (goesOn) {
			engine.continuePlan(project(), 1f, "", List.of(), null);
		} else {
			engine.setPlan(project(), 1f, "", null);
		}
	}

	@NonNull
	private Preparation project() {
		var files = new ArrayList<String>();
		for (var pass : reads.entrySet()) {
			var name = pass.getKey();
			var text = new StringBuilder("// " + name + "\n// text " + number +
					"\nuniform highp float time;\n");
			if (sizes.containsKey(name)) {
				text.append("#pragma se pass size=").append(sizes.get(name))
						.append('\n');
			}
			for (var read : pass.getValue()) {
				text.append("#pragma se input ").append(read.equals(name)
						? "self frame=previous" : "\"" + read + ".frag\"")
						.append("\nuniform sampler2D from_").append(read)
						.append(";\n");
			}
			files.addAll(List.of(name + ".frag", text +
					"void main() { gl_FragColor = vec4(time); }\n"));
		}
		return prepare(files.toArray(new String[0]));
	}

	// The passes these texts are of.
	@NonNull
	private List<String> names(@NonNull Iterable<String> texts) {
		var names = new ArrayList<String>();
		for (var text : texts) {
			for (var name : reads.keySet()) {
				if (text.contains("// " + name + "\n")) {
					names.add(name);
				}
			}
		}
		names.sort(null);
		return names;
	}

	// Each pass of the project as it is now draws once a frame and finds in
	// every texture the picture of the pass it names; the textures are as
	// many as a new engine makes, fewer than one for each.
	private void assertDraws() {
		assertEquals(new ArrayList<>(reads.keySet()),
				names(device.there.values()));
		var drawnBy = new HashMap<Integer, String>();
		for (int frame = 0; frame < 2; ++frame) {
			int from = device.draws.size();
			engine.drawFrame();
			var drew = new ArrayList<String>();
			for (var draw : device.draws.subList(from, device.draws.size())) {
				var text = device.there.get(draw.program());
				if (text == null) {
					continue;
				}
				assertTrue(text, text.contains("// text " + number + "\n"));
				var name = names(List.of(text)).get(0);
				var program = device.programs.get(draw.program());
				for (var read : reads.get(name)) {
					int texture = draw.units().get(
							program.getTextureUnit("from_" + read));
					if (frame > 0 || !read.equals(name)) {
						assertEquals(name, read, drawnBy.get(texture));
					}
					assertTrue(name, texture != draw.target());
				}
				if (draw.target() != 0) {
					drawnBy.put(draw.target(), name);
				}
				drew.add(name);
			}
			drew.sort(null);
			assertEquals(new ArrayList<>(reads.keySet()), drew);
		}
		var fresh = new FakeGlDevice();
		var other = new ShaderEngine(UniformSourcesTest.HOST, fresh);
		other.onContextCreated(3);
		other.onSurfaceChanged(8, 4);
		other.setPlan(project(), 1f, "", null);
		other.drawFrame();
		assertEquals(fresh.live.size(), device.live.size());
	}
}
