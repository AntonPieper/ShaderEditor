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

	private static String inExplore(SecondLine line, int room) {
		return line.shown(0, text -> text.length() <= room).toString();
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

		line.setChipAway(true);
		assertEquals("13 fps \u00b7 Explore / Aurora \u00b7 by anna",
				inExplore(line, 35));
		assertEquals("13 fps \u00b7 Explore / Aurora", inExplore(line, 25));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 24));
		assertEquals("13 fps \u00b7 Aurora", inExplore(line, 13));
		// What is open next has none of it.
		line.setOwn("Water");
		assertEquals("13 fps \u00b7 Water", inExplore(line, 1));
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
