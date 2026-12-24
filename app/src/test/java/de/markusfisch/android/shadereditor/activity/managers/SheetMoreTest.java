package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import android.app.Activity;
import android.graphics.Bitmap;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;

// When the pictures below Last opened are asked for, and of whom.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {23, 35}, qualifiers = "w411dp-h891dp-xhdpi")
public class SheetMoreTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<String> asked = new ArrayList<>();
	private final List<Runnable> ready = new ArrayList<>();
	private Bitmap picture;
	private ScrollView scroll;
	private LinearLayout place;
	private SheetMore more;

	@Before
	public void start() {
		var screen = screens.build(Activity.class);
		screen.get().setTheme(R.style.Theme_ShaderEditor);
		screen.setup().visible();
		scroll = new ScrollView(screen.get());
		LinearLayout page = new LinearLayout(screen.get());
		page.setOrientation(LinearLayout.VERTICAL);
		ImageView above = new ImageView(screen.get());
		page.addView(above, 100, 5000);
		place = new LinearLayout(screen.get());
		place.setOrientation(LinearLayout.VERTICAL);
		page.addView(place, -1, -2);
		scroll.addView(page);
		more = new SheetMore(place, () -> {
		});
		screen.get().setContentView(scroll);
		idle();
		more.show(List.of(new SheetMore.Section("Explore", true,
				List.of(tile("a"), tile("b"), tile("c")), () -> {
		})));
		idle();
	}

	@Test
	public void theSiteIsAskedOnceAndOnlyForWhatWasScrolledTo() {
		assertEquals(List.of("a stored", "b stored", "c stored"), asked);
		asked.clear();
		scrollTo(100);
		assertEquals(List.of(), asked);
		scrollTo(100000);
		scrollTo(4000);
		scrollTo(100000);
		assertEquals(List.of("a", "b", "c"), asked);
	}

	@Test
	public void aPictureThatComesLateShowsAndOneOfTilesThatWentDoesNot() {
		ImageView first = place.findViewById(R.id.seen_picture);
		assertNull(first.getDrawable());
		picture = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
		ready.get(0).run();
		assertNotNull(first.getDrawable());
		asked.clear();
		more.clear();
		assertEquals(List.of("no b", "no c"), asked);
		assertEquals(0, place.getChildCount());
		ready.get(1).run();
	}

	// A split screen that is lower than wide: half of 360 dp is one column.
	@Test
	@Config(qualifiers = "w360dp-h320dp-land-xhdpi")
	public void whereTwoColumnsDoNotFitThereIsOne() {
		assertEquals(4, place.getChildCount());
		assertEquals(1, ((LinearLayout) place.getChildAt(1))
				.getChildCount());
	}

	// The window tells of a scroll as it draws, which nothing does here.
	private void scrollTo(int y) {
		scroll.scrollTo(0, y);
		ReflectionHelpers.callInstanceMethod(scroll.getViewTreeObserver(),
				"dispatchOnScrollChanged");
	}

	private static void idle() {
		ShadowLooper.idleMainLooper();
	}

	private SheetMore.Tile tile(String name) {
		return new SheetMore.Tile() {
			@Override
			public String name() {
				return name;
			}

			@Override
			public String by() {
				return "by mira";
			}

			@Override
			public Bitmap picture() {
				return picture;
			}

			@Override
			public void want(Runnable then, boolean stored) {
				asked.add(name + (stored ? " stored" : ""));
				ready.add(then);
			}

			@Override
			public void unwant() {
				asked.add("no " + name);
			}

			@Override
			public void open() {
			}
		};
	}
}
