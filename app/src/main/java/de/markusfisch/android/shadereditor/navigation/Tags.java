package de.markusfisch.android.shadereditor.navigation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.syntax.DocComment;

/**
 * The words a shader file is found by beside its name: those a doc comment
 * of it says on a line of nothing but #words, then those its code says by
 * what it reads and uses. A word of {@link TagWords} is kept as its
 * English one, any other as it is written. One pass over the text, as
 * thousands of files are read while one types.
 */
public final class Tags {
	/** Starts a word in a comment and in a search. */
	public static final char SIGN = '#';

	private static final String[] ENDINGS = {
			".frag", ".vert", ".glsl", ".fs", ".fsh"};
	// What a line of #words in a comment is not.
	private static final Set<String> DIRECTIVES = new HashSet<>(Arrays.asList(
			"define", "undef", "include", "if", "ifdef", "ifndef", "else",
			"elif", "endif", "pragma", "version", "extension", "error",
			"line"));
	// The word the code says by each uniform it declares.
	private static final Map<String, String> READS = new HashMap<>();

	static {
		reads("touch", "touch touchStart mouse pointerCount pointers touchEvents");
		reads("tilt", "gravity linear gyroscope magnetic rotationVector " +
				"rotationMatrix orientation inclinationMatrix inclination " +
				"accelerometerReadings gyroscopeReadings magneticReadings " +
				"gyroscopeUncalibratedReadings magneticUncalibratedReadings");
		reads("microphone", "micAmplitude microphoneSamples " +
				"microphoneUnprocessedSamples");
		reads("camera", "cameraBack cameraFront cameraOrientation " +
				"cameraAddent cameraBackExposures cameraFrontExposures");
		reads("clock", "date daytime");
		reads("feedback", "backbuffer");
	}

	private Tags() {
	}

	private static void reads(String word, String uniforms) {
		for (String uniform : uniforms.split(" ")) {
			READS.put(uniform, word);
		}
	}

	/** Whether the file at path is read for them: a shader or a part. */
	public static boolean reads(String path) {
		// A lib/ holds copies, whose words are no shader's own.
		return isShader(path) && !path.startsWith("lib/") &&
				!path.contains("/lib/");
	}

	/** Whether the file at path is named as a shader or a part of one. */
	public static boolean isShader(String path) {
		String name = path.toLowerCase(Locale.ROOT);
		for (String ending : ENDINGS) {
			if (name.endsWith(ending)) {
				return true;
			}
		}
		return false;
	}

	/** The words of a file with text, its author's first. */
	public static Set<String> of(String text) {
		Set<String> said = new LinkedHashSet<>();
		Set<String> read = new LinkedHashSet<>();
		int length = text.length();
		// In a ``` of the doc comment lines that go on.
		boolean fence = false;
		boolean uniform = false;
		// No code stands before on this line.
		boolean alone = true;
		for (int i = 0; i < length; ) {
			char c = text.charAt(i);
			char next = i + 1 < length ? text.charAt(i + 1) : 0;
			if (c == '/' && (next == '/' || next == '*')) {
				int end = next == '/' ? lineEnd(text, i) : blockEnd(text, i);
				if (DocComment.is(text, i, end)) {
					fence = doc(text, i, end, fence && next == '/', said);
				} else {
					fence = false;
				}
				i = end;
			} else if (c == '\n') {
				alone = true;
				++i;
			} else if (c <= ' ') {
				++i;
			} else if (c == '#' && alone) {
				int end = directiveEnd(text, i);
				directive(text.substring(i + 1, end), read);
				fence = false;
				alone = false;
				i = end;
			} else if (isName(c)) {
				int start = i;
				while (i < length && isName(text.charAt(i))) {
					++i;
				}
				if (uniform) {
					String word = READS.get(text.substring(start, i));
					if (word != null) {
						read.add(word);
					}
				} else {
					uniform = i - start == 7 &&
							text.startsWith("uniform", start);
				}
				alone = false;
				fence = false;
			} else {
				uniform &= c != ';' && c != '{';
				alone = false;
				fence = false;
				++i;
			}
		}
		for (String word : read) {
			said.add(word);
		}
		return said;
	}

	/** Whether word is one the code says by what it reads and uses. */
	static boolean isRead(String word) {
		return READS.containsValue(word) || word.equals("controls") ||
				word.equals("vertices");
	}

	/** Whether words, as a comment's paragraph reads, are only #words. */
	public static boolean isLine(String words) {
		return !words(words, 0, words.length()).isEmpty();
	}

	/**
	 * A word without case, hyphens, blanks and, for a Latin letter, its
	 * accent: "Ray-Marching" and "raymarching" are one, and so are "über"
	 * and "uber", but not "й" and "и".
	 */
	public static String plain(String word) {
		String parts = Normalizer.normalize(word, Normalizer.Form.NFKD);
		StringBuilder kept = new StringBuilder(parts.length());
		boolean latin = false;
		for (int i = 0; i < parts.length(); ) {
			int c = parts.codePointAt(i);
			i += Character.charCount(c);
			if (Character.isLetterOrDigit(c)) {
				latin = c < 0x250;
				kept.appendCodePoint(c);
			} else if (!latin && isMark(c)) {
				kept.appendCodePoint(c);
			}
		}
		return kept.toString().toLowerCase(Locale.ROOT);
	}

	// Takes the lines of the doc comment from start to end that are only
	// words; returns whether a fence is open behind it.
	private static boolean doc(String text, int start, int end,
			boolean fence, Set<String> words) {
		boolean block = text.charAt(start + 1) == '*';
		int last = block && end - start >= 4 && text.startsWith("*/", end - 2)
				? end - 2 : end;
		for (int from = start, to; from < last; from = to + 1) {
			to = text.indexOf('\n', from);
			to = to < 0 || to > last ? last : to;
			int a = from;
			int b = to;
			while (a < b && text.charAt(a) <= ' ') {
				++a;
			}
			if (from == start) {
				// The mark: ///, //!, /** or /*!.
				for (a += 2; a < b && (text.charAt(a) == '!' ||
						text.charAt(a) == (block ? '*' : '/') ||
						text.charAt(a) == '<'); ++a) {
				}
			}
			while (block && a < b && (text.charAt(a) == '*' ||
					text.charAt(a) <= ' ')) {
				++a;
			}
			while (a < b && text.charAt(a) <= ' ') {
				++a;
			}
			while (b > a && (text.charAt(b - 1) <= ' ' ||
					block && text.charAt(b - 1) == '*')) {
				--b;
			}
			if (text.startsWith("```", a)) {
				fence = !fence;
			} else if (!fence && a < b && text.charAt(a) == SIGN) {
				for (String word : words(text, a, b)) {
					words.add(TagWords.of(word));
				}
			}
		}
		return fence;
	}

	// The words of a line from start to end, without their #, if it is
	// nothing but them; else none.
	private static List<String> words(String text, int start, int end) {
		List<String> words = new ArrayList<>();
		for (int i = start; i < end; ) {
			if (text.charAt(i) != SIGN) {
				return new ArrayList<>();
			}
			int from = ++i;
			while (i < end) {
				int c = text.codePointAt(i);
				if (!Character.isLetterOrDigit(c) && (i == from ||
						c != '-' && c != '_' && !isMark(c))) {
					break;
				}
				i += Character.charCount(c);
			}
			String word = text.substring(from, i);
			if (i == from || !isTag(word)) {
				return new ArrayList<>();
			}
			words.add(word);
			int gap = i;
			while (i < end && (text.charAt(i) <= ' ' ||
					text.charAt(i) == ',')) {
				++i;
			}
			if (i < end && i == gap) {
				return new ArrayList<>();
			}
		}
		return words;
	}

	// Not a number, a directive, or a colour: of hex digits, with a number
	// or an ff in it, as #0af and #ffffff, which #fade has not.
	private static boolean isTag(String word) {
		boolean digit = false;
		boolean letter = false;
		boolean hex = true;
		for (int i = 0; i < word.length(); ++i) {
			char c = word.charAt(i);
			digit |= c >= '0' && c <= '9';
			letter |= Character.isLetter(c);
			hex &= Character.digit(c, 16) > -1 && c < 0x80;
		}
		int length = word.length();
		return letter && !DIRECTIVES.contains(word) && !(hex && (digit ||
				word.toLowerCase(Locale.ROOT).contains("ff")) &&
				(length == 3 || length == 4 || length == 6 || length == 8));
	}

	// The words a directive, without its #, says.
	private static void directive(String line, Set<String> words) {
		String[] parts = line.trim().split("\\s+");
		if (parts.length > 1 && parts[0].equals("include") &&
				parts[1].startsWith("<")) {
			int slash = parts[1].indexOf('/');
			if (slash > 1) {
				words.add(TagWords.of(parts[1].substring(1, slash)));
			}
		} else if (parts.length > 2 && parts[0].equals("pragma") &&
				parts[1].equals("se")) {
			switch (parts[2]) {
				case "control":
					words.add("controls");
					break;
				case "draw":
					words.add("vertices");
					break;
				case "input":
					if (parts.length > 3 && parts[3].equals("self") ||
							line.contains("frame=previous")) {
						words.add("feedback");
					}
					break;
				default:
			}
		}
	}

	private static int lineEnd(String text, int from) {
		int end = text.indexOf('\n', from);
		return end < 0 ? text.length() : end;
	}

	private static int blockEnd(String text, int from) {
		int end = text.indexOf("*/", from + 2);
		return end < 0 ? text.length() : end + 2;
	}

	// Where the directive at from ends: its line, or a comment on it.
	private static int directiveEnd(String text, int from) {
		boolean quoted = false;
		int i = from;
		for (; i < text.length() && text.charAt(i) != '\n'; ++i) {
			char c = text.charAt(i);
			quoted ^= c == '"';
			if (!quoted && c == '/' && i + 1 < text.length() &&
					(text.charAt(i + 1) == '/' || text.charAt(i + 1) == '*')) {
				break;
			}
		}
		return i;
	}

	private static boolean isName(char c) {
		return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' ||
				c >= '0' && c <= '9' || c == '_';
	}

	private static boolean isMark(int c) {
		int type = Character.getType(c);
		return type == Character.NON_SPACING_MARK ||
				type == Character.COMBINING_SPACING_MARK;
	}
}
