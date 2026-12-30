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
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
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
						kind == Said.Kind.ALSO || kind == Said.Kind.SOUND_OF ||
						kind == Said.Kind.LIST_COMMA ||
						kind == Said.Kind.OUTPUT_FAULT) {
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

	// Android's words name a file by its place in the app's storage.
	@Test
	public void aFailedFileIsSaidWithoutItsPlace() {
		String path = "/data/data/x.debug/files/user-files/Broken.frag";
		var denied = path + ": open failed: EACCES (Permission denied)";
		for (var said : new Said[]{Said.told(denied),
				Said.of(Said.Kind.IO_ERROR_SAYS, denied),
				Said.of(Said.Kind.NOT_READ_SAYS, "Broken.frag",
						Said.reason(denied)),
				Said.of(Said.Kind.FILE_NOT_WRITTEN_SAYS,
						path + ": open failed: ENOSPC (x)"),
				Said.reason("write failed: EIO (I/O error)")}) {
			for (var language : new String[]{"en", "de"}) {
				RuntimeEnvironment.setQualifiers(language);
				String words = SaidWords.of(context(), said);
				assertTrue(words, !words.contains("/data") &&
						!words.contains("failed: E"));
			}
		}
		assertEquals(Said.of(Said.Kind.NO_ACCESS), Said.told(denied));
		assertEquals("a/data/b", Said.reason("a/data/b").english());
	}

	@Test
	public void aDirectiveLineIsWordedInTheReadersLanguage() {
		var problem = HostDirective.parse("se pass",
				new SourceLocation(null, 1, null))
				.diagnostics().get(0);
		RuntimeEnvironment.setQualifiers("de");
		assertEquals("#pragma se pass braucht mindestens eine Eigenschaft, " +
						"zum Beispiel #pragma se pass scale=0.5",
				SaidWords.of(context(), problem));
	}

	// Made from its English, which the build of a shader reports.
	@Test
	public void aShaderTooLargeToRunIsSaidInGerman() {
		RuntimeEnvironment.setQualifiers("de");
		assertEquals("zu gro\u00df, um auf diesem Ger\u00e4t zu laufen",
				SaidWords.of(context(), ProjectDiagnostic.error(
						Preparation.NO_MEMORY)));
	}

	// The line is the declaration the old renderer went by, not where the
	// binding began.
	@Test
	public void theLineATextureWasBoundByIsNotWhereItBegan() {
		RuntimeEnvironment.setQualifiers("de");
		String words = SaidWords.of(context(), Said.of(
				Said.Kind.OLD_OTHER_TYPE, "noise", "sampler2D", 3,
				"samplerCube"));
		assertTrue(words, words.startsWith("Der alte Renderer band noise " +
				"nach Zeile 3 als sampler2D"));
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
		return new Object[]{"Q1x", "Q2x", "Q3x", "Q4x", "Q5x", "Q6x"};
	}

	private static Context context() {
		return RuntimeEnvironment.getApplication();
	}
}
