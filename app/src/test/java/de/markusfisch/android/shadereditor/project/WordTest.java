package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WordTest {
	@Test
	public void aWordIsFoundOnlyByItself() {
		assertEquals(0, Word.find("time", "time", 0));
		assertEquals(11, Word.find("times_time*time;", "time", 0));
		assertEquals(-1, Word.find("time2 ftime _time time_", "time", 0));
		assertEquals(5, Word.find("time+time", "time", 1));
		assertEquals(-1, Word.find("time", "time", 1));
		assertEquals(-1, Word.find("", "time", 0));
	}

	@Test
	public void aWordEndsBehindItsLastLetter() {
		assertEquals(6, Word.end("a vec4;", 2));
		assertEquals(1, Word.end("a vec4;", 1));
		assertEquals(0, Word.end("", 0));
		assertEquals(2, Word.skipSpace(" \tx", 0));
	}
}
