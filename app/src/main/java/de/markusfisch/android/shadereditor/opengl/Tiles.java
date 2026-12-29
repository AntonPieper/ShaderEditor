package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// where= (SPEC 5): of a pass only the tiles are drawn whose pixel in the
// small pass it names, the mask, is not 0 in red; the others keep the
// picture drawn last. Its textures take turns, so a texture lacks what was
// drawn since it was drawn into itself: this is what each of them lacks, and
// what is copied into the next one before its tiles are drawn. The tiles
// are placed by the vertex shader, which reads the mask of the same frame.
final class Tiles {
	/** Most tiles of a pass: 8 pixels wide ones of 2048 x 2048. */
	static final int MAX = 65536;
	// Width and height of the target, what is drawn (below, or for the pass
	// itself 0 for all and 1 for its tiles), and the side of a tile that is
	// drawn as a point, 0 where they are strips.
	static final String AREA = "se_area";
	private static final String BEFORE = "se_before";
	private static final String FROM = "se_from";
	// What copy() draws, summed: the quiet tiles, those of them that the
	// mask before had busy, and, black, the busy ones.
	static final int QUIET = 1;
	static final int RESTED = 2;
	static final int BLANK = 4;

	// A pixel is of the tile its middle is in, in whole numbers, so that
	// any two tiles meet between two pixels whatever the sizes are.
	private static final String PLACE = """
				vec2 at;
				if (se_area.w > 0.0) {
					gl_PointSize = se_area.w;
					at = (vec2(tile) + 0.5) * se_area.w;
				} else {
					ivec2 corner = tile + ivec2(gl_VertexID & 1, gl_VertexID >> 1);
					at = vec2((2 * corner * ivec2(se_area.xy) + tiles - 1) /
							(2 * tiles));
				}
				gl_Position = vec4(at / se_area.xy * 2.0 - 1.0, 0.0, 1.0);
			""";
	private static final String TILE = """
				ivec2 tiles = textureSize(se_tiles, 0);
				int i = se_area.w > 0.0 ? gl_VertexID : gl_InstanceID;
				ivec2 tile = ivec2(i % tiles.x, i / tiles.x);
				gl_PointSize = 1.0;
				gl_Position = vec4(2.0, 2.0, 2.0, 1.0);
			""";

	// The picture of a mask: a texture, and which of those it held.
	record Mask(@Nullable GlTexture2D texture, int picture) {
		// Any tile may be another.
		private static final Mask LOST = new Mask(null, 0);

		@NonNull
		static Mask of(@NonNull GlTexture2D texture) {
			return new Mask(texture, texture.picture());
		}

		private boolean isThere() {
			return texture != null && texture.isValid() &&
					texture.picture() == picture;
		}
	}

	// By texture of the target: the mask of the tiles in which it is not
	// the picture drawn last, null where it is that in all.
	@NonNull
	private final Mask[] lacks;
	private int last;
	// Whether all tiles are drawn in the next frame, and were in this.
	private boolean allNext = true;
	private boolean all = true;

	Tiles(int textures) {
		lacks = new Mask[textures];
		Arrays.fill(lacks, Mask.LOST);
	}

	// The input that is the mask of pass, or null.
	@Nullable
	static RenderPlan.Input of(@NonNull RenderPlan.Pass pass) {
		for (var input : pass.inputs()) {
			if (HostDirective.TILES.equals(input.uniform())) {
				return input;
			}
		}
		return null;
	}

	// There is no picture to keep, or it is one of another shader.
	void drawAll() {
		allNext = true;
	}

	// What was kept was put into previous: the next frame draws only the
	// tiles of its mask over it.
	void goOn(int previous) {
		allNext = false;
		moved(previous);
	}

	// The picture drawn last is now in previous, at another place of the
	// target, and the others hold none.
	void moved(int previous) {
		Arrays.fill(lacks, Mask.LOST);
		lacks[previous] = null;
		last = previous;
	}

	// Before a frame that draws the pass.
	void begin() {
		all = allNext;
		allNext = false;
	}

	// Before the frame drawn last is drawn again, from the picture before
	// it, which previous holds.
	void again(int previous) {
		allNext |= all;
		moved(previous);
	}

	boolean all() {
		return all;
	}

	// The texture that holds the picture drawn last.
	int last() {
		return last;
	}

	// What copy() has to draw into the texture next before the tiles of
	// mask are.
	int copies(int next, @NonNull Mask mask) {
		var lack = lacks[next];
		return lack == null || lack.equals(mask) ? 0
				: lack.isThere() ? RESTED : QUIET;
	}

	// Before copies() of RESTED are drawn.
	@Nullable
	GlTexture2D before(int next) {
		return lacks[next] != null ? lacks[next].texture : null;
	}

	// After the tiles of mask, or all with null, were drawn into texture.
	void drew(int texture, @Nullable Mask mask) {
		for (int i = 0; i < lacks.length; ++i) {
			lacks[i] = i == texture ? null
					: mask != null && (lacks[i] == null ||
							lacks[i].equals(mask)) ? mask : Mask.LOST;
		}
		last = texture;
	}

	// How many pixels a side the tiles have where a point is one: square,
	// all alike and not too large for a point; else 0. Two triangles shade
	// the pixels on their seam twice, which is a third more at 8 pixels.
	static int point(int width, int height, int across, int down,
			float maxPoint) {
		int side = width / across;
		return side * across == width && side * down == height &&
				side <= maxPoint ? side : 0;
	}

	// The vertex shader of a pass, behind its #version.
	@NonNull
	static String vertex(@NonNull TextureKind mask) {
		return head(mask) + """
				void main() {
					if (se_area.z == 0.0) {
						gl_PointSize = 1.0;
						gl_Position = vec4(gl_VertexID == 1 ? 3.0 : -1.0,
								gl_VertexID == 2 ? 3.0 : -1.0, 0.0, 1.0);
						return;
					}
				""" + TILE + "	if (!" + busy(HostDirective.TILES, mask) +
				") {\n		return;\n	}\n" + PLACE + "}\n";
	}

	@NonNull
	private static String head(@NonNull TextureKind mask) {
		return "precision highp float;\nprecision highp int;\n" +
				sampler(mask == TextureKind.WHOLE, HostDirective.TILES) +
				"uniform vec4 " + AREA + ";\n";
	}

	@NonNull
	private static String sampler(boolean whole, @NonNull String name) {
		return "uniform highp " + (whole ? "u" : "") + "sampler2D " + name +
				";\n";
	}

	@NonNull
	private static String busy(@NonNull String sampler,
			@NonNull TextureKind mask) {
		return "(texelFetch(" + sampler + ", tile, 0).r != " +
				(mask == TextureKind.WHOLE ? "0u" : "0.0") + ")";
	}

	// The program that copies the picture drawn last, or draws black, into
	// the outputs at locations, as bits: one for each kind of target.
	@NonNull
	static String copyVertex(@NonNull TextureKind mask) {
		return "#version 300 es\n" + head(mask) +
				sampler(mask == TextureKind.WHOLE, BEFORE) + """
				flat out int blank;
				void main() {
				""" + TILE +
				"	bool busy = " + busy(HostDirective.TILES, mask) + ";\n" +
				"	bool was = " + busy(BEFORE, mask) + ";\n" + """
					int draws = int(se_area.z);
					blank = busy ? 1 : 0;
					if ((draws & (busy ? 4 : was ? 3 : 1)) == 0) {
						return;
					}
				""" + PLACE + "}\n";
	}

	@NonNull
	static String copyFragment(int locations, @NonNull Format[] formats) {
		var head = new StringBuilder("#version 300 es\n" +
				"precision highp float;\nprecision highp int;\n" +
				"flat in int blank;\n");
		var main = new StringBuilder("void main() {\n" +
				"	ivec2 at = ivec2(gl_FragCoord.xy);\n");
		for (int slot = 0, at = 0; slot < formats.length; ++at) {
			if ((locations & 1 << at) == 0) {
				continue;
			}
			boolean whole = formats[slot].whole;
			head.append(sampler(whole, FROM + slot)).append(
					"layout(location = ").append(at).append(") out highp ")
					.append(whole ? "uvec4" : "vec4").append(" o").append(slot)
					.append(";\n");
			main.append("	o").append(slot).append(" = blank == 1 ? ").append(
					whole ? "uvec4(0u)" : "vec4(0.0, 0.0, 0.0, 1.0)").append(
					" : texelFetch(").append(FROM).append(slot).append(
					", at, 0);\n");
			++slot;
		}
		return head.append(main).append("}\n").toString();
	}

	// Draws into the framebuffer that is bound: with the program of a pass
	// its tiles, or all without a mask, with that of copy() what draws says.
	static void draw(@NonNull GlDevice device, @NonNull GlProgram program,
			int width, int height, int draws, @Nullable GlTexture2D mask) {
		int across = mask != null ? mask.getWidth() : 1;
		int down = mask != null ? mask.getHeight() : 1;
		int side = mask == null ? 0
				: point(width, height, across, down, device.getMaxPointSize());
		device.uniform4fv(device.getUniformLocation(program, AREA), 1,
				new float[]{width, height, draws, side});
		if (mask == null) {
			device.drawArrays(GLES20.GL_TRIANGLES, 3, 1);
		} else if (side > 0) {
			device.drawArrays(GLES20.GL_POINTS, across * down, 1);
		} else {
			device.drawArrays(GLES20.GL_TRIANGLE_STRIP, 4, across * down);
		}
	}

	// Draws with a program of a pass by each kind of primitive that its
	// frames are drawn by: all of it first, then points or strips.
	static void warmUp(@NonNull GlDevice device,
			@NonNull GlProgram program) {
		draw(device, program, 1, 1, 0, null);
		device.drawArrays(GLES20.GL_POINTS, 1, 1);
		device.drawArrays(GLES20.GL_TRIANGLE_STRIP, 4, 1);
	}

	// draws as copies() says, with BLANK for a shader that may leave out
	// pixels. from is by location; before may be null without RESTED.
	static void copy(@NonNull GlDevice device, @NonNull GlProgram program,
			int width, int height, int draws, @NonNull GlTexture2D mask,
			@Nullable GlTexture2D before, @NonNull GlTexture2D[] from) {
		device.bindEmptyTextures(program.getSamplers());
		read(device, program, HostDirective.TILES, mask);
		read(device, program, BEFORE, (draws & RESTED) != 0 && before != null
				? before : mask);
		// Black is drawn from nothing: a target with one texture is what it
		// would read.
		for (int slot = 0; slot < from.length &&
				(draws & ~BLANK) != 0; ++slot) {
			read(device, program, FROM + slot, from[slot]);
		}
		device.useProgram(program);
		draw(device, program, width, height, draws, mask);
	}

	private static void read(@NonNull GlDevice device,
			@NonNull GlProgram program, @NonNull String sampler,
			@NonNull GlTexture2D texture) {
		device.applySampling(program.getTextureUnit(sampler), texture,
				RenderPlan.Sampling.PASS);
	}
}
