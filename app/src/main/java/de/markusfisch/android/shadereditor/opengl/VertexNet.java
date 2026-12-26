package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// GL thread. The mesh drawn from a captured buffer, w kept, so GL itself
// cuts what is behind the camera. How often a place is covered (red) and
// how many edges cross it (green) are added up in a texture, 255 at most,
// and shown by their logarithm.
final class VertexNet {
	// GL_PRIMITIVE_RESTART_FIXED_INDEX cuts strips and loops between copies.
	private static final int RESTART = -1;
	private static final String VERTEX = """
			#version 300 es
			layout(location = 0) in vec4 position;
			layout(location = 1) in float size;
			uniform float scale;
			uniform float largest;
			uniform vec3 view;
			void main() {
				gl_Position = vec4(position.xy * view.x + view.yz * position.w,
						0.0, position.w);
				gl_PointSize = clamp(size * scale, 1.0, largest);
			}
			""";
	private static final String FLAT = """
			#version 300 es
			precision mediump float;
			uniform vec4 tint;
			out vec4 color;
			void main() {
				color = tint;
			}
			""";
	private static final String COVER = """
			#version 300 es
			void main() {
				gl_Position = vec4(vec2(gl_VertexID & 1, gl_VertexID >> 1) * 4.0
						- 1.0, 0.0, 1.0);
			}
			""";
	private static final String MIX = """
			#version 300 es
			precision highp float;
			uniform highp sampler2D counts;
			out vec4 color;
			void main() {
				vec2 n = 255.0 * texelFetch(counts, ivec2(gl_FragCoord.xy),
						0).rg;
				float fill = n.r > 0.0 ? 0.03 + 0.075 * log2(1.0 + n.r) : 0.0;
				float line = 1.0 - exp(-0.6 * n.g);
				color = vec4(vec3(0.42, 0.71, 1.0) * fill
						+ vec3(0.5, 0.75, 1.0) * line * 0.36, 1.0);
			}
			""";

	@NonNull
	private final GlDevice device;
	@NonNull
	private final Draw draw;
	private final int records;
	@Nullable
	private final GlProgram flat;
	@Nullable
	private final GlProgram mix;
	private int array;
	// The mode's own indices with a restart between copies, and the edges
	// of triangles as lines; 0 where there are none.
	private int fill;
	private int fillCount;
	private int edges;
	private int edgeCount;
	@Nullable
	private GlTexture2D sum;
	@Nullable
	private GlFramebuffer target;
	private int width;
	private int height;

	// stride floats a record: the position first, then the size of the point
	// where it is sized.
	VertexNet(@NonNull GlDevice device, @NonNull Draw draw, int records,
			int buffer, int stride, boolean sized) {
		this.device = device;
		this.draw = draw;
		this.records = records;
		flat = device.createProgram(VERTEX, FLAT, null).getProgram();
		mix = device.createProgram(COVER, MIX, null).getProgram();
		array = device.createVertexArray(buffer, stride * 4, sized);
		if (draw.mode() == Mode.POINTS) {
			return;
		}
		var indices = strips(draw.vertices(), records);
		fill = device.createBuffer(indices.limit() * 4, indices);
		fillCount = indices.limit();
		var lines = edges(draw, records);
		if (lines != null) {
			edges = device.createBuffer(lines.limit() * 4, lines);
			edgeCount = lines.limit();
		}
	}

	// Onto the screen, black where nothing is; captured false draws only
	// that. passWidth is of the picture whose pixels a point's size is in.
	// view is {scale, x, y}: where in the screen the picture lies.
	void draw(int surfaceWidth, int surfaceHeight, int passWidth,
			boolean captured, @NonNull float[] view) {
		boolean draws = captured && flat != null && mix != null &&
				prepare(surfaceWidth, surfaceHeight);
		device.bindFramebuffer(draws ? target : null);
		device.setViewport(0, 0, surfaceWidth, surfaceHeight);
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		if (!draws) {
			return;
		}
		device.useProgram(flat);
		device.uniform1f(device.getUniformLocation(flat, "scale"),
				view[0] * surfaceWidth / (float) Math.max(1, passWidth));
		device.uniform3fv(device.getUniformLocation(flat, "view"), 1, view);
		device.uniform1f(device.getUniformLocation(flat, "largest"),
				device.getMaxPointSize());
		int tint = device.getUniformLocation(flat, "tint");
		int mode = GlDevice.glMode(draw.mode());
		boolean solid = fill == 0 || edges != 0;
		device.blendAdd();
		device.uniform4fv(tint, 1, solid
				? new float[]{1f / 255f, 0f, 0f, 0f}
				: new float[]{0f, 1f / 255f, 0f, 0f});
		device.drawNet(array, mode, fill == 0 ? records : fillCount, fill);
		if (edges != 0) {
			device.uniform4fv(tint, 1, new float[]{0f, 1f / 255f, 0f, 0f});
			device.drawNet(array, GLES20.GL_LINES, edgeCount, edges);
		}
		device.disable(GLES20.GL_BLEND);
		device.bindFramebuffer(null);
		device.useProgram(mix);
		device.bindTexture(mix.getTextureUnit("counts"), sum);
		device.drawArrays(GLES20.GL_TRIANGLES, 3, 1);
	}

	private boolean prepare(int width, int height) {
		if (sum != null && this.width == width && this.height == height) {
			return true;
		}
		releaseTarget();
		sum = device.createTexture2D();
		target = device.createFramebuffer();
		if (device.allocateTexture2D(sum, width, height, GLES20.GL_RGBA,
				GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE) != null ||
				device.attachColor(target, sum) != null) {
			releaseTarget();
			return false;
		}
		device.applySampling(sum, Sampling.PASS);
		this.width = width;
		this.height = height;
		return true;
	}

	private void releaseTarget() {
		device.deleteFramebuffer(target);
		device.deleteTexture(sum);
		target = null;
		sum = null;
	}

	// 0 .. records - 1, a restart after every copy.
	@NonNull
	static IntBuffer strips(int vertices, int records) {
		var out = ints(records + records / vertices + 1);
		for (int i = 0; i < records; ++i) {
			out.put(i);
			if ((i + 1) % vertices == 0) {
				out.put(RESTART);
			}
		}
		out.flip();
		return out;
	}

	// The edges of each copy's triangles as pairs; null for other modes.
	@Nullable
	static IntBuffer edges(@NonNull Draw draw, int records) {
		int n = draw.vertices();
		switch (draw.mode()) {
			case TRIANGLES, TRIANGLE_STRIP, TRIANGLE_FAN -> {
			}
			default -> {
				return null;
			}
		}
		var out = ints(records * 6 + 2);
		for (int o = 0; o < records; o += n) {
			int length = Math.min(n, records - o);
			switch (draw.mode()) {
				case TRIANGLES -> {
					for (int i = 0; i + 2 < length; i += 3) {
						pair(out, o + i, o + i + 1);
						pair(out, o + i + 1, o + i + 2);
						pair(out, o + i + 2, o + i);
					}
				}
				default -> {
					if (length > 2) {
						pair(out, o, o + 1);
					}
					// Each new vertex with the last two of a strip, or with
					// the last and the first of a fan.
					boolean strip = draw.mode() == Mode.TRIANGLE_STRIP;
					for (int i = 2; i < length; ++i) {
						pair(out, strip ? o + i - 2 : o, o + i);
						pair(out, o + i - 1, o + i);
					}
				}
			}
		}
		out.flip();
		return out;
	}

	private static void pair(@NonNull IntBuffer out, int a, int b) {
		out.put(a).put(b);
	}

	@NonNull
	private static IntBuffer ints(int size) {
		return ByteBuffer.allocateDirect(size * 4)
				.order(ByteOrder.nativeOrder()).asIntBuffer();
	}

	void release() {
		device.deleteProgram(flat);
		device.deleteProgram(mix);
		releaseTarget();
		device.deleteVertexArray(array);
		device.deleteBuffer(fill);
		device.deleteBuffer(edges);
	}
}
