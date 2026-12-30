package de.markusfisch.android.shadereditor.editor;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;

/**
 * What Create writes for a file a line names that is not there: what the
 * line asks for. An include has its own guard, and a vertex shader is
 * {@link NewVertex}'s.
 */
public final class NewText {
	/**
	 * A quiet tone that fades in and out once a second, so that it starts
	 * and joins without a click.
	 */
	static final String SOUND = """
			#version 300 es
			precision highp float;
			precision highp int;

			uniform int soundSample; // the first sample of this block
			uniform int soundRate; // samples a second
			out vec4 heard; // red is left, green is right

			void main() {
				// Where this sample stands in its second, 0 to 1.
				float t = float((soundSample + int(gl_FragCoord.x)) % soundRate) / float(soundRate);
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
	 * The text of the missing file that line names; null for the shader a
	 * new one starts as, which is what a pass is.
	 */
	@Nullable
	public static String of(@NonNull HostCompletion.Kind kind,
			@NonNull String line, @NonNull ProjectPath path) {
		return switch (kind) {
			case SOUND -> SOUND;
			case WINDOW -> WINDOW;
			case WHERE -> WHERE;
			// The one file behind turns= counts; the others take turns.
			case LOOP -> counts(line, path) ? TURNS : null;
			// An input read as text is no shader.
			case INPUT -> ShaderLanguage.shown(path.getFileName()) !=
					ShaderLanguage.GLSL && !line.contains("as=glsl")
					? "" : null;
			default -> null;
		};
	}

	private static boolean counts(String line, ProjectPath path) {
		int at = line.indexOf("turns=\"");
		if (at < 0) {
			return false;
		}
		int start = at + "turns=\"".length();
		int end = line.indexOf('"', start);
		if (end < 0) {
			return false;
		}
		String named = line.substring(start, end);
		return named.equals(path.getFileName()) ||
				named.endsWith("/" + path.getFileName());
	}
}
