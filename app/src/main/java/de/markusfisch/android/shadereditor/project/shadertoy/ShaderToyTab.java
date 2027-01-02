package de.markusfisch.android.shadereditor.project.shadertoy;

import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;

/** What holds for a tab in ShaderToy's form once it is a file of a project. */
public final class ShaderToyTab {
	/** The files of the library spectrum that a pass of {@link #sound} reads. */
	public static final String EVEN = "even.glsl";

	private static final Pattern CHANNEL = Pattern.compile("iChannel[0-3]");
	private static final Pattern MAIN_IMAGE =
			Pattern.compile("\\bvoid\\s+mainImage\\s*\\(");

	private ShaderToyTab() {
	}

	/**
	 * Whether sampler is one of the channels of text, a tab: what it reads
	 * repeats unless told otherwise, and sound is laid out as 512x2.
	 */
	public static boolean isChannel(String text, String sampler) {
		return CHANNEL.matcher(sampler).matches() &&
				MAIN_IMAGE.matcher(PreprocessorScan.code(text)).find();
	}

	/**
	 * A tab as the conversion wrote it becomes what the import writes for a
	 * buffer: numbers that are negative or above 1 and the alpha stay as
	 * drawn. Nothing changes where it is written otherwise.
	 */
	public static void keepState(Document document) {
		String text = document.text().toString();
		String out = "out vec4 shaderToyColor;";
		String opaque = "shaderToyColor = vec4(color.rgb, 1.0);";
		int at = text.indexOf(out);
		int drawn = text.indexOf(opaque);
		if (at < 0 || drawn < at || text.contains("#pragma se output")) {
			return;
		}
		// The later one first, which leaves the earlier place.
		document.replace(drawn, drawn + opaque.length(),
				Text.of("shaderToyColor = color;"));
		document.replace(at, at,
				Text.of("#pragma se output format=rgba16f\n"));
	}

	/** What the file of {@link #sound} is called, without its ending. */
	public static String soundName(String word) {
		return HostDirective.PLAYBACK.equals(word) ? "playback" : "microphone";
	}

	/** How a channel reads that file. */
	public static final String SOUND_OPTIONS = "output=sound filter=linear";

	/**
	 * The pass that lays the sound of word out as a sound channel has it;
	 * transform is the path to the pass of spectrum that takes it apart.
	 */
	public static String sound(String word, String transform) {
		return "#version 300 es\n" +
				"precision highp float;\n" +
				"precision highp int;\n\n" +
				"// What " + (HostDirective.PLAYBACK.equals(word)
						? "the phone plays" : "the microphone hears") +
				", laid out as ShaderToy lays out sound: 512x2.\n" +
				"// Row 0: how loud 512 tones are, soundRate / 2048 hertz " +
				"apart; 0 is -100\n" +
				"// decibels, 1 is -30. Row 1: the wave, 0.5 is silence.\n" +
				"// For a shader of your own the library spectrum has notes " +
				"and a beat.\n\n" +
				"#pragma se pass size=512x2\n" +
				"#pragma se input \"" + transform + "\"\n" +
				"uniform highp sampler2D tones;\n" +
				"uniform highp sampler2D " + word + ";\n" +
				"#pragma se input self frame=previous output=level\n" +
				"uniform highp sampler2D before;\n" +
				"#include <spectrum/" + EVEN + ">\n\n" +
				"uniform float timeDelta;\n\n" +
				"layout(location = 0) out vec4 sound;\n" +
				"#pragma se output format=rgba16f\n" +
				"layout(location = 1) out vec4 level;\n\n" +
				"void main() {\n" +
				"\tivec2 at = ivec2(gl_FragCoord.xy);\n" +
				"\tlevel = vec4(0.0);\n" +
				"\tfloat value = 128.0 + 128.0 * sampleOf(" + word +
				", at.x);\n" +
				"\tif (at.y == 0) {\n" +
				"\t\t// A full sine is 0.21 there. A tone falls slowly, by " +
				"time and not by\n" +
				"\t\t// frames.\n" +
				"\t\tlevel.r = mix(0.21 * evenLevel(tones, at.x),\n" +
				"\t\t\ttexelFetch(before, at, 0).r, " +
				"pow(0.8, 60.0 * timeDelta));\n" +
				"\t\tfloat decibels = 20.0 * log2(max(level.r, 1e-6)) / " +
				"log2(10.0);\n" +
				"\t\tvalue = 255.0 * (decibels + 100.0) / 70.0;\n" +
				"\t}\n" +
				"\t// In steps of a byte, rounded down.\n" +
				"\tsound = vec4(floor(clamp(value, 0.0, 255.0)) / 255.0, " +
				"0.0, 0.0, 1.0);\n" +
				"}\n";
	}
}
