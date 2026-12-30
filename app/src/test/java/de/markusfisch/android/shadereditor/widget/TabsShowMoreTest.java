package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.Looper;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.google.android.material.tabs.TabLayout;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.AddUniformActivity;

// Add to shader of a file has more tabs than fit: the next one is seen to
// be cut, so that it is found.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35)
public class TabsShowMoreTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theNextTabIsCutThroughItsName() {
		for (String language : new String[]{"en", "de", "ru", "uk", "zh"}) {
			for (int width : new int[]{320, 360, 412}) {
				for (float font : new float[]{1f, 1.3f, 2f}) {
					check(language, width, font);
				}
			}
		}
	}

	private void check(String language, int width, float font) {
		RuntimeEnvironment.setQualifiers(language + "-w" + width +
				"dp-h800dp-port-xhdpi");
		RuntimeEnvironment.setFontScale(font);
		var screen = screens.build(AddUniformActivity.class, new Intent()
				.putExtra(AddUniformActivity.PROJECT, "none")
				.putExtra(AddUniformActivity.COPIES, true)).setup().get();
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		TabLayout tabs = screen.findViewById(R.id.tab_layout);
		String at = language + " " + width + " x" + font;
		ViewGroup strip = (ViewGroup) tabs.getChildAt(0);
		int cut = 0;
		for (int i = 0; i < strip.getChildCount(); ++i) {
			ViewGroup tab = (ViewGroup) strip.getChildAt(i);
			if (tab.getRight() <= tabs.getWidth()) {
				continue;
			}
			for (int j = 0; j < tab.getChildCount(); ++j) {
				if (tab.getChildAt(j) instanceof TextView name) {
					Layout layout = name.getLayout();
					float start = tab.getLeft() + name.getLeft() +
							(name.getWidth() - layout.getLineWidth(0)) / 2;
					float seen = (tabs.getWidth() - start) /
							layout.getLineWidth(0);
					assertTrue(at + " " + name.getText() + " " + seen,
							seen > 0.15f && seen < 0.85f);
					++cut;
				}
			}
			break;
		}
		assertTrue(at + ": nothing is cut", cut == 1);
	}
}
