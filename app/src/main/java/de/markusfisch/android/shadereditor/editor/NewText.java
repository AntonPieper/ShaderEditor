package de.markusfisch.android.shadereditor.editor;

import androidx.annotation.NonNull;

import java.util.Locale;

import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectFiles;

/**
 * What Create writes for a file a line names that is not there: what the
 * line asks for. A vertex shader is {@link NewVertex}'s.
 */
public final class NewText {
	/**
	 * A quiet tone that fades in and out once a second, so that it starts
	 * and joins without a click.
	 */
	public static final String SOUND = """
			#version 300 es
			precision highp float;
			precision highp int;

			uniform int soundPosition; // the first sample of this block
			uniform int soundRate; // samples a second
			out vec4 heard; // red is left, green is right

			void main() {
				// Where this sample stands in its second, 0 to 1.
				float t = float((soundPosition + int(gl_FragCoord.x)) % soundRate) / float(soundRate);
				float loud = 0.2 * pow(sin(3.1416 * t), 2.0); // at most 1.0 is full
				float tone = sin(6.2832 * 330.0 * t); // 330 Hz: any whole number joins up
				heard = vec4(loud * tone);
			}
			""";
	/** As many turns as the loop had at most one. */
	static final String TURNS = """
			#version 300 es
			#pragma se pass size=1x1
			precision highp float;
			out highp uint turns;

			void main() {
				turns = 1u; // how many turns the loop makes
			}
			""";
	static final String WINDOW = """
			#version 300 es
			#pragma se pass size=1x1
			precision highp float;
			out highp uvec2 corner;

			void main() {
				corner = uvec2(0u); // the window's lower left corner in the world
			}
			""";
	/** Every tile is drawn. */
	static final String WHERE = """
			#pragma se pass size=8x8
			precision mediump float;

			void main() {
				gl_FragColor = vec4(1.0); // red not 0: this tile is drawn
			}
			""";

	private NewText() {
	}

	/**
	 * The text of the file missing, made in files: what the line that names
	 * it asks for, else template, the shader a new one starts as, which is
	 * what a pass is.
	 */
	@NonNull
	public static String of(@NonNull HostCompletion.Missing missing,
			@NonNull ProjectFiles files, @NonNull String template) {
		if (missing.kind() == HostCompletion.Kind.INCLUDE) {
			// Part of the shader that includes it, whatever stands beside.
			return guard(missing.path().getFileName());
		}
		return NewVertex.or(missing.path(), files, switch (missing.kind()) {
			case SOUND -> SOUND;
			case TURNS -> TURNS;
			case WINDOW -> WINDOW;
			case WHERE -> WHERE;
			// A text is no shader.
			default -> missing.text() ? "" : template;
		});
	}

	// Read once however often it is included.
	private static String guard(String name) {
		StringBuilder macro = new StringBuilder();
		for (char c : name.toUpperCase(Locale.ROOT).toCharArray()) {
			macro.append(c < 128 && Character.isLetterOrDigit(c) ? c : '_');
		}
		if (Character.isDigit(macro.charAt(0))) {
			macro.insert(0, '_');
		}
		return "#ifndef " + macro + "\n#define " + macro + "\n\n#endif\n";
	}
}
