package de.markusfisch.android.shadereditor.highlighter;

import static org.junit.Assert.assertEquals;

import androidx.annotation.NonNull;

import java.util.Arrays;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * Turns a text into one letter per character for the colour the editor
 * draws it in (LineStyles, a line at a time), the names of the tree included,
 * white space as no colour, since none is seen, so expectations read like the source
 * they describe.
 *
 * <pre>
 * .  no colour: whitespace, identifiers and operators (text colour)
 * x  invalid         k  keyword         d  directive
 * p  primitive type  v  vector type     m  matrix type
 * a  atomic counter  s  sampler type    i  image type
 * t  type name       b  builtin func    f  field selection
 * n  number          l  bool literal    r  precision
 * c  comment         o  control flow    q  type qualifier
 * g  string
 * </pre>
 */
final class Styles {
	private Styles() {
	}

	static void assertStyles(@NonNull String source, @NonNull String expected) {
		assertEquals(source, blank(source, expected), of(source));
	}

	@NonNull
	static String of(@NonNull String source) {
		char[] styles = new char[source.length()];
		Arrays.fill(styles, '.');
		Document document = new Document(Text.of(source));
		LineStyles lines = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		lines.setNames(GlslSyntax.INSTANCE.names(source, Syntax.Names.NONE)
				.colours());
		int lineStart = 0;
		for (int n = 0; n < document.text().lineCount(); ++n) {
			LineStyles.Runs runs = lines.runs(n);
			for (int r = 0; r < runs.size(); ++r) {
				char letter = letter(runs.style(r));
				for (int i = runs.start(r); i < runs.end(r); ++i) {
					styles[lineStart + i] = letter;
				}
			}
			lineStart += runs.line().text().length() + 1;
		}
		lines.close();
		return blank(source, new String(styles));
	}

	// The letters with a '.' where source has white space.
	@NonNull
	private static String blank(@NonNull String source,
			@NonNull String letters) {
		char[] chars = letters.toCharArray();
		for (int i = 0; i < chars.length && i < source.length(); ++i) {
			if (Character.isWhitespace(source.charAt(i))) {
				chars[i] = '.';
			}
		}
		return new String(chars);
	}

	private static char letter(@NonNull Style style) {
		switch (style) {
			case IDENTIFIER:
			case OPERATOR:
				return '.';
			case INVALID:
				return 'x';
			case KEYWORD:
				return 'k';
			case DIRECTIVE:
				return 'd';
			case PRIMITIVE:
				return 'p';
			case TYPE_VECTOR:
				return 'v';
			case TYPE_MATRIX:
				return 'm';
			case ATOMIC_COUNTER:
				return 'a';
			case TYPE_SAMPLER:
				return 's';
			case TYPE_IMAGE:
				return 'i';
			case TYPE:
				return 't';
			case BUILTIN_FUNCTION:
				return 'b';
			case FIELD_SELECTION:
				return 'f';
			case NUMBER:
				return 'n';
			case BOOL:
				return 'l';
			case PRECISION:
				return 'r';
			case COMMENT:
				return 'c';
			case CONTROL_FLOW:
				return 'o';
			case TYPE_QUALIFIER:
				return 'q';
			case STRING:
				return 'g';
		}
		throw new AssertionError("No letter for " + style);
	}
}
