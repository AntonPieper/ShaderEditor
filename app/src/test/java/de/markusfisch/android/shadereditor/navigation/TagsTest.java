package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

// What a file says of itself: the #words of its doc comments and what its
// code reads and uses.
public class TagsTest {
	@Test
	public void aLineOfNothingButWordsInADocCommentIsTheTags() {
		assertEquals(List.of("water", "night"), of("/// #water #night\n"));
		assertEquals(List.of("water", "night"), of("//! #water, #night\n"));
		assertEquals(List.of("water"), of("/** #water */\n"));
		assertEquals(List.of("water", "night"),
				of("/**\n * A pond.\n *\n * #water\n * #night\n */\n"));
		assertEquals(List.of("water"), of("/*! #water\r\n */\r\n"));
		assertEquals(List.of("water"),
				of("/// Text.\r\n///\r\n/// #water\r\nvoid main() {}\r\n"));
		// Any doc comment of the file, not only the first.
		assertEquals(List.of("water"),
				of("void f() {}\n/// #water\nfloat x;\n"));
	}

	@Test
	public void otherSharpsAreNoTags() {
		for (String text : new String[]{
				"#define A 1\n", "/// #define\n", "/// #endif\n",
				"/// #include \"a.glsl\"\n", "/// #0af\n", "/// #ff8800\n",
				"/// #ffffff\n", "/// #FFF\n",
				"/// #ffccaa80\n", "/// #12, #7\n", "/// #a/b.png\n",
				"/// #123\n", "/// # Title\n", "/// ## Title\n",
				"/// see #123\n", "/// #water is nice\n",
				"/// #water, #0af\n", "// #water\n", "/* #water */\n",
				"//// #water\n", "/*** #water ***/\n", "#water\n",
				"/// ```\n/// #water\n/// ```\n",
				"float a; // #water\n", "/// #wa#ter\n", "/// #\n",
				"///#version\n"}) {
			assertEquals(text, List.of(), of(text));
		}
		assertEquals(List.of("night"),
				of("/// ```\n/// #water\n/// ```\n/// #night\n"));
	}

	@Test
	public void aWordOfHexLettersIsATag() {
		assertEquals(List.of("fade", "facade", "cafe"),
				of("/// #fade #facade #cafe\n"));
	}

	@Test
	public void wordsOfOtherAlphabetsAreTags() {
		assertEquals(List.of("water"), of("/// #вода\n"));
		assertEquals(List.of("water"), of("/// #水\n"));
		assertEquals(List.of("über"), of("/// #über\n"));
		// Written with a mark of its own, as a Mac writes a file name.
		assertEquals(List.of("u\u0308ber"), of("/// #u\u0308ber\n"));
		assertEquals(Tags.plain("über"), Tags.plain("u\u0308ber"));
		assertEquals("uber", Tags.plain("ÜBER"));
		assertFalse(Tags.plain("й").equals(Tags.plain("и")));
		assertEquals("raymarching", Tags.plain("Ray-Marching"));
	}

	@Test
	public void theCaseDoesNotFollowTheLanguageOfThePhone() {
		Locale before = Locale.getDefault();
		try {
			Locale.setDefault(new Locale("tr", "TR"));
			assertEquals("image", Tags.plain("IMAGE"));
			assertEquals(List.of("image"), of("/// #IMAGE\n"));
			assertEquals("istanbul", Tags.plain("İstanbul"));
		} finally {
			Locale.setDefault(before);
		}
	}

	@Test
	public void aWordOfTheTableIsKeptAsOneWhateverItIsWrittenIn() {
		assertEquals(List.of("water"), of("/// #Wasser\n"));
		assertEquals(List.of("3D"), of("/// #3d\n"));
		assertEquals(List.of("raymarching"), of("/// #Ray-Marching\n"));
		assertEquals(List.of("cellular-automaton"), of("/// #Zellautomat\n"));
		assertEquals(List.of("Truchet"), of("/// #Truchet\n"));
		assertEquals("Wasser", TagWords.match("water", "was", 1));
		assertEquals("Wasser", TagWords.match("water", "wat", 1));
		assertEquals("вода", TagWords.match("water", "вод", 2));
		assertEquals("Truchet", TagWords.match("Truchet", "tru", 1));
		// Called as the button that opens them, and found by either.
		assertEquals("Anpassen", TagWords.name("controls", 1));
		assertEquals("Adjust", TagWords.match("controls", "contr", 0));
		assertEquals("Anpassen", TagWords.match("controls", "anp", 1));
		assertEquals("controls", TagWords.of("Adjust"));
		// The sliders' words are still that word, typed or searched.
		for (String before : List.of("Regler", "регуляторы", "регулятори",
				"滑块", "滑桿")) {
			assertEquals(before, "controls", TagWords.of(before));
		}
		assertEquals("Anpassen",
				TagWords.match("controls", Tags.plain("Regl"), 1));
		assertEquals(1, TagWords.language(Locale.GERMANY));
		assertEquals(2, TagWords.language(new Locale("ru", "RU")));
		assertEquals(3, TagWords.language(new Locale("uk")));
		assertEquals(4, TagWords.language(Locale.CHINA));
		assertEquals(5, TagWords.language(Locale.TAIWAN));
		assertEquals(5, TagWords.language(Locale.forLanguageTag("zh-Hant")));
		assertEquals(4, TagWords.language(Locale.forLanguageTag(
				"zh-Hans-HK")));
		assertEquals(0, TagWords.language(Locale.FRANCE));
	}

	@Test
	public void theCodeSaysWhatItReadsAndUses() {
		assertEquals(List.of("touch", "tilt", "microphone", "camera", "clock",
				"feedback"), of("uniform vec2 touch;\n" +
				"uniform highp vec3 gravity;\nuniform float micAmplitude;\n" +
				"uniform samplerExternalOES cameraBack;\n" +
				"uniform vec4 date;\nuniform sampler2D backbuffer;\n"));
		assertEquals(List.of("controls", "vertices", "feedback", "noise",
				"sdf", "microphone"), of(
				"#pragma se control \"A\" min=0 max=1\n" +
						"#pragma se draw points=3\n" +
						"  #  pragma se input self frame=previous\n" +
						"#include <noise/noise.glsl>\n" +
						"#include <sdf/sdf.glsl> // #include <color/c.glsl>\n" +
						"#pragma se input microphoneSamples filter=nearest\n" +
						"uniform highp sampler2D microphoneSamples;\n"));
		assertEquals(List.of("feedback"),
				of("#pragma se input \"a.frag\" frame=previous\n"));
		// A name that is not a uniform says nothing, nor does a comment.
		assertEquals(List.of(), of("vec2 touch; float date;\n" +
				"// uniform vec2 touch;\n/* #include <noise/a.glsl> */\n" +
				"#include \"noise/a.glsl\"\nuniform float time;\n" +
				"void main() { float light = 1.0; }\n"));
		// What a uniform block holds is not read.
		assertEquals(List.of(), of("uniform B { vec2 touch; } b;\n"));
	}

	@Test
	public void whatIsNoCodeIsReadToTheEnd() {
		for (String text : new String[]{"", "/*", "/**", "/// #", "#", "\"",
				"/// ```", "uniform", "#include <", "#include </>",
				"#pragma se", "#pragma se input", "/** #a", "//!",
				"\uD83D\uDE00 #\uD83D\uDE00", "/// #\uD83D\uDE00\n"}) {
			Tags.of(text);
		}
		assertTrue(Tags.of("/** #water").contains("water"));
		assertTrue(Tags.reads("a/b.frag"));
		assertTrue(Tags.reads("A.VERT"));
		assertFalse(Tags.reads("a.json"));
		assertFalse(Tags.reads("lib/noise/noise.glsl"));
		assertFalse(Tags.reads("Cloth/lib/glow/glow.glsl"));
	}

	private static List<String> of(String text) {
		return new ArrayList<>(Tags.of(text));
	}
}
