package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

public class SecondLineTest {
	private static final SecondLine.Room ANY = line -> true;
	private static final char SIGN = SecondLine.SHOWN_SIGN;

	@Test
	public void aNoticeHidesTheFrameRateUntilItsTime() {
		SecondLine line = new SecondLine();
		line.setFrameRate("60 fps");
		line.showNotice("Shader saved", 2000);
		line.setFrameRate("59 fps");
		assertEquals("Shader saved", line.shown(1999, ANY));
		assertEquals("59 fps", line.shown(2000, ANY));
	}

	@Test
	public void aLineOfItsOwnMovesTheFrameRateToTheQuality() {
		SecondLine line = new SecondLine();
		line.setFrameRate("60 fps");
		assertNull(line.besideQuality());
		line.setOwn("aurora");
		assertEquals("aurora", line.shown(0, ANY));
		assertEquals("60 fps", line.besideQuality());
	}

	@Test
	public void aPassShownPutsTheFrameRateFirstInTheLine() {
		SecondLine line = new SecondLine();
		line.setFrameRate("60 fps");
		line.setOwn("Ink");
		line.setRateFirst(true);
		assertEquals("60 fps \u00b7 Ink", line.shown(0, ANY));
		assertNull(line.besideQuality());
	}

	@Test
	public void pausedStandsWhereTheFrameRateWould() {
		SecondLine line = new SecondLine();
		line.setOwn("Ink");
		line.setPaused("paused");
		assertNull(line.besideQuality());
		line.setFrameRate("60 fps");
		assertEquals("paused", line.besideQuality());
		line.setRateFirst(true);
		assertEquals("paused \u00b7 Ink", line.shown(0, ANY));
	}

	@Test
	public void namedPassesLeadTheLineWithTheFrameRateAndTheLastFolder() {
		SecondLine line = new SecondLine();
		line.setFrameRate("58 fps");
		line.setOwn("Shaders / Bloom");
		line.setPassesNamed(true, true);
		assertEquals("58 fps \u00b7 Bloom", line.shown(0, ANY));
		assertNull(line.besideQuality());
		// What runs elsewhere stays whole.
		line.setOwn("\u25b6 Bloom/main.frag");
		assertEquals("58 fps \u00b7 \u25b6 Bloom/main.frag", line.shown(0, ANY));
	}

	@Test
	public void aShortChipLeavesTheFolderAloneAndKeepsTheRateOutOfTheChip() {
		SecondLine line = new SecondLine();
		line.setFrameRate("58 fps");
		line.setOwn("Shaders / Bloom");
		line.setPassesNamed(true, false);
		assertEquals("Bloom", line.shown(0, ANY));
		assertNull(line.besideQuality());
		// Before the first rate comes, too.
		line.setFrameRate(null);
		line.setPassesNamed(true, true);
		assertEquals("Bloom", line.shown(0, ANY));
		// The passes named no more: the rate stands beside the quality.
		line.setFrameRate("58 fps");
		line.setPassesNamed(false, false);
		assertEquals("Shaders / Bloom", line.shown(0, ANY));
		assertEquals("58 fps", line.besideQuality());
	}

	private static String inExplore(SecondLine line, int room) {
		return line.shown(0, text -> text.length() <= room).toString();
	}

	// A phone of 411 dp with the chip "3 passes" leaves the line about
	// 140 dp, which is some 22 of its letters: Aurora's line is what it was
	// before Explore said anything.
	@Test
	public void aUsualPhoneWithPassesKeepsTheFrameRate() {
		SecondLine line = new SecondLine();
		line.setFrameRate("13 fps");
		line.setPassesNamed(true, true);
		line.setOwn("Explore / Aurora \u00b7 by anna",
				List.of("Explore / Aurora", "Aurora"));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 22));
		line.setOwn("Explore / Sand", List.of("Sand"));
		assertEquals("13 fps \u00b7 Explore / Sand", inExplore(line, 23));
		assertEquals("13 fps \u00b7 Sand", inExplore(line, 22));
	}

	// One pass on the same phone, "on change · 1/1" beside the quality:
	// the line has some 17 letters. An example's whole line fits; that
	// of a shader of somebody else with a longer name does not, and its
	// name is what stays.
	@Test
	public void onePassBesideAWideChipKeepsWhatFits() {
		SecondLine line = new SecondLine();
		line.setFrameRate("on change");
		line.setOwn("Explore / Blobs", List.of("Blobs"));
		assertEquals("Explore / Blobs", inExplore(line, 17));
		line.setOwn("Explore / Broken Choir 109 \u00b7 by emil",
				List.of("Explore / Broken Choir 109", "Broken Choir 109"));
		assertEquals("Broken Choir 109", inExplore(line, 17));
		line.setOwn("Explore / Ink \u00b7 by anna",
				List.of("Explore / Ink", "Ink"));
		assertEquals("Explore / Ink", inExplore(line, 17));
	}

	// Who made it goes first, then Explore; the name and the frame rate
	// stay, as the rate is what the line is for in every shader.
	@Test
	public void ofAShaderOfExploreTheNameIsWhatStays() {
		SecondLine line = new SecondLine();
		line.setFrameRate("13 fps");
		line.setOwn("Explore / Aurora \u00b7 by anna",
				List.of("Explore / Aurora", "Aurora"));
		assertEquals("13 fps", line.besideQuality());
		assertEquals("Explore / Aurora \u00b7 by anna", inExplore(line, 26));
		assertEquals("Explore / Aurora", inExplore(line, 25));
		assertEquals("Aurora", inExplore(line, 15));

		line.setPassesNamed(true, true);
		assertEquals("13 fps \u00b7 Explore / Aurora \u00b7 by anna",
				inExplore(line, 35));
		assertEquals("13 fps \u00b7 Explore / Aurora", inExplore(line, 25));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 24));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 1));
		// A chip that is short for lack of room keeps the rate out.
		line.setPassesNamed(true, false);
		assertEquals("Explore / Aurora", inExplore(line, 24));

		// What is open next has none of it.
		line.setOwn("Water");
		assertEquals("Water", inExplore(line, 1));
	}

	@Test
	public void aChipWithoutRoomForItsNameLeavesItToTheLine() {
		SecondLine line = new SecondLine();
		line.setOwn("Bloom");
		line.setRateFirst(true);
		line.setShownBare("blurred.frag");
		assertEquals(SIGN + " blurred.frag", line.shown(0, ANY));
		line.setFrameRate("58 fps");
		assertEquals("58 fps \u00b7 " + SIGN + " blurred.frag",
				line.shown(0, ANY));
		line.setShownBare(null);
		assertEquals("58 fps \u00b7 Bloom", line.shown(0, ANY));
	}

	@Test
	public void thePassShownIsCutToItsLeastThenLeavesTheRateAlone() {
		SecondLine line = new SecondLine();
		line.setRateFirst(true);
		line.setFrameRate("58 fps");
		line.setShownBare("blurred.frag");
		// "58 fps · ⧉ " is 11 characters; the least, "blu….frag", 9,
		// and the name is cut in 9 as everywhere.
		assertEquals("58 fps \u00b7 " + SIGN + " b\u2026ed.frag",
				line.shown(0, text -> text.length() <= 20));
		// Never the sign before a lone "…": the rate alone.
		assertEquals("58 fps", line.shown(0, text -> text.length() <= 19));
	}

	@Test
	public void theChipAwayPutsTheFrameRateFirstInTheLine() {
		SecondLine line = new SecondLine();
		line.setFrameRate("60 fps");
		line.setOwn("Walk");
		line.setChipAway(true);
		assertEquals("60 fps \u00b7 Walk", line.shown(0, ANY));
		assertNull(line.besideQuality());
	}
}
