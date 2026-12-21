package de.markusfisch.android.shadereditor.project;

/** Whole words in code: names and keywords, of letters, digits and "_". */
public final class Word {
	private Word() {
	}

	// Where word first stands by itself in code at from or behind it, or -1.
	public static int find(String code, String word, int from) {
		for (int at; (at = code.indexOf(word, from)) >= 0; from = at + 1) {
			if ((at == 0 || !isPart(code.charAt(at - 1))) &&
					end(code, at) == at + word.length()) {
				return at;
			}
		}
		return -1;
	}

	// The end of the word that starts at at; at itself when none does.
	public static int end(String code, int at) {
		while (at < code.length() && isPart(code.charAt(at))) {
			++at;
		}
		return at;
	}

	// The first character at at or behind it that is no white space.
	public static int skipSpace(String code, int at) {
		while (at < code.length() && isSpace(code.charAt(at))) {
			++at;
		}
		return at;
	}

	public static boolean isSpace(char c) {
		return c == ' ' || (c >= '\t' && c <= '\r');
	}

	public static boolean isDigit(char c) {
		return c >= '0' && c <= '9';
	}

	private static boolean isPart(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
				isDigit(c) || c == '_';
	}
}
