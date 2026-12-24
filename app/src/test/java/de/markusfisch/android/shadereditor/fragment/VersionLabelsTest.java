package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertEquals;

import android.app.Application;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;

// Look up's line for a word that 3.00 or 3.10 brought: later versions
// have it too.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class VersionLabelsTest {
	@Test
	public void namesTheFirstVersionNotTheOnlyOne() {
		for (String[] of : new String[][]{
				{"en", "From GLSL ES %s"},
				{"de", "Ab GLSL ES %s"},
				{"ru", "Начиная с GLSL ES %s"},
				{"uk", "Починаючи з GLSL ES %s"},
				{"zh-rCN", "GLSL ES %s 起"},
				{"zh-rTW", "GLSL ES %s 起"}}) {
			RuntimeEnvironment.setQualifiers(of[0]);
			var app = RuntimeEnvironment.getApplication();
			assertEquals(String.format(of[1], "3.00"),
					app.getString(R.string.docs_es_300));
			assertEquals(String.format(of[1], "3.10"),
					app.getString(R.string.docs_es_310));
		}
	}
}
