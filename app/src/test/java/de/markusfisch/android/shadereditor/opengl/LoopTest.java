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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// #pragma se loop: files that are drawn in turns, what each of them reads
// of the others and of itself, and what the build says of a loop that is
// none.
public class LoopTest {
	private static final String MAIN = lines(
			"#pragma se input \"e.frag\"", "uniform sampler2D e;",
			"#pragma se input \"m.frag\"", "uniform sampler2D m;",
			"void main() { gl_FragColor = texture2D(e, vec2(0.0)) + " +
					"texture2D(m, vec2(0.0)); }");
	private static final String E = lines(
			"#pragma se input \"m.frag\" frame=previous",
			"uniform sampler2D m;",
			"#pragma se input self frame=previous", "uniform sampler2D e;",
			"uniform highp int frame;",
			"void main() { gl_FragColor = texture2D(e, vec2(0.0)) + " +
					"texture2D(m, vec2(0.0)) * float(frame); }");
	private static final String M = lines(
			"#pragma se input \"e.frag\"", "uniform sampler2D e;",
			"#pragma se input self frame=previous", "uniform sampler2D m;",
			"void main() { gl_FragColor = texture2D(e, vec2(0.0)) + " +
					"texture2D(m, vec2(0.0)); }");

	@Test
	public void theyAreDrawnInTurnsAndReadTheTurnBefore() {
		var engine = engine(MAIN, "#pragma se loop 3 \"m.frag\"\n" + E, M);
		engine.draw(0);
		engine.draw(1);
		var e = engine.draws("e.frag");
		var m = engine.draws("m.frag");
		assertEquals(6, e.size());
		assertEquals(6, m.size());
		var draws = engine.device.draws;
		for (int turn = 0; turn < 6; ++turn) {
			assertEquals(draws.indexOf(e.get(turn)) + 1,
					draws.indexOf(m.get(turn)));
			assertEquals(turn, (int) e.get(turn).uniforms().get("frame")[0]);
			// The one drawn just before, in this turn.
			assertEquals(e.get(turn).target(), read(engine, m.get(turn),
					"m.frag", "e"));
			if (turn > 0) {
				// The turn before, of the frame before in the first.
				assertEquals(m.get(turn - 1).target(), read(engine,
						e.get(turn), "e.frag", "m"));
				assertEquals(e.get(turn - 1).target(), read(engine,
						e.get(turn), "e.frag", "e"));
			}
		}
		assertEquals(e.get(5).target(), read(engine,
				engine.draws("main.frag").get(1), "main.frag", "e"));
	}

	// Loops with steps and levels, whatever their files read: what the
	// engine draws with its few textures is what it would draw if every
	// draw had one of its own. A picture is a number made of all it reads.
	@Test
	public void anyLoopDrawsWhatItWouldWithATextureForEveryDraw() {
		compareAny(false);
	}

	// The same where a pass says another number of turns in every frame, none
	// too, and the GPU says it some frames late.
	@Test
	public void aLoopMakesTheTurnsThatAPassSays() {
		compareAny(true);
	}

	// Says numbers, each of which arrives when all before it did and some
	// frames later. most tells what the loop is to make then.
	private static final class Late extends FakeGlDevice {
		private final Random random;
		private final List<int[]> looks = new ArrayList<>();
		private final Map<Long, int[]> fences = new HashMap<>();
		private int frame;
		private int next;
		private int turns;
		private int said = -1;

		private Late(int most, int seed) {
			random = new Random(seed);
			turns = most;
		}

		@Override
		String readTexels(int x, int y, int width, int rows, int layout,
				int type, @NonNull java.nio.Buffer buffer) {
			next = said >= 0 ? said : random.nextInt(3) == 0 ? 0
					: random.nextInt(6);
			((java.nio.ByteBuffer) buffer).putInt(0, next);
			return null;
		}

		@Override
		long createFence() {
			long fence = super.createFence();
			var look = new int[]{next, frame + 1 + random.nextInt(3)};
			looks.add(look);
			fences.put(fence, look);
			return fence;
		}

		@Override
		boolean hasPassed(long fence) {
			return fences.get(fence)[1] <= frame;
		}

		// The greatest of what arrived for this frame, else the last said.
		private int turns(int most) {
			int greatest = -1;
			while (!looks.isEmpty() && looks.get(0)[1] <= frame) {
				turns = Math.min(most, looks.remove(0)[0]);
				greatest = Math.max(greatest, turns);
			}
			return greatest < 0 ? turns : greatest;
		}
	}

	private static void compareAny(boolean counted) {
		var random = new Random(7);
		var made = new HashSet<Integer>();
		for (int i = 0; i < 400; ++i) {
			var graph = graph(random);
			var files = files(graph, counted);
			int most = 0;
			for (var p : graph) {
				most = Math.max(most, p.turns);
			}
			var late = new Late(most, i);
			var preparation = prepare(files.toArray(new String[0]));
			assertNotNull(files + " " + preparation.diagnostics(),
					preparation.plan());
			var engine = counted ? new FakeEngine(late, preparation,
					TargetFormats.of(3, "GL_EXT_color_buffer_float"))
					: new FakeEngine(preparation, 3);
			assertNotNull(engine.diagnostics.toString(), engine.runtime);
			engine.resize(8, 8);
			var order = new ArrayList<P>();
			for (var pass : engine.runtime.passes()) {
				for (var p : graph) {
					if (pass.pass.target().file().equals(path(p.name()))) {
						order.add(p);
					}
				}
			}
			var turns = new ArrayList<Integer>();
			var pictures = new HashMap<Integer, int[]>();
			for (int f = 0; f < (counted ? 9 : 4); ++f) {
				late.frame = f;
				turns.add(counted ? late.turns(most) : most);
				made.add(turns.get(f));
				var expected = expected(graph, order, turns);
				engine.draw(f);
				assertEquals(turns + " " + files, expected.get(f),
						drawn(engine, graph, pictures));
				--engine.frame.frame;
				engine.runtime.draw(engine.pipeline, engine.builtins(),
						engine.frame, 0, Playback.Draw.AGAIN, false);
				++engine.frame.frame;
				assertEquals("again " + files, expected.get(f),
						drawn(engine, graph, pictures));
			}
		}
		assertEquals(counted ? Set.of(0, 1, 2, 3, 4) : Set.of(2, 3, 4), made);
	}

	// A pass with what it reads: another or itself, of before or not.
	private record P(int index, int turns, int steps, int levels, boolean up,
			List<In> in) {
		String name() {
			return "p" + index + ".frag";
		}
	}

	private record In(int of, boolean previous) {
	}

	@NonNull
	private static List<P> graph(@NonNull Random random) {
		int n = 2 + random.nextInt(4);
		int from = random.nextInt(n - 1);
		int to = from + 1 + random.nextInt(n - from - 1);
		int turns = 2 + random.nextInt(3);
		var graph = new ArrayList<P>();
		for (int i = 0; i < n; ++i) {
			var p = new P(i, i >= from && i <= to ? turns : 1,
					1 + random.nextInt(3), 1 + random.nextInt(3),
					random.nextBoolean(), new ArrayList<>());
			for (int k = random.nextInt(3); k >= 0; --k) {
				int of = random.nextInt(n);
				boolean previous = of > i || random.nextBoolean() ||
						of == i && p.steps * p.levels == 1;
				p.in.add(new In(of, previous));
			}
			graph.add(p);
		}
		return graph;
	}

	@NonNull
	private static List<String> files(@NonNull List<P> graph,
			boolean counted) {
		var files = new ArrayList<String>();
		var main = new StringBuilder();
		P first = null;
		var others = new StringBuilder();
		for (var p : graph) {
			main.append("#pragma se input \"").append(p.name())
					.append("\"\nuniform sampler2D s").append(p.index)
					.append(";\n");
			if (p.turns > 1) {
				others.append(first != null ? " \"" + p.name() + "\"" : "");
				first = first != null ? first : p;
			}
		}
		files.addAll(List.of("main.frag", main + "void main() {}\n"));
		for (var p : graph) {
			var text = new StringBuilder("#pragma se pass size=8x8 steps=" +
					p.steps + " levels=" + p.levels +
					(p.up ? " order=up" : "") + "\n");
			if (p == first) {
				text.append("#pragma se loop ").append(p.turns)
						.append(counted ? " turns=\"count.frag\"" : "")
						.append(others)
						.append('\n');
			}
			text.append("uniform highp int frame;\n");
			for (int k = 0; k < p.in.size(); ++k) {
				var in = p.in.get(k);
				text.append("#pragma se input ").append(in.of == p.index
								? "self" : "\"p" + in.of + ".frag\"")
						.append(in.previous ? " frame=previous" : "")
						.append("\nuniform sampler2D s").append(k)
						.append(";\n");
			}
			files.addAll(List.of(p.name(), text + "void main() {}\n"));
		}
		files.addAll(List.of("count.frag", COUNT));
		return files;
	}

	// The rule itself: nothing drawn is ever drawn over.
	@NonNull
	private static List<List<Integer>> expected(@NonNull List<P> graph,
			@NonNull List<P> order, @NonNull List<Integer> made) {
		var last = new int[graph.size()][];
		for (var p : graph) {
			last[p.index] = new int[p.levels];
		}
		var shown = new ArrayList<List<Integer>>();
		int begun = 0;
		for (int f = 0; f < made.size(); ++f) {
			var now = new int[graph.size()][];
			for (int at = 0, to; at < order.size(); at = to) {
				boolean loop = order.get(at).turns > 1;
				int turns = loop ? made.get(f) : 1;
				for (to = at + 1; loop && to < order.size() &&
						order.get(to).turns > 1; ) {
					++to;
				}
				var before = last.clone();
				for (int turn = 0; turn < turns; ++turn) {
					var drawn = before.clone();
					for (var p : order.subList(at, to)) {
						var read = new ArrayList<int[]>();
						for (var in : p.in) {
							boolean member = loop &&
									graph.get(in.of).turns > 1;
							read.add(in.of == p.index ? null : in.previous
									? (member ? before : last)[in.of]
									: (member ? drawn : now)[in.of]);
						}
						drawn[p.index] = draw(p, (loop ? begun : f) + turn,
								read,
								before[p.index]);
					}
					before = drawn;
				}
				for (var p : order.subList(at, to)) {
					now[p.index] = before[p.index];
				}
			}
			last = now;
			begun += made.get(f);
			var all = new ArrayList<Integer>();
			for (var levels : now) {
				all.add(Arrays.hashCode(levels));
			}
			shown.add(all);
		}
		return shown;
	}

	// All levels and runs of a turn, the turn-th ever; read has null for what is its own.
	@NonNull
	private static int[] draw(@NonNull P p, int turn,
			@NonNull List<int[]> read, @NonNull int[] before) {
		var mine = new int[p.levels];
		int ran = 0;
		for (int at = 0; at < p.levels; ++at) {
			int level = p.up ? p.levels - 1 - at : at;
			for (int run = 0; run < p.steps; ++run) {
				var seen = new ArrayList<Integer>();
				for (int k = 0; k < p.in.size(); ++k) {
					seen.add(Arrays.hashCode(read.get(k) != null ? read.get(k)
							: new int[]{!p.in.get(k).previous || run > 0
									? ran : before[level]}));
				}
				ran = mine[level] = picture(p.index, level,
						turn * p.steps + run, seen);
			}
		}
		return mine;
	}

	private static int picture(int pass, int level, int frame,
			@NonNull List<Integer> seen) {
		return Objects.hash(pass, level, frame, seen);
	}

	// The same of what was drawn since, by texture and level in pictures,
	// as main.frag sees it.
	@NonNull
	private static List<Integer> drawn(@NonNull FakeEngine engine,
			@NonNull List<P> graph, @NonNull Map<Integer, int[]> pictures) {
		var byProgram = new HashMap<Integer, P>();
		for (var p : graph) {
			byProgram.put(engine.program(p.name()), p);
		}
		var shown = new ArrayList<Integer>();
		for (var draw : engine.device.draws) {
			var p = byProgram.get(draw.program());
			boolean main = draw.program() == engine.program("main.frag");
			for (int k = 0; main && k < graph.size(); ++k) {
				shown.add(seen(engine, draw, "main.frag", "s" + k,
						graph.get(k).levels, pictures));
			}
			if (p == null) {
				continue;
			}
			var seen = new ArrayList<Integer>();
			for (int k = 0; k < p.in.size(); ++k) {
				int of = p.in.get(k).of;
				seen.add(seen(engine, draw, p.name(), "s" + k,
						of == p.index ? 1 : graph.get(of).levels, pictures));
			}
			pictures.computeIfAbsent(draw.target(), t -> new int[3])
					[draw.level()] = picture(p.index, draw.level(),
					(int) draw.uniforms().get("frame")[0], seen);
		}
		engine.device.draws.clear();
		return shown;
	}

	private static int seen(@NonNull FakeEngine engine,
			@NonNull FakeGlDevice.Draw draw, @NonNull String file,
			@NonNull String sampler, int levels,
			@NonNull Map<Integer, int[]> pictures) {
		int unit = engine.unit(file, sampler);
		int texture = draw.units().get(unit);
		var range = draw.read().get(unit);
		int first = range != null ? Integer.parseInt(range.split("-")[0]) : 0;
		assertFalse(file + " reads what it draws into",
				texture == draw.target() && draw.level() >= first &&
						draw.level() < first + levels);
		return Arrays.hashCode(Arrays.copyOfRange(pictures.getOrDefault(
				texture, new int[3]), first, first + levels));
	}

	// The frame, the turn before, the one drawn and one for the runs: only
	// what is read costs a texture.
	@Test
	public void aPassHoldsNoMoreThanIsRead() {
		String loop = "#pragma se loop 4 \"m.frag\"\n";
		assertEquals(Set.of(3), textures(loop + E, M, "e.frag"));
		assertEquals(Set.of(3), textures(loop + E, M, "m.frag"));
		// Read in its own turn alone.
		String plain = lines("#pragma se input \"m.frag\" frame=previous",
				"uniform sampler2D m;",
				"void main() { gl_FragColor = texture2D(m, vec2(0.0)); }");
		assertEquals(Set.of(1), textures(loop + plain, M, "e.frag"));
		// Runs that read one another take turns with the turn before,
		assertEquals(Set.of(3), textures(loop + "#pragma se pass steps=2\n" +
				E, M, "e.frag"));
		// unless a file drawn after it reads that.
		assertEquals(Set.of(4), textures(loop + "#pragma se pass steps=2\n" +
				E, M.replace("\"e.frag\"", "\"e.frag\" frame=previous"),
				"e.frag"));
	}

	@NonNull
	private static Set<Integer> textures(@NonNull String e,
			@NonNull String m, @NonNull String file) {
		var engine = engine(MAIN, e, m);
		for (int i = 0; i < 6; ++i) {
			engine.draw(i);
		}
		var textures = new HashSet<Integer>();
		for (var draw : engine.draws(file)) {
			textures.add(draw.target());
		}
		return Set.of(textures.size());
	}

	@Test
	public void withFpsAllAreHeldOrDrawn() {
		String fps = "#pragma se pass fps=30\n";
		var engine = engine(MAIN, fps + "#pragma se loop 2 \"m.frag\"\n" + E,
				fps + M);
		engine.frame.timeDelta = 1f / 60f;
		for (int i = 0; i < 6; ++i) {
			engine.draw(i / 60f);
		}
		assertEquals(6, engine.draws("e.frag").size());
		assertEquals(6, engine.draws("m.frag").size());
	}

	@Test
	public void whatIsNoLoopIsSaidAtItsLine() {
		assertErrors(E, "#pragma se loop 8", "A loop is of several files, " +
				"name the others; to run this pass alone 8 times write " +
				"#pragma se pass steps=8");
		assertErrors(E, "#pragma se loop \"m.frag\"", "#pragma se loop needs " +
				"a number of turns and the files that take turns with this " +
				"one, for example #pragma se loop 8 \"magnetic.frag\"");
		assertErrors(E, "#pragma se loop 1 \"m.frag\"", "A loop has at least " +
				"2 and at most 64 turns, not 1");
		assertErrors(E, "#pragma se loop 65 \"m.frag\"", "A loop has at " +
				"least 2 and at most 64 turns, not 65");
		assertErrors(E, "#pragma se loop 2 \"e.frag\" \"m.frag\"", "This file " +
				"is in its loop by itself, remove \"e.frag\"");
		assertErrors(E, "#pragma se loop 2 \"m.frag\" \"m.frag\"", "m.frag is " +
				"named twice, but has one turn after the other; to run it 2 " +
				"times in each write #pragma se pass steps=2 there");
		assertErrors(E, "#pragma se loop 2 \"n.frag\"", "File not found: " +
				"n.frag");
		assertErrors(E, "#pragma se loop 64 \"m.frag\"\n" +
				"#pragma se pass steps=16", "The passes of this build would " +
				"run more than 1024 times a frame; lower steps=, levels= or " +
				"the turns of a loop, here or in another pass");
		assertErrors(E, "#pragma se loop 2 \"m.frag\"\n" +
				"#pragma se pass fps=30", "The files of a loop are drawn " +
				"together, write the same fps= in e.frag and m.frag");
	}

	@Test
	public void aLoopIsSaidOnce() {
		var preparation = prepare("main.frag", MAIN, "e.frag",
				"#pragma se loop 2 \"m.frag\"\n" + E, "m.frag",
				"#pragma se loop 2 \"e.frag\"\n" + M);
		assertEquals(List.of("m.frag:1: m.frag takes turns in the loop on " +
						"e.frag:1 already; a loop is said once, in one of " +
						"its files"),
				texts(preparation.diagnostics()));
	}

	// The passes of a loop are drawn one right after the other, so nothing
	// that is no part of it can come between.
	@Test
	public void whatIsDrawnBetweenBelongsToIt() {
		String x = lines("#pragma se input \"e.frag\"", "uniform sampler2D e;",
				"void main() { gl_FragColor = texture2D(e, vec2(0.0)); }");
		var preparation = prepare("main.frag", MAIN, "e.frag",
				"#pragma se loop 2 \"m.frag\"\n" + E, "m.frag",
				M.replace("e.frag", "x.frag"), "x.frag", x);
		var texts = texts(preparation.diagnostics());
		assertEquals(texts.toString(), 1, texts.size());
		assertTrue(texts.get(0), texts.get(0).contains("Drawn between two " +
				"files of a loop, name it in the loop too, or read one of " +
				"them with frame=previous"));
		assertNotNull(prepare("main.frag", MAIN, "e.frag",
				"#pragma se loop 2 \"m.frag\" \"x.frag\"\n" + E, "m.frag",
				M.replace("e.frag", "x.frag"), "x.frag", x).plan());
	}

	// One that runs by itself may not read all of them.
	@Test
	public void whatNothingReadsTakesNoTurns() {
		var plan = prepare("main.frag", "#pragma se loop 4 \"m.frag\"\n" +
				lines("#pragma se input self frame=previous",
						"uniform sampler2D s;",
						"void main() { gl_FragColor = texture2D(s, " +
								"vec2(0.0)); }"), "m.frag", M).plan();
		assertNotNull(plan);
		assertEquals(1, plan.passes().size());
		assertEquals(4, plan.passes().get(0).runs());
	}

	@Test
	public void turnsThatAreAllTheSameAreWarnedOf() {
		var preparation = prepare("main.frag", MAIN, "e.frag",
				"#pragma se loop 2 \"m.frag\"\nvoid main() { " +
						"gl_FragColor = vec4(1.0); }\n", "m.frag", lines(
						"#pragma se input \"e.frag\"", "uniform sampler2D e;",
						"void main() { gl_FragColor = texture2D(e, " +
								"vec2(0.0)); }"));
		assertNotNull(preparation.plan());
		assertEquals(List.of("e.frag:1: Every turn draws what the one before " +
						"did, because no file of the loop reads another or " +
						"itself with frame=previous"),
				texts(preparation.diagnostics()));
		// Not beside an error, which may be why.
		var missing = texts(prepare("main.frag", MAIN, "e.frag",
				"#pragma se loop 2 \"m.frag\"\nvoid main() { }\n", "m.frag",
				"#pragma se input \"gone.frag\" frame=previous\n" +
						"uniform sampler2D g;\nvoid main() { }\n")
				.diagnostics());
		assertEquals(missing.toString(), 1, missing.size());
		assertTrue(missing.get(0).contains("File not found: gone.frag"));
	}

	private static final String COUNT = lines("#version 300 es",
			"#pragma se pass size=1x1", "uniform highp int frame;",
			"out highp uint turns;",
			"void main() { turns = uint(frame & 1); }");

	private static FakeEngine counted(@NonNull FakeGlDevice device,
			@NonNull String line, @NonNull String pass) {
		var preparation = prepare("main.frag", MAIN, "e.frag",
				pass + line + "\n" + E, "m.frag", pass + M, "count.frag", COUNT);
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		assertEquals(List.of(), texts(preparation.diagnostics()));
		var engine = new FakeEngine(device, preparation, TargetFormats.of(3,
				"GL_EXT_color_buffer_float"));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}

	// How many turns the next frame makes, or this one once more.
	private static int turns(@NonNull FakeEngine engine, boolean again) {
		engine.device.draws.clear();
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				0, again ? Playback.Draw.AGAIN : Playback.Draw.FRAME, false);
		assertEquals(engine.draws("e.frag").size(),
				engine.draws("m.frag").size());
		return engine.draws("m.frag").size();
	}

	// Says what it is told, at once or when it is let.
	private static final class Said extends FakeGlDevice {
		private int turns;

		@Override
		String readTexels(int x, int y, int width, int rows, int layout,
				int type, @NonNull java.nio.Buffer buffer) {
			((java.nio.ByteBuffer) buffer).putInt(0, turns);
			return null;
		}
	}

	private static final String LOOP =
			"#pragma se loop 8 turns=\"count.frag\" \"m.frag\"";

	@Test
	public void itMakesTheMostUntilTheNumberIsThereAndLosesNone() {
		for (boolean copies : new boolean[]{true, false}) {
			var device = new Said();
			device.copiesTexels = copies;
			device.fencesPass = !copies;
			var engine = counted(device, LOOP, "");
			assertEquals(8, turns(engine, false));
			if (copies) {
				assertEquals(8, turns(engine, false));
				assertTrue(engine.runtime.holds());
				device.fencesPass = true;
			}
			assertEquals(0, turns(engine, false));
			assertFalse(engine.runtime.holds() && !copies);
			device.turns = 5;
			assertEquals(0, turns(engine, false));
			assertTrue(engine.runtime.holds());
			device.turns = -1;
			assertEquals(5, turns(engine, false));
			device.turns = 0;
			assertEquals(8, turns(engine, false));
			assertEquals(0, turns(engine, false));
			// A wish of one frame, while the GPU is late.
			device.fencesPass = !copies;
			device.turns = 3;
			assertEquals(0, turns(engine, false));
			device.turns = 0;
			assertEquals(copies ? 0 : 3, turns(engine, false));
			device.fencesPass = true;
			assertEquals(copies ? 3 : 0, turns(engine, false));
			assertEquals(0, turns(engine, false));
			// A tuned number under a pause, then the same once more.
			assertEquals(0, turns(engine, true));
			engine.runtime.drawAll();
			assertEquals(8, turns(engine, true));
			assertEquals(8, turns(engine, true));
			assertEquals(0, turns(engine, false));
			engine.runtime.drawAll();
			assertEquals(8, turns(engine, false));
			assertEquals(0, turns(engine, false));
			engine.runtime.restart();
			assertEquals(8, turns(engine, false));
			engine.runtime.release();
			assertTrue(device.readBuffers.isEmpty());
		}
	}

	// A number said while fps= holds the loop waits for its draw, in
	// whichever frame between two of them it comes. One of no turn is due
	// until it makes one, so this one always makes some.
	@Test
	public void aNumberWaitsForALoopThatFpsHolds() {
		for (int at = 3; at < 9; ++at) {
			var device = new Said();
			var engine = counted(device, LOOP, "#pragma se pass fps=20\n");
			engine.frame.timeDelta = 1f / 60f;
			assertEquals(8, turns(engine, false));
			int most = 0;
			for (int i = 0; i < 15; ++i) {
				device.turns = i == at ? 4 : 1;
				most = Math.max(most, turns(engine, false));
			}
			assertEquals("said in frame " + at, 4, most);
		}
	}

	@Test
	public void aFileAloneAndOneTurnMayBeCounted() {
		var plan = prepare("main.frag",
				"#pragma se loop 1 turns=\"count.frag\"\n" + lines(
						"#pragma se input self frame=previous",
						"uniform sampler2D s;",
						"void main() { gl_FragColor = texture2D(s, " +
								"vec2(0.0)); }"), "count.frag", COUNT);
		assertEquals(List.of(), texts(plan.diagnostics()));
		var device = new Said();
		var engine = new FakeEngine(device, plan, TargetFormats.of(3, ""));
		engine.resize(8, 4);
		for (int i = 0; i < 4; ++i) {
			engine.draw(i);
		}
		assertEquals(1, engine.draws("main.frag").size());
		assertEquals(4, engine.presented().size());
	}

	@Test
	public void whatSaysNoNumberIsToldAtTheLine() {
		String none = "e.frag:1: turns= needs another pass of one pixel, " +
				"size=1x1, outside of the loop, with one output, out highp " +
				"uint: how many turns it makes. ";
		for (var count : List.of(COUNT.replace("1x1", "2x1"),
				COUNT.replace("uint turns", "uvec2 turns")
						.replace("uint(", "uvec2("),
				COUNT.replace("uint turns", "vec4 turns")
						.replace("uint(", "vec4("))) {
			assertEquals(List.of(none + "count.frag is none"), texts(prepare(
					"main.frag", MAIN, "e.frag", LOOP + "\n" + E, "m.frag", M,
					"count.frag", count).diagnostics()));
		}
		assertErrors(E, "#pragma se loop 8 turns=\"m.frag\" \"m.frag\"",
				none.substring(10) + "m.frag is none");
		assertErrors(E, "#pragma se loop 8 turns=\"e.frag\" \"m.frag\"",
				none.substring(10) + "e.frag is none");
		assertErrors(E, "#pragma se loop 8 turns=\"n.frag\" \"m.frag\"",
				"File not found: n.frag");
		assertErrors(E, "#pragma se loop 0 turns=\"n.frag\" \"m.frag\"",
				"A loop has at least 1 and at most 64 turns, not 0");
	}

	private static int read(@NonNull FakeEngine engine,
			@NonNull FakeGlDevice.Draw draw, @NonNull String file,
			@NonNull String sampler) {
		int texture = draw.units().get(engine.unit(file, sampler));
		assertNotEquals(draw.target(), texture);
		return texture;
	}

	private static void assertErrors(@NonNull String e, @NonNull String line,
			@NonNull String message) {
		var texts = texts(prepare("main.frag", MAIN, "e.frag",
				line + "\n" + e, "m.frag", M).diagnostics());
		assertEquals(1, texts.size());
		assertTrue(texts.toString(), texts.get(0).matches("e.frag:[12]: .*") &&
				texts.get(0).endsWith(": " + message));
	}

	@NonNull
	private static List<String> texts(@NonNull List<ProjectDiagnostic> all) {
		return all.stream().map(d -> d.file() + ":" + d.line() + ": " +
				d.message()).toList();
	}

	@NonNull
	private static FakeEngine engine(@NonNull String main, @NonNull String e,
			@NonNull String m) {
		var engine = new FakeEngine(prepare("main.frag", main, "e.frag", e,
				"m.frag", m), 3);
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		engine.resize(8, 4);
		return engine;
	}
}
