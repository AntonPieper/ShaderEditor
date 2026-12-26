package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Random;

import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;

public class FunctionDocTest {
	private static FunctionDoc of(String text, int at, boolean named) {
		return FunctionDoc.of(GlslKnowledge.of(text).symbols(),
				Text.of(text), at, at, named);
	}

	// Describes the function f of before; | is the caret in after.
	private static void describes(String before, String after) {
		int at = before.indexOf("f(");
		Document document = new Document(Text.of(before));
		FunctionDoc doc = of(before, at, true);
		assertNotNull(before, doc);
		doc.apply(document);
		String now = document.text().toString();
		int caret = document.selection().head();
		assertEquals(after, now.substring(0, caret) + "|" +
				now.substring(caret));
		if (doc.before() != null) {
			document.undo();
		}
		assertEquals(before, document.text().toString());
	}

	@Test
	public void anEmptyCommentGoesAboveOneThatHasNone() {
		describes("float f(vec2 p) {\n}\n", "/// |\nfloat f(vec2 p) {\n}\n");
		describes("float a;\n\tfloat f() {}\n",
				"float a;\n\t/// |\n\tfloat f() {}\n");
		describes("float a; float f() {}",
				"float a; \n/// |\nfloat f() {}");
		describes("highp vec4\nf();", "/// |\nhighp vec4\nf();");
		// What is not written as a description stays.
		describes("// Plain\nfloat f() {}\n", "// Plain\n/// |\nfloat f() {}\n");
		describes("/// Of the file\n\nfloat f() {}\n",
				"/// Of the file\n\n/// |\nfloat f() {}\n");
	}

	@Test
	public void theCaretGoesIntoTheOneThereIs() {
		describes("/// Eins\n/// zwei\nfloat f() {}\n",
				"/// |Eins\n/// zwei\nfloat f() {}\n");
		describes("/**\n * Eins\n *\n * zwei\n */\nfloat f() {}\n",
				"/**\n * |Eins\n *\n * zwei\n */\nfloat f() {}\n");
		describes("/** Eins */ float f() {}\n",
				"/** |Eins */ float f() {}\n");
		describes("/// \nfloat f() {}\n", "/// |\nfloat f() {}\n");
		describes("///\nfloat f() {}\n", "///|\nfloat f() {}\n");
		describes("/** */\nfloat f() {}\n", "/** |*/\nfloat f() {}\n");
		describes("/**\n */\nfloat f() {}\n",
				"/**|\n */\nfloat f() {}\n");
		describes("/**\n * Eins\n */ float f() {}\n",
				"/**\n * |Eins\n */ float f() {}\n");
		for (String between : new String[]{"// Plain\n", "/* Plain */\n",
				"// a\n/*\n * b\n */\n", "/* Plain */ "}) {
			describes("/// Eins\n" + between + "float f() {}\n",
					"/// |Eins\n" + between + "float f() {}\n");
		}
		String words = "wort ".repeat(1_000);
		describes("/**\n * " + words + "\n */\nfloat f() {}\n",
				"/**\n * |" + words + "\n */\nfloat f() {}\n");
	}

	@Test
	public void whatIsNoDescriptionIsLeftAbove() {
		for (String above : new String[]{"/* Plain */\n", "/***/\n",
				"/* a\n * b\n */\n", "// a */\n", "/** a */ float b;\n",
				"/** a */ /* b */\n", " */\n",
				"/// a\n\n// b\n", "/// a\nfloat b; // c\n"}) {
			describes(above + "float f() {}\n",
					above + "/// |\nfloat f() {}\n");
		}
	}

	@Test
	public void theFunctionIsTheOneAround() {
		String text = "float a;\nfloat f() {\n\treturn 1.;\n}\nfloat b;\n";
		assertNotNull(of(text, text.indexOf("return"), false));
		assertNull(of(text, text.indexOf("return"), true));
		assertNull(of(text, 2, false));
		assertNull(of(text, text.indexOf(" b"), false));
	}

	@Test
	public void theCaretInTheCommentIsInTheFunctionBelow() {
		for (String text : new String[]{
				"float a;\n/// Ei|ns\nfloat f() {}\n",
				"/// Eins\n/// |\nfloat f() {}\n",
				"/// |\nfloat f() {}\nfloat g() {}\n",
				"/**\n * Ei|ns\n */\nfloat f() {}\n",
				"/** Ei|ns */ float f() {}\n",
				"/// Ei|ns\n// Plain\nfloat f() {}\n"}) {
			int at = text.indexOf('|');
			String source = text.substring(0, at) + text.substring(at + 1);
			FunctionDoc doc = of(source, at, false);
			assertNotNull(text, doc);
			assertNull(text, doc.before());
			// A name that is chosen is not in a comment.
			assertNull(text, of(source, at, true));
		}
		for (String text : new String[]{
				"/// Of the f|ile\n\nfloat f() {}\n",
				"/// a|\nfloat b;\nfloat f() {}\n",
				"/// a\n// Pl|ain\nfloat f() {}\n",
				"// Pl|ain\nfloat f() {}\n"}) {
			int at = text.indexOf('|');
			String source = text.substring(0, at) + text.substring(at + 1);
			assertNull(text, of(source, at, false));
		}
	}

	private static String described(String below) {
		Knowledge.Symbol symbol = FunctionDoc.described(FunctionDoc.head(
				Text.of("/// a\n" + below), 0));
		if (symbol == null) {
			return null;
		}
		StringBuilder s = new StringBuilder(symbol.name());
		for (Knowledge.Symbol part : symbol.parts()) {
			s.append(' ').append(part.name());
		}
		return s.toString();
	}

	@Test
	public void whatACommentDescribesIsRightBelow() {
		assertEquals("disc p soft", described(
				"float disc(vec2 p, // der Punkt; {\n\tfloat soft) {\n"));
		assertEquals("disc p", described("float disc(/* ; */ vec2 p);\n"));
		assertEquals("disc p", described(
				"highp float\ndisc(in vec2 p[2])\n{\n\treturn"));
		assertEquals("SQ a b", described("#define SQ(a, b) \\\n\ta * b\n"));
		assertNull(described("\nfloat disc() {}\n"));
		assertNull(described("uniform float a;\nfloat disc() {}\n"));
		assertNull(described("#ifdef A\nfloat disc() {}\n"));
		assertNull(described(""));
		assertNull(described("float disc(vec2 p,"));
	}

	@Test
	public void anyTextIsRead() {
		String[] parts = {"float ", "f", "(", ")", "{", "}", ";", "\n", "/*",
				"*/", "//", "///", " ", "#define ", "\\", "vec2 p", ",", "\r",
				"/**", "\t"};
		for (int seed = 0; seed < 3000; ++seed) {
			Random random = new Random(seed);
			StringBuilder s = new StringBuilder();
			for (int i = random.nextInt(25); i >= 0; --i) {
				s.append(parts[random.nextInt(parts.length)]);
			}
			String text = s.toString();
			Text lines = Text.of(text);
			for (int n = 0; n < lines.lineCount(); ++n) {
				FunctionDoc.described(FunctionDoc.head(lines, n));
			}
			Document document = new Document(lines);
			String before = document.text().toString();
			for (int at = 0; at <= before.length(); ++at) {
				FunctionDoc doc = of(before, at, false);
				if (doc != null) {
					doc.apply(document);
					while (document.canUndo()) {
						document.undo();
					}
					assertEquals(before, document.text().toString());
				}
			}
		}
	}
}
