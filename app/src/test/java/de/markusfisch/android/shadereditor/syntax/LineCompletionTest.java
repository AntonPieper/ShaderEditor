package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * {@link GlslCompletion#atColumn} against {@link GlslCompletion#atOffset}:
 * the line of the cursor and its start state complete as the whole text
 * does, the new editor as the old one.
 */
public class LineCompletionTest {
	private static final Syntax GLSL = GlslSyntax.INSTANCE;
	private static final List<String> EXTRA = List.of("resolution", "time");
	private static final String[] TRICKY = {
			"/* a\n*/ fl",
			"/* a\n*/",
			"/* a\nx*/",
			"/* a\n/*/ b */ ve",
			"/*/ x */ ti",
			"/**/fl",
			"// a \\\nb */ fl",
			"// a \\\n\nfl",
			"#define A /* c\n */ fl\n#if de",
			"#def",
			"float time2;\nvoid main() { tim",
			"x \\\nfl",
			"a 😀b",
	};

	@Test
	public void completesLikeTheWholeTextOnEveryBundledShader()
			throws IOException {
		for (Map.Entry<String, String> shader :
				BundledShaders.read().entrySet()) {
			assertEveryOffset(shader.getKey(), shader.getValue());
		}
	}

	@Test
	public void completesLikeTheWholeTextAroundCommentsAndContinuations() {
		for (String text : TRICKY) {
			assertEveryOffset(text, text);
		}
	}

	@Test
	public void leavesOutTheDeclarationBeingTyped() {
		String text = "uniform float tim";
		assertEquals(new GlslCompletion.Completions(List.of("time"), 3),
				GlslCompletion.atColumn(LexedLine.of(GLSL, text, false,
						Syntax.TEXT_START, new LineTokens()), 17, 0,
						read(text), Syntax.CURRENT, EXTRA,
						null));
	}

	// Where a name is declared nothing can stand there: the keys, but
	// what can be meant.
	@Test
	public void keepsTheKeysWhereANameIsDeclared() {
		String pre = "struct S { float a; };\n#define V vec2\n";
		for (String line : new String[] {"float d", "float ring(vec2 p",
				"const float d", "in vec2 d", "float a[2], d",
				"float a, d", "float a = f(1, 2), d", "vec2 p = vec2(1.), d",
				"S d", "V d", "struct T { vec2 d", "for (int d",
				"/* x */ float /* y */ d", "float f(float a, vec2 d",
				"uniform float d", "void d", "highp float d",
				"float a; vec2 d"}) {
			assertEquals(line, GlslCompletion.KEYS, words(pre + line));
		}
	}

	@Test
	public void keepsTheCompletionsWhereAnythingCanStand() {
		for (String line : new String[] {"float f(float a, d", "const d",
				"precision highp d", "x = d", "f(a, d", "return d",
				"float a = d", "float a = vec2(d", "vec2(1.) * d",
				"for (int i = 0, d", "#define X float d", "x.d",
				"vec3(0.), d"}) {
			assertTrue(line, words("float x;\n" + line).contains("dFdx"));
		}
	}

	@Test
	public void offersWhatCanBeMeantWhereANameIsDeclared() {
		assertEquals(List.of("time"), words("uniform float ti"));
		assertEquals(List.of("time"), words("uniform float a, ti"));
		assertEquals(List.of("main"), words("void ma"));
		assertEquals(GlslCompletion.KEYS, words("float ma"));
		assertEquals(GlslCompletion.KEYS, words("float ti"));
	}

	// A name that is finished: the keys, then the longer words, never
	// the word itself.
	@Test
	public void putsTheKeysFirstBehindANameThatIsSeen() {
		assertEquals(GlslCompletion.KEYS, words(
				"float zq;\nvoid main() { zq"));
		List<String> words = words("float f(vec2 p) { return length(p");
		assertEquals(GlslCompletion.KEYS, words.subList(0, 6));
		assertTrue(words.contains("pow"));
		assertFalse(words.contains("p"));
		assertEquals(GlslCompletion.KEYS.size() + 1, words(
				"float col, color;\nvoid main() { col").size());
		assertEquals("color", words("float col, color;\nvoid main() { col")
				.get(6));
		// A built-in that is whole and starts another, a declared function.
		List<String> tan = words("float x = tan");
		assertEquals(GlslCompletion.KEYS, tan.subList(0, 6));
		assertEquals(List.of("tanh"), tan.subList(6, tan.size()));
		assertEquals(GlslCompletion.KEYS.size() + 1, words(
				"float ring() { return 1.; }\nfloat ring2() { return 2.; }\n"
						+ "void main() { ring").size());
		// Not a whole word.
		assertFalse(GlslCompletion.startsWithKeys(words("float x;\nint y = fl")));
		assertEquals(GlslCompletion.KEYS, words("float x;\nvec2 v = vec2"));
	}

	// The words offered at the end of text, from the line or the text.
	private static List<String> words(String text) {
		List<String> line = strip(text, text.length(), read(text),
				Syntax.CURRENT, EXTRA);
		assertEquals(text, GlslCompletion.atOffset(GlslSyntax.lex(text), text,
				text.length(), read(text), EXTRA).words(), line);
		return line;
	}

	// The caret is usually a key ahead of the text that was analysed.
	// Then the strip offers what the analysis of the text offers, but
	// names declared by the keys that are ahead, and none from the text
	// where the keys could change a scope.
	@Test
	public void anOlderAnalysisOffersNoNameFromTheWrongScope() {
		String pre = "#version 300 es\nout vec4 color;\n";
		// A word typed one key ahead: as once it is analysed.
		String two = pre + "float one() { float zzFirst; return 1.; }\n" +
				"void main() { float zzSecond; color = vec4(z); }";
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z", "vec4(zz", false, "vec4(zz"));
		// And behind blanks typed before it.
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z);", "vec4(z); zz", false, "; zz"));
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z);", "vec4(z);\n\tz", false, "\tz"));
		assertEquals("[zzGlobal] then [zzGlobal]", lagging(pre +
						"#define WRAP(x) x\nfloat zzGlobal;\n" +
						"void main() { color = vec4(WRAP(z)); }", "WRAP(z",
				"WRAP(zz", false, "WRAP(zz"));
		// In the first line, before what it declares.
		assertEquals("[] then []", lagging("zz\nfloat zzLater;", "zz\n",
				"zzL\n", false, "zzL"));
		// Behind a "(" typed with it; with the caret before the edit.
		assertEquals("[zzSecond] then [zzSecond]",
				lagging(two, "vec4(z)", "vec4((zz)", false, "((zz"));
		assertEquals("[zzSecond] then [zzSecond]", lagging(two + "\n}",
				"\n}", "\nfloat x; }", false, "vec4(z"));
		// An edit in another function: nothing until it is analysed.
		assertEquals("[] then [zzSecond]", lagging(two, "return 1.",
				"return 2.", false, "vec4(z"));
		assertEquals("[] then [zzSecond]", lagging(two, "zzFirst;",
				"zzFirstly;", false, "vec4(z"));
		// A paste that closes a block, a "}" deleted, a declaration
		// typed just above.
		assertEquals("[] then []", lagging(pre + "void main() { " +
						"{ float zzInner; color = vec4(0.); } }",
				"color = vec4(0.); }", "} color = vec4(zz);", false,
				"vec4(zz"));
		assertEquals("[] then [zzInner]", lagging(pre + "void main() { " +
						"{ float zzInner; } color = vec4(zz); } }",
				"} color", " color", false, "vec4(zz"));
		assertEquals("[] then [zzNew]", lagging(pre +
						"void main() { color = vec4(zz); }", "{ color",
				"{ float zzNew; color", false, "vec4(zz"));
		// In its own initializer a name is not declared yet, whether the
		// word is its first operand, a later one or typed with a "+".
		assertEquals("[] then []", lagging(pre +
				"void main() { float zzSelf = ; }", "= ;", "= z;", false, "= z"));
		assertEquals("[] then []", lagging(pre +
				"void main() { float zzSelf = 2. * ; }", "* ;", "* z;", false, "* z"));
		assertEquals("[] then []", lagging(pre +
				"void main() { float zzSelf = 2.; }", "2.;", "2. + z;", false, "+ z"));
		assertEquals("[zzSelf] then [zzSelf]", lagging(pre +
				"void main() { float zzSelf = 2.; }", "2.; ", "2.; z", false, "; z"));
		// What an arm a driver may compile declares is not declared in
		// the line of its #ifdef.
		assertEquals("[] then []", lagging("#ifdef \nfloat zzArm;\n#endif\n",
				"#ifdef ", "#ifdef z", false, "#ifdef z"));
		// Undone back to the text that was analysed: it is current.
		assertEquals("[zzGlobal] then [zzGlobal]", lagging(pre +
						"float zzGlobal;\nvoid main() { color = vec4(zz); }",
				"#version", " #version", true, "vec4(zz"));
	}

	// From an older analysis, the value before a "." and the arguments
	// before the caret are typed only where it read them unchanged;
	// else nothing is told until the text is analysed.
	@Test
	public void anOlderAnalysisTypesOnlyWhatItReadUnchanged() {
		String pre = "#version 300 es\nout vec4 color;\n" +
				"struct S { vec2 zzA; };\n";
		String text = pre + "void main() { S s; vec3 v; color = vec4(s); }";
		Query members = (t, offset, reading, alike) -> strip(t, offset,
				reading, alike, List.of(), Knowledge.Scope.NONE);
		// A "." typed behind a value it read.
		assertEquals("[zzA] then [zzA]", lagging(text, "vec4(s)",
				"vec4(s.)", false, "s.", members));
		assertEquals("[zzA] then [zzA]", lagging(pre + "void main() { " +
				"S s; color = vec4(s.); }", "s.)", "s.z)", false, "s.z",
				members));
		// The value is what changed, or what declares it.
		assertEquals("[] then [x, xy, xyz]", lagging(text, "vec4(s)",
				"vec4(v.x)", false, "v.x", members));
		assertEquals("[] then [x, xy, xyz]", lagging(pre + "void main() { " +
				"S s; vec2 x = s.xy; }", "S s;", "vec3 s;", false, "s.x",
				members));
		assertEquals("[] then [zzB]", lagging(pre + "struct T { vec2 zzB; };" +
				"\nvoid main() { S s; vec2 x = s.zzA; }", "S s;", "T s;",
				false, "s.zz", members));
		// The arguments: the one being typed is not read yet.
		String call = pre + "void main() { vec2 uv; float t; " +
				"color = vec4(mix(uv, t, t)); }";
		Query arguments = (t, offset, reading, alike) -> {
			List<String> types = GlslCompletionTest.argumentTypes(t, offset,
					reading, alike);
			return types.toString().equals("[]") ? List.of()
					: List.of(types.toString());
		};
		assertEquals("[[vec2]] then [[vec2, float]]", lagging(call,
				"uv, t,", "uv, -t,", false, "uv, -t", arguments));
		// Typed on, where the ")" is not written yet.
		assertEquals("[[vec2]] then [[vec2, null]]", lagging(pre +
						"void main() { vec2 uv; float t; mix(uv, t\n}",
				"uv, t\n", "uv, tt\n", false, "uv, tt", arguments));
		assertEquals("[] then [[vec3, float]]", lagging(call, "vec2 uv",
				"vec3 uv", false, "uv, t", arguments));
	}

	// Members at places that are easy to get wrong.
	@Test
	public void membersWhereTheValueIsHardToFind() {
		String pre = "#version 300 es\nout vec4 color;\n" +
				"#define F(x) x\nstruct S { vec2 zzA; };\nvec3 g;\n";
		// The member on the line below the ".", and inside a macro's
		// arguments.
		assertEquals("[zzA]", members(pre + "void main() { S s; " +
				"vec2 x = s.\n\tzz; }", "\tzz"));
		assertEquals("[zzA]", members(pre + "void main() { S s; " +
				"vec2 x = F(s.zz); }", "s.zz"));
		// One that puts its arguments in another order.
		String swap = pre + "#define M(a, b) (b * a)\nvoid main() { S s; ";
		assertEquals("[zzA]", members(swap + "vec2 x = M(g.x, s.zz); }",
				"s.zz"));
		assertEquals("[x, xy, xyz]", members(swap + "vec2 x = M(g.x, " +
				"s.zzA); }", "g.x"));
		// A value out of a macro inside another's arguments: its last
		// tokens have no place of their own, so it has no members.
		String nested = pre + "#define M(a, b) (b * a)\n" +
				"#define T(x) vec4(x.xy, x.xy)\n" +
				"void main() { vec4 v = F(T(g).zw + g.xyzz); }";
		assertEquals("[]", members(nested, "T(g)."));
		assertEquals("[]", members(nested.replace("F(T", "M(1., T"), "T(g)."));
		assertEquals("[x, xy, xyz]", members(nested, "+ g.x"));
		String call = swap + "vec2 x = M(g.x, mix(s.zzA, 1., s.zzA)); }";
		assertEquals("[vec2, float]", GlslCompletionTest.argumentTypes(call,
				call.indexOf("1., ") + 4, read(call), Syntax.CURRENT)
				.toString());
		// A local hides a global of another type, only where it is seen.
		assertEquals("[zzA]", members(pre + "void main() { S g; " +
				"vec2 x = g.zz; }", "g.zz"));
		assertEquals("[x, xy, xyz]", members(pre + "void main() { " +
				"{ S g; } vec3 x = g.x; }", "g.x"));
		// A struct declared below, or in an arm that is off, has no
		// fields here.
		assertEquals("[]", members("#version 300 es\nvoid main() { T t; " +
				"t.zz; }\nstruct T { float zzB; };\n", "t.zz"));
		assertEquals("[]", members("#version 300 es\n#if 0\n" +
				"struct T { float zzB; };\n#endif\n" +
				"void main() { T t; t.zz; }\n", "t.zz"));
	}

	// The fields are those of the struct seen where the type word is
	// written, and a call has what the head that takes its arguments
	// returns: as the compiler reads them.
	@Test
	public void membersOfWhatTheCompilerMeans() {
		String pre = "#version 300 es\nout vec4 color;\n";
		String light = pre + "struct Light { vec2 zzRay; }; Light sun;\n";
		// A struct named alike in another function, or later in the
		// scope where the value is used.
		assertEquals("[zzRay]", members(light + "void f() { struct Light " +
				"{ vec4 zzOther; }; }\nvoid main() { sun.zz; }", "sun.zz"));
		assertEquals("[zzRay]", members(light + "void main() { struct Light " +
				"{ vec4 zzOther; }; Light l; sun.zz; }", "sun.zz"));
		assertEquals("[zzRay]", members(pre + "void f() { struct Light " +
				"{ vec2 zzRay; }; Light a; a.zz; }\nvoid main() { " +
				"struct Light { vec4 zzOther; }; Light a; }", "a.zz"));
		// A field's type is the struct seen where the field is written.
		assertEquals("[zzRay]", members(light + "struct Beam { Light zzL; };" +
				"\nvoid main() { struct Light { vec4 zzOther; }; Beam b; " +
				"b.zzL.zz; }", "zzL.zz"));
		// A variable or parameter named like its struct: the type word
		// is read before the name hides the struct.
		assertEquals("[zzRay]", members(light + "void main() { Light Light; " +
				"color.xy = Light.zz; }", "Light.zz"));
		assertEquals("[zzRay]", members(light + "void f(Light Light) { " +
				"color.xy = Light.zz; }\nvoid main() {}", "Light.zz"));
		// Also from an older analysis that still has such a struct.
		assertEquals("[zzRay] then [zzRay]", lagging(light +
						"void main() { color.xy = sun.zz; }\nvoid later() " +
						"{ struct Light { float zzWrong; }; }",
				"struct Light { float zzWrong; };", "", false, "sun.zz",
				(t, offset, reading, alike) -> strip(t, offset, reading,
						alike, List.of(), Knowledge.Scope.NONE)));
		// Of two heads, the one that takes the argument; none where a
		// variable hides the function.
		String make = pre + "vec2 zzMake(float a) { return vec2(a); }\n" +
				"vec4 zzMake(int a) { return vec4(a); }\n";
		assertEquals("[x, xy]", members(make + "void main() { " +
				"color.xy = zzMake(1.).x; }", "(1.).x"));
		assertEquals("[x, xy, xyz]", members(make + "void main() { " +
				"color = zzMake(1).x; }", "(1).x"));
		assertEquals("[]", members(make + "void main() { float zzMake; " +
				"color = zzMake(1).x; }", "(1).x"));
		// A head with a parameter without a name takes any argument
		// there: with another head that takes it, nothing is told.
		String unnamed = pre + "vec2 zzF(float);\nvec4 zzF(int a) " +
				"{ return vec4(a); }\n";
		assertEquals("[x, xy]", members(unnamed + "void main() { " +
				"color.xy = zzF(1.).x; }", "(1.).x"));
		assertEquals("[]", members(unnamed + "void main() { " +
				"color = zzF(1).x; }", "(1).x"));
		// A "." behind an argument a macro drops follows nothing that
		// is compiled.
		assertEquals("[]", members(pre + "struct A { float zzApple; }; " +
				"struct B { float zzBerry; }; A a; B b;\n" +
				"#define KEEP(x, y) x\nvoid main() { A c = KEEP(a, b.zz); }",
				"b.zz"));
		// One that follows the value out of a macro inside another
		// macro's arguments does.
		assertEquals("[zzRay]", members(light + "#define FIRST(a, b) a\n" +
				"#define ID(a) a\nvoid main() { color.xy = ID(FIRST(sun, 1.).zz); }",
				"1.).zz"));
	}

	// What the new editor offers behind the end of caret in text.
	private static String members(String text, String caret) {
		List<String> words = new ArrayList<>(strip(text,
				text.indexOf(caret) + caret.length(), read(text),
				Syntax.CURRENT, List.of(), Knowledge.Scope.NONE));
		words.removeAll(GlslCompletion.KEYS);
		return words.toString();
	}

	// What is told at offset of text from reading, as old as alike says.
	private interface Query {
		List<String> at(String text, int offset, Syntax.Names reading,
				int alike);
	}

	// What the new editor offers behind caret, the end of the first
	// one in the text that replacing at from with to (then undone if
	// undo) makes of before: while before's analysis is the latest,
	// and once the text is analysed.
	private static String lagging(String before, String from, String to,
			boolean undo, String caret) {
		return lagging(before, from, to, undo, caret, (text, offset,
				reading, alike) -> strip(text, offset, reading, alike,
				List.of()));
	}

	// As above, with what query tells.
	private static String lagging(String before, String from, String to,
			boolean undo, String caret, Query query) {
		Document document = new Document(Text.of(before));
		List<Runnable> tasks = new ArrayList<>();
		AnalysisScheduler scheduler = new AnalysisScheduler(document, GLSL,
				50, Runnable::run, new AnalysisScheduler.MainThread() {
			@Override
			public void post(Runnable task, long delayMillis) {
				tasks.add(task);
			}

			@Override
			public void cancel(Runnable task) {
				tasks.remove(task);
			}
		}, analysis -> {
		});
		Runnable drain = () -> {
			while (!tasks.isEmpty()) {
				tasks.remove(0).run();
			}
		};
		drain.run();
		// As a key does: what from and to begin and end with stays.
		int at = before.indexOf(from);
		int head = 0;
		int tail = 0;
		for (int n = Math.min(from.length(), to.length()); head < n &&
				from.charAt(head) == to.charAt(head); ++head) {
		}
		for (int n = Math.min(from.length(), to.length()) - head; tail < n &&
				from.charAt(from.length() - 1 - tail) ==
						to.charAt(to.length() - 1 - tail); ++tail) {
		}
		document.replace(at + head, at + from.length() - tail,
				Text.of(to.substring(head, to.length() - tail)));
		if (undo) {
			document.undo();
		}
		String text = document.text().toString();
		int offset = text.indexOf(caret) + caret.length();
		document.select(offset, offset);
		List<String> older = new ArrayList<>(query.at(text, offset,
				scheduler.latest().reading(), scheduler.alike()));
		drain.run();
		assertEquals(Syntax.CURRENT, scheduler.alike());
		List<String> analysed = new ArrayList<>(query.at(text, offset,
				scheduler.latest().reading(), Syntax.CURRENT));
		scheduler.close();
		older.removeAll(GlslCompletion.KEYS);
		analysed.removeAll(GlslCompletion.KEYS);
		return older + " then " + analysed;
	}

	// What the new editor offers at offset of text from reading.
	public static List<String> strip(String text, int offset,
			Syntax.Names reading, int alike, List<String> extraWords) {
		return strip(text, offset, reading, alike, extraWords, null);
	}

	// As above, with members behind a "." if outside is not null.
	public static List<String> strip(String text, int offset,
			Syntax.Names reading, int alike, List<String> extraWords,
			Knowledge.Scope outside) {
		int lineStart = text.lastIndexOf('\n', offset - 1) + 1;
		int lineEnd = text.indexOf('\n', offset);
		LineTokens tokens = new LineTokens();
		int state = Syntax.TEXT_START;
		for (int p = 0; p < lineStart; ) {
			int end = text.indexOf('\n', p);
			state = GLSL.lexLine(text.substring(p, end), true, state, tokens);
			p = end + 1;
		}
		String line = text.substring(lineStart, lineEnd < 0 ? text.length()
				: lineEnd);
		return GlslCompletion.atColumn(LexedLine.of(GLSL, line, lineEnd >= 0,
						state, tokens), offset - lineStart, lineStart,
				reading, alike, extraWords, outside).words();
	}

	@Test
	public void theNewEditorOffersAtMostFiftyWords() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 1000; ++i) {
			sb.append("float v").append(i).append(";\n");
		}
		String text = sb.toString();
		List<String> words = GlslCompletion.atColumn(LexedLine.of(GLSL, "v",
				false, Syntax.TEXT_START, new LineTokens()), 1, text.length(),
				read(text), Syntax.CURRENT, List.of(),
				null).words();
		assertEquals(50, words.size());
		assertEquals("v0", words.get(0));
		assertEquals("v1", words.get(1));
		assertEquals("v10", words.get(2));
		// The old editor's strip scrolls to every one.
		String typed = text + "v";
		List<String> all = GlslCompletion.atOffset(GlslSyntax.lex(typed),
				typed, typed.length(), read(text), List.of()).words();
		assertEquals(1000, all.stream().filter(word ->
				word.matches("v[0-9]+")).count());
	}

	@Test
	public void completesFromTheLinesOfADocument() {
		String text = "/* a\nb */ fl";
		Tokens tokens = GlslSyntax.lex(text);
		LexedLine line = new LineStyles(new Document(Text.of(text)), GLSL, 10)
				.runs(1).line();
		assertEquals(RawLine.BLOCK_COMMENT,
				line.state() & RawLine.BLOCK_COMMENT);
		assertEquals(GlslCompletion.atOffset(tokens, text, 12, read(text),
						EXTRA),
				GlslCompletion.atColumn(line, 7, 5,
						read(text), Syntax.CURRENT, EXTRA, null));
	}

	private static Syntax.Names read(String text) {
		return GLSL.names(text, Syntax.Names.NONE);
	}

	private static void assertEveryOffset(String name, String source) {
		String text = source.replace("\r\n", "\n").replace('\r', '\n');
		Tokens tokens = GlslSyntax.lex(text);
		Syntax.Names reading = read(text);
		String[] lines = text.split("\n", -1);
		LineTokens lineTokens = new LineTokens();
		int state = Syntax.TEXT_START;
		int lineStart = 0;
		for (int n = 0; n < lines.length; ++n) {
			String line = lines[n];
			boolean breakFollows = n + 1 < lines.length;
			LexedLine lexed = LexedLine.of(GLSL, line, breakFollows, state,
					lineTokens);
			for (int column = 0; column <= line.length(); ++column) {
				int offset = lineStart + column;
				assertEquals(name + " at " + offset,
						GlslCompletion.atOffset(tokens, text, offset, reading,
								EXTRA),
						GlslCompletion.atColumn(lexed, column, lineStart,
								reading, Syntax.CURRENT, EXTRA, null));
			}
			state = lexed.endState();
			lineStart += line.length() + 1;
		}
	}
}
