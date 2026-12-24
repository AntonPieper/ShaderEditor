package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// A build that a newer request replaces while the driver compiles stops
// after the pass it is at, and nobody hears of it.
public class ReplacedBuildTest {
	private static final int PASSES = 4;

	private final ProgramCounter device = new ProgramCounter();
	private final ShaderEngine engine = new ShaderEngine(
			UniformSourcesTest.HOST, device);
	private final List<String> told = new ArrayList<>();
	private final List<String> heard = new ArrayList<>();

	@Before
	public void show() {
		engine.setListener(new ShaderEngine.Listener() {
			@Override
			public void onDiagnostics(
					@NonNull List<ProjectDiagnostic> diagnostics) {
				for (var diagnostic : diagnostics) {
					told.add(diagnostic.message());
				}
			}

			@Override
			public void onFramesPerSecond(int fps) {
			}
		});
		engine.onContextCreated(3);
		engine.onSurfaceChanged(8, 4);
		set("1");
		engine.drawFrame();
		assertShows("1");
	}

	@Test
	public void itStopsAfterThePassItIsAt() {
		for (int at = 1; at <= PASSES; ++at) {
			var programs = new HashSet<>(device.there.keySet());
			var objects = new HashSet<>(device.live);
			during(at, engine::request);
			device.compiled.clear();
			set("2");
			engine.drawFrame();
			assertEquals(at, compiled("2"));
			assertEquals(programs, device.there.keySet());
			assertEquals(objects, device.live);
			// The picture before stays until the newer one is there.
			assertShows("1");
			set("1");
			engine.drawFrame();
			assertShows("1");
		}
		assertEquals(List.of(), told);
	}

	@Test
	public void theNewestIsBuiltInTheSameFrame() {
		for (int at = 1; at <= PASSES; ++at) {
			// Replaced, and what replaced it too.
			during(at, () -> {
				set("3");
				during(1, () -> set("4"));
			});
			device.compiled.clear();
			set("2");
			engine.drawFrame();
			assertEquals(at, compiled("2"));
			assertEquals(1, compiled("3"));
			assertEquals(PASSES, compiled("4"));
			assertShows("4");
			set("1");
			engine.drawFrame();
		}
	}

	// Neither its errors nor what it heard for a number it tries.
	@Test
	public void nobodyHearsOfIt() {
		during(2, engine::request);
		engine.continuePlan(project("not_compiled"), 1f, "", List.of(),
				new Tuning.Listener() {
					@Override
					public void onLive() {
						heard.add("live");
					}

					@Override
					public void onRefused(
							@NonNull List<ProjectDiagnostic> errors) {
						heard.add("refused");
					}
				});
		engine.drawFrame();
		assertEquals(2, compiled("not_compiled"));
		assertEquals(List.of(), heard);
		assertEquals(List.of(), told);
		assertShows("1");
	}

	// After a lost context, what drew last is made again when the newest
	// text has an error. It is finished whatever is asked for meanwhile, as
	// text being typed mostly has errors itself.
	@Test
	public void typingInABrokenTextLeavesTheLastPictureItsBuild() {
		breakAndLoseTheContext();
		var edits = new int[]{5};
		device.meanwhile = () -> {
			var last = device.compiled.get(device.compiled.size() - 1);
			if (last.contains("/1/") && compiled("1") % PASSES == 3 &&
					edits[0]-- > 0) {
				set("not_compiled" + edits[0]);
			}
		};
		engine.drawFrame();
		assertEquals(PASSES, compiled("1"));
		assertShows("1");
	}

	// It cannot be built itself, so it takes nothing's place.
	@Test
	public void anOfferThatIsReplacedStopsNothing() {
		breakAndLoseTheContext();
		during(PASSES + 2, () -> {
			set("2");
			engine.request();
		});
		engine.drawFrame();
		assertEquals(0, compiled("2"));
		assertEquals(PASSES, compiled("1"));
		assertShows("1");
	}

	@Test
	public void aBuildMadeAgainIsNotThrownAwayAsItIsDone() {
		breakAndLoseTheContext();
		during(2 * PASSES, () -> set("not_compiled2"));
		engine.drawFrame();
		assertEquals(PASSES, compiled("1"));
		assertShows("1");
	}

	private void breakAndLoseTheContext() {
		set("not_compiled");
		engine.drawFrame();
		assertShows("1");
		device.there.clear();
		engine.onContextCreated(3);
		// In the next frame the newest fails at each pass, then this is made.
		device.compiled.clear();
	}

	// Where only what drew before can draw, it is finished while the newer
	// one is still being made, and stays when that has an error.
	@Test
	public void whatDrewBeforeComesBackWhenTheNewerOneFails() {
		device.there.clear();
		engine.onContextCreated(3);
		device.compiled.clear();
		during(1, engine::request);
		engine.drawFrame();
		assertEquals(PASSES, compiled("1"));
		assertShows("1");

		device.there.clear();
		engine.onContextCreated(3);
		during(1, () -> set("not_compiled"));
		engine.drawFrame();
		assertShows("1");
		assertTrue(told.contains("not_compiled"));
	}

	// The wallpaper beside the editor, or another screen, has requests of
	// its own.
	@Test
	public void aRequestOfAnotherEngineStopsNothing() {
		var other = new ShaderEngine(UniformSourcesTest.HOST,
				new FakeGlDevice());
		during(1, other::request);
		set("2");
		engine.drawFrame();
		assertEquals(PASSES, compiled("2"));
		assertShows("2");
	}

	// Runs then once the program compiled as the at-th from now is.
	private void during(int at, @NonNull Runnable then) {
		var left = new int[]{at};
		device.meanwhile = () -> {
			if (--left[0] == 0) {
				then.run();
			}
		};
	}

	private void set(@NonNull String name) {
		engine.setPlan(project(name), 1f, "", null);
	}

	private int compiled(@NonNull String name) {
		int count = 0;
		for (var text : device.compiled) {
			count += text.contains("/" + name + "/") ? 1 : 0;
		}
		return count;
	}

	// What the screen shows, and that no other program is there.
	private void assertShows(@NonNull String name) {
		int from = device.draws.size();
		engine.drawFrame();
		var programs = new HashSet<Integer>();
		for (var draw : device.draws.subList(from, device.draws.size())) {
			var text = device.there.get(draw.program());
			if (text != null && text.contains("NAME")) {
				assertTrue(name, text.contains("/" + name + "/"));
				programs.add(draw.program());
			}
		}
		assertEquals(PASSES, programs.size());
	}

	// A chain of passes, each of which says the name.
	@NonNull
	private static Preparation project(@NonNull String name) {
		var files = new ArrayList<String>();
		for (int i = 0; i < PASSES; ++i) {
			boolean last = i == PASSES - 1;
			files.add(i == 0 ? "main.frag" : i + ".frag");
			files.add(lines(
					last ? "" : "#pragma se input \"" + (i + 1) + ".frag\"",
					last ? "" : "uniform sampler2D next;",
					"uniform float time;",
					"#define NAME /" + name + "/",
					"void main() { gl_FragColor = vec4(time); }"));
		}
		return prepare(files.toArray(new String[0]));
	}
}
