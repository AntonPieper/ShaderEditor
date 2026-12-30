package de.markusfisch.android.shadereditor.opengl;

import static de.markusfisch.android.shadereditor.opengl.TestProjects.lines;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.path;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.plan;
import static de.markusfisch.android.shadereditor.opengl.TestProjects.prepare;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// where=: what is quiet keeps the picture drawn last, whatever textures the
// target takes turns in, and where all is busy it is as without.
public class TilesTest {
	private static final TargetFormats ALL = TargetFormats.of(3,
			"GL_EXT_color_buffer_float GL_EXT_color_buffer_half_float");

	// Holds the pixels of every texture, each a number made of all that its
	// shader read, and draws the tiles as Tiles.vertex() and copyVertex()
	// place them. Checks every draw of a pass with tiles.
	private static final class Screen extends FakeGlDevice {
		// By texture and level.
		private final Map<Integer, int[][]> pixels = new HashMap<>();
		// By pass and location: what it drew last, and before that frame.
		private final Map<String, int[]> last = new HashMap<>();
		private final Map<String, int[]> before = new HashMap<>();
		private final boolean allBusy;
		private final Map<Integer, GlTexture2D> textures = new HashMap<>();
		// The passes that are to be drawn whole, and those that were when
		// they were drawn last; those drawn in this frame.
		private final Set<String> due = new HashSet<>();
		private final Set<String> were = new HashSet<>();
		private final Set<String> drawn = new HashSet<>();
		private FakeEngine engine;
		private boolean again;
		private int parts;
		private int frames;
		private int copied;
		private String events = "";
		// By query whether a pixel was drawn in it, and when that is said.
		private final Map<Integer, Boolean> samples = new HashMap<>();
		private final Map<Integer, Integer> late = new HashMap<>();
		private int query;
		private int slept;
		// Whether queries say what they saw, or always that all moves.
		private boolean says = true;

		private Screen(boolean allBusy) {
			this.allBusy = allBusy;
		}

		// How many turns a loop makes.
		private final Random turns = new Random(4);
		private int none;

		@Override
		String readTexels(int x, int y, int width, int rows, int layout,
				int type, @NonNull java.nio.Buffer buffer) {
			int next = turns.nextInt(4);
			none += next == 0 ? 1 : 0;
			((java.nio.ByteBuffer) buffer).putInt(0, next);
			return null;
		}

		@Override
		void beginQuery(int query) {
			assertEquals("one at a time", 0, this.query);
			this.query = query;
			samples.put(query, false);
			late.put(query, frames + (frames * 7 + query) % 4);
		}

		@Override
		void endQuery() {
			query = 0;
		}

		@Override
		int queryResult(int query) {
			return frames < late.get(query) ? -1
					: !says || samples.get(query) ? 1 : 0;
		}

		private boolean busy(int value) {
			return value != 0 && (allBusy ||
					Integer.remainderUnsigned(value * 0x9e3779b1, 3) == 0);
		}

		@Override
		public String allocate(@NonNull GlTexture2D texture, int width,
				int height) {
			var levels = new int[4][];
			for (int l = 0; l < 4; ++l) {
				// What was in the memory before.
				levels[l] = new int[Math.max(1, width >> l) *
						Math.max(1, height >> l)];
				Arrays.fill(levels[l], 77);
			}
			pixels.put(texture.getId(), levels);
			return super.allocate(texture, width, height);
		}

		private Map<Integer, Integer> bound(int framebuffer) {
			return new TreeMap<>(attachments.getOrDefault(framebuffer,
					Map.of()));
		}

		@Override
		void clear(int mask) {
			super.clear(mask);
			fill(-1);
		}

		@Override
		void clearColor(int location) {
			super.clearColor(location);
			fill(location);
		}

		@Override
		void clearWhole(int location) {
			super.clearWhole(location);
			fill(location);
		}

		private void fill(int location) {
			if (framebuffer == null) {
				return;
			}
			int into = framebuffer.getId();
			for (var output : bound(into).entrySet()) {
				if (location < 0 || output.getKey() == location) {
					Arrays.fill(pixels.get(output.getValue())[
							levels.getOrDefault(into, 0)], 0);
				}
			}
		}

		@Override
		void draw(@NonNull FullScreenQuad quad) {
			super.draw(quad);
			drawn(draws.get(draws.size() - 1));
		}

		@Override
		void drawArrays(int mode, int count, int copies) {
			super.drawArrays(mode, count, copies);
			drawn(draws.get(draws.size() - 1));
		}

		private void drawn(@NonNull Draw draw) {
			draws.clear();
			var size = draw.viewport().split("x");
			int width = Integer.parseInt(size[0]);
			int height = Integer.parseInt(size[1]);
			PlanPass pass = null;
			for (var linked : engine.runtime.passes()) {
				pass = linked.program.getId() == draw.program() ? linked
						: pass;
			}
			var area = draw.uniforms().get(Tiles.AREA);
			if (compares(draw)) {
				compare(draw);
			} else if (pass != null) {
				drawPass(pass, draw, width, height, area);
			} else if (area != null) {
				copy(draw, width, height, area);
			} else if (draw.target() != 0) {
				int[] from = pixels.get(draw.units().get(
						engine.stretchUnit(draw)))[0];
				for (var output : bound(draw.framebuffer()).values()) {
					Arrays.setAll(pixels.get(output)[draw.level()],
							i -> Arrays.hashCode(from));
				}
			}
		}

		// Any pixel that is not the same is drawn.
		private void compare(@NonNull Draw draw) {
			int now = texture(draw, "se_now");
			int was = texture(draw, "se_was");
			String read = draw.read().get(programs.get(draw.program())
					.getTextureUnit("se_now"));
			int level = read == null ? 0 : Integer.parseInt(read.split("-")[0]);
			if (!Arrays.equals(pixels.get(now)[level],
					pixels.get(was)[level])) {
				samples.put(query, true);
			}
		}

		// The tile of each pixel, -1 where none is drawn; draws says it of a
		// tile, by whether it is busy.
		@NonNull
		private int[] tiles(@NonNull Draw draw, @NonNull GlTexture2D mask,
				int width, int height, float side) {
			int across = mask.getWidth();
			int down = mask.getHeight();
			var said = Objects.requireNonNull(draw.drawn());
			var tiles = new int[width * height];
			Arrays.fill(tiles, -1);
			assertEquals(across * down, side > 0 ? said.vertices()
					: said.copies());
			assertEquals(side > 0 ? HostDirective.Mode.POINTS
					: HostDirective.Mode.TRIANGLE_STRIP, said.mode());
			for (int i = 0; i < across * down; ++i) {
				int x = i % across;
				int y = i / across;
				int left = side > 0 ? (int) (x * side)
						: (2 * x * width + across - 1) / (2 * across);
				int right = side > 0 ? (int) (left + side)
						: (2 * (x + 1) * width + across - 1) / (2 * across);
				int bottom = side > 0 ? (int) (y * side)
						: (2 * y * height + down - 1) / (2 * down);
				int top = side > 0 ? (int) (bottom + side)
						: (2 * (y + 1) * height + down - 1) / (2 * down);
				for (int v = bottom; v < top; ++v) {
					for (int u = left; u < right; ++u) {
						assertEquals("twice", -1, tiles[v * width + u]);
						tiles[v * width + u] = i;
					}
				}
			}
			for (int tile : tiles) {
				assertTrue("in no tile", tile >= 0);
			}
			return tiles;
		}

		// After a frame.
		private void settle() {
			for (var file : drawn) {
				if (due.remove(file)) {
					were.add(file);
				} else if (!again) {
					were.remove(file);
				}
			}
			slept += engine.runtime.passes().size() - drawn.size();
			drawn.clear();
			++frames;
		}

		private void drawAll() {
			for (var pass : engine.runtime.passes()) {
				due.add(pass.pass.target().file().toString());
			}
		}

		private int texture(@NonNull Draw draw, @NonNull String sampler) {
			return draw.units().get(programs.get(draw.program())
					.getTextureUnit(sampler));
		}

		@NonNull
		private GlTexture2D sized(int texture) {
			return Objects.requireNonNull(textures.get(texture));
		}

		private void copy(@NonNull Draw draw, int width, int height,
				@NonNull float[] area) {
			int draws = (int) area[2];
			assertTrue(draws > 0);
			assertEquals(width, (int) area[0]);
			assertEquals(height, (int) area[1]);
			copied += (draws & 3) != 0 ? 1 : 0;
			int mask = texture(draw, HostDirective.TILES);
			int[] now = pixels.get(mask)[0];
			int[] was = pixels.get(texture(draw, "se_before"))[0];
			var tiles = tiles(draw, sized(mask), width, height, area[3]);
			int slot = 0;
			for (int output : bound(draw.framebuffer()).values()) {
				int from = texture(draw, "se_from" + slot++);
				int[] into = pixels.get(output)[0];
				if ((draws & 3) != 0) {
					assertTrue("reads what it draws into", from != output);
				}
				for (int i = 0; i < into.length; ++i) {
					boolean busy = busy(now[tiles[i]]);
					if ((draws & (busy ? 4 : busy(was[tiles[i]]) ? 3
							: 1)) != 0) {
						into[i] = busy ? 0 : pixels.get(from)[0][i];
					}
				}
			}
		}

		private void drawPass(@NonNull PlanPass pass, @NonNull Draw draw,
				int width, int height, @Nullable float[] area) {
			var file = pass.pass.target().file().toString();
			int value = Objects.hash(file, draw.level(), draw.viewport(),
					Arrays.hashCode(draw.uniforms().get("frame")),
					Arrays.hashCode(draw.uniforms().get("time")));
			boolean tiled = Tiles.of(pass.pass) != null;
			assertEquals(tiled, area != null);
			for (var binding : pass.bindings.passes) {
				String name = binding.input().uniform();
				if (name.equals(HostDirective.TILES)) {
					continue;
				}
				int unit = programs.get(draw.program()).getTextureUnit(name);
				int texture = draw.units().get(unit);
				if (texture == EMPTY) {
					continue;
				}
				String range = draw.read().get(unit);
				int first = range == null ? 0
						: Integer.parseInt(range.split("-")[0]);
				int end = range == null ? 1
						: Integer.parseInt(range.split("-")[1]) + 1;
				for (var output : bound(draw.framebuffer()).values()) {
					assertTrue(file + " reads what it draws into",
							texture != output || draw.level() < first ||
									draw.level() >= end);
				}
				for (int l = first; l < end; ++l) {
					value = 31 * value + Arrays.hashCode(
							pixels.get(texture)[l]);
				}
			}
			if (drawn.add(file)) {
				for (int o = 0; o < 4; ++o) {
					String key = file + " " + o;
					if (again) {
						last.put(key, before.get(key));
					} else {
						before.put(key, last.get(key));
					}
				}
			}
			int[] tiles = null;
			int[] mask = null;
			if (tiled) {
				boolean all = due.contains(file) ||
						again && were.contains(file);
				assertEquals(file + " is drawn whole after " + events, all, area[2] == 0);
				if (!all) {
					++parts;
					int texture = texture(draw, HostDirective.TILES);
					mask = pixels.get(texture)[0];
					tiles = tiles(draw, sized(texture), width, height,
							area[3]);
				} else {
					assertEquals(HostDirective.Mode.TRIANGLES,
							Objects.requireNonNull(draw.drawn()).mode());
				}
			}
			var outputs = draw.target() == 0 ? Map.of(0, 0)
					: bound(draw.framebuffer());
			for (var output : outputs.entrySet()) {
				String key = file + " " + output.getKey();
				int[] kept = last.get(key);
				int[] into = draw.target() == 0 ? new int[width * height]
						: pixels.get(output.getValue())[draw.level()];
				for (int i = 0; i < into.length; ++i) {
					int pixel = Objects.hash(value, i, output.getKey());
					boolean leaves = pass.discards && (pixel & 1) == 0;
					if (tiles == null || busy(mask[tiles[i]])) {
						if (query != 0) {
							samples.put(query, true);
						}
						if (leaves) {
							assertEquals(key + " is black where nothing is " +
									"drawn", 0, into[i]);
						} else {
							into[i] = pixel == 0 ? 1 : pixel;
						}
					} else {
						assertEquals(key + " keeps what rests", kept[i],
								into[i]);
					}
				}
				if (draw.level() == 0) {
					last.put(key, into.clone());
				}
			}
		}

		@NonNull
		@Override
		GlTexture2D createTexture2D() {
			var texture = super.createTexture2D();
			textures.put(texture.getId(), texture);
			return texture;
		}
	}

	@NonNull
	private static Screen screen(@NonNull Preparation preparation,
			boolean allBusy, @NonNull TargetFormats formats) {
		var screen = new Screen(allBusy);
		screen.engine = new FakeEngine(screen, preparation, formats);
		assertNotNull(screen.engine.diagnostics.toString(),
				screen.engine.runtime);
		assertTrue(screen.engine.diagnostics.toString(),
				screen.engine.runtime.isComplete());
		screen.drawAll();
		screen.engine.resize(8, 8);
		return screen;
	}

	private static void draw(@NonNull Screen screen, boolean again,
			boolean watched) {
		var engine = screen.engine;
		engine.frame.timeDelta = 1f / 60f;
		engine.frame.frame -= again ? 1 : 0;
		engine.frame.time = engine.frame.frame;
		screen.again = again;
		engine.runtime.draw(engine.pipeline, engine.builtins(), engine.frame,
				engine.runtime.shown(null), again ? Playback.Draw.AGAIN
						: Playback.Draw.FRAME, watched);
		++engine.frame.frame;
		screen.settle();
	}

	private static void draw(@NonNull Screen screen) {
		draw(screen, false, false);
	}

	// The build of an edited shader, which goes on in the same textures.
	private static void build(@NonNull Screen screen,
			@NonNull Preparation preparation) {
		var old = screen.engine;
		screen.engine = new FakeEngine(screen, preparation, ALL);
		screen.engine.frame.surfaceWidth = old.frame.surfaceWidth;
		screen.engine.frame.surfaceHeight = old.frame.surfaceHeight;
		screen.engine.frame.width = old.frame.width;
		screen.engine.frame.height = old.frame.height;
		screen.engine.frame.frame = old.frame.frame;
		screen.engine.runtime.createTargets((int) old.frame.width,
				(int) old.frame.height,
				old.runtime, screen.engine.diagnostics);
		old.runtime.release();
		screen.drawAll();
	}

	// The picture of every pass, as the sheet reads them.
	@NonNull
	private static Map<String, String> looked(@NonNull Screen screen) {
		var sources = new PassInspector.Sources();
		--screen.engine.frame.frame;
		screen.engine.runtime.lastFrames(sources);
		++screen.engine.frame.frame;
		var looked = new HashMap<String, String>();
		for (int i = 0; i < sources.size(); ++i) {
			var source = sources.get(i);
			if (!source.file.toString().startsWith("mask")) {
				looked.put(source.file + " " + source.location,
						Arrays.toString(screen.pixels.get(
								source.texture.getId())[0]));
			}
		}
		return looked;
	}

	private static final String[] MASKS = {"4x2", "2x2", "3x3", "8x4", "1x1",
			"5x1"};

	// graph of TurnTexturesTest, with a small pass for some of its passes
	// that says which of their tiles are drawn.
	@NonNull
	private static String[] graph(@NonNull Random random) {
		var files = new ArrayList<>(List.of(
				TurnTexturesTest.graph(random, true)));
		int count = files.size() / 2;
		for (int i = 0; i < count; ++i) {
			if (i > 0 && random.nextInt(2) == 0) {
				continue;
			}
			String text = files.get(i * 2 + 1);
			boolean main = files.get(i * 2).equals("main.frag");
			String tiles = " where=\"mask" + i + ".frag\"";
			if (main) {
				text = text.replaceFirst("\n", "\n#pragma se pass steps=1" + tiles +
						"\n");
			} else {
				text = text.replaceFirst(" levels=\\d", tiles);
			}
			if (random.nextInt(4) == 0) {
				text += "// no\nvoid leaves() { discard; }\n";
			}
			files.set(i * 2 + 1, text);
			boolean whole = random.nextInt(4) == 0;
			var mask = new StringBuilder("#version 300 es\n#pragma se pass " +
					"size=" + MASKS[random.nextInt(MASKS.length)] +
					(text.contains(" fps=30") ? " fps=30" : "") + "\n" +
					"uniform highp int frame;\n");
			if (random.nextInt(3) > 0) {
				// What it says of depends on the pass itself.
				String of = files.get(i * 2);
				mask.append("#pragma se input \"").append(of).append(
						"\" frame=previous").append(text.contains(
						"location=1") ? " output=a" : "").append(
						"\nuniform highp ").append(text.contains("uvec4 a")
						? "u" : "").append("sampler2D world;\n");
			}
			if (random.nextInt(3) == 0) {
				mask.append("#pragma se input self frame=previous\nuniform " +
						"highp ").append(whole ? "u" : "").append(
						"sampler2D own;\n");
			}
			files.addAll(List.of("mask" + i + ".frag", mask + "out highp " +
					(whole ? "uvec4" : "vec4") + " o;\nvoid main() {}\n"));
		}
		return files.toArray(new String[0]);
	}

	@NonNull
	private static String[] without(@NonNull String[] files) {
		var without = files.clone();
		for (int i = 1; i < files.length; i += 2) {
			without[i] = files[i].replaceAll(" where=\"[^\"]*\"", "");
		}
		return without;
	}

	// Next what may happen between two frames.
	private static void happens(@NonNull Screen screen, int what,
			@NonNull Preparation preparation, boolean whole) {
		var engine = screen.engine;
		screen.events += what + " ";
		if (what == 2) {
			engine.runtime.restart();
			screen.drawAll();
		} else if (what == 3 && !whole) {
			if (engine.runtime.resizeTargets(24, 16, engine.pipeline,
					engine.diagnostics) != ShaderSwap.Allocation.KEPT) {
				screen.drawAll();
			}
		} else if (what == 4) {
			build(screen, preparation);
		}
	}

	@Test
	public void whereAllIsBusyItIsTheSameAsWithout() {
		var random = new Random(5);
		int made = 0;
		int parts = 0;
		for (int i = 0; i < 800; ++i) {
			var files = graph(random);
			var preparation = prepare(files);
			var plain = prepare(without(files));
			if (preparation.plan() == null || plain.plan() == null) {
				continue;
			}
			++made;
			var said = String.join("\n", files);
			var with = screen(preparation, true, ALL);
			var without = screen(plain, true, ALL);
			for (int f = 0; f < 8; ++f) {
				int what = f == 0 ? 0 : random.nextInt(10);
				boolean watched = random.nextInt(3) == 0;
				happens(with, what, preparation, said.contains("uvec4"));
				happens(without, what, plain, said.contains("uvec4"));
				draw(with, what == 1, watched);
				draw(without, what == 1, watched);
				for (var drew : without.last.entrySet()) {
					if (drew.getValue() != null) {
						assertEquals(drew.getKey() + " after " +
								with.events + "\n" + said, Arrays.toString(
								drew.getValue()), Arrays.toString(
								with.last.get(drew.getKey())));
					}
				}
				if (random.nextInt(3) == 0) {
					// Its small pass may read an output more of a pass.
					var plainly = looked(without);
					var looked = looked(with);
					looked.keySet().retainAll(plainly.keySet());
					assertEquals(said, plainly, looked);
				}
			}
			parts += with.parts;
		}
		assertTrue(made + " made", made > 400);
		assertTrue(parts + " in parts", parts > 5000);
	}

	// Screen checks every pixel of every draw.
	@Test
	public void whatRestsKeepsThePictureDrawnLast() {
		whatRestsStays(false);
	}

	// Nor where a loop makes another number of turns in every frame, or none,
	// with the small pass in the loop or outside of it.
	@Test
	public void whatRestsStaysWhereALoopMakesNoTurn() {
		whatRestsStays(true);
	}

	private static void whatRestsStays(boolean counted) {
		var random = new Random(6);
		int made = 0;
		int copied = 0;
		int none = 0;
		for (int i = 0; i < 800; ++i) {
			var files = graph(random);
			if (counted) {
				if (!String.join("", files).contains("se loop 2 ")) {
					continue;
				}
				for (int k = 1; k < files.length; k += 2) {
					files[k] = files[k].replace("se loop 2 ",
							"se loop 3 turns=\"count.frag\" ");
				}
				files = Arrays.copyOf(files, files.length + 2);
				files[files.length - 2] = "count.frag";
				files[files.length - 1] = "#version 300 es\n" +
						"#pragma se pass size=1x1\nuniform highp int frame;" +
						"\nout highp uint n;\n" +
						"void main() {}\n";
			}
			var preparation = prepare(files);
			if (preparation.plan() == null) {
				continue;
			}
			++made;
			var screen = screen(preparation, false, ALL);
			try {
				for (int f = 0; f < 12; ++f) {
					int what = f == 0 ? 0 : random.nextInt(14);
					happens(screen, what, preparation,
							String.join("", files).contains("uvec4"));
					draw(screen, what == 1, random.nextInt(3) == 0);
				}
			} catch (AssertionError e) {
				throw new AssertionError(e.getMessage() + "\n" + String.join(
						"\n", files), e);
			}
			copied += screen.copied;
			none += screen.none;
		}
		assertTrue(made + " made", made > (counted ? 40 : 400));
		assertTrue(copied + " copied", copied > (counted ? 100 : 2000));
		assertEquals(counted, none > 40);
	}

	// Masks that a finger or a busy tile alone changes, some of a chain.
	@NonNull
	private static String[] calm(@NonNull Random random) {
		var files = new ArrayList<String>();
		int n = 1 + random.nextInt(3);
		var main = new StringBuilder("#version 300 es\n");
		for (int i = 0; i < n; ++i) {
			String world = "p" + i + ".frag";
			main.append("#pragma se input \"").append(world).append(
					"\"\nuniform highp sampler2D s").append(i).append(";\n");
			boolean chain = random.nextBoolean();
			boolean other = i > 0 && random.nextBoolean();
			files.addAll(List.of(world, "#version 300 es\n#pragma se pass " +
					"size=8x8 steps=" + (1 + random.nextInt(2)) +
					" where=\"mask" + i + ".frag\"\nuniform highp int " +
					"frame;\n#pragma se input self frame=previous\nuniform " +
					"highp sampler2D own;\nout highp vec4 o;\nvoid main() " +
					"{}\n"));
			String touch = random.nextInt(4) == 0 ? "frame"
					: "pointerCount";
			String reads = "#pragma se input \"" + world +
					"\" frame=previous\nuniform highp sampler2D world;\n" +
					(other ? "#pragma se input \"p" + (i - 1) + ".frag\"" +
							(random.nextBoolean() ? " frame=previous" : "") +
							"\nuniform highp sampler2D next;\n" : "");
			files.addAll(List.of("mask" + i + ".frag", "#version 300 es\n" +
					"#pragma se pass size=" + (random.nextBoolean() ? "1x1"
					: "2x1") + "\nuniform highp int " + touch + ";\n" +
					(chain ? "#pragma se input \"sum" + i + ".frag\"" +
							(random.nextBoolean() ? " frame=previous" : "") +
							"\nuniform highp sampler2D sum;\n" : reads) +
					"out highp vec4 o;\nvoid main() {}\n"));
			if (chain) {
				files.addAll(List.of("sum" + i + ".frag", "#version 300 es" +
						"\n#pragma se pass size=4x4\n" + reads + "out highp " +
						"vec4 o;\nvoid main() {}\n"));
			}
		}
		files.addAll(List.of("main.frag", main + "uniform highp int frame;" +
				"\nout highp vec4 color;\nvoid main() {}\n"));
		return files.toArray(new String[0]);
	}

	// Whatever sleeps, wakes, is watched, drawn again or built anew.
	@Test
	public void whatSleepsIsWhatWouldHaveBeenDrawn() {
		var random = new Random(8);
		int slept = 0;
		for (int i = 0; i < 400; ++i) {
			var files = calm(random);
			var preparation = prepare(files);
			String said = String.join("\n", files);
			assertNotNull(said, preparation.plan());
			var sleeps = screen(preparation, false, ALL);
			var awake = screen(preparation, false, ALL);
			awake.says = false;
			int finger = 0;
			for (int f = 0; f < 60; ++f) {
				finger = random.nextInt(25) == 0 ? 1 - finger : finger;
				int what = f == 0 ? 0 : random.nextInt(120);
				boolean watched = random.nextInt(3) == 0;
				for (var screen : List.of(sleeps, awake)) {
					happens(screen, what, preparation, false);
					screen.engine.frame.pointerCount = finger;
					draw(screen, what == 1, watched);
				}
				for (var drew : awake.last.entrySet()) {
					if (drew.getValue() != null) {
						assertArrayEquals(drew.getKey() + " of frame " + f +
								" after " + sleeps.events + "\n" + said,
								drew.getValue(),
								sleeps.last.get(drew.getKey()));
					}
				}
				if (random.nextInt(4) == 0) {
					assertEquals(said, looked(awake), looked(sleeps));
				}
			}
			assertEquals("all is drawn", 0, awake.slept);
			slept += sleeps.slept;
			sleeps.engine.runtime.release();
			assertTrue("queries are left", Collections.disjoint(
					sleeps.live, sleeps.samples.keySet()));
		}
		assertTrue(slept + " slept", slept > 5000);
	}

	private static final String BUSY = lines("#version 300 es",
			"#pragma se pass size=2x2", "uniform highp int frame;",
			"out highp vec4 o;", "void main() {}");

	private static String world(@NonNull String pass, @NonNull String... more) {
		return lines("#version 300 es", "#pragma se pass " + pass,
				"uniform highp int frame;", String.join("\n", more),
				"out highp vec4 color;", "void main() {}");
	}

	private static String said(@NonNull String... files) {
		var preparation = prepare(files);
		var said = new StringBuilder();
		for (var problem : preparation.diagnostics()) {
			if (problem.severity() == ProjectDiagnostic.Severity.ERROR) {
				said.append(problem.file()).append(':').append(problem.line())
						.append(' ').append(problem.message()).append('\n');
			}
		}
		return said.toString();
	}

	@Test
	public void itSaysAtTheLineWhatItCannotDo() {
		String tiled = world("where=\"busy.frag\"");
		assertEquals("", said("main.frag", tiled, "busy.frag", BUSY));
		for (var row : List.of(
				List.of("cannot say its own tiles", world(
						"where=\"main.frag\""), BUSY),
				List.of("write one of them", world(
						"levels=3 where=\"busy.frag\""), BUSY),
				List.of("where= needs a pass with one output, and busy.frag has o, p", tiled, BUSY.replace(
						"out highp vec4 o;", "layout(location=0) out highp " +
								"vec4 o;\nlayout(location=1) out highp vec4 " +
								"p;")))) {
			var said = said("main.frag", row.get(1), "busy.frag", row.get(2));
			assertTrue(said, said.startsWith("main.frag:2 "));
			assertTrue(said, said.contains(row.get(0)));
		}
		assertTrue(said("main.frag", world("where=\"a.png\""), "a.png", "")
				.contains("is a picture"));
		assertTrue(said("main.frag", tiled).startsWith("main.frag:2 "));
		assertTrue(said("main.frag", tiled, "main.vert",
				"#version 300 es\n#pragma se draw points 3\nvoid main() {}\n",
				"busy.frag", BUSY).contains("remove where="));
		assertTrue(said("main.frag", world("size=8x8",
				"#pragma se input \"busy.frag\"",
				"uniform highp sampler2D se_tiles;"), "busy.frag", BUSY)
				.contains("give it another name"));
		// In a circle neither can be drawn first.
		assertFalse(said("main.frag", tiled, "busy.frag", BUSY.replace(
				"uniform", "#pragma se input \"main.frag\"\nuniform highp " +
						"sampler2D s;\nuniform")).isEmpty());
		assertTrue(said("main.frag", lines("#pragma se input \"p.frag\"",
				"uniform sampler2D s;", "void main() {}"), "p.frag",
				world("fps=30 where=\"busy.frag\""), "busy.frag", BUSY)
				.contains("write fps=30 in busy.frag too"));
	}

	private static List<ProjectDiagnostic> refused(int glesVersion,
			@NonNull String... files) {
		var engine = new FakeEngine(prepare(files), glesVersion);
		if (engine.runtime != null) {
			engine.resize(1024, 1024);
		}
		return engine.diagnostics;
	}

	@Test
	public void itNeedsES3() {
		var refused = refused(2, "main.frag", lines(
				"#pragma se pass where=\"busy.frag\"", "void main() {}"),
				"busy.frag", "#pragma se pass size=2x2\nvoid main() {}\n");
		assertEquals(path("main.frag"), refused.get(0).file());
		assertEquals(1, refused.get(0).line());
		assertEquals("where= needs OpenGL ES 3.0, and this device only has " +
				"OpenGL ES 2.0", refused.get(0).message());
		// Its own text too; that of the small one may be old.
		refused = refused(3, "main.frag", lines(
				"#pragma se pass where=\"busy.frag\"", "void main() {}"),
				"busy.frag", "#pragma se pass size=2x2\nvoid main() {}\n");
		assertEquals(path("main.frag"), refused.get(0).file());
		assertEquals(1, refused.get(0).line());
		assertEquals("where= needs #version 300 es in the first line of " +
				"this file", refused.get(0).message());
		assertEquals(List.of(), refused(3, "main.frag", world(
				"where=\"busy.frag\""), "busy.frag",
				"#pragma se pass size=2x2\nvoid main() {}\n"));
	}

	// GL links two shaders of one version only.
	@Test
	public void theEnginesVertexShaderTakesTheVersionOfThePass() {
		for (int version : new int[]{300, 310}) {
			var errors = new ArrayList<ProjectDiagnostic>();
			var plan = plan("main.frag", world("where=\"busy.frag\"")
					.replace("300", "" + version), "busy.frag", BUSY);
			var pass = plan.passes().get(plan.output());
			var source = PlanSource.of(plan.programs().get(pass.program()),
					310, List.of(), Tiles.of(pass), errors);
			assertEquals(List.of(), errors);
			assertNotNull(source);
			assertTrue(source.vertex().startsWith("#version " + version +
					" es\n"));
			assertTrue(source.vertex().contains(Tiles.AREA));
		}
	}

	@Test
	public void aTunedNumberDrawsAllOnce() {
		var screen = new Screen(false);
		screen.engine = new FakeEngine(screen, prepare("main.frag", world(
				"where=\"busy.frag\""), "busy.frag", BUSY), ALL,
				List.of(new Tuning("se_tune0", Tuning.Type.FLOAT, .5)));
		screen.drawAll();
		screen.engine.resize(8, 8);
		draw(screen);
		draw(screen);
		assertEquals(1, screen.parts);
		screen.engine.runtime.applyTuning();
		screen.drawAll();
		draw(screen);
		assertEquals(1, screen.parts);
		draw(screen);
		assertEquals(2, screen.parts);
	}

	@Test
	public void aTileForEachPixelIsTooMany() {
		String tiled = world("where=\"busy.frag\"");
		var refused = refused(3, "main.frag", tiled, "busy.frag",
				BUSY.replace("size=2x2", "size=257x256"));
		assertEquals(1, refused.size());
		assertEquals(2, refused.get(0).line());
		assertTrue(refused.get(0).message().contains("at most 65536"));
		assertEquals(List.of(), refused(3, "main.frag", tiled, "busy.frag",
				BUSY.replace("size=2x2", "size=256x256")));
	}

	// One that is not tiled draws and is linked as ever.
	@Test
	public void withoutItNothingIsDrawnInParts() {
		var engine = new FakeEngine(prepare("main.frag", world("size=8x8"),
				"busy.frag", BUSY), 3);
		engine.resize(8, 8);
		engine.draw(0);
		assertFalse(engine.device.calls.toString().contains("drawArrays"));
		for (var program : engine.device.programs.values()) {
			assertNull(program.getUniforms().get(Tiles.AREA));
		}
	}

	@Test
	public void aPointIsATileOnlyWhereItCoversItExactly() {
		assertEquals(8, Tiles.point(64, 32, 8, 4, 64f));
		assertEquals(0, Tiles.point(64, 32, 8, 5, 64f));
		assertEquals(0, Tiles.point(65, 32, 8, 4, 64f));
		assertEquals(0, Tiles.point(64, 64, 8, 4, 64f));
		assertEquals(0, Tiles.point(256, 256, 2, 2, 64f));
		assertEquals(0, Tiles.point(4, 4, 8, 8, 64f));
	}

	@Test
	public void theCopierWritesTheOutputsThatAreRead() {
		String text = Tiles.copyFragment(0b101, new Format[]{Format.RGBA8,
				Format.RGBA32UI});
		assertTrue(text, text.contains(
				"layout(location = 0) out highp vec4 o0;"));
		assertTrue(text, text.contains(
				"layout(location = 2) out highp uvec4 o1;"));
		assertTrue(Tiles.copyVertex(TextureKind.WHOLE).contains(
				"uniform highp usampler2D se_tiles;"));
	}
}
