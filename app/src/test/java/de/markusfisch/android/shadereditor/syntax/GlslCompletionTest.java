package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class GlslCompletionTest {
	@Test
	public void indexAtReturnsTheTokenContainingTheOffset() {
		Tokens tokens = GlslSyntax.lex("float x;");
		assertEquals(Style.PRIMITIVE, tokens.style(tokens.indexAt(0)));
		assertEquals(Style.PRIMITIVE, tokens.style(tokens.indexAt(4)));
		assertEquals(Style.IDENTIFIER, tokens.style(tokens.indexAt(6)));
		assertEquals(Style.OPERATOR, tokens.style(tokens.indexAt(7)));
	}

	@Test
	public void indexAtReturnsNoneBetweenTokensAndAtTheEnd() {
		Tokens tokens = GlslSyntax.lex("float x;");
		assertEquals(-1, tokens.indexAt(5));
		assertEquals(-1, tokens.indexAt(8));
		assertEquals(-1, GlslSyntax.lex("").indexAt(0));
	}

	@Test
	public void completeKeywordsByPrefix() {
		assertEquals(Arrays.asList("vec2", "vec3", "vec4"),
				complete("vec"));
		assertEquals(Arrays.asList("flat", "float", "floatBitsToInt", "floatBitsToUint",
						"floor"),
				complete("fl"));
		assertEquals(Arrays.asList("float", "floatBitsToInt", "floatBitsToUint"),
				complete("float"));
	}

	@Test
	public void completeNothing() {
		assertEquals(Collections.emptyList(), complete(""));
		assertEquals(Collections.emptyList(), complete("xyz"));
		assertEquals(Collections.emptyList(), complete("Vec"));
		assertEquals(Collections.emptyList(), words("", true));
	}

	@Test
	public void completeDirectivesAndKeywordsInDirectives() {
		assertEquals(Arrays.asList("pragma"),
				words("prag", true));
		assertEquals(Arrays.asList("define", "default", "degrees", "determinant"),
				words("de", true));
	}

	@Test
	public void completeWordThatIsDirectiveAndKeyword() {
		assertEquals(Arrays.asList("elif", "else", "endif", "error", "extension",
						"equal", "exp", "exp2"),
				words("e", true));
	}

	@Test
	public void completeOwnNamesBeforeLanguageWords() {
		String text = "#define NORMAL_SCALE 2.0\n" +
				"struct Noisy { float n; };\n" +
				"uniform int nightMode;\n" +
				"float nothing;\n" +
				"float noise(vec2 p) { float nolocal = 1.0; return nolocal; }\n" +
				"void main() { float x = no";
		assertEquals(Arrays.asList("noise", "nothing", "normalize", "not",
						"notEqual"),
				completeAt(text, text.length()));
		assertEquals(Arrays.asList("NORMAL_SCALE", "Noisy"),
				completeAt(text + "\nN", text.length() + 2));
	}

	@Test
	public void completeOwnNamesOnce() {
		String text = "vec3 shade(vec3 p);\n" +
				"#define texture texture2D\n" +
				"vec3 shade(vec3 p) { return texture(s, p.xy).rgb; }\n" +
				"void main() { sha";
		assertEquals(Arrays.asList("shade"), completeAt(text, text.length()));
		text += "\ntexture";
		List<String> textures = completeAt(text, text.length());
		assertEquals(Arrays.asList("texture", "texture2D", "texture2DProj",
						"textureCube"),
				textures.subList(0, 4));
		assertEquals(1, Collections.frequency(textures, "texture"));
	}

	@Test
	public void completeOwnMacrosInDirectives() {
		String text = "#define FTIME_PERIOD 4.0\n#ifdef FT";
		assertEquals(Arrays.asList("FTIME_PERIOD"),
				completeAt(text, text.length()));
	}

	// Only what the compiler takes at the caret: the owner's answer 4a.
	@Test
	public void completeWhatTheCompilerSeesAtTheCaret() {
		// Locals and parameters.
		assertEquals(Arrays.asList("radius", "ratio", "radians"),
				seen("float f(float radius) {\n\tfloat ratio = 1.0;\n" +
						"\treturn ra|;\n}\n"));
		// A function below the caret; one above.
		assertEquals(List.of(), seen("void main() { zz| }\n" +
				"float zzTop() { return 1.0; }"));
		assertEquals(List.of("zzTop"), seen("float zzTop() { return 1.0; }\n" +
				"void main() { zz| }"));
		// An arm that is off.
		assertEquals(List.of("zzOn"), seen("#if 0\nfloat zzOff;\n#else\n" +
				"float zzOn;\n#endif\nvoid main() { zz| }"));
		// A for header, and behind the loop.
		assertEquals(List.of("zzi"), seen("void main() { for (int zzi = 0; zz|"));
		assertEquals(List.of(), seen("void main() { for (int zzi = 0; " +
				"zzi < 2; ++zzi) {} zz| }"));
		// Behind its initializer, not in it.
		assertEquals(List.of(), seen("void main() { float zzx = zz| }"));
		assertEquals(List.of("zzx"),
				seen("void main() { float zzx = 1.0, zzy = zz| }"));
		// Up to the name in an #undef line.
		assertEquals(List.of(), seen("#define ZZA 1\n#undef ZZA\nZZ|"));
		assertEquals(List.of("ZZA"), seen("#define ZZA 1\n#undef ZZ|"));
		// An #undef in a conditional a driver decides may not be run.
		assertEquals(List.of("ZZA"), seen("#define ZZA 1\n" +
				"#ifdef GL_OES_standard_derivatives\n#else\n#undef ZZA\n" +
				"#endif\nZZ|"));
		// The fields of a block without an instance, not of a struct.
		assertEquals(List.of("zzField"), seen("uniform B { float zzField; };" +
				"\nvoid main() { zz| }"));
		assertEquals(List.of(), seen("struct S { float zzField; };\n" +
				"void main() { zz| }"));
		// The first line; a macro's argument; behind #include; mid-word.
		assertEquals(List.of(), seen("zz|\nfloat zzLater;"));
		assertEquals(List.of("zzv"), seen("#define F(x) x\nfloat zzv;\n" +
				"void main() { F(zz|); }"));
		assertEquals(List.of("zzv"), seen("#include \"a.glsl\"\n" +
				"float zzv;\nvoid main() { zz| }"));
		assertEquals(List.of("zzv"), seen("float zzv;\nvoid main() { zz|v; }"));
		// An arm a driver may compile, in its scope.
		assertEquals(List.of("zzOn"), seen("#ifdef GL_OES_standard_derivatives\n" +
				"float zzOn;\n#endif\nvoid main() { zz| }"));
		String arm = "void f() {\n#ifdef GL_OES_standard_derivatives\n" +
				"float zzIn;\n#endif\n";
		assertEquals(List.of("zzIn"), seen(arm + "zz| }"));
		assertEquals(List.of(), seen(arm + "}\nvoid main() { zz| }"));
		// Behind an #include a flag the text does not define may be
		// defined; not if the text undefines it.
		String fog = "\n#if FOG\nfloat zzFog;\n#endif\n" +
				"#ifdef FOG\nfloat zzFogged;\n#endif\nvoid main() { zz| }";
		assertEquals(List.of("zzFog", "zzFogged"),
				seen("#include \"a.glsl\"" + fog));
		assertEquals(List.of("zzFog"), seen(fog));
		assertEquals(List.of("zzFog"),
				seen("#include \"a.glsl\"\n#undef FOG" + fog));
		// Such an arm's function, not its parameters.
		assertEquals(List.of("zzF"), seen("#include \"a.glsl\"\n" +
				"struct S { float zzField; };\n#ifdef FOG\n" +
				"void zzF(S zzS) { }\n#endif\nvoid main() { zz| }"));
		// A word that only starts an item outside functions, as "in"
		// while "int" is typed, ends the function behind it.
		String in = "#version 300 es\nvoid main() { float inner;";
		assertTrue(seen(in + " in| }").contains("inner"));
		assertTrue(seen(in + " in|").contains("inner"));
		assertFalse(seen(in + " in x; i| }").contains("inner"));
		assertFalse(seen(in + " { float inside; } in| }").contains("inside"));
		assertFalse(seen(in + " }\nin|").contains("inner"));
		assertTrue(seen("#version 300 es\nfloat f(float p) { float inner;" +
				" in| }").contains("inner"));
		// Not a loop's: its scope ended at its ";".
		assertFalse(seen("#version 300 es\nvoid main() { for (int index = 0;" +
				" index < 3; ++index) index;\n in| }").contains("index"));
	}

	// What completeAt offers at the "|" of text.
	private static List<String> seen(String text) {
		int caret = text.indexOf('|');
		return completeAt(text.substring(0, caret) + text.substring(caret + 1),
				caret);
	}

	@Test
	public void completeBuiltinUniformsAfterLanguageWords() {
		List<String> table = Arrays.asList("mouse", "resolution", "time",
				"touch", "touchStart");
		assertEquals(Arrays.asList("resolution"),
				completeAt("gl_FragCoord.xy / res;", 21, table));
		assertEquals(Arrays.asList("time"),
				completeAt("float t = tim", 13, table));
		assertEquals(Arrays.asList("mat2", "mat2x2", "mat2x3", "mat2x4",
						"mat3", "mat3x2", "mat3x3", "mat3x4", "mat4", "mat4x2",
						"mat4x3", "mat4x4", "matrixCompMult", "max", "mediump",
						"min", "mix", "mod", "modf", "mouse"),
				completeAt("m", 1, table));
		assertEquals(Arrays.asList("touch", "touchStart"),
				completeAt("to", 2, table));
	}

	@Test
	public void completeADeclaredBuiltinUniformOnce() {
		String text = "uniform vec2 touchStart;\nvoid main() { tou";
		assertEquals(Arrays.asList("touchStart", "touch"),
				completeAt(text, text.length(),
						Arrays.asList("touch", "touchStart")));
	}

	@Test
	public void completeNotTheNameBeingDeclared() {
		String text = "float noi() {}";
		assertEquals(Collections.emptyList(), completeAt(text, 9));
		text = "float noise;\nfloat noi;";
		assertEquals(Arrays.asList("noise"), completeAt(text, 22));
	}

	@Test
	public void completeBuiltinsOfOpenGlEs() {
		assertEquals(Arrays.asList("gl_FragColor", "gl_FragCoord", "gl_FragData",
						"gl_FragDepth"),
				complete("gl_Frag"));
		assertEquals(Arrays.asList("texelFetch", "texelFetchOffset", "texture",
						"texture2D", "texture2DProj", "textureCube", "textureGrad",
						"textureGradOffset", "textureLod", "textureLodOffset",
						"textureOffset", "textureProj", "textureProjGrad",
						"textureProjGradOffset", "textureProjLod", "textureProjLodOffset",
						"textureProjOffset", "textureSize"),
				complete("tex"));
		// restrict cannot be used in an OpenGL ES fragment shader.
		assertEquals(Collections.emptyList(), complete("res"));
	}

	// GLSL ES 3.10's words only in a text of it, and what only a fragment
	// shader has in none of a vertex shader.
	@Test
	public void completeTheWordsOfTheTextsVersion() {
		for (String older : new String[]{"", "#version 300 es\n"}) {
			assertEquals(older, Collections.emptyList(),
					completeAt(older + "bitC", (older + "bitC").length()));
		}
		String text = "#version 310 es\nbitC";
		assertEquals(Arrays.asList("bitCount"),
				completeAt(text, text.length()));
		assertFalse(ShaderStage.VERTEX.has("gl_HelperInvocation"));
		assertTrue(ShaderStage.FRAGMENT.has("gl_HelperInvocation"));
	}

	@Test
	public void completeNoTypesOfDesktopGlsl() {
		assertEquals(Collections.emptyList(), complete("samplerB"));
		assertEquals(Collections.emptyList(), complete("samplerb"));
		assertEquals(Collections.emptyList(), complete("uimage1"));
		assertEquals(Arrays.asList("samplerExternalOES"), complete("samplerE"));
	}

	@Test
	public void prefixInsideAWord() {
		assertEquals("fl", prefixAt("x = flo;", 6));
	}

	@Test
	public void prefixAtTheEndOfTheText() {
		assertEquals("fl", prefixAt("x = fl", 6));
	}

	@Test
	public void prefixBeforeWhitespace() {
		assertEquals("fl", prefixAt("x = fl ", 6));
	}

	@Test
	public void prefixBeforeAClosingParenthesis() {
		assertEquals("no", prefixAt("vec3(no)", 7));
	}

	@Test
	public void prefixBeforeASemicolon() {
		assertEquals("fl", prefixAt("x = fl;", 6));
	}

	@Test
	public void prefixInADirective() {
		Tokens tokens = GlslSyntax.lex("#def");
		assertEquals("def", prefixAt("#def", 4));
		assertTrue(tokens.inDirective(tokens.indexAt(3)));
		assertFalse(GlslSyntax.lex("x = def").inDirective(2));
	}

	@Test
	public void insideAComment() {
		assertTrue(inComment("// fl", 5));
		assertTrue(inComment("x; // fl\ny", 8));
		assertTrue(inComment("/* fl", 5));
		assertTrue(inComment("/* fl */ x", 5));
		assertTrue(inComment("/*", 2));
		assertTrue(inComment("/*/", 3));
		assertTrue(inComment("#define A // fl", 15));
	}

	@Test
	public void notInsideAComment() {
		assertFalse(inComment("x = fl", 6));
		assertFalse(inComment("/* a */", 7));
		assertFalse(inComment("/* a */fl", 9));
		assertFalse(inComment("// a\nfl", 7));
	}

	@Test
	public void functionsCompleteWithTheirParenthesis() {
		String text = "struct Ray { vec3 o; };\n" +
				"float disc(vec2 p) { return 0.0; }\n" +
				"uniform float dim;\n" +
				"void main() {}\n";
		assertEquals(Arrays.asList("mix(", "max(", "disc(", "dim", "main",
						"mat2", "Ray", "gl_FragCoord", "{"),
				GlslCompletion.withParentheses(Arrays.asList("mix", "max",
						"disc", "dim", "main", "mat2", "Ray", "gl_FragCoord",
						"{"), GlslSyntax.INSTANCE.names(text,
						Syntax.Names.NONE), text.length(),
						Knowledge.Scope.NONE));
	}

	// What is seen at the caret says whether a name is called: a local
	// that hides a function is not, here nor in an included file.
	@Test
	public void theNameSeenAtTheCaretGetsTheParenthesis() {
		String function = "float zzValue() { return 2.0; }\n";
		String local = "void main() { float zzValue = 1.0; x = zz| }\n";
		assertEquals(List.of("zzValue"), inserted(function + local, NONE));
		assertEquals(List.of("zzValue"), inserted(local + function, NONE));
		assertEquals(List.of("zzValue("),
				inserted(function + "void main() { x = zz| }", NONE));
		Knowledge.Scope included = new Knowledge.Scope() {
			@Override
			public List<String> names() {
				return List.of("zzValue");
			}

			@Override
			public List<Knowledge.Symbol> find(CharSequence word) {
				return List.of(new Knowledge.Symbol("zzValue",
						Knowledge.Kind.FUNCTION, "", "", "a.glsl", 0, 0, 0,
						0, List.of(), null));
			}

			@Override
			public int line(Knowledge.Symbol symbol) {
				return 0;
			}
		};
		assertEquals(List.of("zzValue"), inserted(local, included));
		assertEquals(List.of("zzValue("),
				inserted("void main() { x = zz| }", included));
	}

	private static final Knowledge.Scope NONE = Knowledge.Scope.NONE;

	// What a tap on each name the text declares inserts at its "|".
	private static List<String> inserted(String text,
			Knowledge.Scope outside) {
		int caret = text.indexOf('|');
		String read = text.substring(0, caret) + text.substring(caret + 1);
		return GlslCompletion.withParentheses(List.of("zzValue"),
				GlslSyntax.INSTANCE.names(read, Syntax.Names.NONE),
				caret - 2, outside);
	}

	@NonNull
	private static List<String> complete(@NonNull String prefix) {
		return words(prefix, false);
	}

	@Test
	public void theWordsShadersUseMostComeFirstWhereAsked() {
		List<String> often = GlslCompletion.words("s", false,
				GlslCompletion.Scopes.NONE, 0, Integer.MAX_VALUE,
				Collections.emptyList(), ShaderStage.BOTH, true);
		List<String> before = words("s", false);
		assertEquals(List.of("smoothstep", "sin", "step"),
				often.subList(0, 3));
		// The rest stands as it did, and nothing is lost or twice.
		assertEquals(new HashSet<>(before), new HashSet<>(often));
		assertEquals(before.size(), often.size());
		List<String> rest = new ArrayList<>(before);
		rest.removeAll(often.subList(0, 3));
		assertEquals(rest.stream().filter(w -> w.startsWith("sm"))
				.collect(java.util.stream.Collectors.toList()),
				often.subList(3, often.size()).stream()
						.filter(w -> w.startsWith("sm"))
						.collect(java.util.stream.Collectors.toList()));
	}

	@NonNull
	private static List<String> words(@NonNull String prefix,
			boolean inDirective) {
		return GlslCompletion.words(prefix, inDirective,
				GlslCompletion.Scopes.NONE, 0, Integer.MAX_VALUE,
				Collections.emptyList(), ShaderStage.BOTH, false);
	}

	/**
	 * What the editor offers with the cursor at cursor in text.
	 */
	@NonNull
	private static List<String> completeAt(@NonNull String text, int cursor) {
		return completeAt(text, cursor, Collections.emptyList());
	}

	@NonNull
	private static List<String> completeAt(@NonNull String text, int cursor,
			@NonNull List<String> uniforms) {
		Tokens tokens = GlslSyntax.lex(text);
		int index = tokens.indexAt(cursor - 1);
		return GlslCompletion.words(
				text.substring(tokens.start(index), cursor),
				tokens.inDirective(index),
				GlslSyntax.scopes(GlslSyntax.INSTANCE.names(text,
						Syntax.Names.NONE)),
				tokens.start(index), Integer.MAX_VALUE, uniforms,
				ShaderStage.BOTH, false);
	}

	/**
	 * The text the editor completes.
	 */
	@NonNull
	private static String prefixAt(@NonNull String text, int cursor) {
		return text.substring(cursor - at(text, cursor).position(), cursor);
	}

	// Inside a comment nothing is offered, not even the keys.
	private static boolean inComment(@NonNull String text, int cursor) {
		return at(text, cursor).words().isEmpty();
	}

	@NonNull
	private static GlslCompletion.Completions at(@NonNull String text,
			int cursor) {
		return LineCompletionTest.completions(text, cursor,
				GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE),
				Syntax.CURRENT, Collections.emptyList(), null);
	}

	// The call the caret is in, from the tokens before it.
	@Test
	public void theCallAroundTheCaret() {
		assertEquals("smoothstep 1", call("float g = smoothstep(0.3, |"));
		assertEquals("smoothstep 0", call("float g = smoothstep(|"));
		assertEquals("smoothstep 2", call("smoothstep(0.3, 0.0, x|"));
		// Arguments of a call inside count for that call.
		assertEquals("mix 2", call("mix(a, max(b, c), |"));
		assertEquals("max 1", call("mix(a, max(b, |"));
		// A constructor, a group and an index are arguments of the
		// call around them.
		assertEquals("mix 1", call("mix(a, vec3(1.0, |"));
		assertEquals("mix 0", call("mix((a + |"));
		assertEquals("mix 1", call("mix(a, b[i, |"));
		// Over lines, and past a comment.
		assertEquals("mix 2", call("x = mix(a,\n\t// (not, this\n\tb, |"));
		assertEquals("SAT 0", call("#define A SAT /* c */ (|"));
		// No call: a closed one, a statement, a condition, a type.
		assertEquals(null, call("mix(a, b, c)|"));
		assertEquals(null, call("mix(a, b); float x = |"));
		assertEquals(null, call("if (x > |"));
		assertEquals(null, call("void main() { |"));
		assertEquals(null, call("vec3(1.0, |"));
		assertEquals(null, call("|mix(a"));
		// No call: a function being declared, whatever it returns.
		assertEquals(null, call("float ring(vec2 p|"));
		assertEquals(null, call("void ring(|"));
		assertEquals(null, call("const highp vec2 ring /* c */ (vec2 p, |"));
		assertEquals(null, call("Hit march(Ray r, |"));
		assertEquals("ring 0", call("return ring(|"));
		assertEquals("ring 0", call("if (a) b = 1.; else ring(|"));
		assertEquals("ring 0", call("float d = ring(|"));
		assertEquals("ring 1", call("#define R ring(uv, |"));
		// It looks back a bounded way.
		assertEquals(null, call("mix(a," + "\n".repeat(
				GlslCompletion.CALL_LINES) + "b|"));
	}

	// The call at the mark "|" of text, as "name argument", or null.
	@Test
	public void membersBehindADot() {
		String text = "struct Hit { float d; vec3 normal; };\n" +
				"struct Ray { vec3 origin; vec3 dir; Hit last; };\n" +
				"uniform vec2 resolution;\n" +
				"Ray march(Ray r);\n" +
				"void main() {\n" +
				"\tRay ray = Ray(vec3(0.0), vec3(0.0, 0.0, 1.0), Hit(1.0, vec3(0.0)));\n" +
				"\tvec4 colour = vec4(1.0);\n" +
				"\tfloat d = 1.0;\n" +
				"\t|\n" +
				"}\n";
		// The fields of a struct, in their order.
		assertEquals("origin dir last @0", members(text, "ray."));
		assertEquals("dir @1", members(text, "x = ray.d"));
		assertEquals("d normal @0", members(text, "ray.last."));
		assertEquals("normal @1", members(text, "f(ray.last.n"));
		assertEquals("origin dir last @0", members(text, "march(ray)."));
		// The components of a vector, for its size.
		assertEquals("x y r g s t xy @0", members(text, "resolution."));
		assertEquals("x y z r g b s t p xy xyz rgb @0",
				members(text, "ray.origin."));
		assertEquals("x y z w r g b a s t p q xy xyz rgb @0",
				members(text, "colour."));
		assertEquals("r rgb @1", members(text, "colour.r"));
		assertEquals("xy xyz @2", members(text, "colour.xy"));
		assertEquals("x y z r g b s t p xy xyz rgb @0",
				members(text, "normalize(ray.dir)."));
		assertEquals("x y z r g b s t p xy xyz rgb @0",
				members(text, "(ray.origin + ray.dir * d)."));
		assertEquals("x y z w r g b a s t p q xy xyz rgb @0",
				members(text, "gl_FragCoord."));
		// A local hides what the file declares: d is a float here.
		assertEquals(KEYS, members(text, "d."));
		// What has no members, what is not known, and a number. Behind
		// a "." nothing but a member compiles: no names are offered.
		assertEquals(KEYS, members(text, "unknown."));
		assertEquals(KEYS, members(text, "ray.last.d."));
		assertEquals(KEYS, members(text, "1."));
		assertEquals(KEYS, members(text, "unknown.re"));
		// Nothing else starts with what is typed.
		assertEquals(KEYS, members(text, "ray.origin"));
		assertEquals(KEYS, members(text, "ray.q"));
	}

	// The value before a "." is read from the tree, however long it is.
	@Test
	public void aLongValueHasItsMembers() {
		String text = "struct S { vec2 a[9]; };\nstruct W { S a[9]; };\n" +
				"void main() {\n\tW w;\n\tvec3 a[9];\n\t|\n}\n";
		String index = "0" + " + 0".repeat(120);
		assertEquals("x y r g s t xy @0", members(text, "w.a[0].a[0]."));
		assertEquals("x y z r g b s t p xy xyz rgb @0",
				members(text, "a[" + "0" + " + 0".repeat(40) + "]."));
		assertEquals("a @0", members(text, "w.a[" + index + "]."));
		assertEquals("x y r g s t xy @0",
				members(text, "w.a[0].a[" + index + "]."));
	}

	private static final String KEYS = String.join(" ",
			GlslCompletion.KEYS) + " @0";

	// What is offered behind typed, written where the "|" of text is.
	private static String members(String text, String typed) {
		int at = text.indexOf('|');
		String whole = text.substring(0, at) + typed + text.substring(at + 1);
		int caret = at + typed.length();
		int lineStart = whole.lastIndexOf('\n', caret - 1) + 1;
		int lineEnd = whole.indexOf('\n', caret);
		GlslCompletion.Completions found = GlslCompletion.atColumn(
				LexedLine.of(GlslSyntax.INSTANCE, whole.substring(lineStart,
						lineEnd), true, Syntax.TEXT_START,
						new LineTokens()), caret - lineStart, lineStart,
				GlslSyntax.INSTANCE.names(whole, Syntax.Names.NONE),
				Syntax.CURRENT, List.of(), Knowledge.Scope.NONE);
		return String.join(" ", found.words()) + " @" + found.position();
	}

	@Test
	public void theTypesOfTheArgumentsBeforeTheCaret() {
		String text = "struct Ray { vec3 origin; vec3 dir; };\n" +
				"float sd(vec3 p, float r);\n" +
				"void main() {\n" +
				"\tRay ray;\n" +
				"\tvec2 uv = gl_FragCoord.xy;\n" +
				"\tfloat t = 1.0;\n" +
				"\t|\n" +
				"}\n";
		assertEquals("[]", argumentTypes(text, "mix("));
		assertEquals("[vec2]", argumentTypes(text, "mix(uv, "));
		assertEquals("[vec2, vec3]", argumentTypes(text,
				"mix(uv, ray.origin * t, "));
		// The one being written counts as far as it is written.
		assertEquals("[vec2, vec3]", argumentTypes(text,
				"mix(uv, ray.origin"));
		assertEquals("[vec2, vec3, null]", argumentTypes(text,
				"mix(uv, ray.dir, unk"));
		// What is not written yet has no type.
		assertEquals("[vec2, null]", argumentTypes(text, "mix(uv, 0.5 + "));
		// Calls inside, and over lines.
		assertEquals("[float, vec3]", argumentTypes(text,
				"x = max(sd(ray.origin, t), normalize(ray.dir), "));
		assertEquals("[vec3]", argumentTypes(text,
				"mix(a, sd(ray.origin +\n\t\tray.dir * t, "));
		assertEquals("[null, vec4]", argumentTypes(text,
				"f(unknown,\n\t\tvec4(uv, 0.0, 1.0),\n\t\t"));
		// A call has what the head that takes its arguments returns; of
		// GLSL ES 1.00, the language's function where none of the
		// text's takes them.
		String heads = "vec2 zzMake(float a) { return vec2(a); }\n" +
				"vec4 zzMake(int a) { return vec4(a); }\n" +
				"vec3 clamp(vec3 x) { return x; }\nvoid main() {\n\t|\n}\n";
		assertEquals("[vec2]", argumentTypes(heads, "f(zzMake(1.), "));
		assertEquals("[vec4]", argumentTypes(heads, "f(zzMake(1), "));
		assertEquals("[float, vec3]", argumentTypes(heads,
				"f(clamp(2., 0., 1.), clamp(vec3(2.)), "));
	}

	private static String argumentTypes(String text, String typed) {
		int at = text.indexOf('|');
		String whole = text.substring(0, at) + typed + text.substring(at + 1);
		return String.valueOf(argumentTypes(whole, at + typed.length(),
				GlslSyntax.INSTANCE.names(whole, Syntax.Names.NONE),
				Syntax.CURRENT));
	}

	// The types of the arguments before the caret of the call it is in,
	// as reading has them.
	static List<String> argumentTypes(String text, int caret,
			Syntax.Names reading, int alike) {
		return argumentTypes(text, caret, reading, alike,
				Knowledge.Scope.NONE);
	}

	// As above, with what the files around the text declare.
	public static List<String> argumentTypes(String text, int caret,
			Syntax.Names reading, int alike, Knowledge.Scope outside) {
		String[] lines = text.split("\n", -1);
		LexedLine[] lexed = new LexedLine[lines.length];
		int state = Syntax.TEXT_START;
		int[] starts = new int[lines.length];
		int line = 0;
		for (int n = 0, start = 0; n < lines.length; ++n) {
			lexed[n] = LexedLine.of(GlslSyntax.INSTANCE, lines[n],
					n < lines.length - 1, state, new LineTokens());
			state = lexed[n].endState();
			starts[n] = start;
			if (start <= caret) {
				line = n;
			}
			start += lines[n].length() + 1;
		}
		Syntax.Call call = GlslCompletion.call(n -> lexed[n], line,
				caret - starts[line]);
		return GlslCompletion.argumentTypes(starts[call.line()] +
				call.start(), caret, reading, alike, outside);
	}

	@Test
	public void theCallAroundTheCaretOfALongLine() {
		// The caret is at the start of a line with a hundred thousand
		// tokens behind it: they are not walked over.
		StringBuilder sb = new StringBuilder("mix(a, |");
		for (int i = 0; i < 20000; ++i) {
			sb.append(" + b[").append(i).append("]");
		}
		assertEquals("mix 1", call(sb.toString()));
		assertEquals("mix 1", call("mix(a, |b, c)"));
		assertEquals("mix 0", call("mix(|a, b, c)"));
		assertEquals("null", String.valueOf(call("|mix(a, b, c)")));
	}

	private static String call(String text) {
		int caret = text.indexOf('|');
		String[] lines = (text.substring(0, caret) +
				text.substring(caret + 1)).split("\n", -1);
		LexedLine[] lexed = new LexedLine[lines.length];
		int state = Syntax.TEXT_START;
		int line = 0;
		int column = caret;
		for (int n = 0; n < lines.length; ++n) {
			lexed[n] = LexedLine.of(GlslSyntax.INSTANCE, lines[n],
					n < lines.length - 1, state, new LineTokens());
			state = lexed[n].endState();
			if (column > lines[n].length() && n < lines.length - 1) {
				column -= lines[n].length() + 1;
				line = n + 1;
			}
		}
		Syntax.Call call = GlslSyntax.INSTANCE.call(n -> lexed[n], line,
				column);
		return call == null ? null : call.name() + " " + call.argument();
	}

	// The call is found in the tree however much stands before it.
	@Test
	public void argumentTypesStartAtTheCall() {
		for (int count : new int[]{0, 10000, 30000}) {
			String text = "void main() {\n" + "x;".repeat(count) +
					"mix(1., vec2(0.), ";
			assertEquals(List.of("float", "vec2"), argumentTypes(text,
					text.length(), GlslSyntax.INSTANCE.names(text,
							Syntax.Names.NONE), Syntax.CURRENT));
		}
	}
}
