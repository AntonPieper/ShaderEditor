package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Room;

/**
 * The text of one program as the driver gets it, and the origin of each
 * line: the one place that makes it. Whoever has to know what the
 * compiler reads, as the uses of a declaration do, reads this text and no
 * description of it.
 *
 * @param text    each line ended by a line feed
 * @param version the version of the language it is written in, 100 when
 *                it says none
 */
public record CompiledSource(String text, SourceMap sourceMap, int version) {
	/** What the engine defines before the first line of code. */
	public static final String SHADER_EDITOR = "SHADER_EDITOR";

	// head: how many of the lines must stay first.
	public static CompiledSource of(List<String> lines, int head,
			SourceMap sourceMap) {
		return of(lines, PreprocessorScan.scan(lines, null), head, sourceMap,
				0, List.of(), new ArrayList<>(lines.size() + 2));
	}

	// With the caller's scan of lines, and the lines a temporary build
	// adds behind line after; the text's lines, without line feeds, go
	// into text, which is empty.
	public static CompiledSource of(List<String> lines,
			PreprocessorScan scan, int head, SourceMap sourceMap, int after,
			List<String> added, List<String> text) {
		new Room().take(16 * lines.size());
		int version = version(scan);
		List<String> generated = new ArrayList<>();
		generated.add("#define " + SHADER_EDITOR + " 1");
		// No name in the code, not a comment, goes on in the next line.
		boolean external = false;
		for (String code : scan.code()) {
			external = external ||
					Word.find(code, "samplerExternalOES", 0) >= 0;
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
		for (int i = 0; i < text.size(); ++i) {
			text.set(i, removeNonAscii(text.get(i)));
		}
		return new CompiledSource(join(text, true),
				sourceMap.insertGenerated(head, generated.size()), version);
	}

	// Lines of ASCII, with a line feed between them, and one behind the
	// last if ended. By way of bytes: a builder would take as much as the
	// text beside it.
	public static String join(List<String> lines, boolean ended) {
		int length = ended || lines.isEmpty() ? 0 : -1;
		for (String line : lines) {
			length += line.length() + 1;
		}
		int size = length;
		return Room.whole(3L * size, () -> joined(lines, size));
	}

	private static String joined(List<String> lines, int length) {
		byte[] ascii = new byte[length];
		int at = 0;
		for (String line : lines) {
			for (int i = 0, n = line.length(); i < n; ++i) {
				ascii[at++] = (byte) line.charAt(i);
			}
			if (at < length) {
				ascii[at++] = '\n';
			}
		}
		return new String(ascii, StandardCharsets.ISO_8859_1);
	}

	// The newest GLSL ES a context of OpenGL ES major.minor compiles:
	// 100, or from 3.0 on 300, 310 or 320.
	public static int language(int major, int minor) {
		return major < 3 ? 100 : 300 + 10 * Math.min(minor, 2);
	}

	// GLSL ES 3.00 and later need OpenGL ES 3.0, 3.10 and 3.20 the version
	// of OpenGL ES beside them; the engine refuses such a text before
	// compiling it. Any other number is the driver's to refuse.
	public static boolean compiles(int version, int language) {
		return version < 300 || language >= 300 &&
				(version != 310 && version != 320 || version <= language);
	}

	// As 3.1 for 310.
	public static String openGlEs(int version) {
		return version / 100 + "." + version / 10 % 10;
	}

	// 100 if the lines say none.
	public static int version(PreprocessorScan scan) {
		for (PreprocessorScan.Directive directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.VERSION) {
				String argument = directive.argument();
				// The digits in front, nine at most.
				int end = 0;
				while (end < Math.min(argument.length(), 9) &&
						Word.isDigit(argument.charAt(end))) {
					++end;
				}
				return end > 0
						? Integer.parseInt(argument.substring(0, end))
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
			if (!isAscii(line.charAt(i))) {
				return withoutNonAscii(line);
			}
		}
		return line;
	}

	private static String withoutNonAscii(String line) {
		StringBuilder ascii = new StringBuilder(line.length());
		for (int i = 0; i < line.length(); ) {
			int c = line.codePointAt(i);
			ascii.append(isAscii(c) ? (char) c : ' ');
			i += Character.charCount(c);
		}
		return ascii.toString();
	}

	private static boolean isAscii(int c) {
		return c == '\t' || (c >= 0x20 && c <= 0x7e);
	}
}
