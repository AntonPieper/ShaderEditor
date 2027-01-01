package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.RenderPlan;

/**
 * A window that moves in its world shows, pixel for pixel, what one large
 * picture of the world would show there, of which only the window goes on.
 */
public class WorldTest {
	static final int WIDTH = 32;
	static final int HEIGHT = 64;
	static final int WORLD_WIDTH = 96;
	static final int WORLD_HEIGHT = 128;
	private static final TargetFormats ALL = TargetFormats.of(3,
			"GL_EXT_color_buffer_float GL_EXT_color_buffer_half_float");

	// The large picture of one pass, last and in the frame before.
	static final class Large {
		final int width;
		final int height;
		final Format format;
		final int seed;
		// Its size beside that of cells.frag.
		final RenderPlan.Scale share;
		int[] last;
		int[] before;
		boolean kept;

		Large(double share, @NonNull Format format, int seed) {
			this(new RenderPlan.Scale(share), format, seed);
		}

		Large(@NonNull RenderPlan.Scale share, @NonNull Format format, int seed) {
			this.share = share;
			this.format = format;
			this.seed = seed;
			width = across(WORLD_WIDTH);
			height = up(WORLD_HEIGHT);
			last = new int[width * height * 4];
			for (int i = 0; i < last.length; ++i) {
				last[i] = land(i % (width * 4) / 4, i / (width * 4), i % 4,
						seed, format);
			}
			before = last.clone();
		}

		// Pixels of cells.frag in its own.
		private int across(int x) {
			return (int) (x * share.x());
		}

		private int up(int y) {
			return (int) (y * share.y());
		}

		// The pixel of cells.frag it reads at one of its own.
		private int cellX(int x) {
			return (int) (x / share.x());
		}

		private int cellY(int y) {
			return (int) (y / share.y());
		}

		private void sow() {
			for (int i = 0; i < last.length; ++i) {
				before[i] = last[i] = land(i / 4 % width, i / 4 / width,
						i % 4, seed, format);
			}
		}

		@NonNull
		Large keep() {
			kept = true;
			return this;
		}
	}

	private static int mix(int a, int b, int c, int d) {
		return ((((31 + a) * 31 + b) * 31 + c) * 31 + d) * 0x9e3779b1;
	}

	// The bits of a number that the format holds and that is one.
	private static int bits(int any, @NonNull Format format) {
		return format.whole ? any : format.bits == 8 ? any >>> 24
				: format.bits == 16 ? any >>> 16 & 0xbbff : any & 0xbfffffff;
	}

	private static int land(int x, int y, int channel, int seed,
			@NonNull Format format) {
		// Without initial= it is black.
		return seed == 0 ? 0 : bits(mix(x, y, channel, seed), format);
	}

	// Holds the numbers of every texture as the bits its format has, draws
	// the passes below, and with each the same in the large picture.
	static final class Screen extends FakeGlDevice {
		final Map<Integer, int[]> pixels = new HashMap<>();
		final Map<Integer, GlTexture2D> textures = new HashMap<>();
		final Large cells;
		final Large small;
		final Random random = new Random(5);
		FakeEngine engine;
		int[] part;
		// The corner the eye asks for, and where the passes last were.
		int wishX;
		int wishY;
		int x = -1;
		int y;
		int cornerX;
		int cornerY;
		int drawn;
		// Whether cells.frag makes a turn or none in each frame, whether it
		// did in this one, and how often not.
		boolean counted;
		boolean drew;
		int none;
		int compared;
		// In how many calls a fence passes, and the pages do a task, on
		// average; and what is on its way there.
		int slow = 1;
		// Whether cells.frag has where=, and how often it drew only its busy
		// tiles and kept some.
		private boolean where;
		// Whether a file outside of the world is drawn before all others.
		boolean more;
		// Not null where one more, twin.frag, goes on by itself alone, and
		// whether it is drawn before small.frag.
		@Nullable
		Large twin;
		boolean ahead;
		private int tiles;
		private int copied;
		// Whether the GPU gives none of it.
		boolean loses;
		final Set<Integer> flying = new HashSet<>();

		Screen(@NonNull Large cells, @NonNull Large small) {
			this.cells = cells;
			this.small = small;
		}

		@Override
		boolean hasPassed(long fence) {
			return random.nextInt(slow) == 0;
		}

		@Override
		int createReadBuffer(int size) {
			int buffer = super.createReadBuffer(size);
			// Not a look at the eye.
			if (size > 16) {
				flying.add(buffer);
			}
			return buffer;
		}

		@Override
		ByteBuffer mapBuffer(int buffer, int size) {
			return loses && size > 16 ? null : super.mapBuffer(buffer, size);
		}

		@Override
		void deleteReadBuffer(int buffer) {
			flying.remove(buffer);
			super.deleteReadBuffer(buffer);
		}

		@Override
		public String allocate(@NonNull GlTexture2D texture, int width,
				int height) {
			// What was in the memory before.
			var all = new int[width * height * 4];
			Arrays.fill(all, 77);
			pixels.put(texture.getId(), all);
			textures.put(texture.getId(), texture);
			return super.allocate(texture, width, height);
		}

		@Override
		void beginPart(int x, int y, int width, int height) {
			part = new int[]{x, y, width, height};
		}

		@Override
		void endPart() {
			part = null;
		}

		boolean isIn(int x, int y) {
			return part == null || x >= part[0] && x < part[0] + part[2] &&
					y >= part[1] && y < part[1] + part[3];
		}

		interface Shader {
			int of(int x, int y, int channel);
		}

		private void paint(@NonNull GlTexture2D into, @NonNull Shader shader) {
			var all = pixels.get(into.getId());
			var now = all.clone();
			int width = into.getWidth();
			for (int i = 0; i < all.length; ++i) {
				if (isIn(i / 4 % width, i / 4 / width)) {
					now[i] = shader.of(i / 4 % width, i / 4 / width, i % 4);
				}
			}
			pixels.put(into.getId(), now);
		}

		@Nullable
		private GlTexture2D target(int location) {
			var ids = framebuffer == null ? null
					: attachments.get(framebuffer.getId());
			return ids == null ? null : textures.get(ids.get(location));
		}

		@Override
		void clear(int mask) {
			var into = target(0);
			if (into != null) {
				paint(into, (x, y, c) -> 0);
			}
		}

		@Override
		void clearWhole(int location) {
			clear(0);
		}

		@Override
		void copyPart(@NonNull GlTexture2D from, int x, int y,
				@NonNull GlTexture2D into, int intoX, int intoY,
				int width, int height) {
			assertNull("a blit is cut too", part);
			assertFalse("onto itself", from == into);
			var source = pixels.get(from.getId());
			beginPart(intoX, intoY, width, height);
			paint(into, (u, v, c) -> source[((v - intoY + y) *
					from.getWidth() + u - intoX + x) * 4 + c]);
			endPart();
		}

		@Override
		void stretchWhole(@NonNull GlTexture2D from,
				@NonNull GlFramebuffer framebuffer) {
			bindFramebuffer(framebuffer);
			copy(from);
		}

		// The window's size changes, and what is of it is stretched.
		boolean turns;

		private void copy(@NonNull GlTexture2D from) {
			var into = Objects.requireNonNull(target(0));
			int width = from.getWidth();
			int height = from.getHeight();
			if (!turns) {
				assertEquals(width, into.getWidth());
				assertEquals(height, into.getHeight());
			}
			var source = pixels.get(from.getId());
			paint(into, (x, y, c) -> source[(y * height / into.getHeight() *
					width + x * width / into.getWidth()) * 4 + c]);
		}

		@Nullable
		@Override
		String readTexels(int x, int y, int width, int rows, int layout, int type,
				@NonNull Buffer buffer) {
			var from = Objects.requireNonNull(target(0));
			var source = pixels.get(from.getId());
			boolean half = types.get(from.getId()) == GLES30.GL_HALF_FLOAT;
			var out = (ByteBuffer) buffer;
			for (int i = 0; i < width * rows * 4; ++i) {
				int value = source[(y * from.getWidth() + i / 4 / width *
						from.getWidth() + x + i / 4 % width) * 4 + i % 4];
				if (type == GLES20.GL_UNSIGNED_BYTE) {
					out.put(i, (byte) value);
				} else {
					out.putInt(i * 4, half ? Float.floatToRawIntBits(
							fromHalf((short) value)) : value);
				}
			}
			return null;
		}

		@Nullable
		@Override
		String writeTexels(@NonNull GlTexture2D texture, int level, int x, int y,
				int width, int rows, int layout, int type,
				@NonNull Buffer data) {
			var in = (ByteBuffer) data;
			int channels = layout == GLES20.GL_RGBA ||
					layout == GLES30.GL_RGBA_INTEGER ? 4
					: layout == GLES30.GL_RED ||
					layout == GLES30.GL_RED_INTEGER ? 1 : 2;
			int size = type == GLES20.GL_UNSIGNED_BYTE ? 1
					: type == GLES30.GL_HALF_FLOAT ? 2 : 4;
			beginPart(x, y, width, rows);
			paint(texture, (u, v, c) -> {
				int at = (((v - y) * width + u - x) * channels + c) * size;
				return c >= channels ? 0 : size == 1 ? in.get(at) & 0xff
						: size == 2 ? in.getShort(at) & 0xffff : in.getInt(at);
			});
			endPart();
			return null;
		}

		int[] read(@NonNull Draw draw, @NonNull String sampler) {
			return pixels.get(draw.units().get(programs.get(draw.program())
					.getTextureUnit(sampler)));
		}

		@Override
		void draw(@NonNull FullScreenQuad quad) {
			super.draw(quad);
			drawn();
		}

		// 0 for a tile that rests, by its place in the world and the draw.
		private static int busy(int x, int y, int frame) {
			return Integer.remainderUnsigned(mix(x, y, frame, 9), 3) == 0
					? 255 : 0;
		}

		@Override
		void drawArrays(int mode, int count, int copies) {
			super.drawArrays(mode, count, copies);
			var draw = draws.get(draws.size() - 1);
			if (programs.get(draw.program()).getTextureUnit("se_from0") < 0) {
				drawn();
				return;
			}
			draws.clear();
			int says = (int) draw.uniforms().get(Tiles.AREA)[2];
			var now = read(draw, "se_tiles");
			var was = read(draw, "se_before");
			var from = read(draw, "se_from0");
			var into = Objects.requireNonNull(target(0));
			var there = pixels.get(into.getId());
			assertFalse("onto itself", from == there);
			++copied;
			paint(into, (x, y, c) -> {
				int at = (y / 4 * (WIDTH / 4) + x / 4) * 4;
				return ((says & (now[at] != 0 ? 4 : was[at] != 0 ? 3 : 1)) != 0
						? from : there)[(y * WIDTH + x) * 4 + c];
			});
		}

		private void drawn() {
			var draw = draws.get(draws.size() - 1);
			draws.clear();
			String file = "";
			for (var pass : engine.runtime.passes()) {
				file = pass.program.getId() == draw.program()
						? pass.pass.target().file().toString() : file;
			}
			var into = target(0);
			int frame = drawn;
			switch (file) {
				case "eye.frag" -> paint(Objects.requireNonNull(into),
						(x, y, c) -> c == 0 ? wishX : c == 1 ? wishY : 0);
				case "count.frag" -> {
					int turns = random.nextInt(2);
					paint(into, (x, y, c) -> c == 0 ? turns : 0);
				}
				case "more.frag" -> paint(Objects.requireNonNull(into),
						(x, y, c) -> 0);
				case "land.frag" -> land(into, draw, cells);
				case "sown.frag" -> land(into, draw, small);
				case "busy.frag" -> {
					var o = draw.uniforms().get("windowOrigin");
					paint(into, (x, y, c) -> c > 0 ? 0 : busy(x + (int) o[0],
							y + (int) o[1], frame));
				}
				case "cells.frag" -> {
					drew = true;
					step(draw, cells);
					var before = read(draw, "before");
					boolean all = !where ||
							draw.uniforms().get(Tiles.AREA)[2] == 0;
					tiles += all ? 0 : 1;
					var mask = all ? null : read(draw, "se_tiles");
					var there = pixels.get(into.getId());
					paint(into, (x, y, c) -> all || mask[(y / 4 * (WIDTH / 4) +
							x / 4) * 4] != 0 ? cell(before, WIDTH, WIDTH, x, y,
							c, frame) : there[(y * WIDTH + x) * 4 + c]);
					goOn(cells, i -> all || busy(i[0] / 4, i[1] / 4, frame) != 0
							? cell(cells.last, cells.width, WIDTH, i[0], i[1],
							i[2], frame) : cells.last[at(cells, i)]);
					++drawn;
				}
				case "small.frag" -> {
					step(draw, small);
					var before = read(draw, "before");
					var now = read(draw, "cells");
					paint(into, (x, y, c) -> bits(mix(before[(y * small.across(
							WIDTH) + x) * 4 + c], now[(small.cellY(y) * WIDTH +
							small.cellX(x)) * 4], c, 3), small.format));
					goOn(small, i -> bits(mix(small.last[at(small, i)],
							cells.last[at(cells, new int[]{small.cellX(i[0]),
									small.cellY(i[1]), 0})], i[2], 3),
							small.format));
				}
				case "twin.frag" -> {
					step(draw, twin);
					var before = read(draw, "before");
					int width = twin.across(WIDTH);
					paint(into, (x, y, c) -> bits(mix(before[(y * width + x) *
							4 + c], 0, c, 5), twin.format));
					goOn(twin, i -> bits(mix(twin.last[at(twin, i)], 0, i[2],
							5), twin.format));
				}
				case "main.frag" -> {
					step(draw, cells);
					var origin = draw.uniforms().get("windowOrigin");
					var moved = draw.uniforms().get("windowMoved");
					if (x >= 0) {
						assertEquals(origin[0] - x, moved[0], 0);
						assertEquals(origin[1] - y, moved[1], 0);
					}
					x = (int) origin[0];
					y = (int) origin[1];
					if (counted && !drew) {
						// The last is also that of the frame before.
						++none;
						cells.before = cells.last.clone();
					}
					drew = false;
					compare("cells", cells, cells.last, read(draw, "cells"));
					compare("cells before", cells, cells.before,
							read(draw, "cells2"));
					compare("small", small, small.last, read(draw, "small"));
					compare("small before", small, small.before,
							read(draw, "small2"));
					if (twin != null) {
						compare("twin", twin, twin.last, read(draw, "twin"));
					}
					++compared;
				}
				default -> {
					if (into != null && !compares(draw)) {
						copy(textures.get(draw.units().get(
								engine.stretchUnit(draw))));
					}
				}
			}
		}

		// New land, by its place in the world alone.
		private void land(@NonNull GlTexture2D into, @NonNull Draw draw,
				@NonNull Large of) {
			var origin = draw.uniforms().get("windowOrigin");
			paint(into, (x, y, c) -> WorldTest.land(x + (int) origin[0],
					y + (int) origin[1], c, of.seed, of.format));
		}

		private void step(@NonNull Draw draw, @NonNull Large of) {
			var origin = draw.uniforms().get("windowOrigin");
			move(of.cellX((int) origin[0]), of.cellY((int) origin[1]));
		}

		// What leaves the window stays as it is, or if it is not kept is as it
		// started once it comes back; what comes has no frame before.
		private void move(int x, int y) {
			if (x == cornerX && y == cornerY) {
				return;
			}
			for (var of : all()) {
				for (int i = 0; i < of.last.length; ++i) {
					int u = i / 4 % of.width;
					int v = i / 4 / of.width;
					boolean was = isInWindow(of, u, v, cornerX, cornerY);
					boolean is = isInWindow(of, u, v, x, y);
					if (!was || !is) {
						of.last[i] = of.kept ? of.last[i] : WorldTest.land(
								u, v, i % 4, of.seed,
								of.format);
						of.before[i] = of.last[i];
					}
				}
			}
			cornerX = x;
			cornerY = y;
		}

		List<Large> all() {
			return twin != null ? List.of(cells, small, twin)
					: List.of(cells, small);
		}

		// All is as it started, or only what the window does not show.
		void sow(boolean outside) {
			for (var of : all()) {
				for (int i = 0; i < of.last.length; ++i) {
					int u = i / 4 % of.width;
					int v = i / 4 / of.width;
					if (!outside || !isInWindow(of, u, v, cornerX, cornerY)) {
						of.before[i] = of.last[i] = WorldTest.land(u, v, i % 4,
								of.seed, of.format);
					}
				}
			}
		}

		// Whether the pixel u, v of of is in the window at x, y.
		private static boolean isInWindow(@NonNull Large of, int u, int v,
				int x, int y) {
			return u >= of.across(x) && u < of.across(x + WIDTH) &&
					v >= of.up(y) && v < of.up(y + HEIGHT);
		}

		interface Cell {
			int of(int[] at);
		}

		private void goOn(@NonNull Large of, @NonNull Cell cell) {
			var next = of.last.clone();
			for (int y = 0; y < of.up(HEIGHT); ++y) {
				for (int x = 0; x < of.across(WIDTH); ++x) {
					for (int c = 0; c < 4; ++c) {
						var at = new int[]{x + of.across(cornerX),
								y + of.up(cornerY), c};
						next[at(of, at)] = cell.of(at);
					}
				}
			}
			of.before = of.last;
			of.last = next;
		}

		private static int at(@NonNull Large of, @NonNull int[] at) {
			return (at[1] * of.width + at[0]) * 4 + at[2];
		}

		// Goes on by itself and its left neighbour, none at the edge of the
		// window.
		int cell(@NonNull int[] from, int stride, int width, int x,
				int y, int c, int frame) {
			boolean edge = (x - (stride > width ? cornerX : 0)) == 0;
			int at = (y * stride + x) * 4 + c;
			return bits(mix(from[at], edge ? 0 : from[at - 4], frame, c),
					cells.format);
		}

		private void compare(@NonNull String what, @NonNull Large of,
				@NonNull int[] large, @NonNull int[] window) {
			int width = of.across(WIDTH);
			for (int i = 0; i < window.length; ++i) {
				if (i % 4 < of.format.channels) {
					int u = i / 4 % width;
					int v = i / 4 / width;
					assertEquals(what + " at " + u + "," + v + " of " +
							cornerX + "," + cornerY + " after " + drawn,
							large[at(of, new int[]{u + of.across(cornerX),
									v + of.up(cornerY), i % 4})], window[i]);
				}
			}
		}
	}

	private static String type(@NonNull Format format) {
		return format.whole ? new String[]{"uint", "uvec2", "", "uvec4"}[
				format.channels - 1]
				: new String[]{"float", "vec2", "", "vec4"}[
				format.channels - 1];
	}

	private static String pass(@NonNull String options,
			@NonNull Format format, @NonNull String output,
			@NonNull String... body) {
		var said = (format.whole ? "" : " format=" +
				format.name().toLowerCase(Locale.ROOT)) + output;
		return TestProjects.lines("#version 300 es",
				"#pragma se pass " + options,
				said.isEmpty() ? "" : "#pragma se output" + said,
				"out highp " + type(format) + " color;",
				"uniform highp ivec2 windowOrigin;",
				TestProjects.lines(body),
				"void main() { color = " + type(format) + "(0); }");
	}

	private static String input(@NonNull String source, @NonNull String name,
			@NonNull Format format) {
		return "#pragma se input " + source + "\nuniform highp " +
				(format.whole ? "u" : "") + "sampler2D " + name + ";";
	}

	private final Random random = new Random(3);
	private final Executor worker = WorldPages.worker;
	// What the pages were told to do and did not yet.
	private static final ArrayDeque<Runnable> TASKS = new ArrayDeque<>();

	@Before
	public void setUp() {
		TASKS.clear();
		WorldPages.worker = TASKS::add;
	}

	@After
	public void tearDown() {
		WorldPages.worker = worker;
	}

	@NonNull
	private static FakeEngine engine(@NonNull Screen device,
			@NonNull String cells, @NonNull String small) {
		var before = device.engine;
		var engine = link(device, cells, small);
		if (before == null) {
			engine.resize(WIDTH, HEIGHT);
			return engine;
		}
		// An edit: it draws into the targets of the build before.
		engine.frame.scale(before.frame, WIDTH, HEIGHT);
		engine.runtime.createTargets(WIDTH, HEIGHT, before.runtime,
				engine.diagnostics);
		before.runtime.release();
		return engine;
	}

	@NonNull
	static FakeEngine link(@NonNull Screen device,
			@NonNull String cells, @NonNull String small) {
		var one = device.cells.format;
		var two = device.small.format;
		String share = "size=\"cells.frag\" scale=" +
				device.small.share;
		var engine = new FakeEngine(device, TestProjects.prepare(
				"eye.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=1x1", "uniform float time;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(time); }"),
				"count.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=1x1", "uniform float time;",
						"out highp uint turns;",
						"void main() { turns = uint(time); }"),
				"land.frag", pass("size=\"cells.frag\"", one, ""),
				"sown.frag", pass(share, two, ""),
				"busy.frag", pass("size=\"cells.frag\" scale=0.25" + cells,
						Format.R8, "", "uniform highp int frame;"),
				"cells.frag", pass("size=" + WIDTH + "x" + HEIGHT + " world=" +
								WORLD_WIDTH + "x" + WORLD_HEIGHT +
								" window=\"eye.frag\"" + (device.where
								? " where=\"busy.frag\"" : "") + cells, one,
						" initial=\"land.frag\"" + keep(device.cells),
						device.counted
								? "#pragma se loop 1 turns=\"count.frag\"" : "",
						input("self frame=previous", "before", one)),
				"small.frag", pass(share + small, two,
						(device.small.seed == 0 ? "" : " initial=\"sown.frag\"") +
								keep(device.small),
						input("self frame=previous", "before", two),
						input("\"cells.frag\"", "cells", one),
						device.ahead ? input("\"twin.frag\"", "twin", two)
								: ""),
				"twin.frag", pass(share, two, " initial=\"sown.frag\" keep=yes",
						input("self frame=previous", "before", two)),
				"more.frag", pass("size=1x1", Format.R8, ""),
				"main.frag", TestProjects.lines("#version 300 es",
						"uniform highp ivec2 windowOrigin;",
						"uniform highp ivec2 windowMoved;",
						device.more ? input("\"more.frag\"", "more", Format.R8)
								: "",
						input("\"cells.frag\"", "cells", one),
						input("\"cells.frag\" frame=previous", "cells2", one),
						input("\"small.frag\"", "small", two),
						input("\"small.frag\" frame=previous", "small2", two),
						device.twin != null ? input("\"twin.frag\"", "twin",
								two) : "",
						"out vec4 color;", "void main() { color = vec4(0); }")),
				ALL);
		assertEquals(engine.diagnostics.toString(), 0,
				engine.diagnostics.size());
		device.engine = engine;
		return engine;
	}

	@NonNull
	private static String keep(@NonNull Large of) {
		return of.kept ? " keep=yes" : "";
	}

	@NonNull
	static Screen screen(int part, @NonNull Format cells,
			@NonNull Format small) {
		return screen(new RenderPlan.Scale(1.0 / part), cells, small);
	}

	@NonNull
	static Screen screen(@NonNull RenderPlan.Scale share,
			@NonNull Format cells, @NonNull Format small) {
		return new Screen(new Large(1, cells, 1).keep(),
				new Large(share, small, 2).keep());
	}

	static void draw(@NonNull Screen device, int frames) {
		int compared = device.compared;
		for (int i = 0; i < frames; ++i) {
			while (!TASKS.isEmpty() && (device.slow == 1 ||
					device.random.nextInt(device.slow) > 0)) {
				TASKS.remove().run();
			}
			device.engine.frame.timeDelta = 1 / 64f;
			device.engine.draw(device.engine.frame.frame / 64f);
			assertEquals(device.engine.diagnostics.toString(), 0,
					device.engine.diagnostics.size());
		}
		assertEquals(compared + frames, device.compared);
	}

	static void assertAt(@NonNull Screen device, int x, int y) {
		assertEquals(x + "," + y, device.x + "," + device.y);
	}

	// Goes to x and y, which are whole steps.
	static void go(@NonNull Screen device, int x, int y) {
		device.wishX = x;
		device.wishY = y;
		draw(device, 5);
		assertAt(device, x, y);
	}

	@Test
	public void movesInEveryDirectionAtEveryScale() {
		for (int n = 0; n < 8; ++n) {
			var device = screen(1 << n / 2, Format.RGBA8, Format.R32F);
			device.where = n % 2 > 0;
			device.wishX = 24;
			device.wishY = 32;
			engine(device, "", "");
			draw(device, 1);
			assertAt(device, 24, 32);
			for (int i = 0; i < 18; ++i) {
				int way = i % 9;
				// Both parities of the pair.
				draw(device, i / 9);
				go(device, device.x + (way % 3 - 1) * 8,
						device.y + (way / 3 - 1) * 8);
				go(device, 24, 32);
			}
		}
	}

	// The parts of a picture that has several side by side, and lists of
	// tiles, each with its step.
	static final double[][] SHARES = {{.5, .625, 8}, {.5, .25, 4},
			{.25, .5, 4}, {.125, .0625, 16}, {.0625, .03125, 32},
			{.03125, .0625, 32}};

	@Test
	public void movesInEveryDirectionWithAShareByAxis() {
		for (int n = 0; n < SHARES.length * 2; ++n) {
			var share = new RenderPlan.Scale(SHARES[n / 2][0],
					SHARES[n / 2][1]);
			var device = screen(share, Format.RGBA8, Format.RG16F);
			device.where = n % 2 > 0;
			engine(device, "", n % 2 > 0 ? " fps=20" : "");
			int step = (int) SHARES[n / 2][2];
			go(device, 32, 32);
			for (int i = 0; i < 18; ++i) {
				int way = i % 9;
				// Both parities of the pair.
				draw(device, i / 9);
				go(device, 32 + (way % 3 - 1) * step,
						32 + (way / 3 - 1) * step);
				go(device, 32, 32);
			}
			// Farther than the window, there and back.
			go(device, 0, 0);
			go(device, 64, 64);
			go(device, 0, 64);
			go(device, 64, 0);
		}
	}

	@Test
	public void aShareByAxisGoesOnOverATurnAndAnEdit() {
		for (int n = 0; n < SHARES.length * 2; ++n) {
			var device = screen(new RenderPlan.Scale(SHARES[n / 2][0],
					SHARES[n / 2][1]), Format.R8, Format.RGBA32UI);
			device.copiesTexels = n % 2 == 0;
			device.slow = 3;
			engine(device, "", "");
			for (int i = 0; i < 20; ++i) {
				device.wishX = random.nextInt(WORLD_WIDTH);
				device.wishY = random.nextInt(WORLD_HEIGHT);
				draw(device, 1 + random.nextInt(9));
				if (i % 2 > 0) {
					engine(device, "", "");
				} else {
					device.engine.resize(20 + i % 4, 20);
					device.engine.resize(WIDTH, HEIGHT);
				}
			}
			draw(device, 9);
		}
	}

	@Test
	public void movesInEveryFormat() {
		for (var format : Format.values()) {
			var device = screen(2, format,
					Format.values()[11 - format.ordinal()]);
			device.where = format.ordinal() % 3 > 0;
			engine(device, "", "");
			go(device, 8, 8);
			go(device, 4, 12);
			go(device, 0, 0);
		}
	}

	@Test
	public void jumpsFartherThanTheWindowAndStopsAtTheCorners() {
		var device = screen(4, Format.RG16F, Format.RGBA32UI);
		engine(device, "", "");
		int right = WORLD_WIDTH - WIDTH;
		int top = WORLD_HEIGHT - HEIGHT;
		go(device, right, top);
		go(device, 0, top);
		go(device, right, 0);
		go(device, 0, 0);
		device.wishX = WORLD_WIDTH * 9;
		device.wishY = Integer.MAX_VALUE;
		draw(device, 5);
		assertAt(device, right, top);
		// uvec2 of a place below 0.
		device.wishX = -1;
		device.wishY = Integer.MIN_VALUE;
		draw(device, 5);
		assertAt(device, 0, 0);
		// Down to a whole step.
		device.wishX = 11;
		device.wishY = 7;
		draw(device, 5);
		assertAt(device, 8, 4);
	}

	// Kept are both, one, the other or none.
	@Test
	public void movesInAnyFrameHoweverLateTheGpuAndThePagesAre() {
		var all = new String[][]{{"", ""}, {"", " fps=16"},
				{" fps=20", ""}, {" fps=16", " fps=20"}};
		for (int n = 0; n < 32; ++n) {
			var held = all[n / 4 % 4];
			var device = screen(2, Format.RG8, Format.R16F);
			device.cells.kept = (n & 1) == 0;
			device.small.kept = (n & 2) == 0;
			device.where = n > 15;
			device.slow = 3;
			engine(device, held[0], held[1]);
			for (int i = 0; i < 120; ++i) {
				if (random.nextInt(3) == 0) {
					device.wishX = random.nextInt(WORLD_WIDTH);
					device.wishY = random.nextInt(WORLD_HEIGHT);
				} else {
					device.wishX += random.nextInt(9) - 4;
					device.wishY += random.nextInt(9) - 4;
				}
				draw(device, 1);
			}
			device.slow = 1;
			draw(device, 9);
			assertTrue(device.flying.isEmpty());
			assertTrue(device.tiles + " " + device.copied, !device.where ||
					device.tiles > 20 && device.copied > 20);
		}
	}

	@Test
	public void goesOnAtItsPlaceAfterALostContext() {
		var device = screen(2, Format.RGBA16F, Format.R8);
		device.where = true;
		device.slow = 3;
		engine(device, "", " fps=20");
		int lost = 0;
		for (int i = 0; i < 40; ++i) {
			device.wishX = random.nextInt(WORLD_WIDTH - WIDTH);
			device.wishY = random.nextInt(WORLD_HEIGHT - HEIGHT);
			draw(device, 1 + random.nextInt(4));
			lost += device.flying.isEmpty() ? 0 : 1;
			var was = device.engine;
			var state = new ShaderState(this, new PlanShader(
					TestProjects.prepare("main.frag", "void main() {}"), 1f, "",
					java.util.List.of(), null),
					Objects.requireNonNull(was.runtime.capturePasts(false)),
					was.runtime.copyClocks(), new EngineInputs.Clock(
					was.frame.time, was.frame.frame, was.frame.frame, 0, 1, 0,
					0, 0), 0);
			state.window = was.runtime.keepWindow();
			assertTrue("waited for", device.flying.isEmpty());
			was.runtime.discard();
			device.wishX = random.nextInt(WORLD_WIDTH - WIDTH);
			device.engine = null;
			engine(device, "", " fps=20");
			device.engine.frame.frame = was.frame.frame;
			assertTrue(device.engine.runtime.resume(device.engine.pipeline,
					device.engine.builtins(), device.engine.frame, state,
					false));
		}
		assertTrue("none on its way " + lost, lost > 3);
	}

	@Test
	public void goesOnAtItsPlaceAfterAnEdit() {
		var device = new Screen(new Large(1, Format.RG32UI, 1).keep(),
				new Large(.25, Format.RG32F, 0).keep());
		device.slow = 3;
		engine(device, "", " fps=20");
		for (int i = 0; i < 40; ++i) {
			device.wishX = random.nextInt(WORLD_WIDTH - WIDTH);
			device.wishY = random.nextInt(WORLD_HEIGHT - HEIGHT);
			draw(device, 1 + random.nextInt(4));
			engine(device, "", " fps=20");
		}
	}

	// Which is a reset; what is kept of the world, and its window, are not
	// part of it.
	@Test
	public void whatIsKeptGoesOnWhereThePhoneIsTurned() {
		for (int n = 0; n < 6; ++n) {
			var device = screen(2, Format.RGBA8, Format.R32F);
			device.cells.kept = n % 3 != 1;
			device.small.kept = n % 3 != 2;
			device.where = n > 2;
			device.slow = 3;
			engine(device, "", " fps=20");
			for (int i = 0; i < 40; ++i) {
				device.wishX = random.nextInt(WORLD_WIDTH - WIDTH);
				device.wishY = random.nextInt(WORLD_HEIGHT - HEIGHT);
				draw(device, 1 + random.nextInt(9));
				// Also twice before a frame.
				for (int turn = i % 3; turn < 3; ++turn) {
					device.engine.resize(20 + (i + turn) % 2, 20);
				}
				assertTrue(device.engine.runtime.needsFrame());
				var gone = !device.cells.kept ? device.cells
						: !device.small.kept ? device.small : null;
				if (gone != null) {
					gone.sow();
				}
			}
			draw(device, 9);
			device.engine.runtime.restart();
			device.sow(false);
			device.x = -1;
			device.wishX = 8;
			device.wishY = 12;
			draw(device, 1);
			assertAt(device, 8, 12);
		}
	}

	// What is kept from then on, or no longer, starts at the same place.
	@Test
	public void anEditOfWhatIsKeptKeepsThePlace() {
		var device = screen(2, Format.RGBA8, Format.R8);
		device.small.kept = false;
		engine(device, "", "");
		go(device, 24, 32);
		go(device, 0, 0);
		go(device, 24, 32);
		// What it knew of cells.frag is gone with that.
		device.small.kept = true;
		device.sow(true);
		engine(device, "", "");
		draw(device, 1);
		assertAt(device, 24, 32);
		go(device, 0, 0);
		go(device, 24, 32);
	}

	// Both before one frame: what is left over goes on at its place.
	@Test
	public void aTurnAndAnEditOfWhatIsKeptKeepThePlace() {
		for (int n = 0; n < 12; ++n) {
			var device = screen(2, Format.RGBA8, Format.R8);
			device.cells.kept = n / 4 != 1;
			device.small.kept = n / 4 != 0;
			engine(device, "", "");
			go(device, 24, 32);
			device.wishX = 48;
			device.engine.resize(24, 16);
			if (!device.cells.kept) {
				device.cells.sow();
			}
			if (!device.small.kept) {
				device.small.sow();
			}
			device.engine.resize(WIDTH, HEIGHT);
			boolean cells = (n & 1) > 0;
			boolean small = (n & 2) > 0;
			// The same is no edit of what is kept.
			if (cells != device.cells.kept || small != device.small.kept) {
				device.cells.kept = cells;
				device.small.kept = small;
				device.sow(true);
			}
			device.x = -1;
			engine(device, "", "");
			draw(device, 1);
			assertAt(device, 24, 32);
			draw(device, 9);
			go(device, 0, 0);
			go(device, 24, 32);
		}
	}

	@Test
	public void aRestartForgetsTheWorld() {
		var device = screen(2, Format.RGBA8, Format.R8);
		device.slow = 2;
		engine(device, "", "");
		for (int i = 0; i < 20; ++i) {
			device.wishX = random.nextInt(WORLD_WIDTH - WIDTH) / 2 * 2;
			device.wishY = random.nextInt(WORLD_HEIGHT - HEIGHT) / 2 * 2;
			draw(device, 1 + random.nextInt(6));
			device.engine.runtime.restart();
			device.sow(false);
			device.x = -1;
			draw(device, 1);
			assertAt(device, device.wishX, device.wishY);
		}
	}

	@Test
	public void whatIsForgottenIsSaidOnce() {
		var device = new Screen(new Large(1, Format.RGBA8, 1).keep(),
				new Large(.5, Format.R8, 2).keep());
		device.loses = true;
		var engine = engine(device, "", "");
		// None of it comes back.
		device.cells.kept = device.small.kept = false;
		for (int i = 0; i < 12; ++i) {
			device.wishX = i / 4 % 2 * 24;
			engine.draw(i);
			TASKS.forEach(Runnable::run);
			TASKS.clear();
		}
		assertEquals(engine.diagnostics.toString(), 1,
				engine.diagnostics.size());
		var said = engine.diagnostics.get(0);
		assertEquals("cells.frag", said.file().toString());
		assertEquals(2, said.line());
		assertTrue(said.message(), said.message().contains(
				"MB in memory: what was left longest ago is forgotten"));
	}

	// Android 6 cannot copy behind the frame.
	@Test
	public void movesTheSameWhereItHasToWait() {
		var device = screen(4, Format.RGBA16F, Format.RG32UI);
		device.copiesTexels = false;
		engine(device, "", " fps=20");
		for (int i = 0; i < 30; ++i) {
			device.wishX = random.nextInt(WORLD_WIDTH);
			device.wishY = random.nextInt(WORLD_HEIGHT);
			draw(device, 1);
		}
	}

	@Test
	public void restsOnlyOnceItIsWhereItIsToBe() {
		var device = screen(1, Format.RGBA8, Format.RGBA8);
		engine(device, "", "");
		draw(device, 2);
		device.slow = 1 << 30;
		device.wishX = 8;
		draw(device, 1);
		assertTrue("on its way", device.engine.runtime.holds());
		device.slow = 1;
		draw(device, 1);
		assertTrue("not there yet", device.engine.runtime.holds());
		assertAt(device, 0, 0);
		draw(device, 1);
		assertAt(device, 8, 0);
		assertTrue("moved is to be 0 again", device.engine.runtime.holds());
	}

	private static final String END = "out vec4 color;\n" +
			"void main() { color = vec4(0); }";

	// A world with main.frag, whose eye reads the touch, and more files.
	private static FakeEngine touched(@NonNull String eye,
			@NonNull String world, @NonNull String main,
			@NonNull String... more) {
		var files = new String[more.length + 6];
		System.arraycopy(new String[]{
				"eye.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=1x1" + eye, "uniform vec2 touch;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(touch); }"),
				"cells.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=16x16 world=" + world +
								" window=\"eye.frag\"",
						input("self frame=previous", "before", Format.RGBA8),
						END),
				"main.frag", TestProjects.lines("#version 300 es",
						input("\"cells.frag\"", "cells", Format.RGBA8), main,
						END)}, 0, files, 0, 6);
		System.arraycopy(more, 0, files, 6, more.length);
		var engine = new FakeEngine(new FakeGlDevice(),
				TestProjects.prepare(files), ALL);
		engine.resize(16, 16);
		engine.device.samples = 0;
		return engine;
	}

	private static void drawAt(@NonNull FakeEngine engine, int frame) {
		TASKS.forEach(Runnable::run);
		TASKS.clear();
		engine.device.draws.clear();
		engine.frame.timeDelta = 1 / 60f;
		engine.draw(frame / 60f);
	}

	@Test
	public void restsWithAnEyeOfFewerFrames() {
		for (var fps : new String[]{"", " fps=30", " fps=7"}) {
			var engine = touched(fps, "64x64", "uniform highp ivec2 windowOrigin;");
			drawAt(engine, 0);
			int eye = engine.draws("eye.frag").get(0).target();
			for (int i = 1; i < 200; ++i) {
				if (i == 101) {
					// It wakes, goes there and rests again.
					engine.frame.touchX = 8;
					engine.device.texels.put(eye, new float[]{
							Float.intBitsToFloat(8), 0, 0, 0});
				}
				drawAt(engine, i);
				if (i % 100 > 50) {
					assertFalse(fps + i, engine.runtime.holds());
					assertEquals(fps + i, i / 100 * 8, engine.draws(
							"main.frag").get(0).uniforms().get("windowOrigin")[0], 0);
				}
			}
		}
	}

	// To a pass its own draws are the frames: it is told the way since its
	// last one, in the first run.
	@Test
	public void movedAddsUpToTheWay() {
		var past = input("self frame=previous", "before", Format.RGBA8);
		for (int n = 0; n < 8; ++n) {
			var options = new String[]{"", " fps=20", " steps=4",
					" fps=25 steps=2"}[n / 2];
			var engine = touched("", "64x64", input("\"list.frag\"", "list",
					Format.RGBA8), "list.frag", TestProjects.lines(
					"#version 300 es", "#pragma se pass size=4x4" + options,
					n % 2 > 0 ? past : "", "uniform highp ivec2 windowMoved;", END));
			drawAt(engine, 0);
			int eye = engine.draws("eye.frag").get(0).target();
			float sum = 0;
			float last = 0;
			for (int i = 1; i < 99; ++i) {
				engine.frame.touchX = Math.min(i, 40);
				engine.device.texels.put(eye, new float[]{Float.intBitsToFloat(
						Math.min(i, 40)), 0, 0, 0});
				drawAt(engine, i);
				for (var draw : engine.draws("list.frag")) {
					sum += last = draw.uniforms().get("windowMoved")[0];
				}
			}
			assertEquals(options, 40, sum, 0);
			assertEquals("before it rests" + options, 0, last, 0);
			assertFalse(options, engine.runtime.holds());
		}
	}

	// GLSL ES 3.00, 4.5.4: a whole number is mediump in a fragment shader.
	@Test
	public void aPlaceBeyond16BitsNeedsHighp() {
		var both = "uniform ivec2 windowOrigin;\nuniform ivec2 windowMoved;" +
				"\nvec2 at() { return vec2(windowOrigin + windowMoved); }";
		var engine = touched("", "32768x64", both);
		assertEquals(engine.diagnostics.toString(), 2,
				engine.diagnostics.size());
		var said = engine.diagnostics.get(0);
		assertEquals("main.frag", said.file().toString());
		assertEquals(4, said.line());
		assertTrue(said.message(), said.message().contains(
				"declare it uniform highp ivec2 windowOrigin;"));
		// Of half its pixels, which small.frag has itself.
		engine = touched("", "65534x64", input("\"small.frag\"", "small",
				Format.RGBA8) + both, "small.frag", pass(
				"size=\"cells.frag\" scale=0.5", Format.RGBA8, "", both));
		assertEquals(engine.diagnostics.toString(), 2,
				engine.diagnostics.size());
		assertEquals("main.frag", engine.diagnostics.get(0).file().toString());
		assertEquals("main.frag", engine.diagnostics.get(1).file().toString());
		for (var fine : new FakeEngine[]{touched("", "32767x64", both),
				touched("", "65536x64", both.replace("ivec2", "highp ivec2")),
				touched("", "65536x64", "precision highp int;\n" + both)}) {
			assertEquals(fine.diagnostics.toString(), 0,
					fine.diagnostics.size());
		}
	}

	// What a pass with where= or fps= drew it must draw anew once the window
	// went on: in the world, as nothing of it is moved, and with where= also
	// outside, as what it shows went on. One that is read with
	// frame=previous is moved, so where= holds in that frame too.
	@Test
	public void aMoveDrawsAllOfAPassWithoutAPast() {
		var cells = pass("size=16x16 world=64x64 window=\"eye.frag\"",
				Format.RGBA8, "", input("self frame=previous", "before",
						Format.RGBA8));
		var busy = pass("size=\"cells.frag\" scale=0.25", Format.RGBA8, "",
				input("\"cells.frag\"", "cells", Format.RGBA8));
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device, TestProjects.prepare(
				"eye.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=1x1", "uniform float time;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(time); }"),
				"cells.frag", cells, "busy.frag", busy,
				"past.frag", pass("size=\"cells.frag\" where=\"busy.frag\"",
						Format.RGBA8, "", input("self frame=previous", "before",
								Format.RGBA8)),
				"inside.frag", pass("size=\"cells.frag\" where=\"busy.frag\"",
						Format.RGBA8, "", input("\"cells.frag\"", "cells",
								Format.RGBA8)),
				"held.frag", pass("size=\"cells.frag\" fps=1",
						Format.RGBA8, "", input("\"cells.frag\"", "cells",
								Format.RGBA8)),
				"main.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass where=\"busy.frag\"",
						input("\"inside.frag\"", "inside", Format.RGBA8),
						input("\"held.frag\"", "held", Format.RGBA8),
						input("\"past.frag\"", "past", Format.RGBA8),
						"out vec4 color;", "void main() { color = vec4(0); }")),
				ALL);
		engine.resize(16, 16);
		for (int i = 0; i < 4; ++i) {
			device.draws.clear();
			engine.draw(i);
			var drawn = engine.draws("eye.frag");
			device.texels.put(drawn.get(drawn.size() - 1).target(),
					new float[]{Float.intBitsToFloat(8), 0, 0, 0});
			// It is told in frame 1, and frame 2 is there.
			for (var file : new String[]{"inside.frag", "main.frag"}) {
				assertEquals(file + i, i == 0 || i == 2 ? 0f : 1f,
						engine.draws(file).get(0).uniforms().get(
								Tiles.AREA)[2], 0);
			}
			assertEquals("past" + i, i == 0 ? 0f : 1f,
					engine.draws("past.frag").get(0).uniforms().get(
							Tiles.AREA)[2], 0);
			assertEquals("held" + i, i == 0 || i == 2 ? 1 : 0,
					engine.draws("held.frag").size());
		}
	}

	// #1633: all rests, until the picture they read is another part of the
	// world, which no uniform of theirs says.
	@Test
	public void aMoveWakesWhatReadsAMovedPicture() {
		var cells = input("\"cells.frag\"", "cells", Format.RGBA8);
		var device = new FakeGlDevice();
		var engine = new FakeEngine(device, TestProjects.prepare(
				"eye.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=1x1", "uniform vec2 touch;",
						"out highp uvec2 corner;",
						"void main() { corner = uvec2(touch); }"),
				"cells.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=16x16 world=64x64 " +
								"window=\"eye.frag\"",
						input("self frame=previous", "before", Format.RGBA8),
						"out vec4 color;", "void main() { color = vec4(0); }"),
				"beside.frag", TestProjects.lines("#version 300 es",
						"#pragma se pass size=8x8", cells,
						"out vec4 color;", "void main() { color = vec4(0); }"),
				"main.frag", TestProjects.lines("#version 300 es", cells,
						input("\"beside.frag\" frame=previous", "beside",
								Format.RGBA8),
						"out vec4 color;", "void main() { color = vec4(0); }")),
				ALL);
		engine.resize(16, 16);
		device.samples = 0;
		engine.draw(0);
		int eye = engine.draws("eye.frag").get(0).target();
		for (int i = 1; i < 9; ++i) {
			device.draws.clear();
			engine.draw(i);
		}
		var files = new String[]{"cells.frag", "beside.frag"};
		for (var file : files) {
			assertEquals(file, 0, engine.draws(file).size());
		}
		device.texels.put(eye, new float[]{Float.intBitsToFloat(8), 0, 0, 0});
		engine.frame.touchX = 3;
		engine.draw(9);
		assertEquals(1, engine.draws("eye.frag").size());
		device.draws.clear();
		engine.draw(10);
		for (var file : files) {
			assertEquals(file, 1, engine.draws(file).size());
		}
	}

	// A turn that is left out, whenever the window moves.
	@Test
	public void movesWhileALoopMakesATurnOrNone() {
		for (int n = 0; n < 16; ++n) {
			var device = screen(2, Format.RG8, Format.R16F);
			device.counted = true;
			device.cells.kept = (n & 1) == 0;
			device.small.kept = (n & 2) == 0;
			device.where = (n & 4) != 0;
			device.slow = 3;
			engine(device, "", n > 7 ? " fps=20" : "");
			for (int i = 0; i < 60; ++i) {
				boolean far = random.nextInt(3) == 0;
				device.wishX = far ? random.nextInt(WORLD_WIDTH)
						: device.wishX + random.nextInt(9) - 4;
				device.wishY = far ? random.nextInt(WORLD_HEIGHT)
						: device.wishY + random.nextInt(9) - 4;
				draw(device, 1);
			}
			assertTrue(device.none + " without", device.none > 5);
			assertTrue(device.drawn + " drawn", device.drawn > 20);
			device.slow = 1;
			draw(device, 9);
			assertTrue(device.flying.isEmpty());
		}
	}
}
