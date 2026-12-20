package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

public class SecondLineTest {
	private static final SecondLine.Room ANY = line -> true;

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

	// Who made it goes first, then the frame rate, then Explore: where a
	// shader lies and what it is called are what one asks the bar for.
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
		assertEquals("Explore / Aurora", inExplore(line, 24));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 15));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 1));
		// A chip that is short for lack of room keeps the rate out.
		line.setPassesNamed(true, false);
		assertEquals("Explore / Aurora", inExplore(line, 24));

		// What is open next has none of it.
		line.setOwn("Water");
		assertEquals("Water", inExplore(line, 1));
	}
}
