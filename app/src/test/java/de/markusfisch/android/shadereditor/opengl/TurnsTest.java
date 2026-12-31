package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.TreeMap;

/**
 * What a loop does whose turns a pass says, where LoopTest does not look: two
 * loops, new sizes, a value asked for, a paused frame, numbers that end.
 */
@RunWith(RobolectricTestRunner.class)
public class TurnsTest {
	// Says in each pass that counts what the test wants, frames late.
	private static final class Counting extends FakeGlDevice {
		private int frame;
		private int late = 2;
		private final Map<Integer, Integer> says = new HashMap<>();
		private final Map<Integer, Integer> value = new HashMap<>();
		private final Map<Long, Integer> due = new HashMap<>();
		private Random random;
		private int lastDue;

		{
			samples = 1;
			maxTextureUnits = maxCombinedTextureUnits = 64;
		}

		@Override
		void draw(@NonNull FullScreenQuad quad) {
			super.draw(quad);
			var d = draws.get(draws.size() - 1);
			if (says.containsKey(d.program())) {
				value.put(d.target(), says.get(d.program()));
			}
		}

		@Override
		String readTexels(int x, int y, int w, int rows, int layout, int type,
				@NonNull java.nio.Buffer buffer) {
			int t = attachments.get(framebuffer.getId()).values().iterator()
					.next();
			((java.nio.ByteBuffer) buffer).putInt(0, value.getOrDefault(t, 0));
			return null;
		}

		@Override
		long createFence() {
			long f = super.createFence();
			int at = Math.max(lastDue, frame + (random != null
					? 1 + random.nextInt(3) : late));
			lastDue = at;
			due.put(f, at);
			return f;
		}

		@Override
		boolean hasPassed(long fence) {
			return due.get(fence) <= frame;
		}
	}

	private static FakeEngine engine(Counting dev, String... files) {
		var p = prepare(files);
		assertNotNull(p.diagnostics().toString(), p.plan());
		var e = new FakeEngine(dev, p, TargetFormats.of(3,
				"GL_EXT_color_buffer_float"));
		assertNotNull(e.diagnostics.toString(), e.runtime);
		e.resize(8, 4);
		e.frame.timeDelta = 1f / 60;
		return e;
	}

	private static int frame(FakeEngine e, Counting dev, String file,
			boolean again) {
		dev.draws.clear();
		e.frame.time = dev.frame / 60f;
		e.runtime.draw(e.pipeline, e.builtins(), e.frame, e.runtime.shown(null),
				again ? Playback.Draw.AGAIN : Playback.Draw.FRAME, false);
		if (!again) {
			++e.frame.frame;
			++dev.frame;
		}
		return e.draws(file).size();
	}

	private static final String LOOPED = lines("#version 300 es",
			"#pragma se loop 8 turns=\"count.frag\"%s",
			"#pragma se input self frame=previous",
			"uniform highp sampler2D own;", "uniform highp float time;",
			"out highp vec4 color;", "void main() { color = vec4(time); }");
	private static final String READER = lines("#version 300 es",
			"#pragma se input \"a.frag\"", "uniform highp sampler2D a;",
			"out highp vec4 color;", "void main() {}");
	private static final String TOUCHED = lines("#version 300 es",
			"#pragma se pass size=1x1", "uniform highp int pointerCount;",
			"out highp uint n;", "void main() {}");

	// 64 then 0, the counter rests after; both arrive in one frame.
	@Test
	public void theLastNumberHoldsWhereTheCounterRests() {
		for (String fps : new String[]{"", "\n#pragma se pass fps=10"}) {
			var dev = new Counting();
			dev.says.put(-1, 0);
			var e = engine(dev, "main.frag", READER, "a.frag",
					LOOPED.replace("%s", fps), "count.frag", TOUCHED);
			int count = e.program("count.frag");
			dev.says.put(count, 0);
			for (int i = 0; i < 30; ++i) {
				frame(e, dev, "a.frag", false);
			}
			var made = new ArrayList<Integer>();
			made.add(frame(e, dev, "a.frag", false));
			// Two frames whose fences pass together.
			dev.says.put(count, 5);
			e.frame.pointerCount = 1;
			dev.late = 4;
			made.add(frame(e, dev, "a.frag", false));
			dev.says.put(count, 0);
			e.frame.pointerCount = 0;
			dev.late = 3;
			for (int i = 0; i < 60; ++i) {
				made.add(frame(e, dev, "a.frag", false));
			}
			assertTrue(fps + made, made.contains(5));
			assertEquals(fps + made, Collections.nCopies(50, 0),
					made.subList(12, 62));
		}
	}

	// It goes on from the picture drawn last, not into it; paused too.
	@Test
	public void aNewSizeAtNoTurns() {
		for (boolean again : new boolean[]{false, true}) {
			var dev = new Counting();
			var e = engine(dev, "main.frag", READER, "a.frag",
					LOOPED.replace("%s", ""), "count.frag", TOUCHED);
			int last = 0;
			for (int i = 0; i < 12; ++i) {
				last = frame(e, dev, "a.frag", false) > 0
						? e.draws("a.frag").get(7).target() : last;
			}
			assertEquals(0, frame(e, dev, "a.frag", false));
			dev.draws.clear();
			e.frame.width = e.frame.surfaceWidth = 16;
			e.frame.height = e.frame.surfaceHeight = 8;
			e.runtime.resizeTargets(16, 8, e.pipeline, e.diagnostics);
			int from = 0;
			for (var d : dev.draws) {
				from = d.units().get(e.stretchUnit(d)) == last ? d.target()
						: from;
			}
			assertNotEquals(0, from);
			assertEquals(8, frame(e, dev, "a.frag", again));
			for (var d : e.draws("a.frag")) {
				assertEquals(from, (int) d.units().get(e.unit("a.frag",
						"own")));
				assertNotEquals(from, d.target());
				from = d.target();
			}
		}
	}

	// A member that is the same in every frame, drawn last.
	@Test
	public void aStandingMemberAndAPausedFrameAgain() {
		var dev = new Counting();
		var e = engine(dev, "main.frag", READER + lines(
						"#pragma se input \"z.frag\"",
						"uniform highp sampler2D z;"),
				"a.frag", LOOPED.replace("%s", " \"z.frag\""), "z.frag",
				lines("#version 300 es", "out highp vec4 color;",
						"void main() { color = vec4(1.0); }"),
				"count.frag", TOUCHED);
		dev.says.put(e.program("count.frag"), 3);
		for (int i = 0; i < 8; ++i) {
			frame(e, dev, "a.frag", false);
		}
		assertEquals(3, frame(e, dev, "a.frag", false));
		assertEquals(3, frame(e, dev, "a.frag", true));
	}

	// A value is taken once a second: only one that a loop of no turn did
	// not tell yet costs a draw, one a second later.
	@Test
	public void askingAValueMakesNoMoreTurns() {
		var dev = new Counting();
		String a = LOOPED.replace("%s", "").replace(
				"void main() { color = vec4(time); }",
				"void main() {\n\tfloat v = time;\n\tcolor = vec4(v);\n}");
		var e = engine(dev, "main.frag", READER, "a.frag", a,
				"count.frag", TOUCHED.replace("int pointerCount", "float time"));
		int line = Arrays.asList(a.split("\n")).indexOf("\tfloat v = time;");
		var made = new ArrayList<Integer>();
		for (int i = 0; i < 260; ++i) {
			dev.says.put(e.program("count.frag"), i < 100 ? 2 : 0);
			if (i >= 6) {
				e.runtime.askValue(new ValueAsk(path("a.frag"), line,
						"\tfloat ", "v"), new float[]{.5f, .5f}, 0,
						dev.frame * 16_666_667L);
			}
			made.add(frame(e, dev, "a.frag", false));
		}
		assertEquals(made.toString(), 8, (int) made.get(6));
		assertEquals(made.toString(), Collections.nCopies(93, 2),
				made.subList(7, 100));
		var idle = made.subList(103, 260);
		assertEquals(made.toString(), 1, Collections.frequency(idle, 8));
		assertEquals(made.toString(), 156, Collections.frequency(idle, 0));
		assertTrue(made.toString(), made.lastIndexOf(8) >= 126);
	}

	// What goes on from no picture is of the window as it was, so a move
	// draws it though the loop makes no turn.
	@Test
	public void aMoveInAWorldDrawsWhatHasNoPast() {
		var dev = new Counting();
		var e = engine(dev, "main.frag", READER, "a.frag", lines(
						"#version 300 es", "#pragma se pass size=16x16 " +
								"world=64x64 window=\"eye.frag\"",
						"#pragma se loop 1 turns=\"count.frag\"",
						"uniform highp ivec2 windowOrigin;", "out highp vec4 color;",
						"void main() { color = vec4(windowOrigin, 0, 1); }"),
				"count.frag", TOUCHED, "eye.frag", lines("#version 300 es",
						"#pragma se pass size=1x1", "uniform highp float time;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(time); }"));
		for (int i = 0; i < 12; ++i) {
			frame(e, dev, "a.frag", false);
		}
		assertEquals(0, frame(e, dev, "a.frag", false));
		dev.says.put(e.program("eye.frag"), 32);
		int drawn = 0;
		for (int i = 0; i < 12; ++i) {
			if (frame(e, dev, "a.frag", false) > 0) {
				++drawn;
				assertEquals(32, e.draws("a.frag").get(0).uniforms()
						.get("windowOrigin")[0], 0);
			}
		}
		assertEquals(1, drawn);
	}

	// The running file may say the number, of a loop that it reads.
	@Test
	public void theCounterAsTheRunningFile() {
		var dev = new Counting();
		var e = engine(dev, "main.frag", lines("#version 300 es",
						"#pragma se pass size=1x1",
						"#pragma se input \"a.frag\"",
						"uniform highp sampler2D a;", "out highp uint n;",
						"void main() {}"),
				"a.frag", LOOPED.replace("%s", "").replace("count.frag",
						"main.frag"));
		dev.says.put(e.program("main.frag"), 2);
		var made = new ArrayList<Integer>();
		for (int i = 0; i < 8; ++i) {
			made.add(frame(e, dev, "a.frag", false));
		}
		assertEquals(List.of(2, 2, 2, 2), made.subList(4, 8));
	}

	// fps= and none, then a number: at once, and then evenly.
	@Test
	public void fpsAfterALongRest() {
		var dev = new Counting();
		var e = engine(dev, "main.frag", READER, "a.frag",
				LOOPED.replace("%s", "\n#pragma se pass fps=20"),
				"count.frag", TOUCHED.replace("int pointerCount", "float time"));
		int c = e.program("count.frag");
		dev.says.put(c, 0);
		var made = new ArrayList<Integer>();
		for (int i = 0; i < 100; ++i) {
			if (i == 60) {
				dev.says.put(c, 3);
			}
			made.add(frame(e, dev, "a.frag", false));
		}
		assertEquals(Collections.nCopies(50, 0), made.subList(10, 60));
		int first = made.indexOf(3) - 1;
		assertTrue(made.toString(), first < 63);
		for (int i = first + 1; i < 100; ++i) {
			assertEquals(made + " " + i, (i - first) % 3 == 1 ? 3 : 0,
					(int) made.get(i));
		}
	}

	// An edit that adds turns= takes the clock of the loop before.
	@Test
	public void aClockOfALoopThatWasFixed() {
		String a = lines("#version 300 es", "#pragma se loop 8%s \"b.frag\"",
				"uniform highp vec4 mouse;", "out highp vec4 color;",
				"void main() { color = mouse; }");
		String b = lines("#version 300 es", "#pragma se input \"a.frag\"",
				"uniform highp sampler2D a;", "out highp vec4 color;",
				"void main() {}");
		String main = lines("#version 300 es", "#pragma se input \"b.frag\"",
				"uniform highp sampler2D b;", "out highp vec4 color;",
				"void main() {}");
		List<Integer> fresh = null;
		for (boolean edited : new boolean[]{false, true}) {
			var dev = new Counting();
			var before = engine(dev, "main.frag", main, "a.frag",
					a.replace("%s", ""), "b.frag", b, "count.frag", TOUCHED);
			frame(before, dev, "a.frag", false);
			var e = new FakeEngine(dev, prepare("main.frag", main, "a.frag",
					a.replace("%s", " turns=\"count.frag\""), "b.frag", b,
					"count.frag", TOUCHED), TargetFormats.of(3,
					"GL_EXT_color_buffer_float"));
			e.frame.timeDelta = 1f / 60;
			e.frame.width = e.frame.surfaceWidth = 8;
			e.frame.height = e.frame.surfaceHeight = 4;
			e.runtime.createTargets(8, 4, edited ? before.runtime : null,
					e.diagnostics);
			int c = e.program("count.frag");
			dev.says.put(c, 0);
			for (int i = 0; i < 20; ++i) {
				frame(e, dev, "a.frag", false);
			}
			dev.says.put(c, 1);
			var made = new ArrayList<Integer>();
			for (int i = 0; i < 8; ++i) {
				e.frame.touchBegan = i == 0;
				e.frame.pointerCount = 1;
				made.add(frame(e, dev, "a.frag", false));
			}
			assertTrue(made.toString(), made.contains(1));
			if (edited) {
				assertEquals(fresh, made);
			}
			fresh = made;
		}
	}

	// Garbage.
	@Test
	public void garbageIsTheMost() {
		for (int g : new int[]{-1, Integer.MIN_VALUE, Integer.MAX_VALUE,
				Float.floatToRawIntBits(Float.NaN), 9, 0x80000001}) {
			var dev = new Counting();
			var e = engine(dev, "main.frag", READER, "a.frag",
					LOOPED.replace("%s", ""), "count.frag", TOUCHED);
			dev.says.put(e.program("count.frag"), g);
			for (int i = 0; i < 6; ++i) {
				assertEquals(8, frame(e, dev, "a.frag", false));
			}
		}
	}

	// Random plans against the rule: loops that share a number or have
	// their own, files that stand or rest, two outputs, new sizes, pauses.
	private record P(int index, int loop, int steps, boolean frame,
			boolean two, List<In> in) {
		String name() {
			return "p" + index + ".frag";
		}
	}

	private record In(int of, boolean previous, boolean second) {
	}

	private static final int MOST = 5;

	@Test
	public void anyPlansDrawWhatTheRuleSays() {
		for (int seed = 0; seed < 240; ++seed) {
			run(seed, seed % 2 > 0, seed % 4 > 1);
		}
	}

	private static void run(int seed, boolean resizes, boolean standing) {
		var random = new Random(seed);
		int n = 3 + random.nextInt(5);
		var loops = new int[n];
		// Two runs of files side by side.
		int a = random.nextInt(n - 1);
		int b = a + random.nextInt(n - a);
		int c = b + 1;
		int d = c < n ? c + random.nextInt(n - c) : -1;
		for (int i = 0; i < n; ++i) {
			loops[i] = i >= a && i <= b ? 1 : i >= c && i <= d ? 2 : 0;
		}
		boolean shared = random.nextBoolean();
		var graph = new ArrayList<P>();
		for (int i = 0; i < n; ++i) {
			var p = new P(i, loops[i], 1 + random.nextInt(3),
					!standing || random.nextInt(3) > 0, random.nextInt(3) == 0,
					new ArrayList<>());
			for (int k = random.nextInt(4); k > 0; --k) {
				int of = random.nextInt(n);
				boolean previous = of > i || random.nextBoolean() ||
						of == i && p.steps == 1;
				p.in.add(new In(of, previous, random.nextBoolean()));
			}
			graph.add(p);
		}
		for (int i = 0; i < n; ++i) {
			var in = graph.get(i).in;
			for (int k = 0; k < in.size(); ++k) {
				var one = in.get(k);
				in.set(k, new In(one.of, one.previous, one.second &&
						graph.get(one.of).two));
			}
		}
		var files = new ArrayList<String>();
		var main = new StringBuilder("#version 300 es\n");
		for (var p : graph) {
			for (int prev = 0; prev < 2; ++prev) {
				for (int o = 0; o < (p.two ? 2 : 1); ++o) {
					main.append("#pragma se input \"").append(p.name())
							.append('"').append(prev > 0 ? " frame=previous"
							: "").append(p.two ? " output=o" + o : "")
							.append("\nuniform highp sampler2D s")
							.append(p.index).append('_').append(prev)
							.append('_').append(o).append(";\n");
				}
			}
		}
		files.addAll(List.of("main.frag", main + "uniform highp int frame;\n" +
				"out highp vec4 color;\nvoid main() {}\n"));
		var told = new HashSet<Integer>();
		for (var p : graph) {
			var text = new StringBuilder("#version 300 es\n#pragma se pass " +
					"scale=0.5 steps=" + p.steps + "\n");
			if (p.loop > 0 && told.add(p.loop)) {
				text.append("#pragma se loop " + MOST + " turns=\"count" +
						(shared ? 1 : p.loop) + ".frag\"");
				for (var o : graph) {
					if (o != p && o.loop == p.loop) {
						text.append(" \"" + o.name() + "\"");
					}
				}
				text.append('\n');
			}
			for (int k = 0; k < p.in.size(); ++k) {
				var in = p.in.get(k);
				text.append("#pragma se input ").append(in.of == p.index
								? "self" : "\"p" + in.of + ".frag\"")
						.append(in.previous ? " frame=previous" : "")
						.append(graph.get(in.of).two ? " output=o" +
								(in.second ? 1 : 0) : "")
						.append("\nuniform highp sampler2D s").append(k)
						.append(";\n");
			}
			if (p.frame) {
				text.append("uniform highp int frame;\n");
			}
			text.append(p.two ? "layout(location=0) out highp vec4 o0;\n" +
					"layout(location=1) out highp vec4 o1;\n"
					: "out highp vec4 o0;\n");
			files.addAll(List.of(p.name(), text + "void main() {}\n"));
		}
		for (int k = 1; k < 3; ++k) {
			files.addAll(List.of("count" + k + ".frag", lines(
					"#version 300 es", "#pragma se pass size=1x1",
					"uniform highp int frame;", "out highp uint n;",
					"void main() {}")));
		}
		var dev = new Counting();
		dev.random = new Random(seed);
		var e = engine(dev, files.toArray(new String[0]));
		var order = new ArrayList<P>();
		var counters = new int[]{0, -1, -1};
		for (var pass : e.runtime.passes()) {
			String f = pass.pass.target().file().toString();
			for (var p : graph) {
				if (p.name().equals(f)) {
					order.add(p);
				}
			}
			for (int k = 1; k < 3; ++k) {
				if (f.equals("count" + k + ".frag")) {
					counters[k] = pass.program.getId();
				}
			}
		}
		var last = new int[n][2];
		var begun = new int[]{0, 0, 0};
		var turns = new int[]{1, MOST, MOST};
		var newest = turns.clone();
		var flying = List.of(new ArrayList<int[]>(), new ArrayList<int[]>(),
				new ArrayList<int[]>());
		var pictures = new HashMap<Integer, Integer>();
		int frames = 0;
		boolean all = false;
		for (int f = 0; f < 24; ++f) {
			if (resizes && f > 0 && random.nextInt(5) == 0) {
				int w = random.nextBoolean() ? 16 : 24;
				if (w != e.frame.width) {
					e.frame.width = e.frame.surfaceWidth = w;
					e.runtime.resizeTargets(w, 4, e.pipeline, e.diagnostics);
					look(e, graph, pictures);
					all = true;
				}
			}
			var made = new int[]{1, 0, 0};
			for (int k = 1; k < 3; ++k) {
				int greatest = -1;
				while (!flying.get(k).isEmpty() &&
						flying.get(k).get(0)[1] <= f) {
					int number = flying.get(k).remove(0)[0];
					greatest = Math.max(greatest, number);
					newest[k] = Math.min(MOST, number);
				}
				turns[k] = greatest < 0 ? newest[k] : Math.min(MOST, greatest);
				made[k] = all ? MOST : turns[k];
			}
			all = false;
			var says = new int[]{0, random.nextInt(3) == 0 ? 0
					: random.nextInt(7), random.nextInt(8)};
			for (int k = 1; k < 3; ++k) {
				if (counters[k] >= 0) {
					dev.says.put(counters[k], says[k]);
				}
			}
			// The rule.
			var now = new int[n][];
			for (int at = 0, to; at < order.size(); at = to) {
				int loop = order.get(at).loop;
				for (to = at + 1; loop > 0 && to < order.size() &&
						order.get(to).loop == loop; ) {
					++to;
				}
				var before = last.clone();
				int many = loop > 0 ? made[loop] : 1;
				for (int turn = 0; turn < many; ++turn) {
					var drawn = before.clone();
					for (var p : order.subList(at, to)) {
						int[] ran = null;
						for (int run = 0; run < p.steps; ++run) {
							var seen = new ArrayList<Integer>();
							for (var in : p.in) {
								int o = in.second ? 1 : 0;
								boolean member = loop > 0 &&
										graph.get(in.of).loop == loop;
								if (in.of == p.index) {
									seen.add(run > 0 ? ran[o] : in.previous
											? before[in.of][o] : 0);
								} else {
									seen.add((in.previous ? member ? before
											: last : member ? drawn : now)
											[in.of][o]);
								}
							}
							int number = p.frame ? ((loop > 0 ? begun[loop]
									: frames) + turn) * p.steps + run : -1;
							int h = Objects.hash(p.index, number, seen);
							ran = new int[]{h, 31 * h + 1};
						}
						drawn[p.index] = ran;
					}
					before = drawn;
				}
				for (var p : order.subList(at, to)) {
					now[p.index] = before[p.index];
				}
				if (loop > 0) {
					begun[loop] += many;
				}
			}
			var expected = new ArrayList<Integer>();
			for (int i = 0; i < n; ++i) {
				for (int prev = 0; prev < 2; ++prev) {
					for (int o = 0; o < (graph.get(i).two ? 2 : 1); ++o) {
						// With no turn the last is that of before, too.
						expected.add((prev > 0 ? last : now)[i][o]);
					}
				}
			}
			last = now;
			++frames;
			frame(e, dev, "main.frag", false);
			assertEquals("frame " + f + " made " + Arrays.toString(made) +
					" " + graph, expected, look(e, graph, pictures));
			var loopsInOrder = order.stream().map(P::loop).filter(l -> l > 0)
					.distinct().toList();
			var dues = new ArrayList<>(new TreeMap<>(dev.due).values());
			for (int i = 0; i < loopsInOrder.size(); ++i) {
				int l = loopsInOrder.get(i);
				flying.get(l).add(new int[]{says[shared ? 1 : l],
						dues.get(dues.size() - loopsInOrder.size() + i)});
			}
			dev.lastDue = Math.max(dev.lastDue, f + 1);
			if (random.nextInt(3) == 0) {
				--e.frame.frame;
				int keep = dev.due.size();
				dev.frame--;
				frame(e, dev, "main.frag", true);
				dev.frame++;
				++e.frame.frame;
				assertEquals("again " + f + " made " + Arrays.toString(made) +
						" " + graph, expected, look(e, graph, pictures));
				// It said the same number again.
				dues = new ArrayList<>(new TreeMap<>(dev.due).values());
				for (int i = 0; dues.size() > keep &&
						i < loopsInOrder.size(); ++i) {
					int l = loopsInOrder.get(i);
					flying.get(l).add(new int[]{says[shared ? 1 : l],
							dues.get(dues.size() - loopsInOrder.size() + i)});
				}
			}
		}
	}

	private static List<Integer> look(FakeEngine e, List<P> graph,
			Map<Integer, Integer> pictures) {
		var by = new HashMap<Integer, P>();
		for (var p : graph) {
			by.put(e.program(p.name()), p);
		}
		int main = e.program("main.frag");
		List<Integer> shown = null;
		for (var draw : e.device.draws) {
			var into = e.device.attachments.getOrDefault(draw.framebuffer(),
					Map.of());
			if (draw.program() == main) {
				shown = new ArrayList<>();
				for (var p : graph) {
					for (int prev = 0; prev < 2; ++prev) {
						for (int o = 0; o < (p.two ? 2 : 1); ++o) {
							shown.add(pictures.getOrDefault(draw.units().get(
									e.unit("main.frag", "s" + p.index + "_" +
											prev + "_" + o)), 0));
						}
					}
				}
				continue;
			}
			var p = by.get(draw.program());
			if (p == null) {
				if (draw.target() != 0 && !e.device.compares(draw) &&
						!draw.units().isEmpty() && !((Counting) e.device).says
						.containsKey(draw.program())) {
					int from = draw.units().get(e.stretchUnit(draw));
					for (int t : into.values()) {
						pictures.put(t, pictures.getOrDefault(from, 0));
					}
				}
				continue;
			}
			var seen = new ArrayList<Integer>();
			for (int k = 0; k < p.in.size(); ++k) {
				int t = draw.units().get(e.unit(p.name(), "s" + k));
				assertFalse(p.name() + " reads what it draws into",
						into.containsValue(t));
				seen.add(pictures.getOrDefault(t, 0));
			}
			int number = p.frame ? (int) draw.uniforms().get("frame")[0] : -1;
			int h = Objects.hash(p.index, number, seen);
			for (var o : into.entrySet()) {
				pictures.put(o.getValue(), o.getKey() > 0 ? 31 * h + 1 : h);
			}
		}
		e.device.draws.clear();
		return shown;
	}
}
