package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.Said;

// A kind without words does not compile; this holds the words to it.
@RunWith(RobolectricTestRunner.class)
public class SaidWordsTest {
	@Test
	public void englishIsWhatTheKindSays() {
		for (var kind : Said.Kind.values()) {
			var said = Said.of(kind, "Q1x", "Q2x");
			assertEquals(said.english(), SaidWords.of(context(), said));
		}
	}

	@Test
	public void everyLanguageSaysTheValues() {
		for (var language : new String[]{"de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(language);
			for (var kind : Said.Kind.values()) {
				if (kind == Said.Kind.REASON) {
					// Passed on as it was given.
					continue;
				}
				var said = Said.of(kind, "Q1x", "Q2x");
				String words = SaidWords.of(context(), said);
				assertNotEquals(language + " " + kind, said.english(), words);
				for (String value : said.values()) {
					assertTrue(language + " " + kind + ": " + words,
							!said.english().contains(value) ||
									words.contains(value));
				}
			}
		}
	}

	// A lost folder's notice has a title and this reason under it.
	@Test
	public void aLostFolderDoesNotSayItsTitleAgain() {
		for (var language : new String[]{"de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(language);
			assertTrue(language, !SaidWords.of(context(),
					Said.of(Said.Kind.LOST_FOLDER)).startsWith(
					context().getString(R.string.nav_lost_folder)));
			assertTrue(language, !SaidWords.of(context(),
					Said.of(Said.Kind.LOST_FILE)).startsWith(
					context().getString(R.string.nav_lost_file)));
		}
	}

	private static Context context() {
		return RuntimeEnvironment.getApplication();
	}
}
