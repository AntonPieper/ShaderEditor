package de.markusfisch.android.shadereditor.navigation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

public class ReadmeTest {
	private static final Set<String> NAMES = Set.of("Shapes.frag",
			"Loop.frag", "Horizon.frag", "Ink", "lib", "textures",
			"Grüße.frag", "a b.frag", "README.md");

	// The examples' README: headings, order and lines.
	@Test
	public void headingsOrderAndLines() {
		List<Readme.Section> sections = sections("""
				# Examples

				Each example maps one group of inputs to a picture.

				## Start here
				- [Shapes](Shapes.frag) Touch the screen; the orbit moves
				- [Loop](Loop.frag) Rotate to restart

				## Wallpapers
				- [Horizon](Horizon.frag) Swipe home screen pages
				- [Ink](Ink/) Tilt the phone; the ink drifts downhill

				## Shared files
				- [lib](lib/) Code the examples include
				- [textures](textures) Pictures the examples read
				""", NAMES);
		assertEquals(3, sections.size());
		assertEquals(new Readme.Section("Start here", List.of(
				new Readme.Linked("Shapes.frag",
						"Touch the screen; the orbit moves"),
				new Readme.Linked("Loop.frag", "Rotate to restart"))),
				sections.get(0));
		assertEquals(List.of(new Readme.Linked("Horizon.frag",
						"Swipe home screen pages"),
				new Readme.Linked("Ink", "Tilt the phone; the ink drifts " +
						"downhill")), sections.get(1).entries());
		assertEquals("textures", sections.get(2).entries().get(1).name());
	}

	// Links that are not to an entry directly in the folder count for
	// nothing, and nothing is an error.
	@Test
	public void ignoresWhatIsNotAnEntryHere() {
		List<Readme.Section> sections = sections("""
				## Links
				- [Site](https://example.com) the web
				- [Deep](lib/sdf.glsl) too deep
				- [Gone](gone.frag) not there
				- ![Picture](textures/noise.png)
				Some text with [Loop](Loop.frag) in it.
				### Not a section
				- [Loop](Loop.frag)
				""", NAMES);
		assertEquals(List.of(new Readme.Section("Links", List.of(
				new Readme.Linked("Loop.frag", null)))), sections);
		assertTrue(sections("# Title\n\nNo links.\n", NAMES).isEmpty());
		assertTrue(sections("", NAMES).isEmpty());
	}

	// Other list marks, encoded names, a dash or colon before the line.
	@Test
	public void readsTheWaysALinkIsWritten() {
		List<Readme.Linked> entries = sections("""
				## Marks
				* [Grüße](Gr%C3%BC%C3%9Fe.frag) — greetings
				1. [A b](<a b.frag>): spaced
				2) [Ink](./Ink/ "the ink") - ink
				+ [Loop](Loop.frag)
				""", NAMES).get(0).entries();
		assertEquals(List.of(new Readme.Linked("Grüße.frag", "greetings"),
				new Readme.Linked("a b.frag", "spaced"),
				new Readme.Linked("Ink", "ink"),
				new Readme.Linked("Loop.frag", null)), entries);
	}

	// Under two headings an entry stands under the first. What the text on
	// top links has its line and no place, so a heading can still give one.
	@Test
	public void onlyTheFirstHeadingGivesAPlace() {
		List<Readme.Section> sections = sections("""
				- [Loop](Loop.frag) first
				- [Loop](Loop.frag) once more
				## Here
				- [Loop](Loop.frag) second
				## Again
				- [Loop](Loop.frag) third
				- [Shapes](Shapes.frag)
				""", NAMES);
		assertEquals(List.of(
				new Readme.Section("Here", List.of(
						new Readme.Linked("Loop.frag", "second"))),
				new Readme.Section("Again", List.of(
						new Readme.Linked("Shapes.frag", null)))), sections);
	}

	// Each in the order it is linked in first; the words under a heading go
	// before those on top.
	@Test
	public void theLinesOfWhatIsLinked() {
		Readme.Links links = Readme.links("""
				- [Loop](Loop.frag) on top
				- [Shapes](Shapes.frag) alone
				- [Ink](Ink/)
				## Here
				- [Loop](Loop.frag) here
				- [Shapes](Shapes.frag)
				""", NAMES);
		assertEquals("{Loop.frag=here, Shapes.frag=alone, Ink=null}",
				links.lines().toString());
		assertEquals(Readme.Links.NONE, Readme.links("Words.", NAMES));
	}

	@Test
	public void aReadmeIsNamedInAnyCase() {
		assertTrue(Readme.is("README.md"));
		assertTrue(Readme.is("readme.MD"));
		assertEquals(false, Readme.is("README.txt"));
	}

	// A fenced code block is text, not a list: a README that shows how
	// to write such a README does not reorder its own folder.
	@Test
	public void aCodeBlockIsNoList() {
		assertEquals(List.of(), sections("""
				# How to order a folder

				Write a README like this:

				```markdown
				## Start here
				- [Loop](Loop.frag) Rotate to restart
				```
				""", NAMES));
		assertEquals(Set.of("Shapes.frag"), Readme.links("""
				~~~
				- [Loop](Loop.frag)
				~~~
				- [Shapes](Shapes.frag)
				""", NAMES).lines().keySet());
	}

	// "## Start here ##" is the heading "Start here".
	@Test
	public void closingHashesAreNoPartOfTheHeading() {
		assertEquals("Start here", sections("""
				## Start here ##
				- [Shapes](Shapes.frag) Touch
				""", NAMES).get(0).heading());
		assertEquals("C# notes", sections("""
				## C# notes
				- [Shapes](Shapes.frag) Touch
				""", NAMES).get(0).heading());
	}

	// A fence closes only at a fence of its character at least as long:
	// a README that shows a Markdown block with a shorter fence in it
	// orders nothing by what that block shows (from a review's probe).
	@Test
	public void aLongFenceMustNotEndAtAShorterFence() {
		assertTrue(sections("````markdown\n```\n## Fake\n" +
				"- [A](a.frag)\n```\n````\n", Set.of("a.frag")).isEmpty());
		assertEquals(1, sections("~~~~\n~~~\n~~~~\n## Real\n" +
				"- [A](a.frag)\n", Set.of("a.frag")).size());
	}

	// The first paragraph after the title, its lines as one, as text.
	@Test
	public void theIntroIsTheFirstParagraphAsText() {
		assertEquals("Ports I am working on. main.frag runs the harbour.",
				Readme.intro("""
						# Sketches

						Ports I am *working* on.
						`main.frag` runs the [harbour](lib/harbour.glsl).

						The rest are studies.
						"""));
		// No site after a web link, as the page shows there.
		assertEquals("After a wave (2014) and the book, both good.",
				Readme.intro("After [a wave](https://shadertoy.com/view/x) " +
						"(2014) and **[the book](https://thebookofshaders.com)" +
						"**, both good."));
	}

	@Test
	public void aReadmeWithoutATitleHasAnIntro() {
		assertEquals("Ports.", Readme.intro("Ports.\n\n## Files\n"));
		// Nor is a byte order mark before the title a word.
		assertEquals("Ports.", Readme.intro("\uFEFF# Sketches\nPorts."));
	}

	@Test
	public void noIntroAfterAHeadingOrAList() {
		assertNull(Readme.intro("# Sketches\n\n## Files\n\nPorts."));
		assertNull(Readme.intro("# Sketches\n\n- one\n\nPorts."));
		assertNull(Readme.intro("# Sketches\n"));
		assertNull(Readme.intro(""));
	}

	@Test
	public void picturesAreNoIntro() {
		assertEquals("Ports.", Readme.intro("""
				# Sketches

				[![Build](https://ci.example/a_(b).svg)](https://ci.example) ![MIT](mit_(x).svg)

				![The harbour](harbour.jpg)

				Ports.
				"""));
		assertEquals("Ports of mine.", Readme.intro(
				"Ports ![anchor](anchor.png) of mine."));
	}

	// What it shows is no list, heading or paragraph of the README.
	@Test
	public void aCodeBlockIsNoIntro() {
		assertEquals("Ports.", Readme.intro("""
				```
				## Not a heading
				- no list

				no paragraph
				```
				> quoted

				<p align="center">Centred</p>

				| a | b |

				Ports.
				"""));
	}

	// The page shows such a heading as text, signs and all.
	@Test
	public void anUnderlinedHeadingIsAHeading() {
		assertEquals("Ports.", Readme.intro(
				"Sketches\r\n========\r\n\r\nPorts.\r\n"));
		assertNull(Readme.intro("# Sketches\n\nFiles\n-----\nPorts."));
		// A rule under a title or a blank line is a rule.
		assertEquals("Ports.", Readme.intro("# Sketches\n---\n\n---\nPorts."));
	}

	// Read up to 64 KB, it may end anywhere: in a character, a block of
	// code, or the very paragraph.
	@Test
	public void theIntroOfAReadmeCutAtItsLimit() {
		String cut = head("# Ä\n\n" + "Übergänge ".repeat(20_000));
		assertTrue(Readme.intro(cut).startsWith("Übergänge Übergänge "));
		assertTrue(Readme.intro(cut).length() <= 1_000);
		assertNull(Readme.intro(head("```\n" + "code\n\n".repeat(20_000) +
				"```\nPorts.")));
		String code = "```\n" + "c".repeat(Readme.HEAD - 14) + "\n```\n";
		assertEquals("Port", Readme.intro(head(code + "Portä")));
	}

	// A picture or a link can hold a whole file in its address.
	@Test
	public void aLongAddressIsNoError() {
		String data = "data:image/png;base64," + "A".repeat(60_000);
		assertEquals("Ports.", Readme.intro("![](" + data + ")\n\nPorts."));
		assertEquals("See a file.", Readme.intro("See [a file](" + data +
				")."));
	}

	private static String head(String text) {
		return new String(Arrays.copyOf(text.getBytes(StandardCharsets.UTF_8),
				Readme.HEAD), StandardCharsets.UTF_8);
	}

	private static List<Readme.Section> sections(String text,
			Set<String> names) {
		return Readme.links(text, names).sections();
	}
}
