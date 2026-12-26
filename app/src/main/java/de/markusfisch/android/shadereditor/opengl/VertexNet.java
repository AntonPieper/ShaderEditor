package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// GL thread. The mesh drawn from a captured buffer, w kept, so GL itself
// cuts what is behind the camera. How often a place is covered (red) and
// how many edges cross it (green) are added up in a float target and shown
// by their logarithm. Where the device cannot blend into one, the edges and
// points are drawn in one colour and overlaps are not counted.
final class VertexNet {
	// GL_PRIMITIVE_RESTART_FIXED_INDEX cuts strips and loops between copies.
	private static final int RESTART = -1;
	private static final String VERTEX = """
			#version 300 es
			layout(location = 0) in vec4 position;
			layout(location = 1) in float size;
			uniform float scale;
			uniform float largest;
			void main() {
				gl_Position = vec4(position.xy, 0.0, position.w);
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
				vec2 n = texelFetch(counts, ivec2(gl_FragCoord.xy), 0).rg;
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
	@NonNull
	private final TargetFormats formats;
	private final boolean counts;
	@Nullable
	private GlProgram flat;
	@Nullable
	private GlProgram mix;
	private int tint;
	private int scale;
	private int largest;
	private int sampler;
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

	VertexNet(@NonNull GlDevice device, @NonNull Draw draw, int records,
			int buffer, int stride, int pointSizeAt,
			@NonNull TargetFormats formats) {
		this.device = device;
		this.draw = draw;
		this.records = records;
		this.formats = formats;
		counts = formats.drawn().contains(Format.RG16F);
		flat = device.createProgram(VERTEX, FLAT, null).getProgram();
		if (counts) {
			mix = device.createProgram(COVER, MIX, null).getProgram();
		}
		if (flat == null || counts && mix == null) {
			return;
		}
		tint = device.getUniformLocation(flat, "tint");
		scale = device.getUniformLocation(flat, "scale");
		largest = device.getUniformLocation(flat, "largest");
		if (mix != null) {
			sampler = mix.getTextureUnit("counts");
		}
		array = device.createVertexArray(buffer, stride * 4,
				pointSizeAt < 0 ? -1 : pointSizeAt * 4);
		if (draw.mode() == Mode.POINTS) {
			return;
		}
		var indices = strips(draw.vertices(), records);
		fill = device.createIndexBuffer(indices);
		fillCount = indices.limit();
		var lines = edges(draw, records);
		if (lines != null) {
			edges = device.createIndexBuffer(lines);
			edgeCount = lines.limit();
		}
	}

	boolean isMade() {
		return array != 0;
	}

	boolean countsOverlaps() {
		return counts;
	}

	// Onto the screen, black where nothing is; captured false draws only
	// that.
	void draw(int surfaceWidth, int surfaceHeight, int passWidth,
			boolean captured) {
		device.setViewport(0, 0, surfaceWidth, surfaceHeight);
		if (!captured || flat == null || counts &&
				!prepare(surfaceWidth, surfaceHeight)) {
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			return;
		}
		if (counts) {
			device.bindFramebuffer(target);
			device.setClearColor(0f, 0f, 0f, 0f);
		}
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		device.setClearColor(0f, 0f, 0f, 1f);
		device.useProgram(flat);
		device.uniform1f(scale, surfaceWidth / (float) Math.max(1, passWidth));
		device.uniform1f(largest, device.getMaxPointSize());
		if (counts) {
			device.blendAdd();
		}
		float[] red = counts ? new float[]{1, 0, 0, 0}
				: new float[]{0.5f, 0.75f, 1f, 1f};
		float[] green = counts ? new float[]{0, 1, 0, 0} : red;
		device.uniform4fv(tint, 1, red);
		if (fill == 0) {
			device.drawNet(array, GLES20.GL_POINTS, records, 0);
		} else if (edges != 0) {
			if (counts) {
				device.drawNet(array, GlDevice.glMode(draw.mode()), fillCount,
						fill);
			}
			device.uniform4fv(tint, 1, green);
			device.drawNet(array, GLES20.GL_LINES, edgeCount, edges);
		} else {
			device.uniform4fv(tint, 1, green);
			device.drawNet(array, GlDevice.glMode(draw.mode()), fillCount,
					fill);
		}
		if (counts) {
			device.disable(GLES20.GL_BLEND);
			device.bindFramebuffer(null);
			device.useProgram(mix);
			device.bindTexture(sampler, sum);
			device.drawArrays(GLES20.GL_TRIANGLES, 3, 1);
		}
	}

	private boolean prepare(int width, int height) {
		if (sum != null && this.width == width && this.height == height) {
			return true;
		}
		device.deleteFramebuffer(target);
		device.deleteTexture(sum);
		var texture = device.createTexture2D();
		var made = device.createFramebuffer();
		var message = device.allocateTexture2D(texture, width, height,
				formats.internalFormat(Format.RG16F),
				formats.layout(Format.RG16F), formats.type(Format.RG16F));
		if (message != null || device.attachColor(made, texture) != null) {
			device.bindFramebuffer(null);
			device.deleteFramebuffer(made);
			device.deleteTexture(texture);
			sum = null;
			target = null;
			return false;
		}
		device.applySampling(texture, Sampling.PASS);
		sum = texture;
		target = made;
		this.width = width;
		this.height = height;
		return true;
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
				case TRIANGLE_STRIP -> {
					if (length > 2) {
						pair(out, o, o + 1);
					}
					for (int i = 2; i < length; ++i) {
						pair(out, o + i - 2, o + i);
						pair(out, o + i - 1, o + i);
					}
				}
				default -> {
					if (length > 2) {
						pair(out, o, o + 1);
					}
					for (int i = 2; i < length; ++i) {
						pair(out, o + i - 1, o + i);
						pair(out, o, o + i);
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
		device.deleteFramebuffer(target);
		device.deleteTexture(sum);
		if (array != 0) {
			device.deleteVertexArray(array);
		}
		if (fill != 0) {
			device.deleteBuffer(fill);
		}
		if (edges != 0) {
			device.deleteBuffer(edges);
		}
		array = fill = edges = 0;
		flat = null;
		mix = null;
		sum = null;
		target = null;
	}
}
