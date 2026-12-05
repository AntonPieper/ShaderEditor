package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of one program as the driver gets it, and the origin of
 * each of its lines: the one place that makes it. The engine compiles
 * this text, and whoever has to know what the compiler reads, as the
 * uses of a declaration do, reads this text and no description of it.
 *
 * It is made of the lines of a pass with its includes expanded and its
 * host directives blanked ({@link PassSource#lines}), in this order:
 * the characters a compiler cannot read are left out where they end a
 * line of code right behind a backslash, so that the line goes on as
 * it was written to; the lines a temporary build adds are put in; the
 * lines the engine generates are put behind the head; and every
 * character a compiler cannot read becomes a space.
 *
 * @param text      the text, each line ended by a line feed
 * @param sourceMap the origin of every line of it
 * @param version   the version of the language it is written in, 100
 *                  when it says none
 */
public record CompiledSource(String text, SourceMap sourceMap, int version) {
	/** What the engine defines before the first line of code. */
	public static final String SHADER_EDITOR = "SHADER_EDITOR";

	private static final Pattern VERSION = Pattern.compile("\\d{1,9}");
	private static final Pattern EXTERNAL_SAMPLER = Pattern.compile(
			"\\bsamplerExternalOES\\b");

	/**
	 * Return what the driver gets for the lines of a program.
	 *
	 * @param head how many of the lines must stay first
	 */
	public static CompiledSource of(List<String> lines, int head,
			SourceMap sourceMap) {
		return of(lines, PreprocessorScan.scan(lines, null), head, sourceMap,
				0, List.of(), new ArrayList<>(lines.size() + 2));
	}

	/**
	 * As {@link #of}, with the scan of the lines that the caller has,
	 * and with lines a temporary build adds behind line after; the lines
	 * of the text, without their line feeds, are put in text, which is
	 * empty.
	 */
	public static CompiledSource of(List<String> lines,
			PreprocessorScan scan, int head, SourceMap sourceMap, int after,
			List<String> added, List<String> text) {
		int version = version(scan);
		List<String> generated = new ArrayList<>();
		generated.add("#define " + SHADER_EDITOR + " 1");
		// No name in the code, not a comment, goes on in the next line.
		boolean external = false;
		for (String code : scan.code()) {
			external = external || EXTERNAL_SAMPLER.matcher(code).find();
		}
		if (external) {
			generated.add(version >= 300
					? "#extension GL_OES_EGL_image_external_essl3 : require"
					: "#extension GL_OES_EGL_image_external : require");
		}
		// A line of code that ends behind a backslash in characters
		// a compiler cannot read goes on in the next line, as it was
		// written to: they are left out, where a space would end it.
		for (int i = 0; i < lines.size(); ++i) {
			String line = lines.get(i);
			int tail = SourceText.afterContinuation(line,
					scan.code().get(i));
			text.add(tail < 0 ? line : line.substring(0, tail));
		}
		if (!added.isEmpty()) {
			text.addAll(after, added);
			sourceMap = sourceMap.insertGenerated(after, added.size());
		}
		text.addAll(head, generated);
		// One copy of the text: the lines are joined into a builder of
		// its size.
		int length = 0;
		for (int i = 0; i < text.size(); ++i) {
			String line = removeNonAscii(text.get(i));
			text.set(i, line);
			length += line.length() + 1;
		}
		StringBuilder joined = new StringBuilder(length);
		for (String line : text) {
			joined.append(line).append('\n');
		}
		return new CompiledSource(joined.toString(),
				sourceMap.insertGenerated(head, generated.size()), version);
	}

	/**
	 * Whether an engine of OpenGL ES glesVersion compiles a text of
	 * #version version: GLSL ES 3.00 and later need OpenGL ES 3.0. The
	 * engine refuses any other before compiling it.
	 */
	public static boolean compiles(int version, int glesVersion) {
		return version < 300 || glesVersion >= 3;
	}

	/** Return the version the lines of a scan say, 100 if none. */
	public static int version(PreprocessorScan scan) {
		for (PreprocessorScan.Directive directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.VERSION) {
				Matcher matcher = VERSION.matcher(directive.argument());
				return matcher.lookingAt()
						? Integer.parseInt(matcher.group())
						: 100;
			}
		}
		return 100;
	}

	// Non-ASCII characters crash some shader compilers, so each becomes
	// a space here, at the last step before the compiler, and never in
	// the stored text. In a comment that changes nothing; in code
	// preparation warned of it. A line of ASCII is returned as it is.
	private static String removeNonAscii(String line) {
		for (int i = 0; i < line.length(); ++i) {
			char c = line.charAt(i);
			if (c != '\t' && (c < 0x20 || c > 0x7e)) {
				return line.replaceAll("[^\\x09\\x20-\\x7E]", " ");
			}
		}
		return line;
	}
}
