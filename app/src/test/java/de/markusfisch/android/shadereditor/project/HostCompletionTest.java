package de.markusfisch.android.shadereditor.project;

import static de.markusfisch.android.shadereditor.syntax.ShaderStage.FRAGMENT;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.ShaderStage;
import de.markusfisch.android.shadereditor.project.HostCompletion.Choice;
import de.markusfisch.android.shadereditor.project.HostCompletion.Entry;
import de.markusfisch.android.shadereditor.project.HostCompletion.Offer;

public class HostCompletionTest {
	private static final java.util.Set<Format> RGBA8_ONLY =
			EnumSet.of(Format.RGBA8);
	private static final ProjectPath INK = path("fx/ink.frag");
	private static final Map<String, List<Entry>> FOLDERS = Map.of(
			"", List.of(new Entry("fx", true), new Entry("lib", true),
					new Entry("main.frag", false)),
			"fx", List.of(new Entry("textures", true),
					new Entry(".hidden.frag", false),
					new Entry("Blur.frag", false),
					new Entry("bright.frag", false),
					new Entry("common.glsl", false),
					new Entry("ink.frag", false),
					new Entry("noise.png", false),
					new Entry("notes.md", false),
					new Entry("seed.frag", false),
					new Entry("shader.json", false)),
			"lib", List.of(new Entry("color.glsl", false),
					new Entry("noise.glsl", false),
					new Entry("util.h", false),
					new Entry("tile.png", false)));

	@Test
	public void offersShadersThenPicturesThenFoldersInAnInputPath() {
		assertEquals(List.of("Blur.frag", "bright.frag", "seed.frag",
						"noise.png", "notes.md", "shader.json", "textures/",
						"../"),
				words("#pragma se input \"|"));
	}

	@Test
	public void narrowsByWhatIsTypedIgnoringCase() {
		Offer offer = offer("#pragma se input \"b|");
		assertEquals(List.of("Blur.frag", "bright.frag"), offer.words());
		assertEquals(1, offer.typed());
	}

	@Test
	public void leavesOutTheNameTypedWholeAndClosed() {
		assertEquals(List.of(), words("#pragma se input \"seed.frag|\""));
		assertEquals(List.of("seed.frag"),
				words("#pragma se input \"seed.frag|"));
	}

	@Test
	public void offersTheOptionsRightBehindTheClosingQuoteAndAddsTheSpace() {
		String line = "#pragma se input \"blur.frag\"|";
		assertEquals(words("#pragma se input \"blur.frag\" |"),
				words(line));
		assertEquals("#pragma se input \"blur.frag\" wrap=|",
				choose(line, "wrap="));
		assertTrue(owns(line.replace("|", ""), line.length() - 1));
		// Not where more of the line follows the caret, nor in the path.
		assertEquals(List.of(), words("#pragma se input \"blur.frag\"| wrap=x"));
		assertEquals(List.of("Blur.frag"),
				words("#pragma se input \"blur.frag|\""));
	}

	@Test
	public void aLineThatOffersNothingLeavesTheUsualKeysInTheStrip() {
		assertEquals(GlslCompletion.KEYS,
				offer("#pragma se input \"blur.frag\"| wrap=x").stripWords());
		assertEquals(List.of("frame="),
				offer("#pragma se input \"blur.frag\" fra|").stripWords());
	}

	@Test
	public void theMicrophoneIsOfferedRightAfterInputAndTakesNoMipmapOrFrame() {
		assertEquals(List.of("microphoneSamples"),
				words("#pragma se input microphoneS|"));
		assertTrue(words("#pragma se input |").contains("microphoneSamples"));
		// Not after a path, nor as a second word.
		assertFalse(words("#pragma se input \"a.png\" |").contains("microphoneSamples"));
		assertFalse(words("#pragma se input microphoneSamples |").contains("microphoneSamples"));
		var after = words("#pragma se input microphoneSamples |");
		assertTrue(after.contains("filter="));
		assertTrue(after.contains("wrap="));
		assertFalse(after.contains("mipmap="));
		assertFalse(after.contains("frame="));
	}

	@Test
	public void theSoundIsOfferedAsTheMicrophoneIs() {
		assertEquals(List.of("soundSamples"), words("#pragma se input soundS|"));
		assertFalse(words("#pragma se input soundSamples |").contains("mipmap="));
	}

	@Test
	public void aSoundIsAShaderAndHasNoOptions() {
		assertEquals(List.of("Blur.frag", "bright.frag", "ink.frag",
				"seed.frag", "textures/", "../"), words("#pragma se sound \"|"));
		assertEquals(List.of(), words("#pragma se sound \"seed.frag\" |"));
		assertEquals(path("fx/seed.frag"), HostCompletion.namedOn(
				"#pragma se sound \"seed.frag\"", INK,
				HostCompletionTest::list).path());
		assertEquals("#pragma se sound \"song.frag\"", retargeted(
				"#pragma se sound \"seed.frag\"", INK, path("fx/seed.frag"),
				path("fx/song.frag")));
	}

	@Test
	public void aLoopNamesTheOtherShaders() {
		assertEquals("#pragma se loop 8 \"|", choose("#pragma se loop |", "8"));
		assertEquals(List.of("Blur.frag", "bright.frag", "seed.frag",
						"textures/", "../"),
				words("#pragma se loop 8 \"blur.frag\" \"|"));
		assertEquals(List.of("Blur.frag"), words(
				"#pragma se loop 8 \"blu|\" \"seed.frag\""));
		assertEquals("#pragma se loop 8 turns=\"|",
				choose("#pragma se loop 8 |", "turns="));
		assertEquals(List.of("Blur.frag"),
				words("#pragma se loop 8 turns=\"blu|\""));
		assertEquals(List.of(),
				words("#pragma se loop 8 turns=\"seed.frag\" |"));
		assertEquals("#pragma se loop 8 turns=\"song.frag\" \"a.frag\"",
				retargeted("#pragma se loop 8 turns=\"seed.frag\" \"a.frag\"",
						INK, path("fx/seed.frag"), path("fx/song.frag")));
		// A file moved is named anew wherever the line names it.
		assertEquals("#pragma se loop 8 \"a.frag\" \"song.frag\" // seed",
				retargeted("#pragma se loop 8 \"a.frag\" \"seed.frag\" // seed",
						INK, path("fx/seed.frag"), path("fx/song.frag")));
		// Both at once, as when their folder is renamed.
		assertEquals("#pragma se loop 8 \"gx/a.frag\" \"gx/b.frag\"",
				retargeted("#pragma se loop 8 \"fx/a.frag\" \"fx/b.frag\"",
						path("main.frag"), path("fx"), path("gx")));
	}

	@Test
	public void ownsTheStripOnlyWhereItCompletes() {
		String input = "#pragma se input \"blur.frag\" filter=linear";
		// In the path, among the options, at the command.
		assertTrue(owns(input, 20));
		assertTrue(owns(input, input.length()));
		assertTrue(owns("#pragma se ", 11));
		assertTrue(owns("#include \"lib/", 14));
		// The language's: after an include's path, in a comment, on
		// other lines, the line after a directive, a commented line.
		assertFalse(owns("#include \"a.glsl\" ", 19));
		assertFalse(owns("#pragma se input \"a.png\" // fil", 32));
		assertFalse(owns("\tcolor = mix(", 14));
		assertFalse(owns("", 0));
		assertFalse(HostCompletion.owns(input, 20, false));
	}

	@Test
	public void aControlsBoundsAreNumbersAndNoFilter() {
		assertEquals(List.of(), words("#pragma se control min=|"));
		assertEquals(List.of(), words("#pragma se control min=n|"));
		assertEquals(List.of(), words("#pragma se control max=|"));
		assertEquals(List.of("nearest", "linear"),
				words("#pragma se input \"noise.png\" min=|"));
	}

	@Test
	public void offersSeAfterPragmaAndNoWordOfTheLanguage() {
		assertEquals(List.of("se"), words("#pragma |"));
		assertEquals("#pragma se |", choose("#pragma |", "se"));
		assertEquals("#pragma se |", choose("#pragma s|", "se"));
		assertTrue(owns("#pragma ", 8));
		assertTrue(owns("#pragma s", 9));
		assertTrue(owns("#pragma se", 10));
		assertEquals(List.of(), words("#pragma se|"));
		assertEquals(List.of(), words("#pragma |se input"));
	}

	@Test
	public void anotherPragmaIsOfferedNothing() {
		for (String line : new String[]{"#pragma optimize(|",
				"#pragma optimize(on) |", "#pragma STDGL|",
				"#pragma STDGL invariant(|", "#pragma |optimize(on)",
				"#pragma s |", "#pragma once|", "#pragma foo input \"b|"}) {
			assertTrue(line, owns(line.replace("|", ""), line.indexOf('|')));
			assertEquals(line, List.of(), words(line));
		}
		assertNull(HostCompletion.pathAt("#pragma foo input \"seed.frag\"", 21));
		// In a comment the language completes, as before.
		assertFalse(owns("#pragma // s", 12));
	}

	@Test
	public void choosingAFileClosesTheQuote() {
		assertEquals("#pragma se input \"Blur.frag\"|",
				choose("#pragma se input \"b|", "Blur.frag"));
		assertEquals("#pragma se input \"Blur.frag\"| filter=linear",
				choose("#pragma se input \"b|\" filter=linear", "Blur.frag"));
	}

	@Test
	public void aPassReadsItselfAsSelf() {
		assertEquals("self frame=previous",
				words("#pragma se input |").get(0));
		assertEquals("#pragma se input self frame=previous|",
				choose("#pragma se input s|", "self frame=previous"));
		assertEquals(List.of("current", "previous"),
				words("#pragma se input self frame=|"));
		assertTrue(words("#pragma se input self |").containsAll(
				List.of("frame=", "output=", "mipmap=")));
	}

	// Its pass is what a vertex shader is part of.
	@Test
	public void theFileItselfIsNotOfferedByItsName() {
		String line = "#pragma se input \"";
		for (String file : new String[]{"fx/ink.vert", "fx/seed.vert"}) {
			var words = HostCompletion.offer(line, line.length(),
					path(file), HostCompletionTest::list, RGBA8_ONLY,
					ShaderStage.VERTEX, false).words();
			assertFalse(words.contains(file.substring(3).replace(".vert",
					".frag")));
			assertTrue(words.contains("Blur.frag"));
		}
	}

	@Test
	public void choosingAFolderStaysInThePath() {
		assertEquals("#pragma se input \"textures/|\"",
				choose("#pragma se input \"t|\"", "textures/"));
	}

	@Test
	public void goesUpOnlyBelowTheRootAndWhenNothingIsTyped() {
		assertEquals(List.of("main.frag", "fx/", "lib/"),
				HostCompletion.offer("#include \"\"", 10, path("main.frag"),
						HostCompletionTest::list, RGBA8_ONLY, FRAGMENT, false).words());
		assertEquals(List.of(), words("#pragma se input \"../../x|"));
		assertEquals("#pragma se input \"../|",
				choose("#pragma se input \"|", "../"));
	}

	@Test
	public void offersTextForAnIncludeGlslFirst() {
		assertEquals(List.of("color.glsl", "noise.glsl", "util.h"),
				words("#include \"../lib/|"));
	}

	@Test
	public void offersShadersAndPicturesForAFirstFrame() {
		assertEquals(List.of("seed.frag"),
				words("#pragma se output initial=\"s|"));
	}

	@Test
	public void offersToKeepWhatAnOutputDrew() {
		assertTrue(words("#pragma se output |").contains("keep="));
		assertEquals(List.of("yes", "shared"),
				words("#pragma se output keep=|"));
	}

	@Test
	public void offersPassesWhoseSizeAPassTakes() {
		assertEquals("#pragma se pass size=\"|",
				choose("#pragma se pass size=|", "\""));
		assertEquals(words("#pragma se loop 8 \"|"),
				words("#pragma se pass size=\"|"));
		assertEquals(List.of("seed.frag"),
				words("#pragma se pass size=\"s|"));
	}

	@Test
	public void offersOptionsAfterThePathByWhatItReads() {
		assertEquals(List.of("frame=", "output=", "filter=", "wrap=", "min=",
						"mag=", "mipmap=", "as="),
				words("#pragma se input \"blur.frag\" |"));
		assertEquals(List.of("filter=", "wrap=", "min=", "mag=", "mipmap="),
				words("#pragma se input \"noise.png\" |"));
		assertEquals(List.of("frame=", "output=", "wrap=", "mipmap=",
						"as="),
				words("#pragma se input \"blur.frag\" filter=linear |"));
		assertEquals(List.of("present=", "fps=", "steps=", "levels=",
						"where=", "world=", "window=", "orientation="),
				words("#pragma se pass size=64x64 |"));
		assertFalse(words("#pragma se pass world=64x64 |")
				.contains("levels="));
		assertEquals("#pragma se pass window=\"|",
				choose("#pragma se pass wi|", "window="));
		assertEquals(words("#pragma se pass where=\"|"),
				words("#pragma se pass window=\"|"));
		assertEquals(List.of("16384x16384", "4096x4096"),
				words("#pragma se pass world=|"));
		// Parts of one picture, or several pictures.
		assertFalse(words("#pragma se pass levels=7 |").contains("where="));
		assertFalse(words("#pragma se pass where=\"blur.frag\" |")
				.contains("levels="));
		assertEquals("#pragma se pass where=\"|",
				choose("#pragma se pass w|", "where="));
		assertEquals(words("#pragma se pass size=\"|"),
				words("#pragma se pass where=\"|"));
		// A share may be of a file's size, not of pixels.
		assertTrue(words("#pragma se pass size=\"blur.frag\" |")
				.contains("scale="));
		assertEquals("#pragma se pass scale=0.5 size=\"|",
				choose("#pragma se pass scale=0.5 s|", "size="));
		// order says how levels are drawn.
		assertTrue(words("#pragma se pass levels=7 |").contains("order="));
		assertEquals("#pragma se output initial=\"|",
				choose("#pragma se output i|", "initial="));
		// A name in quotes does not start an option; min and max exclude
		// choices, which exclude them.
		assertEquals(List.of("min=", "max=", "choices="),
				words("#pragma se control |"));
		assertEquals(List.of("max="),
				words("#pragma se control \"Drops\" min=0 |"));
		assertEquals(List.of("min=", "max=", "choices="),
				words("#pragma se control \"Drops\" |"));
		assertEquals("#pragma se control choices=\"|",
				choose("#pragma se control c|", "choices="));
		assertEquals(List.of(), words("#pragma se control choices=\"A\" |"));
		assertEquals(List.of(), words("#pragma se control \"Dr|ops\""));
	}

	@Test
	public void offersTheOutVariablesOfTheFileNamedOnTheLine() {
		HostCompletion.Listing listing = new HostCompletion.Listing() {
			@Override
			public List<Entry> list(ProjectPath folder) {
				return HostCompletionTest.list(folder);
			}

			@Override
			public List<String> outputs(ProjectPath file) {
				return file.equals(path("fx/blur.frag"))
						? List.of("flow", "ink") : List.of();
			}
		};
		String line = "#pragma se input \"blur.frag\" output=i";
		assertEquals(List.of("ink"), HostCompletion.offer(line,
				line.length(), INK, listing, RGBA8_ONLY, FRAGMENT, false).words());
		// Another file has none to name.
		line = "#pragma se input \"seed.frag\" output=";
		assertEquals(List.of(), HostCompletion.offer(line, line.length(),
				INK, listing, RGBA8_ONLY, FRAGMENT, false).words());
	}

	@Test
	public void offersTheValuesOfAnOption() {
		assertEquals(List.of("nearest", "linear"),
				words("#pragma se input \"blur.frag\" filter=|"));
		assertEquals(List.of("previous"),
				words("#pragma se input \"blur.frag\" frame=p|"));
		assertEquals(List.of("clamp", "repeat", "mirror"),
				words("#pragma se input \"a.png\" wrap=repeat,|"));
		assertEquals(List.of("1", "0.5", "0.25", "0.125", "0.0625", "0.03125",
						"0.5x0.25"),
				words("#pragma se pass scale=|"));
		assertEquals(List.of("0.5", "0.25", "0.125", "0.0625", "0.03125",
						"0.5x0.25"),
				words("#pragma se pass scale=0.|"));
		assertEquals(List.of("60", "30", "20", "15", "5", "1"),
				words("#pragma se pass fps=|"));
		assertEquals(List.of("32", "16", "8", "4", "2"),
				words("#pragma se pass steps=|"));
		assertEquals(List.of("10"), words("#pragma se pass levels=1|"));
		assertEquals(List.of("down", "up"),
				words("#pragma se pass levels=7 order=|"));
		assertEquals(List.of("portrait", "landscape"),
				words("#pragma se pass orientation=|"));
		assertEquals("#pragma se input \"a.png\" filter=linear| wrap=clamp",
				choose("#pragma se input \"a.png\" filter=l| wrap=clamp",
						"linear"));
	}

	@Test
	public void offersHalfFloatOnlyWhereTheDeviceDrawsIt() {
		assertEquals(List.of("rgba8"),
				words("#pragma se output format=|"));
		assertEquals(List.of("rgba8", "rgba16f"),
				HostCompletion.offer("#pragma se output format=", 25, INK,
						HostCompletionTest::list,
						EnumSet.of(Format.RGBA8, Format.RGBA16F), FRAGMENT, false).words());
		// 32-bit floats are drawn where the extension for them is.
		assertEquals(List.of("rgba8", "rgba32f"),
				HostCompletion.offer("#pragma se output format=", 25, INK,
						HostCompletionTest::list,
						EnumSet.of(Format.RGBA8, Format.RGBA32F), FRAGMENT, false).words());
	}

	@Test
	public void offersTheFormatsInGlsOrderLeavingOutWhatTheDeviceCannot() {
		assertEquals(List.of("r8", "rg8", "rgba8", "r16f", "rg16f",
						"rgba16f", "r32f", "rg32f", "rgba32f"),
				HostCompletion.offer("#pragma se output format=", 25, INK,
						HostCompletionTest::list,
						EnumSet.range(Format.R8, Format.RGBA32F), FRAGMENT, false).words());
		assertEquals(List.of("r8", "rg8", "rgba8"),
				HostCompletion.offer("#pragma se output format=", 25, INK,
						HostCompletionTest::list,
						EnumSet.of(Format.R8, Format.RG8, Format.RGBA8), FRAGMENT, false)
						.words());
		assertEquals(List.of("rg8", "rgba8", "rg16f", "rgba16f", "rg32f",
						"rgba32f"),
				HostCompletion.offer("#pragma se output format=rg", 27, INK,
						HostCompletionTest::list,
						EnumSet.range(Format.R8, Format.RGBA32F), FRAGMENT, false).words());
	}

	@Test
	public void offersTheCommands() {
		assertEquals(List.of("input", "pass", "output", "loop",
						"control", "sound"),
				words("#pragma se |"));
		assertEquals("#pragma se control |",
				choose("#pragma se c|", "control"));
		assertEquals("#pragma se pass |",
				choose("#pragma se p|", "pass"));
	}

	@Test
	public void leavesOtherLinesAndCommentsToTheLanguage() {
		assertNull(offer("float x = 1.0;|"));
		assertNull(offer("#pragma se input \"a.png\" // fil|"));
		assertNull(offer("#define X|"));
	}

	@Test
	public void offersNothingWhileTheFolderIsNotListed() {
		Offer offer = HostCompletion.offer("#pragma se input \"", 18, INK,
				folder -> null, RGBA8_ONLY, FRAGMENT, false);
		assertEquals(List.of(), offer.words());
	}

	@Test
	public void offersEveryOptionThatTheDirectiveReads() {
		assertEquals(new HashSet<>(HostDirective.INPUT_KEYS),
				new HashSet<>(HostCompletion.INPUT_OPTIONS));
		assertEquals(new HashSet<>(HostDirective.PASS_KEYS),
				new HashSet<>(HostCompletion.PASS_OPTIONS));
		assertEquals(new HashSet<>(HostDirective.CONTROL_KEYS),
				new HashSet<>(HostCompletion.CONTROL_OPTIONS));
	}

	@Test
	public void findsThePathAtTheCaret() {
		HostCompletion.Path at = HostCompletion.pathAt(
				"#pragma se input \"blur.frag\" filter=linear", 20);
		assertEquals("blur.frag", at.text(
				"#pragma se input \"blur.frag\" filter=linear"));
		assertTrue(at.closed());
		assertNull(HostCompletion.pathAt(
				"#pragma se input \"blur.frag\" filter=linear", 35));
	}

	private static boolean owns(String line, int column) {
		return HostCompletion.owns(line, column, true);
	}

	@Test
	public void namesTheListedFileThePathIsAbout() {
		String line = "#include \"../lib/noise.glsl\"";
		HostCompletion.Named named = HostCompletion.named(line, 15, INK,
				HostCompletionTest::list);
		assertEquals(path("lib/noise.glsl"), named.path());
		assertEquals(HostCompletion.Kind.INCLUDE, named.kind());
		assertNull(HostCompletion.named("#include \"../lib/nois.glsl\"",
				15, INK, HostCompletionTest::list));
		assertNull(HostCompletion.named("#include \"../lib\"", 13, INK,
				HostCompletionTest::list));
		assertNull(HostCompletion.named(line, 15, INK, folder -> null));
	}

	// The strip offers no Show for a file an input reads as text.
	@Test
	public void aNamedFileSaysWhenItIsReadAsText() {
		assertTrue(HostCompletion.namedOn(
				"#pragma se input \"Blur.frag\" as=text", INK,
				HostCompletionTest::list).text());
		assertFalse(HostCompletion.namedOn(
				"#pragma se input \"Blur.frag\"", INK,
				HostCompletionTest::list).text());
		assertFalse(HostCompletion.namedOn(
				"#pragma se sound \"seed.frag\"", INK,
				HostCompletionTest::list).text());
	}

	@Test
	public void namesTheFileALineNamesWhereverItsCaretIs() {
		assertEquals(path("fx/Blur.frag"), HostCompletion.namedOn(
				"#pragma se input \"Blur.frag\" filter=linear", INK,
				HostCompletionTest::list).path());
		assertEquals(path("lib/noise.glsl"), HostCompletion.namedOn(
				"#include \"../lib/noise.glsl\" // \"noise\"", INK,
				HostCompletionTest::list).path());
		assertNull(HostCompletion.namedOn("#pragma se input filter=linear",
				INK, HostCompletionTest::list));
		assertNull(HostCompletion.namedOn("float x; // \"Blur.frag\"", INK,
				HostCompletionTest::list));
	}

	@Test
	public void offersTheNearestNameOfAMissingFile() {
		HostCompletion.Missing missing = HostCompletion.missing(
				"#pragma se input \"blurr.frag\" filter=linear", INK,
				"File not found: fx/blurr.frag", HostCompletionTest::list);
		assertEquals(path("fx/blurr.frag"), missing.path());
		assertEquals("Blur.frag", missing.near());
		assertTrue(missing.creatable());
		assertEquals(new Choice("Blur.frag", 18, 28, "Blur.frag", 27),
				missing.use());
	}

	@Test
	public void offersAFileOfAWordsNameThoughTheMessageSaysMore() {
		HostCompletion.Missing missing = HostCompletion.missing(
				"#pragma se input \"microphone\"", INK,
				"File not found: fx/microphone (the microphone is read " +
						"without quotes)", HostCompletionTest::list);
		assertEquals(path("fx/microphone"), missing.path());
	}

	@Test
	public void offersItAlsoWhereACommentFollowsThePath() {
		for (String end : new String[]{" // \"soft\" blur", " /* soft */",
				" filter=linear // soft"}) {
			HostCompletion.Missing missing = HostCompletion.missing(
					"#pragma se input \"blurr.frag\"" + end, INK,
					"File not found: fx/blurr.frag", HostCompletionTest::list);
			assertEquals(end, new Choice("Blur.frag", 18, 28, "Blur.frag", 27),
					missing.use());
		}
	}

	@Test
	public void offersANearNameOnlyWhenOneIsClearlyNearest() {
		List<Entry> entries = FOLDERS.get("fx");
		// Case alone.
		assertEquals("Blur.frag", HostCompletion.nearest("blur.frag",
				HostCompletion.Kind.INPUT, entries));
		// A swap of two letters.
		assertEquals("seed.frag", HostCompletion.nearest("sede.frag",
				HostCompletion.Kind.INPUT, entries));
		// Three letters off.
		assertNull(HostCompletion.nearest("glow.frag",
				HostCompletion.Kind.INPUT, entries));
		// Two files one letter off.
		assertNull(HostCompletion.nearest("aa.frag",
				HostCompletion.Kind.INPUT, List.of(new Entry("ab.frag", false),
						new Entry("ac.frag", false))));
		// Only a file of the same kind.
		assertNull(HostCompletion.nearest("noise.frag",
				HostCompletion.Kind.INPUT, entries));
		assertEquals("noise.png", HostCompletion.nearest("nose.png",
				HostCompletion.Kind.INPUT, entries));
	}

	@Test
	public void aSongsNameIsOfferedAlsoInCapitals() {
		assertEquals("Night drive.MP3", HostCompletion.nearest(
				"night drive.mp3", HostCompletion.Kind.SOUND, List.of(
						new Entry("Night drive.MP3", false),
						new Entry("noise.png", false))));
	}

	@Test
	public void saysNothingOfOtherMessagesOrPaths() {
		assertNull(HostCompletion.missing("#pragma se input \"a.frag\"",
				INK, "Unknown key", HostCompletionTest::list));
		assertNull(HostCompletion.missing("#pragma se input \"a.frag\"",
				INK, "File not found: fx/b.frag", HostCompletionTest::list));
		HostCompletion.Missing picture = HostCompletion.missing(
				"#pragma se input \"../tile.png\"", INK,
				"File not found: tile.png", HostCompletionTest::list);
		assertNull(picture.near());
		assertTrue(!picture.creatable());
		// Neither can a sound file be written as text.
		for (String name : List.of("a.mp3", "a.M4A", "a.ogg", "a.wav",
				"a.flac", "a.opus", "a.oga", "a.aac")) {
			assertTrue(name, !new HostCompletion.Missing(path(name),
					HostCompletion.Kind.INPUT, null, null, false).creatable());
		}
	}

	@Test
	public void retargetsOnlyThePathThatNamesTheFile() {
		String line = "#include \"../lib/noise.glsl\" // noise";
		HostCompletion.Choice choice = HostCompletion.retarget(line, INK,
				path("lib/noise.glsl"), path("lib/value.glsl"));
		assertEquals("#include \"../lib/value.glsl\" // noise",
				line.substring(0, choice.start()) + choice.text() +
						line.substring(choice.end()));
		assertNull(HostCompletion.retarget(line, INK, path("noise.glsl"),
				path("value.glsl")));
	}

	// fx/ink.frag moves; every line of it names the file it named.
	@Test
	public void theLinesOfAMovedFileNameWhatTheyNamed() {
		assertMoved("#include \"fx/common.glsl\"", "#include \"common.glsl\"",
				"ink.frag");
		assertMoved("#include \"../../fx/common.glsl\" // tone",
				"#include \"common.glsl\" // tone", "a/b/ink.frag");
		assertMoved("#pragma se input \"../../lib/tile.png\" wrap=repeat // n",
				"#pragma se input \"../lib/tile.png\" wrap=repeat // n",
				"gl/sub/ink.frag");
		assertMoved("#pragma se output initial=\"../fx/seed.frag\"",
				"#pragma se output initial=\"seed.frag\"",
				"lib/ink.frag");
		assertMoved("#pragma se pass size=\"../fx/seed.frag\" scale=0.5",
				"#pragma se pass size=\"seed.frag\" scale=0.5",
				"lib/ink.frag");
		// Whether the file is there is not asked.
		assertMoved("#include \"fx/gone.glsl\"", "#include \"gone.glsl\"",
				"ink.frag");
		// Itself, also by a path through its folder.
		assertMoved("#pragma se input \"ink.frag\" frame=previous",
				"#pragma se input \"../fx/ink.frag\" frame=previous",
				"lib/ink.frag");
	}

	@Test
	public void aLineOfAMovedFileThatStillNamesItsFileStays() {
		assertStays("#include \"../lib/noise.glsl\"", "gl/ink.frag");
		assertStays("#include \"../lib/noise.glsl\"", "lib/ink.frag");
		assertStays("#pragma se input \"ink.frag\" frame=previous",
				"lib/ink.frag");
		// It names no file of the project, or is no such line.
		assertStays("#include \"../../out.glsl\"", "a/b/ink.frag");
		assertStays("#include \"", "ink.frag");
		assertStays("// #include \"common.glsl\"", "ink.frag");
		assertStays("vec4 common = vec4(1.0);", "ink.frag");
	}

	@Test
	public void aLineThatNamesAMovedFileNamesWhereItIsNow() {
		ProjectPath noise = path("lib/noise.glsl");
		assertEquals("#include \"../noise.glsl\" // n", retargeted(
				"#include \"../lib/noise.glsl\" // n", INK, noise,
				path("noise.glsl")));
		assertEquals("#include \"noise.glsl\"", retargeted(
				"#include \"../lib/noise.glsl\"", INK, noise,
				path("fx/noise.glsl")));
		assertEquals("#include \"gl/sub/noise.glsl\"", retargeted(
				"#include \"lib/noise.glsl\"", path("main.frag"), noise,
				path("gl/sub/noise.glsl")));
	}

	// A folder renamed: the files under it went with it.
	@Test
	public void aLineThatNamesAFileUnderARenamedFolderNamesItWhereItIs() {
		ProjectPath bits = path("bits");
		ProjectPath pieces = path("pieces");
		assertEquals("#include \"pieces/a.glsl\" // a", retargeted(
				"#include \"bits/a.glsl\" // a", path("main.frag"), bits,
				pieces));
		assertEquals("#include \"../pieces/a.glsl\"", retargeted(
				"#include \"../bits/a.glsl\"", path("fx/ink.frag"), bits,
				pieces));
		// A file under it that goes out and in again.
		assertEquals("#include \"a.glsl\"", retargeted(
				"#include \"../bits/a.glsl\"", path("bits/ink.frag"), bits,
				pieces));
		assertNull(HostCompletion.retarget("#include \"a.glsl\"",
				path("bits/ink.frag"), bits, pieces));
		assertNull(HostCompletion.retarget("#include \"../lib.glsl\"",
				path("bits/ink.frag"), bits, pieces));
		assertNull(HostCompletion.retarget("#include \"bits2/a.glsl\"",
				path("main.frag"), bits, pieces));
	}

	// A line with a comment behind it is one the rename listed too.
	@Test
	public void aRenameChangesALineWithAComment() {
		assertEquals("#pragma se input \"soft.frag\" // blur", retargeted(
				"#pragma se input \"Blur.frag\" // blur", INK,
				path("fx/Blur.frag"), path("fx/soft.frag")));
	}

	private static void assertMoved(String now, String was, String to) {
		assertEquals(now, retargeted(was, INK, INK, path(to)));
	}

	private static void assertStays(String line, String to) {
		assertNull(HostCompletion.retarget(line, INK, INK, path(to)));
	}

	private static String retargeted(String line, ProjectPath file,
			ProjectPath from, ProjectPath to) {
		Choice choice = HostCompletion.retarget(line, file, from, to);
		return line.substring(0, choice.start()) + choice.text() +
				line.substring(choice.end());
	}

	// A photo in place of the input's file has no frame, and no range.
	@Test
	public void aControlOverAnInputAndThatInputOfferWhatAPhotoHas() {
		Text text = Text.of("#pragma se control \n\n// seen\n" +
				"#pragma se input \"b.frag\" \nuniform sampler2D b;\n" +
				"#pragma se control \nconst float A = 1.0;\n" +
				"#pragma se input \"b.frag\" \nuniform sampler2D c;");
		assertEquals(List.of(), pictured(text, 0).words());
		assertEquals(List.of("filter=", "wrap=", "min=", "mag=", "mipmap="),
				pictured(text, 3).words());
		assertTrue(pictured(text, 5).words().contains("min="));
		assertTrue(pictured(text, 7).words().contains("frame="));
		assertFalse(HostCompletion.isPicture(text, 4));
		assertFalse(HostCompletion.isPicture(Text.of(
				"#pragma se control"), 0));
		assertFalse(HostCompletion.isPicture(Text.of(
				"#pragma se input"), 0));
	}

	private static Offer pictured(Text text, int n) {
		return HostCompletion.offer(text.line(n), text.line(n).length(), INK,
				HostCompletionTest::list, RGBA8_ONLY, FRAGMENT,
				HostCompletion.isPicture(text, n));
	}

	private static List<String> words(String marked) {
		return offer(marked).words();
	}

	private static Offer offer(String marked) {
		int caret = marked.indexOf('|');
		return HostCompletion.offer(marked.replace("|", ""), caret, INK,
				HostCompletionTest::list, RGBA8_ONLY, FRAGMENT, false);
	}

	// The line with the choice applied, the caret marked.
	private static String choose(String marked, String word) {
		String line = marked.replace("|", "");
		Choice choice = offer(marked).choice(word);
		String chosen = line.substring(0, choice.start()) + choice.text() +
				line.substring(choice.end());
		return chosen.substring(0, choice.caret()) + "|" +
				chosen.substring(choice.caret());
	}

	private static List<Entry> list(ProjectPath folder) {
		return FOLDERS.get(folder == null ? "" : folder.toString());
	}

	private static ProjectPath path(String path) {
		return ProjectPath.parse(path).value();
	}
}
