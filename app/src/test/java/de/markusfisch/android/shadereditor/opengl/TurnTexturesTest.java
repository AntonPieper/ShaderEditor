package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES30;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectLimits;

// Passes that draw into the same textures in turn (TurnTextures): no
// picture may be another for it, whoever looks, and less memory is used.
public class TurnTexturesTest {
	private static final TargetFormats ALL = TargetFormats.of(3,
			"GL_EXT_color_buffer_float GL_EXT_color_buffer_half_float");

	// Counts the bytes of the textures that are there.
	private static final class Device extends FakeGlDevice {
		private static final Map<Integer, Integer> BYTES = Map.of(
				GLES30.GL_RGBA, 4, GLES30.GL_RGBA8, 4, GLES30.GL_RG16F, 4,
				GLES30.GL_RGBA16F, 8, GLES30.GL_RGBA32F, 16,
				GLES30.GL_R32F, 4, GLES30.GL_R8, 1, GLES30.GL_RG8, 2,
				GLES30.GL_RGBA32UI, 16);
		private final Map<Integer, Long> bytes = new HashMap<>();
		private boolean full;

		@Override
		String allocateTexture2D(@NonNull GlTexture2D texture, int width,
				int height, int internalFormat, int layout, int type) {
			failAt = full ? "allocateTexture2D" : failAt;
			bytes.put(texture.getId(), (long) width * height *
					BYTES.get(internalFormat));
			return super.allocateTexture2D(texture, width, height,
					internalFormat, layout, type);
		}

		@Override
		String allocateLevels(@NonNull GlTexture2D texture, int width,
				int height, int levels, int internalFormat) {
			long sum = 0;
			for (int l = 0; l < levels; ++l) {
				sum += (long) Math.max(1, width >> l) *
						Math.max(1, height >> l) * BYTES.get(internalFormat);
			}
			bytes.put(texture.getId(), sum);
			return super.allocateLevels(texture, width, height, levels,
					internalFormat);
		}

		long held() {
			long held = 0;
			for (var texture : bytes.entrySet()) {
				held += live.contains(texture.getKey()) ? texture.getValue()
						: 0;
			}
			return held;
		}
	}

	// What each level of each texture holds, as a number made of all that
	// was read for it.
	private static final class Pictures {
		private final FakeEngine engine;
		private final Map<Integer, int[]> held = new HashMap<>();
		private final Map<Integer, Integer> passes = new HashMap<>();
		private int main;

		private Pictures(@NonNull FakeEngine engine) {
			this.engine = engine;
			for (int i = 0; i < engine.runtime.passes().size(); ++i) {
				passes.put(engine.runtime.passes().get(i).program.getId(), i);
			}
		}

		private int seen(int texture, String range, int levels) {
			int first = range == null ? 0
					: Integer.parseInt(range.split("-")[0]);
			return Arrays.hashCode(Arrays.copyOfRange(held.getOrDefault(
					texture, new int[4]), first,
					range != null && range.equals(first + "-" + first)
							? first + 1 : levels));
		}

		// Follows what was drawn since.
		private void follow() {
			for (var draw : engine.device.draws) {
				var pass = passes.get(draw.program());
				if (pass == null && draw.target() == 0 ||
						engine.device.compares(draw)) {
					continue;
				}
				int picture = 0;
				if (pass == null) {
					picture = seen(draw.units().get(engine.stretchUnit(draw)),
							"0-0", 1);
				} else {
					var linked = engine.runtime.passes().get(pass);
					picture = Objects.hash(linked.pass.target().file(),
							draw.level(), draw.viewport(), Arrays.hashCode(
							draw.uniforms().get("frame")), Arrays.hashCode(
							draw.uniforms().get("time")));
					for (var binding : linked.bindings.passes) {
						int unit = engine.unit(linked.pass.target().file()
								.toString(), binding.input().uniform());
						int texture = draw.units().get(unit);
						assertTrue("reads what it draws into", texture !=
								draw.target() || draw.target() == 0 ||
								!(draw.level() + "-" + draw.level()).equals(
										draw.read().get(unit)) &&
										draw.read().get(unit) != null);
						picture = 31 * picture + seen(texture,
								draw.read().get(unit), 4);
					}
				}
				if (pass != null && pass == engine.runtime.shown(null)) {
					main = picture;
				}
				var into = engine.device.attachments.getOrDefault(
						draw.framebuffer(), Map.of());
				for (var output : into.entrySet()) {
					held.computeIfAbsent(output.getValue(), t -> new int[4])
							[draw.level()] = picture + (pass != null
							? output.getKey() : 0);
				}
			}
			engine.device.draws.clear();
		}

		// The picture of every pass, as the sheet reads them.
		@NonNull
		private Map<String, Integer> looked() {
			var sources = new PassInspector.Sources();
			// The frame drawn last, before the engine counts it up.
			--engine.frame.frame;
			engine.runtime.lastFrames(sources);
			++engine.frame.frame;
			follow();
			var looked = new HashMap<String, Integer>();
			for (int i = 0; i < sources.size(); ++i) {
				var source = sources.get(i);
				looked.put(source.file + " " + source.location,
						seen(source.texture.getId(), "0-0", 1));
			}
			return looked;
		}
	}

	private static final String[] FORMATS = {"", "format=rgba16f",
			"format=rg16f", "uvec4"};

	// Any graph on ES 2.0 or 3.0; whole and levels only on the second.
	@NonNull
	static String[] graph(@NonNull Random random, boolean es3) {
		int n = 3 + random.nextInt(8);
		int loop = random.nextInt(3) == 0 ? random.nextInt(n - 1) : -1;
		var outputs = new int[n];
		var whole = new boolean[n];
		var files = new ArrayList<String>();
		for (int i = 0; i < n; ++i) {
			int kind = es3 ? random.nextInt(FORMATS.length) : 0;
			whole[i] = kind == 3;
			outputs[i] = es3 && random.nextInt(4) == 0 ? 2 : 1;
		}
		var main = new StringBuilder(es3 ? "#version 300 es\n" : "");
		for (int i = 0; i <= n; ++i) {
			var text = i == n ? main : new StringBuilder(es3
					? "#version 300 es\n" : "");
			int steps = random.nextInt(4) == 0 ? 2 : 1;
			int levels = es3 && random.nextInt(4) == 0 ? 3 : 1;
			if (i < n) {
				text.append("#pragma se pass size=").append(
						random.nextBoolean() ? "8x8" : "16x4").append(
						" steps=" + steps + " levels=" + levels).append(
						random.nextInt(6) == 0 && i != loop && i != loop + 1
								? " fps=30" : "").append('\n');
				if (i == loop) {
					text.append("#pragma se loop 2 \"p" + (i + 1) +
							".frag\"\n");
				}
			}
			if (random.nextInt(4) > 0) {
				text.append("uniform highp int frame;\n");
			}
			if (random.nextBoolean()) {
				text.append("uniform highp float time;\n");
			}
			// Each is read by the next or the running one, some by more.
			int reads = i == n ? 1 + random.nextInt(2) : random.nextInt(3);
			for (int k = 0; k <= reads; ++k) {
				int of = k == 0 && i > 0 ? i - 1 : random.nextInt(n);
				boolean before = of > i || of == i && steps * levels == 1 ||
						random.nextInt(4) == 0;
				text.append("#pragma se input ").append(of == i ? "self"
						: "\"p" + of + ".frag\"").append(before
						? " frame=previous" : "").append(outputs[of] > 1
						? " output=" + (random.nextBoolean() ? "a" : "b") : "")
						.append("\nuniform highp ").append(whole[of] ? "u" : "")
						.append("sampler2D s").append(k).append(";\n");
			}
			if (i == n) {
				break;
			}
			for (int o = 0; es3 && o < outputs[i]; ++o) {
				text.append(outputs[i] > 1 ? "layout(location=" + o + ") "
						: "").append("out highp ").append(whole[i] ? "uvec4 "
						: "vec4 ").append(o == 0 ? "a" : "b").append(";\n");
			}
			files.addAll(List.of("p" + i + ".frag", text +
					"void main() {}\n"));
		}
		files.addAll(List.of("main.frag", main + (es3
				? "out highp vec4 color;\n" : "") + "void main() {}\n"));
		return files.toArray(new String[0]);
	}

	@Test
	public void everyPictureIsTheSameWithTexturesOfOnesOwn() {
		var random = new Random(11);
		int saved = 0;
		int made = 0;
		for (int i = 0; i < 1500; ++i) {
			boolean es3 = random.nextInt(4) > 0;
			var files = graph(random, es3);
			var preparation = prepare(files);
			if (preparation.plan() == null) {
				// Between two files of a loop, or a circle.
				continue;
			}
			++made;
			var said = String.join("\n", files);
			var own = new Pictures(engine(preparation, es3, new Device()));
			var turns = new Pictures(engine(preparation, es3, new Device()));
			boolean whole = said.contains("uvec4");
			own.engine.resize(8, 8);
			turns.engine.resize(8, 8);
			long held = ((Device) turns.engine.device).held();
			assertEquals(said, held, turns.engine.runtime.memory().sum());
			own.engine.runtime.arrange(true);
			// The sum is as if nobody looked, the files are apart.
			var memory = own.engine.runtime.memory();
			assertEquals(said, held, memory.sum());
			long all = 0;
			for (long bytes : memory.files().values()) {
				all += bytes;
			}
			assertEquals(said, ((Device) own.engine.device).held(), all);
			saved += ((Device) turns.engine.device).held() <
					((Device) own.engine.device).held() ? 1 : 0;
			// Drawn watched, no two passes share one.
			for (int f = 0; f < 6; ++f) {
				int what = f == 0 ? 0 : random.nextInt(8);
				boolean again = what == 1;
				boolean watched = random.nextInt(3) == 0;
				for (var one : List.of(own, turns)) {
					var engine = one.engine;
					engine.frame.time = f;
					engine.frame.timeDelta = 1f / 60f;
					if (what == 2) {
						engine.runtime.restart();
					} else if (what == 3 && !whole) {
						engine.runtime.resizeTargets(24, 16, engine.pipeline,
								engine.diagnostics);
					}
					engine.frame.frame -= again ? 1 : 0;
					engine.runtime.draw(engine.pipeline, engine.builtins(),
							engine.frame, engine.runtime.shown(null), again
									? Playback.Draw.AGAIN
									: Playback.Draw.FRAME,
							one == own || watched);
					++engine.frame.frame;
					one.follow();
				}
				assertEquals(said, own.main, turns.main);
				if (random.nextInt(3) == 0) {
					assertEquals(said, own.looked(), turns.looked());
				}
			}
		}
		assertTrue(made + " made", made > 1000);
		assertTrue(saved + " saved of " + made, saved > 200);
	}

	// Out of sight one of two alike lets go of what it can make again: back,
	// every pass has the picture it had, whatever is drawn next.
	@Test
	public void everyPictureIsTheSameAfterItWasLetGo() {
		var random = new Random(5);
		int made = 0;
		int freed = 0;
		for (int i = 0; i < 1500; ++i) {
			boolean es3 = random.nextInt(4) > 0;
			var files = graph(random, es3);
			var preparation = prepare(files);
			if (preparation.plan() == null) {
				continue;
			}
			++made;
			var said = String.join("\n", files);
			var stays = new Pictures(engine(preparation, es3, new Device()));
			var goes = new Pictures(engine(preparation, es3, new Device()));
			var device = (Device) goes.engine.device;
			stays.engine.resize(8, 8);
			goes.engine.resize(8, 8);
			for (int f = 0; f < 6; ++f) {
				boolean again = f > 0 && random.nextInt(4) == 0;
				boolean watched = random.nextInt(3) == 0;
				for (var one : List.of(stays, goes)) {
					var engine = one.engine;
					engine.frame.time = f;
					engine.frame.timeDelta = 1f / 60f;
					engine.frame.frame -= again ? 1 : 0;
					engine.runtime.draw(engine.pipeline, engine.builtins(),
							engine.frame, engine.runtime.shown(null), again
									? Playback.Draw.AGAIN
									: Playback.Draw.FRAME, watched);
					one.follow();
					long held = device.held();
					if (one == goes) {
						engine.runtime.letGo(engine.runtime.shown(null));
						freed += device.held() < held ? 1 : 0;
						assertTrue(engine.runtime.getBack(true, null));
						assertEquals(said, held, device.held());
						one.follow();
					}
					++engine.frame.frame;
				}
				assertEquals(said, stays.main, goes.main);
				if (random.nextInt(2) == 0) {
					assertEquals(said, stays.looked(), goes.looked());
				}
			}
			goes.engine.runtime.letGo(goes.engine.runtime.shown(null));
			goes.engine.runtime.release();
			assertEquals(said, 0, device.held());
		}
		assertTrue(made + " made", made > 1000);
		assertTrue(freed + " freed of " + made, freed > made);
	}

	// The tick of a world of 768x1408 cells: name, outputs, what it reads
	// of this frame and of the one before, and whether its runs take turns.
	private static final String[] TICK = {
			"react|c0:half32,c1:half32,c2:half32,gas:half32||gather.c0,ga" +
					"ther.c1,gather.c2,gasgo.gas|1",
			"four|a:q16,b:q16,c:q16,d:q16|react.c0,react.c1,react.c2,reac" +
					"t.gas||0",
			"token|t:half32,w:half1|react.c0,react.c1,react.c2,react.gas," +
					"four.a,four.b,four.c,four.d||0",
			"segg0|o:quarter32|token.t,token.w||0",
			"upg0|o:up0|segg0.o||0",
			"endsg0|o:up0|upg0.o||0",
			"farg0|o:quarter32|segg0.o,endsg0.o,token.t,token.w||0",
			"gog0|t:half32,w:half1|token.t,token.w,farg0.o||0",
			"segg1|o:quarter32|gog0.t,gog0.w||0",
			"upg1|o:up1|segg1.o||0",
			"endsg1|o:up1|upg1.o||0",
			"farg1|o:quarter32|segg1.o,endsg1.o,gog0.t,gog0.w||0",
			"gasgo|gas:half32|react.gas,gog0.t,gog0.w,farg1.o||0",
			"fprep|a:quarter32,b:quarter32,c:quarter32,d:quarter32|react." +
					"c0,react.c1||0",
			"fdown|o:pyr|fprep.a,fprep.b,fprep.c,fprep.d|fadd.a,fadd.b|0",
			"fup|o:pyr1|fdown.o||1",
			"fadd|a:quarter32,b:quarter32|fprep.a,fprep.b,fprep.c,fprep.d" +
					",fup.o|fadd.a,fadd.b|0",
			"push|a:h16,b:hrg,h:h16|react.c0,react.c1,fadd.a,fadd.b,fprep" +
					".a,fprep.b,fprep.c,fprep.d||0",
			"down2|a:pyr2,b:pyr3|push.a,push.b,push.h||0",
			"lift|o:pyr4|down2.a,down2.b,push.a,push.b,push.h||1",
			"rubbed|c0:half32,c1:half32,t:half32,w:half1|react.c0,react.c" +
					"1,push.a,push.b,push.h,lift.o,fadd.a,fadd.b,fprep.a,fprep.b," +
					"fprep.c,fprep.d||0",
			"seg0|o:quarter32|rubbed.t,rubbed.w||0",
			"up0|o:up0|seg0.o||0",
			"ends0|o:up0|up0.o||0",
			"far0|o:quarter32|seg0.o,ends0.o,rubbed.t,rubbed.w||0",
			"go0|t:half32,w:half1|rubbed.t,rubbed.w,far0.o||0",
			"seg1|o:quarter32|go0.t,go0.w||0",
			"up1|o:up1|seg1.o||0",
			"ends1|o:up1|up1.o||0",
			"far1|o:quarter32|seg1.o,ends1.o,go0.t,go0.w||0",
			"go1|t:half32,w:half1|go0.t,go0.w,far1.o||0",
			"seg2|o:quarter32|go1.t,go1.w||0",
			"up2|o:up0|seg2.o||0",
			"ends2|o:up0|up2.o||0",
			"far2|o:quarter32|seg2.o,ends2.o,go1.t,go1.w||0",
			"go2|t:half32,w:half1|go1.t,go1.w,far2.o||0",
			"seg3|o:quarter32|go2.t,go2.w||0",
			"up3|o:up1|seg3.o||0",
			"ends3|o:up1|up3.o||0",
			"far3|o:quarter32|seg3.o,ends3.o,go2.t,go2.w||0",
			"gather|c0:half32,c1:half32,c2:half32|rubbed.c0,rubbed.c1,rea" +
					"ct.c2,go2.t,go2.w,far3.o||0",
			"main|o:screen|gather.c0,gather.c1,gather.c2,gasgo.gas,react." +
					"gas||0"};
	// Its format and the share of the world it is as large as.
	private static final Map<String, String> KINDS = Map.of(
			"half32", "rgba32f .5", "half1", "rgba8 .5", "quarter32",
			"rgba32f .25", "q16", "rgba16f .25", "up0", "rgba32f .125",
			"up1", "rgba32f .125", "h16", "rgba16f .5", "hrg", "rg16f .5",
			"screen", "rgba8 1");
	private static final Map<String, String> PYRAMIDS = Map.of(
			"pyr", "rgba16f .25", "pyr1", "rg16f .25", "pyr2",
			"rgba16f .25", "pyr3", "rg16f .25", "pyr4", "rg16f .5");

	@NonNull
	private static Preparation tick() {
		var files = new ArrayList<String>(List.of("matter.frag",
				"#pragma se pass size=768x1408\nvoid main() {}\n"));
		for (String row : TICK) {
			var part = row.split("\\|");
			var out = new StringBuilder();
			String size = null;
			boolean levels = false;
			int location = 0;
			for (String output : part[1].split(",")) {
				var said = output.split(":");
				levels = PYRAMIDS.containsKey(said[1]);
				var kind = (levels ? PYRAMIDS : KINDS).get(said[1])
						.split(" ");
				size = kind[1];
				out.append("#pragma se output format=").append(kind[0])
						.append("\nlayout(location=").append(location++)
						.append(") out highp vec4 ").append(said[0])
						.append(";\n");
			}
			var in = new StringBuilder();
			for (int f = 2; f < 4; ++f) {
				for (String read : part[f].isEmpty() ? new String[0]
						: part[f].split(",")) {
					var of = read.split("\\.");
					in.append("#pragma se input ").append(
							of[0].equals(part[0]) ? "self"
									: "\"" + of[0] + ".frag\"")
							.append(" output=").append(of[1]).append(f == 3
							? " frame=previous" : "").append(
							"\nuniform highp sampler2D s").append(in.length())
							.append(";\n");
				}
			}
			if (part[4].equals("1")) {
				in.append("#pragma se input self output=").append(
						part[1].split(":")[0]).append(
						"\nuniform highp sampler2D own;\n");
			}
			files.addAll(List.of(part[0] + ".frag", lines("#version 300 es",
					"#pragma se pass size=\"matter.frag\" scale=" + size +
							(levels ? " levels=8" : "") +
							(part[4].equals("1") ? " steps=2" : ""),
					"uniform highp float time;", in + "" + out,
					"void main() {}")));
		}
		return prepare(files.toArray(new String[0]));
	}

	// Of 152 MB with a texture for each, 98: what a past keeps, and the most
	// that is read at once.
	@Test
	public void aTickOfManyPassesNeedsTwoThirdsOfTheMemory() {
		var preparation = tick();
		assertNotNull(preparation.diagnostics().toString(),
				preparation.plan());
		var device = new Device();
		var engine = engine(preparation, true, device);
		engine.resize(8, 8);
		long turns = device.held();
		draw(engine, true);
		long own = device.held();
		assertTrue(turns + " of " + own, turns * 100 < own * 70);
		// Given back once nobody looks.
		draw(engine, false);
		assertEquals(turns, device.held());
		engine.runtime.release();
		assertEquals(0, device.held());
	}

	private static void draw(@NonNull FakeEngine engine, boolean watched) {
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), Playback.Draw.FRAME, watched);
		++engine.frame.frame;
	}

	private static final Preparation CHAIN = prepare(
			"main.frag", pass("a.frag"), "a.frag", pass("b.frag"),
			"b.frag", pass("c.frag"), "c.frag", pass("d.frag"),
			"d.frag", "uniform highp float time;\nvoid main() {}\n");

	private static String pass(@NonNull String read) {
		return lines("#pragma se input \"" + read + "\"",
				"uniform sampler2D s;", "void main() {}");
	}

	private static int target(@NonNull FakeEngine engine,
			@NonNull String file) {
		var draws = engine.draws(file);
		return draws.get(draws.size() - 1).target();
	}

	@Test
	public void aTextureServesAgainOnceItsReaderHasDrawn() {
		var engine = engine(CHAIN, false, new Device());
		engine.resize(8, 8);
		draw(engine, false);
		assertEquals(target(engine, "d.frag"), target(engine, "b.frag"));
		assertEquals(target(engine, "c.frag"), target(engine, "a.frag"));
		assertEquals(3 * 8 * 8 * 4, ((Device) engine.device).held());
		assertNotNull(engine.runtime.lastOf(path("d.frag")));
		assertEquals(5 * 8 * 8 * 4, ((Device) engine.device).held());
	}

	// It goes on as it was, and shows no picture that is another's.
	@Test
	public void withoutRoomForMoreTheyGoOnInTurns() {
		var engine = engine(CHAIN, false, new Device());
		engine.resize(8, 8);
		draw(engine, false);
		long held = ((Device) engine.device).held();
		engine.device.failAt = "allocateTexture2D";
		assertNull(engine.runtime.lastOf(path("d.frag")));
		assertNull(engine.device.failAt);
		assertEquals(held, ((Device) engine.device).held());
		draw(engine, true);
		assertEquals(held, ((Device) engine.device).held());
		assertEquals(target(engine, "d.frag"), target(engine, "b.frag"));
		engine.runtime.release();
		assertEquals(0, ((Device) engine.device).held());
	}

	// The sheet closes, and one of the textures they take turns in is not
	// to be had: each draws on into its own, and it is not tried again.
	@Test
	public void closingTheSheetWithoutRoomKeepsTheRunningPicture() {
		var device = new Device();
		var engine = engine(CHAIN, false, device);
		engine.resize(8, 8);
		draw(engine, true);
		long held = device.held();
		device.fail("allocateTexture2D", 1);
		for (int i = 0; i < 2; ++i) {
			device.draws.clear();
			draw(engine, false);
			assertEquals(held, device.held());
			assertEquals(5, device.draws.size());
			assertNotNull(engine.runtime.lastOf(path("d.frag")));
		}
		assertEquals(List.of(), engine.runtime.takeLate());
	}

	// Full size it is as empty as its row, not the running picture.
	@Test
	public void aPassShownWithoutRoomIsEmpty() {
		var engine = engine(CHAIN, false, new Device());
		engine.resize(8, 8);
		int d = engine.runtime.shown(path("d.frag"));
		draw(engine, false);
		engine.device.fail("allocateTexture2D", 1);
		for (int i = 0; i < 2; ++i) {
			engine.device.calls.clear();
			engine.device.draws.clear();
			if (i == 0) {
				engine.runtime.draw(engine.pipeline, engine.builtins(),
						engine.frame, d, Playback.Draw.FRAME, false);
			} else {
				engine.runtime.present(engine.pipeline, 8, 8, d);
			}
			assertTrue(engine.device.draws.stream().noneMatch(
					draw -> draw.target() == 0));
			assertEquals("clear 0", engine.device.calls.get(
					engine.device.calls.size() - 1));
		}
		// The running one is there.
		engine.device.draws.clear();
		engine.runtime.present(engine.pipeline, 8, 8,
				engine.runtime.shown(null));
		assertEquals(1, engine.device.draws.size());
	}

	// d keeps its own texture, as its past is read: its picture is there,
	// and a, b and c need none for it.
	@Test
	public void aPictureOfAPassWithItsOwnTexturesNeedsNoMore() {
		var engine = engine(prepare("main.frag", pass("a.frag"),
				"a.frag", pass("b.frag"), "b.frag", pass("c.frag"),
				"c.frag", pass("d.frag"), "d.frag", lines(
						"uniform highp float time;",
						"#pragma se input self frame=previous",
						"uniform sampler2D s;", "void main() {}")), false,
				new Device());
		engine.resize(8, 8);
		draw(engine, false);
		var device = (Device) engine.device;
		long held = device.held();
		var live = new HashSet<>(device.live);
		int d = engine.runtime.shown(path("d.frag"));
		assertNotNull(engine.runtime.lastOf(path("d.frag")));
		engine.runtime.present(engine.pipeline, 8, 8, d);
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				d, Playback.Draw.FRAME, false);
		assertEquals(live, device.live);
		assertEquals(held, device.held());
		draw(engine, true);
		assertTrue(device.held() > held);
	}

	// main reads the frame before of p, so it draws first. In a frame that
	// holds p by its fps=, that is what p drew last, also when the frame is
	// drawn again for its texture.
	@Test
	public void aFrameDrawnAgainReadsAHeldPassAsItDid() {
		var engine = engine(prepare("main.frag", lines(
				"#pragma se input \"p.frag\" frame=previous",
				"uniform sampler2D s;", "void main() {}"),
				"p.frag", lines("#pragma se pass fps=30",
						"uniform highp float time;", "void main() {}")), false,
				new Device());
		engine.resize(8, 8);
		engine.frame.timeDelta = 1f / 60f;
		int held = 0;
		for (int i = 0; i < 6; ++i) {
			engine.device.draws.clear();
			draw(engine, false);
			held += engine.draws("p.frag").isEmpty() ? 1 : 0;
			engine.runtime.keepPicture();
			var main = engine.draws("main.frag");
			assertEquals(2, main.size());
			assertEquals("frame " + i, main.get(0).units(),
					main.get(1).units());
		}
		assertTrue(held > 0);
	}

	// A build that goes on, as while a number is tuned, takes them all; one
	// that reads them in another order makes its own.
	@Test
	public void aBuildThatGoesOnDrawsIntoThemToo() {
		var device = new Device();
		var engine = engine(CHAIN, false, device);
		engine.resize(8, 8);
		draw(engine, false);
		long held = device.held();
		var next = engine(CHAIN, false, device);
		next.runtime.createTargets(8, 8, engine.runtime, next.diagnostics);
		assertEquals(held, device.held());
		engine.runtime.release();
		assertEquals(held, device.held());
		draw(next, false);
		var other = engine(prepare("main.frag", pass("a.frag"),
				"a.frag", pass("b.frag"), "b.frag", pass("c.frag"),
				"c.frag", pass("d.frag") + lines("#pragma se input \"d.frag\"",
						"uniform sampler2D t;"),
				"d.frag", "void main() {}\n"), false, device);
		assertEquals(ShaderSwap.Allocation.MADE, other.runtime.createTargets(
				8, 8, next.runtime, other.diagnostics));
		next.runtime.release();
		draw(other, false);
		assertNotNull(other.runtime.lastOf(path("a.frag")));
		other.runtime.release();
		assertEquals(0, device.held());
	}

	// The names of a lost context may be those of others in the next one.
	@Test
	public void afterALostContextNothingOfItIsDeleted() {
		for (boolean watched : new boolean[]{false, true}) {
			var lost = engine(CHAIN, false, new Device());
			lost.resize(8, 8);
			draw(lost, false);
			draw(lost, watched);
			var live = new HashSet<>(lost.device.live);
			lost.runtime.discard();
			lost.runtime.release();
			assertEquals(live, lost.device.live);
			var device = new Device();
			var next = engine(CHAIN, false, device);
			next.resize(8, 8);
			draw(next, false);
			assertEquals(3 * 8 * 8 * 4, device.held());
			next.runtime.release();
			assertEquals(0, device.held());
		}
	}

	@Test
	public void noExampleNeedsMoreThanBefore() throws Exception {
		var root = ExamplesTest.folder();
		try (var all = Files.walk(root.toPath())) {
			for (var file : all.sorted().toList()) {
				var name = root.toPath().relativize(file).toString();
				if (!name.endsWith(".frag")) {
					continue;
				}
				var preparation = Preparation.prepare(
						new DirectoryProjectFiles(root), path(name),
						ProjectLimits.DEFAULT, BuiltinNames.ALL);
				if (preparation.plan() == null ||
						preparation.plan().passes().size() < 3) {
					continue;
				}
				var held = new long[2];
				for (int apart = 0; apart < 2; ++apart) {
					var device = new Device();
					var runtime = PlanRuntime.link(device, new PlanShader(
							preparation, 1f, "fix"), null, ALL,
							() -> false, new ArrayList<>());
					assertNotNull(name, runtime);
					runtime.createTargets(1080, 2400, new ArrayList<>());
					if (apart > 0) {
						runtime.arrange(true);
					}
					held[apart] = device.held();
				}
				assertTrue(name, held[0] <= held[1]);
			}
		}
	}

	@NonNull
	private static FakeEngine engine(@NonNull Preparation preparation,
			boolean es3, @NonNull FakeGlDevice device) {
		var engine = new FakeEngine(device, preparation, es3 ? ALL
				: TargetFormats.of(2, ""));
		assertNotNull(engine.diagnostics.toString(), engine.runtime);
		return engine;
	}
}
