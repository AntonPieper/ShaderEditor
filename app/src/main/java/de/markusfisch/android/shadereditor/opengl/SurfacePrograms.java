package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

// GL thread. What shows a texture on the screen, in a thumbnail and in a
// cell of the inspector: one program for colours, and one for whole numbers,
// made when the first of them is shown.
final class SurfacePrograms {
	record Surface(
			@NonNull GlProgram program,
			int origin,
			int resolution,
			int limit,
			int cut,
			int scale,
			int offset,
			int frameUnit) {
	}

	// The lowest 8 bits of each number as a colour, opaque: small numbers
	// are seen, of packed ones that something is there.
	static final String WHOLE_FRAGMENT_SHADER = """
			#version 300 es
			precision highp float;
			precision highp int;

			uniform vec2 origin;
			uniform vec2 resolution;
			uniform vec4 cut;
			uniform highp usampler2D frame;
			out vec4 color;
			void main(void) {
				uvec4 c = texture(frame, cut.xy +
						(gl_FragCoord.xy - origin) / resolution * cut.zw);
				color = vec4(vec3(c.rgb & 255u) / 255.0, 1.0);
			}
			""";

	@NonNull
	private final GlDevice device;
	// Colours, whole numbers.
	private final Surface[] made = new Surface[2];
	private final boolean[] failed = new boolean[2];

	SurfacePrograms(@NonNull GlDevice device) {
		this.device = device;
	}

	// Null when it cannot be made, which is not tried again.
	@Nullable
	Surface of(boolean whole) {
		return of(whole, new ArrayList<>());
	}

	@Nullable
	Surface of(boolean whole, @NonNull List<ProjectDiagnostic> errors) {
		int kind = whole ? 1 : 0;
		if (made[kind] != null || failed[kind]) {
			return made[kind];
		}
		var result = whole
				? device.createProgram("#version 300 es\n" +
						FullScreenQuad.VERTEX_SHADER_3,
				WHOLE_FRAGMENT_SHADER, null)
				: device.createProgram(FullScreenQuad.VERTEX_SHADER,
				ShaderRenderPipeline.SURFACE_FRAGMENT_SHADER, null);
		errors.addAll(result.getInfoLog());
		var program = result.getProgram();
		failed[kind] = program == null;
		if (program != null) {
			made[kind] = new Surface(program,
					device.getUniformLocation(program, "origin"),
					device.getUniformLocation(program, "resolution"),
					device.getUniformLocation(program, "limit"),
					device.getUniformLocation(program, "cut"),
					device.getUniformLocation(program, "scale"),
					device.getUniformLocation(program, "offset"),
					program.getTextureUnit("frame"));
		}
		return made[kind];
	}

	void release() {
		for (var surface : made) {
			if (surface != null) {
				device.deleteProgram(surface.program());
			}
		}
		discard();
	}

	// After the context was lost with its objects.
	void discard() {
		for (int i = 0; i < made.length; ++i) {
			made[i] = null;
			failed[i] = false;
		}
	}
}
