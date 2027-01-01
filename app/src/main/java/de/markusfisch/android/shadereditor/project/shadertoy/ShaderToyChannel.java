package de.markusfisch.android.shadereditor.project.shadertoy;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyShader.Input;

/**
 * One channel of a tab as its file declares it: the lines up to the
 * declaration of the sampler, and what to tell when the channel does
 * not read what it read on ShaderToy.
 *
 * @param number  0 to 3
 * @param sampler the type of its sampler
 * @param lines   comments, an input when there is one, the declaration
 * @param warning what was not carried over, or null; its English is also
 *                the comment above the declaration
 */
record ShaderToyChannel(int number, String sampler, String lines,
		Said warning) {
	private static final Pattern AFTER = Pattern.compile("[,.] ");

	/** A channel that reads a buffer, as source names it in the line. */
	static ShaderToyChannel buffer(int number, Input input, String source,
			String label, boolean previous) {
		String name = "iChannel" + number;
		return new ShaderToyChannel(number, "sampler2D",
				"// " + name + ": " + label + (previous
						? ", as it was the frame before.\n"
						: ", as drawn in this frame.\n") +
						"#pragma se input " + source +
						(previous ? " frame=previous" : "") +
						(smooth(input) ? " filter=linear" : "") +
						(input.filter().equals("mipmap")
								? " mipmap=linear"
								: "") +
						wrap(input) + "\n" +
						"uniform sampler2D " + name + ";\n",
				null);
	}

	/** A channel that read something the project does not have. */
	static ShaderToyChannel missing(int number, Input input) {
		String name = "iChannel" + number;
		String source = input.source().isEmpty()
				? ""
				: " (" + ShaderToyHeader.line(input.source()) + ")";
		String sampler = "sampler2D";
		Said.Kind kind;
		// What the sentence names besides the channel.
		String named = source;
		String attach = null;
		switch (input.kind()) {
			case "texture":
				kind = Said.Kind.TOY_TEXTURE;
				attach = (input.filter().equals("mipmap")
						? " mipmap=linear"
						: smooth(input) ? "" : " filter=nearest") +
						wrap(input);
				break;
			case "cubemap":
				sampler = "samplerCube";
				if (input.source().contains("/previz/cubemap")) {
					kind = Said.Kind.TOY_CUBE_A;
					named = "";
				} else {
					kind = Said.Kind.TOY_CUBEMAP;
					attach = "";
				}
				break;
			case "volume":
				sampler = "sampler3D";
				kind = Said.Kind.TOY_VOLUME;
				break;
			case "keyboard":
				kind = Said.Kind.TOY_KEYBOARD;
				named = "";
				break;
			case "webcam":
				kind = Said.Kind.TOY_WEBCAM;
				named = "";
				break;
			case "mic":
				kind = Said.Kind.TOY_MIC;
				named = "";
				break;
			case "music":
			case "musicstream":
				kind = Said.Kind.TOY_MUSIC;
				break;
			case "video":
				kind = Said.Kind.TOY_VIDEO;
				break;
			case "buffer":
				kind = Said.Kind.TOY_BUFFER;
				named = "";
				break;
			default:
				kind = Said.Kind.TOY_KIND;
				named = ShaderToyHeader.line(input.kind());
				break;
		}
		Said said = Said.of(kind, name, named);
		String english = said.english();
		// The comment breaks after what the channel read.
		Matcher after = AFTER.matcher(english);
		int end = after.find(english.indexOf(named) + named.length())
				? after.start() : english.length() - 1;
		StringBuilder sb = new StringBuilder("// " +
				english.substring(0, end + 1) + "\n// " +
				english.substring(end + 2) + "\n");
		if (attach != null) {
			sb.append(sampler.equals("samplerCube")
					? "// A cubemap is one picture of six squares side " +
					"by side: +X, -X, +Y, -Y, +Z, -Z.\n"
					: "");
			sb.append(input.upright()
					? ""
					: "// ShaderToy read it upside down; the app reads a " +
					"picture upright.\n");
			sb.append("// Put a picture into this folder and take the " +
					"\"//\" off the next line:\n" +
					"// #pragma se input \"channel" + number + ".png\"" +
					attach + "\n");
		}
		return new ShaderToyChannel(number, sampler,
				sb.append("uniform ").append(sampler).append(' ')
						.append(name).append(";\n").toString(),
				said);
	}

	/** A channel the code names and ShaderToy had nothing on. */
	static ShaderToyChannel unattached(int number) {
		String name = "iChannel" + number;
		return new ShaderToyChannel(number, "sampler2D",
				"// " + name + ": nothing was attached to it on " +
						"ShaderToy. It reads black.\n" +
						"uniform sampler2D " + name + ";\n", null);
	}

	/** A channel of a pasted tab: the engine says it reads black. */
	static ShaderToyChannel declared(int number, boolean cube) {
		String sampler = cube ? "samplerCube" : "sampler2D";
		return new ShaderToyChannel(number, sampler,
				"uniform " + sampler + " iChannel" + number + ";\n", null);
	}

	/**
	 * A channel of code that came without what its channels read;
	 * choices are the input lines it may get.
	 */
	static ShaderToyChannel unknown(int number, List<String> choices) {
		String name = "iChannel" + number;
		StringBuilder sb = new StringBuilder("// " + name + ": the code " +
				"does not say what this channel reads, so it reads " +
				"black.\n// Take the \"//\" off the line of what it " +
				"reads:\n");
		for (String choice : choices) {
			sb.append("// ").append(choice).append('\n');
		}
		sb.append("// #pragma se input \"channel").append(number)
				.append(".png\"\n");
		return new ShaderToyChannel(number, "sampler2D",
				sb.append("uniform sampler2D ").append(name).append(";\n")
						.toString(),
				Said.of(Said.Kind.TOY_UNKNOWN, name));
	}

	// As ShaderToy reads the settings: linear and mipmap are smooth,
	// anything else is nearest; clamp clamps, anything else repeats.
	private static boolean smooth(Input input) {
		return input.filter().equals("linear") ||
				input.filter().equals("mipmap");
	}

	private static String wrap(Input input) {
		return input.wrap().equals("clamp") ? "" : " wrap=repeat";
	}
}
