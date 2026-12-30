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
import android.widget.HorizontalScrollView;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Level;

// The path in the folder chooser as it is laid out, at the font sizes of Android.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class PathLinesTest {
	private static final float[] FONTS = {.85f, 1, 1.15f, 1.3f, 1.5f, 1.8f, 2};

	private ViewGroup header;
	private Breadcrumbs path;
	private ViewGroup parts;

	private void header(float font, String... names) {
		Context app = RuntimeEnvironment.getApplication();
		Configuration to = new Configuration(app.getResources()
				.getConfiguration());
		to.fontScale = font;
		header = (ViewGroup) LayoutInflater.from(new ContextThemeWrapper(
				app.createConfigurationContext(to),
				R.style.Theme_ShaderEditor)).inflate(
				R.layout.navigation_path, null, false);
		path = header.findViewById(R.id.navigation_path);
		List<Crumb> crumbs = new ArrayList<>();
		for (String name : names) {
			crumbs.add(new Crumb(name, Level.TOP));
		}
		path.show(crumbs, level -> {
		});
		parts = (ViewGroup) path.getChildAt(0);
	}

	private void lay() {
		header.measure(View.MeasureSpec.makeMeasureSpec(320,
				View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(
				700, View.MeasureSpec.EXACTLY));
		header.layout(0, 0, 320, 700);
	}

	// It keeps its size, so nothing else draws it anew.
	@Test
	public void aPartWhoseTextMovedInItIsDrawnAnew() {
		header(1, "ShaderEditor", "A folder", "Aaa", "Bbb", "Ccc");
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
			header(font, "Aaa");
			TextView line = header.findViewById(R.id.navigation_subtitle);
			line.setText(R.string.nav_community_line_kept);
			lay();
			Layout text = line.getLayout();
			int last = text.getLineCount() - 1;
			assertEquals("cut at " + font, 0, text.getEllipsisCount(last));
			assertEquals("cut at " + font, line.length(),
					text.getLineEnd(last));
		}
	}

	// Over a page, at the largest font, the parent is shortened rather
	// than cut off at the edge.
	@Test
	public void theOneLineCutsNoPartAtItsEdge() {
		header(2, "ShaderEditor", "Meins.frag");
		path.setOneLine();
		path.show(List.of(new Crumb("ShaderEditor", Level.TOP),
				new Crumb("Meins.frag2", Level.TOP)), level -> {
		});
		HorizontalScrollView scroll = (HorizontalScrollView) path.getChildAt(0);
		parts = (ViewGroup) scroll.getChildAt(0);
		lay();
		TextView parent = (TextView) parts.getChildAt(0);
		assertTrue(parent.getLeft() >= scroll.getScrollX());
		assertTrue(parent.getText().toString().contains("\u2026"));
		TextView shown = (TextView) parts.getChildAt(1);
		assertEquals(0, shown.getLayout().getEllipsisCount(0));
	}

	// Android 6's own ellipsis lost the slash: the name is cut in the
	// text itself, and the slash stands behind it.
	@Test
	@Config(sdk = 23)
	public void aShortenedParentKeepsItsSlash() {
		header(1.3f, "x");
		path.setOneLine();
		path.show(List.of(new Crumb("Eine sehr lange Sammlung von "
				.repeat(30) + "Ordnernamen hier", Level.TOP),
				new Crumb("innen", Level.TOP)), level -> {
		});
		parts = (ViewGroup) ((ViewGroup) path.getChildAt(0)).getChildAt(0);
		lay();
		TextView parent = (TextView) parts.getChildAt(0);
		String text = parent.getText().toString();
		assertTrue(text, text.contains("\u2026") &&
				text.endsWith("\u00a0/\u202c"));
		assertEquals(0, parent.getLayout().getEllipsisCount(0));
		assertTrue(parent.getLayout().getLineWidth(0) <= parent.getWidth());
		// Given the room again, it is whole again.
		header.measure(View.MeasureSpec.makeMeasureSpec(5000,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(700,
						View.MeasureSpec.EXACTLY));
		assertTrue(!parent.getText().toString().contains("\u2026"));
	}

	// Beside the signs the parent would be cut: the path takes the line
	// below them, where both names are whole.
	@Test
	public void theParentIsWholeBelowTheSignsAtTheLargestFont() {
		header(2, "x");
		View sheet = LayoutInflater.from(path.getContext()).inflate(
				R.layout.shader_sheet, null, false);
		Breadcrumbs crumbs = sheet.findViewById(R.id.navigation_path);
		crumbs.show(List.of(new Crumb("Entdecken", Level.TOP),
				new Crumb("Beispiele", Level.TOP)), level -> {
		});
		PathRow row = (PathRow) crumbs.getParent().getParent();
		row.measure(View.MeasureSpec.makeMeasureSpec(360,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		row.layout(0, 0, 360, row.getMeasuredHeight());
		ViewGroup line = (ViewGroup) crumbs.getChildAt(0);
		ViewGroup both = (ViewGroup) line.getChildAt(0);
		for (int i = 0; i < 2; ++i) {
			TextView part = (TextView) both.getChildAt(i);
			assertEquals(0, part.getLayout().getEllipsisCount(0));
		}
		assertTrue("below",
				((View) crumbs.getParent()).getTop() > 0);
	}

	// A parent too long for any line costs no second one.
	@Test
	public void aParentThatFitsNowhereLeavesThePathBesideTheSigns() {
		header(1, "x");
		View sheet = LayoutInflater.from(path.getContext()).inflate(
				R.layout.shader_sheet, null, false);
		Breadcrumbs crumbs = sheet.findViewById(R.id.navigation_path);
		crumbs.show(List.of(new Crumb("a very long name of a folder "
				.repeat(3), Level.TOP), new Crumb("Aurora", Level.TOP)),
				level -> {
				});
		PathRow row = (PathRow) crumbs.getParent().getParent();
		row.measure(View.MeasureSpec.makeMeasureSpec(360,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		row.layout(0, 0, 360, row.getMeasuredHeight());
		assertEquals(0, ((View) crumbs.getParent()).getTop());
	}

	// A phone too narrow for both names at the largest font: below the signs
	// much more of the parent is left than beside them.
	@Test
	public void aParentALittleTooLongGoesBelowTheSignsAndIsShortened() {
		header(2, "x");
		View sheet = LayoutInflater.from(path.getContext()).inflate(
				R.layout.shader_sheet, null, false);
		Breadcrumbs crumbs = sheet.findViewById(R.id.navigation_path);
		crumbs.show(List.of(new Crumb("ShaderEditor", Level.TOP),
				new Crumb("Meins.frag", Level.TOP)), level -> {
		});
		PathRow row = (PathRow) crumbs.getParent().getParent();
		row.measure(View.MeasureSpec.makeMeasureSpec(300,
						View.MeasureSpec.EXACTLY),
				View.MeasureSpec.makeMeasureSpec(0,
						View.MeasureSpec.UNSPECIFIED));
		row.layout(0, 0, 300, row.getMeasuredHeight());
		ViewGroup both = (ViewGroup) ((ViewGroup) crumbs.getChildAt(0))
				.getChildAt(0);
		assertTrue(((View) crumbs.getParent()).getTop() > 0);
		assertTrue(((TextView) both.getChildAt(0)).getText().toString()
				.contains("\u2026"));
	}
}
