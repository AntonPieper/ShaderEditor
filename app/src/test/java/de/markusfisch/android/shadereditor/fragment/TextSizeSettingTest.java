package de.markusfisch.android.shadereditor.fragment;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.app.Application;

import androidx.preference.ListPreference;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.widget.WholeNumberRule;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class TextSizeSettingTest {
	@Rule
	public final Screens screens = new Screens();

	private final Activity activity = screens.build(Activity.class)
			.setup().get();

	@Test
	public void onlyAWholeNumberFrom8To40IsASize() {
		var rule = new WholeNumberRule(8, 40, 0, "", 0);
		for (String wrong : new String[]{"", "0", "-9", "7", "41", "1e9",
				"0,4", "12.5", "40 %"}) {
			assertNull(wrong, rule.read(activity, wrong).value());
		}
		assertEquals("8", rule.read(activity, "8").value());
		assertEquals("40", rule.read(activity, "40").value());
		assertEquals("14", rule.read(activity, "14").value());
	}

	@Test
	public void oneOfOnesOwnStandsInTheList() {
		activity.setTheme(R.style.Theme_ShaderEditor);
		var setting = new ListPreference(activity);
		setting.setPersistent(false);
		TextSizeSetting.list(activity, setting);
		setting.setValue("12");
		TextSizeSetting.list(activity, setting);
		assertArrayEquals(new CharSequence[]{"12", "16", "22", "other"},
				setting.getEntryValues());
		assertEquals("Small · 12", setting.getEntry().toString());
		setting.setValue("14");
		TextSizeSetting.list(activity, setting);
		assertArrayEquals(new CharSequence[]{"12", "16", "22", "14", "other"},
				setting.getEntryValues());
		assertEquals("14", setting.getEntry().toString());
	}
}
