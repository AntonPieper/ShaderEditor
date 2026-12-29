package de.markusfisch.android.shadereditor.project;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.widget.SaidWords;

// Why a ZIP over a limit is refused, in the reader's language.
@RunWith(RobolectricTestRunner.class)
@Config(qualifiers = "de")
public class ZipRefusalWordsTest {
	@Test
	public void tooManyAndTooLargeAreSaidInGerman() {
		assertEquals("darin sind mehr als 20000 Dateien", words(
				new LibraryArchive.TooMany(LibraryArchive.Limits.DEFAULT)));
		assertEquals("der Inhalt ist größer als 1024 MiB", words(
				new LibraryArchive.TooLarge(1L << 30)));
	}

	private static String words(LibraryArchive.Refused refused) {
		return SaidWords.of(RuntimeEnvironment.getApplication(),
				refused.said());
	}
}
