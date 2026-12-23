package de.markusfisch.android.shadereditor.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.text.Layout;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Level;

// The drawer's header as it is laid out, at the font sizes of Android.
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application.class)
public class SearchPathTest {
	private static final float[] FONTS = {.85f, 1, 1.15f, 1.3f, 1.5f, 1.8f, 2};

	private FitColumn drawer;
	private Breadcrumbs path;
	private ViewGroup parts;

	private void drawer(float font, String... names) {
		Context app = RuntimeEnvironment.getApplication();
		Configuration to = new Configuration(app.getResources()
				.getConfiguration());
		to.fontScale = font;
		drawer = (FitColumn) LayoutInflater.from(new ContextThemeWrapper(
				app.createConfigurationContext(to),
				R.style.Theme_ShaderEditor)).inflate(
				R.layout.navigation_drawer, null, false);
		path = drawer.findViewById(R.id.navigation_path);
		List<Crumb> crumbs = new ArrayList<>();
		for (String name : names) {
			crumbs.add(new Crumb(name, Level.TOP));
		}
		path.show(crumbs, level -> {
		});
		parts = (ViewGroup) path.getChildAt(0);
	}

	private void lay() {
		drawer.measure(View.MeasureSpec.makeMeasureSpec(320,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				700, View.MeasureSpec.EXACTLY));
		drawer.layout(0, 0, 320, 700);
	}

	private void assertOnlyTheLastLine(String... names) {
		for (float font : FONTS) {
			drawer(font, names);
			drawer.setSearching(true);
			lay();
			View shown = parts.getChildAt(names.length - 1);
			int line = parts.getHeight() - path.getHeight();
			assertEquals("scrolled at " + font, line, path.getScrollY());
			for (int i = 0; i < names.length; ++i) {
				View part = parts.getChildAt(i);
				assertTrue(names[i] + " at " + font,
						part.getBottom() <= line || part.getTop() >= line);
			}
			assertTrue("the level at " + font, shown.getTop() >= line);
		}
	}

	@Test
	public void aSearchShowsTheLastLineAndNothingOfAnother() {
		assertOnlyTheLastLine("ShaderEditor", "A folder", "Aaa", "Bbb", "Ccc");
		assertOnlyTheLastLine("Aaa", "Bbb");
		assertOnlyTheLastLine("ShaderEditor", "Aaa",
				"A name that does not fit into one line of the drawer");
	}

	// It keeps its size, so nothing else draws it anew.
	@Test
	public void aPartWhoseTextMovedInItIsDrawnAnew() {
		drawer(1, "ShaderEditor", "A folder", "Aaa", "Bbb", "Ccc");
		lay();
		TextView part = (TextView) parts.getChildAt(1);
		int text = part.getCompoundPaddingTop();
		Shadows.shadowOf(part).clearWasInvalidated();
		part.requestLayout();
		((FlowLayout.Edged) part).setEdges(0, 7);
		assertTrue(text != part.getCompoundPaddingTop());
		assertTrue(Shadows.shadowOf(part).wasInvalidated());
	}

	@Test
	public void theLineUnderThePathIsWhole() {
		for (float font : FONTS) {
			drawer(font, "Aaa");
			TextView line = drawer.findViewById(R.id.navigation_subtitle);
			line.setText(R.string.nav_community_line_kept);
			lay();
			Layout text = line.getLayout();
			int last = text.getLineCount() - 1;
			assertEquals("cut at " + font, 0, text.getEllipsisCount(last));
			assertEquals("cut at " + font, line.length(),
					text.getLineEnd(last));
		}
	}
}
