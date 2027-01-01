package de.markusfisch.android.shadereditor.editor;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;

/**
 * Puts the precision of float or int into a document, in the head of the
 * file, above the uniforms and below #version: for float the block the
 * conversion from ShaderToy's form writes, for int a line above all code
 * and every #include.
 */
public final class AddPrecision {
	public static final String BLOCK =
			"#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
					"precision highp float;\n" +
					"#else\n" +
					"precision mediump float;\n" +
					"#endif\n";

	private AddPrecision() {
	}

	private static final String INT = "precision highp int;\n";
	// A whole one, in plain words.
	private static final Pattern STATEMENT = Pattern.compile(
			"\\s*precision\\s+\\w+\\s+\\w+\\s*;\\s*");

	/**
	 * Whether the line of int has a place in lines where it surely cures
	 * what follows, and does not stand there.
	 */
	public static boolean takesInt(List<String> lines) {
		return placeOfInt(lines) >= 0;
	}

	/** Add the line of int to document as one undo step, if it takes it. */
	public static boolean applyInt(Document document) {
		String text = document.text().toString();
		List<String> lines = lines(text);
		int place = placeOfInt(lines);
		if (place < 0) {
			return false;
		}
		String line = ofInt(PreprocessorScan.scan(lines, null));
		boolean last = place == lines.size();
		int at = last ? text.length() : document.text().lineStart(place);
		document.replace(at, at, Text.of(last ? "\n" + line : line));
		return true;
	}

	/** The lines of text, as takesInt reads them. */
	public static List<String> lines(String text) {
		return Arrays.asList(text.split("\n", -1));
	}

	// Only GLSL ES 1.00 has phones without it.
	private static String ofInt(PreprocessorScan scan) {
		return CompiledSource.version(scan) >= 300 ? INT
				: "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" + INT + "#endif\n";
	}

	// How many lines stand above it: #version, every #extension and the
	// precisions right behind them, or a comment at the top with an empty
	// line behind it. -1 where code stands above an #extension, or where the
	// line is there already.
	private static int placeOfInt(List<String> lines) {
		PreprocessorScan scan = PreprocessorScan.scan(lines, null);
		if (!scan.diagnostics().isEmpty()) {
			return -1;
		}
		BitSet directives = new BitSet();
		int head = 0;
		int include = lines.size();
		for (PreprocessorScan.Directive directive : scan.directives()) {
			directives.set(directive.line() - 1, directive.end());
			if (directive.kind() == PreprocessorScan.Kind.VERSION) {
				head = directive.end();
			} else if (directive.kind() == PreprocessorScan.Kind.INCLUDE) {
				include = Math.min(include, directive.line() - 1);
			}
		}
		int place = scan.behindExtensions(head);
		if (include < place) {
			return -1;
		}
		for (int i = 0; i < place; ++i) {
			if (!directives.get(i) && !scan.code().get(i).isBlank()) {
				return -1;
			}
		}
		for (int i = place; i < lines.size() && !directives.get(i); ++i) {
			String code = scan.code().get(i);
			boolean open = scan.openComments().get(i);
			if (!open && (STATEMENT.matcher(code).matches() ||
					place == 0 && i > 0 && lines.get(i).isBlank())) {
				if (code.trim().equals(INT.trim())) {
					return -1;
				}
				place = i + 1;
			} else if (!code.isBlank()) {
				break;
			}
		}
		return String.join("\n", lines.subList(place, Math.min(place + 3,
				lines.size()))).startsWith(ofInt(scan).trim()) ? -1 : place;
	}

	/** Add the block to document as one undo step. */
	public static void apply(Document document) {
		AddUniform.Place place = AddUniform.head(
				document.text().toString());
		String inserted = place.afterLine() ? "\n" + BLOCK : BLOCK + "\n";
		if (place.afterEndif()) {
			inserted = "\n" + inserted;
		}
		document.replace(place.offset(), place.offset(),
				Text.of(inserted));
	}
}
