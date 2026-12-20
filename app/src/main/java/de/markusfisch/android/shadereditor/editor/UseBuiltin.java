package de.markusfisch.android.shadereditor.editor;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.PreprocessorScan;

// Renames the uniform from to to as whole words outside comments, macros
// too: where to is no name in code, from is declared, no #include; else null.
public final class UseBuiltin {
	public record Edit(int start, int end, String text) {
	}

	public static Edit edit(String text, String from,
			String to) {
		// A path in quotes is no use of a name.
		StringBuilder blanked = new StringBuilder(PreprocessorScan.code(text));
		Matcher quoted = Pattern.compile("\"[^\"\n]*\"").matcher(blanked);
		while (quoted.find()) {
			for (int i = quoted.start(); i < quoted.end(); ++i) {
				blanked.setCharAt(i, ' ');
			}
		}
		String code = blanked.toString();
		Matcher found = word(from).matcher(code);
		if (Pattern.compile("(?m)^[ \\t]*#[ \\t]*include\\b")
				.matcher(code).find() || word(to).matcher(code).find() ||
				!Pattern.compile("\\buniform\\b[^;{}]*?" + word(from))
						.matcher(code).find() || !found.find()) {
			return null;
		}
		int start = found.start();
		int end = start;
		StringBuilder out = new StringBuilder();
		do {
			out.append(text, end, found.start()).append(to);
			end = found.end();
		} while (found.find());
		return new Edit(start, end, out.toString());
	}

	// A member of a struct is another name.
	private static Pattern word(String name) {
		return Pattern.compile("(?<![\\w.])" + Pattern.quote(name) + "\\b");
	}
}
