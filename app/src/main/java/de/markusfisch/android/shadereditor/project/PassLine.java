package de.markusfisch.android.shadereditor.project;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where the size of a pass is written in the text of its file as it is
 * now, and what to write: the {@code scale=} and {@code size=} of its
 * {@code #pragma se pass} line, else a {@code scale=} for a line
 * without one, else a new line right after {@code #version}, or first.
 * Everything else stays byte for byte, comments and line ends too.
 * Nothing is changed where the text cannot be read for sure.
 */
public final class PassLine {
	/** Replace the characters from start to end of the text by text. */
	public record Edit(int start, int end, @NonNull String text) {
	}

	private static final Pattern PRAGMA = Pattern.compile(
			"^\\s*#\\s*pragma\\s+");
	// Also one that is misspelled: size= and scale= are of no other line.
	private static final Pattern SIZE = Pattern.compile(
			"#\\s*pragma\\s+(se\\s+(pass|target)\\b|.*\\s(size|scale)=)");
	private static final Pattern QUOTED = Pattern.compile(
			"\"[^\"]*\"|//.*|/\\*.*?\\*/");

	private PassLine() {
	}

	/** Whether line, one of a host directive, says the size of a pass. */
	static boolean saysSize(@NonNull String line) {
		return SIZE.matcher(QUOTED.matcher(line).replaceAll("")).find();
	}

	/** The property that makes a pass scale its project's size. */
	@NonNull
	public static String scaleProperty(double scale) {
		return "scale=" + new BigDecimal(scale)
				.setScale(6, RoundingMode.HALF_UP)
				.stripTrailingZeros().toPlainString();
	}

	/**
	 * The edit that gives the pass of text the size property says,
	 * scale= or size=, a share staying one of the pass that size="file"
	 * names, or null when its line cannot be changed
	 * for sure: a second one, one in a condition or over several lines,
	 * or a property that is no name=value.
	 */
	@Nullable
	public static Edit size(@NonNull String text, @NonNull String property) {
		String[] lines = text.split("\n", -1);
		var scan = PreprocessorScan.scan(Arrays.asList(lines), null);
		PreprocessorScan.Directive pass = null;
		PreprocessorScan.Directive version = null;
		for (var directive : scan.directives()) {
			if (directive.kind() == PreprocessorScan.Kind.VERSION &&
					version == null) {
				version = directive;
			} else if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
					isPass(directive.argument())) {
				if (pass != null) {
					return null;
				}
				pass = directive;
			}
		}
		if (pass == null) {
			return added(text, lines, version != null ? version.end() : 0,
					"#pragma se pass " + property);
		} else if (pass.depth() != 0 || pass.end() != pass.line()) {
			return null;
		}
		int line = pass.line() - 1;
		return changed(lines[line], scan.code().get(line),
				offset(lines, line), property);
	}

	// The change of the line raw, which starts at offset at; code is it
	// with blanks for its comments.
	@Nullable
	private static Edit changed(@NonNull String raw, @NonNull String code,
			int at,
			@NonNull String property) {
		Matcher head = PRAGMA.matcher(code);
		var tokens = head.find() ? tokens(code, head.end()) : null;
		if (tokens == null || tokens.size() < 2) {
			return null;
		}
		int[] size = null;
		int[] scale = null;
		for (int[] token : tokens.subList(2, tokens.size())) {
			String word = code.substring(token[0], token[1]);
			if (word.indexOf('=') < 1) {
				return null;
			} else if (word.startsWith("scale=")) {
				if (scale != null) {
					return null;
				}
				scale = token;
			} else if (word.startsWith("size=")) {
				if (size != null) {
					return null;
				}
				size = token;
			}
		}
		boolean named = size != null && code.startsWith("size=\"", size[0]);
		if (size != null && scale != null && !named) {
			return null;
		} else if (property.startsWith("scale=") && named && scale == null) {
			return new Edit(at + size[1], at + size[1], " " + property);
		} else if (property.startsWith("scale=") && scale != null) {
			return new Edit(at + scale[0], at + scale[1], property);
		} else if (size != null && scale != null) {
			// Pixels stand for both; what is between them stays.
			int[] first = size[0] < scale[0] ? size : scale;
			int[] last = first == size ? scale : size;
			return new Edit(at + first[0], at + last[1], property +
					raw.substring(first[1], last[0]).stripTrailing());
		} else if (size != null || scale != null) {
			int[] one = size != null ? size : scale;
			return new Edit(at + one[0], at + one[1], property);
		}
		int after = at + tokens.get(1)[1];
		return new Edit(after, after, " " + property);
	}

	// The words of code from offset start on as [start, end), a quoted
	// path in one; null for a quote that is not closed.
	@Nullable
	private static List<int[]> tokens(@NonNull String code, int start) {
		var tokens = new ArrayList<int[]>();
		for (int i = start; i < code.length(); ++i) {
			if (Character.isWhitespace(code.charAt(i))) {
				continue;
			}
			int from = i;
			for (; i < code.length() &&
					!Character.isWhitespace(code.charAt(i)); ++i) {
				if (code.charAt(i) == '"' &&
						(i = code.indexOf('"', i + 1)) < 0) {
					return null;
				}
			}
			tokens.add(new int[]{from, i});
		}
		return tokens;
	}

	// line as a new line behind the first count lines, ended like the
	// last of them, or first.
	@NonNull
	private static Edit added(@NonNull String text, @NonNull String[] lines,
			int count, @NonNull String line) {
		String eol = lines[Math.max(count - 1, 0)].endsWith("\r")
				? "\r\n"
				: "\n";
		if (count > 0 && count >= lines.length) {
			return new Edit(text.length(), text.length(), eol + line);
		}
		int at = offset(lines, count);
		return new Edit(at, at, line + eol);
	}

	// Where the line after the first count lines starts.
	private static int offset(@NonNull String[] lines, int count) {
		int at = 0;
		for (int i = 0; i < count; ++i) {
			at += lines[i].length() + 1;
		}
		return at;
	}

	private static boolean isPass(@NonNull String argument) {
		String[] words = argument.split("\\s+", 3);
		return words.length > 1 && words[0].equals("se") &&
				words[1].equals("pass");
	}
}
