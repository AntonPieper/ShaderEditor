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
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceLocation;

// A kind without words does not compile; this holds the words to it.
@RunWith(RobolectricTestRunner.class)
public class SaidWordsTest {
	@Test
	public void englishIsWhatTheKindSays() {
		for (var kind : Said.Kind.values()) {
			var said = Said.of(kind, values());
			assertEquals(said.english(), SaidWords.of(context(), said));
		}
	}

	@Test
	public void everyLanguageSaysTheValues() {
		for (var language : new String[]{"de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(language);
			for (var kind : Said.Kind.values()) {
				if (kind == Said.Kind.REASON || kind == Said.Kind.NAMED ||
						kind == Said.Kind.ALSO || kind == Said.Kind.SOUND_OF) {
					// Passed on as they are, or only punctuation.
					continue;
				}
				var said = Said.of(kind, values());
				String words = SaidWords.of(context(), said);
				assertNotEquals(language + " " + kind, said.english(), words);
				for (Object value : said.values()) {
					assertTrue(language + " " + kind + ": " + words,
							!said.english().contains("" + value) ||
									words.contains("" + value));
				}
			}
		}
	}

	@Test
	public void aDirectiveLineIsWordedInTheReadersLanguage() {
		var problem = HostDirective.parse("se pass",
				new SourceLocation(new ProjectPath("main.frag"), 1, null))
				.diagnostics().get(0);
		RuntimeEnvironment.setQualifiers("de");
		assertEquals("#pragma se pass braucht mindestens eine Eigenschaft, " +
						"zum Beispiel #pragma se pass scale=0.5",
				SaidWords.of(context(), problem));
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

	// As many as the kind with the most takes.
	private static Object[] values() {
		return new Object[]{"Q1x", "Q2x", "Q3x", "Q4x", "Q5x"};
	}

	private static Context context() {
		return RuntimeEnvironment.getApplication();
	}
}
