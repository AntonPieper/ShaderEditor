package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ConflictWordsTest {
	// The app changes files itself too, as with Pull: what says a file was
	// changed does not say it was not the app.
	@Test
	public void noLanguageSaysWhoChangedAFile() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh-rCN",
				"zh-rTW"}) {
			RuntimeEnvironment.setQualifiers(language);
			Context context = RuntimeEnvironment.getApplication();
			for (int words : new int[]{R.string.conflict_changed,
					R.string.conflict_deleted, R.string.conflict_gone,
					R.string.conflict_others, R.string.file_read_again,
					R.string.nav_delete_changed}) {
				String said = context.getString(words, "a.frag");
				assertFalse(said, said.contains("ShaderEditor"));
			}
		}
	}

	// One's own unsaved file is changed too: what asks to act says that
	// it is the stored one.
	@Test
	public void whatAsksToActSaysTheStoredFileChanged() {
		Context context = RuntimeEnvironment.getApplication();
		for (int words : new int[]{R.string.conflict_changed,
				R.string.conflict_others}) {
			String said = context.getString(words, "a.frag");
			assertTrue(said, said.contains("stored"));
		}
		assertEquals("changed",
				context.getString(R.string.nav_changed_outside));
	}
}
