package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

import de.markusfisch.android.shadereditor.syntax.GlslCompletionTest;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.LineCompletionTest;
import de.markusfisch.android.shadereditor.syntax.Syntax;

/**
 * {@link LineCompletionTest}'s cases with names that the files a text
 * includes declare.
 */
public class IncludedLineCompletionTest {
	private static final Syntax GLSL = GlslSyntax.INSTANCE;

	// In a project, a condition on a name an included file may define
	// is not decided: what its arms declare is offered.
	@Test
	public void offersWhatAnArmOnAFlagOfAnIncludeDeclares() {
		String text = "#version 300 es\nout vec4 color;\n" +
				"#include \"lib.glsl\"\n#if ENABLE_FOG\nfloat zzFog;\n" +
				"#endif\nvoid main() { color = vec4(zz); }\n";
		ProjectPath main = ProjectPath.parse("main.frag").value();
		List<String> extra = IncludedNamesTest.read("main.frag",
				"main.frag", text, "lib.glsl",
				"#define ENABLE_FOG 1\nfloat zzImported;\n").names(main);
		int caret = text.indexOf("zz)") + 2;
		assertEquals(List.of("zzFog", "zzImported"), LineCompletionTest.strip(
				text, caret, GLSL.names(text, Syntax.Names.NONE),
				Syntax.CURRENT, extra));
	}

	// In a project, a struct or a function of an included file types as
	// the files around the text tell it.
	@Test
	public void typesWhatAnIncludedFileDeclares() {
		String text = "#version 300 es\nout vec4 color;\n" +
				"#include \"lib.glsl\"\n" +
				// Its own struct of that name is not seen in main.
				"void f() { struct Light { vec4 zzOther; }; }\n" +
				"vec4 zzMix(int a) { return vec4(a); }\n" +
				"void main() { Light l; color = vec4(l.zzColour, 1.);\n" +
				"\tcolor.x = sun().power;\n" +
				"\tcolor.xy = zzMix(1.).x;\n" +
				"\tmix(l.zzColour, sun().power, \n}\n";
		ProjectPath main = ProjectPath.parse("main.frag").value();
		IncludedNames knowledge = IncludedNamesTest.read("main.frag",
				"main.frag", text, "lib.glsl",
				"struct Light { vec3 zzColour; float power; };\n" +
						"Light sun() { return Light(vec3(1.), 1.); }\n" +
						"vec2 zzMix(float a) { return vec2(a); }\n");
		Knowledge.Scope outside = new Knowledge.Scope() {
			@Override
			public List<String> names() {
				return knowledge.names(main);
			}

			@Override
			public List<Knowledge.Symbol> find(CharSequence word) {
				return knowledge.find(main, word);
			}

			@Override
			public int line(Knowledge.Symbol symbol) {
				return -1;
			}
		};
		Syntax.Names reading = GLSL.names(text, Syntax.Names.NONE);
		assertEquals(List.of("zzColour"), LineCompletionTest.strip(text,
				text.indexOf("l.zz") + 4, reading, Syntax.CURRENT, List.of(),
				outside));
		assertEquals(List.of("power"), LineCompletionTest.strip(text,
				text.indexOf("sun().p") + 7, reading, Syntax.CURRENT,
				List.of(), outside));
		assertEquals(List.of("vec3", "float"), GlslCompletionTest
				.argumentTypes(text, text.indexOf("power, ") + 7, reading,
						Syntax.CURRENT, outside));
		// Of the heads of both files, the one that takes the argument.
		assertEquals(List.of("x", "xy"), LineCompletionTest.strip(text,
				text.indexOf("(1.).x") + 6, reading, Syntax.CURRENT,
				List.of(), outside));
	}
}
