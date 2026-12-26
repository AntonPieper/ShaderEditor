package de.markusfisch.android.shadereditor.activity.managers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StatesSheetTest {
	@Rule
	public final Screens screens = new Screens();
	private final AtomicInteger read = new AtomicInteger();
	private final List<String> opened = new ArrayList<>();

	// With the largest text on a small phone, too.
	@Test
	public void ofTwoHundredOnlyThoseInSightAreMadeAndATapOpensOne() {
		RuntimeEnvironment.setQualifiers("w360dp-h640dp-port");
		RuntimeEnvironment.setFontScale(2f);
		var screen = screens.build(MainActivity.class).setup();
		List<StatesSheet.Tile> tiles = new ArrayList<>();
		for (int i = 200; i > 0; --i) {
			String name = "Tinderbox " + i;
			tiles.add(new StatesSheet.Tile(name, i % 2 == 0 ? "Yesterday"
					: null, () -> {
				read.incrementAndGet();
				return null;
			}, () -> opened.add(name)));
		}
		var sheet = StatesSheet.show(screen.get(), tiles);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		RecyclerView list = sheet.findViewById(R.id.states);
		assertTrue(list.getChildCount() > 2);
		assertTrue(list.getChildCount() + " made", list.getChildCount() < 60);
		assertTrue(read.get() < 60);

		// The title and the buttons come first.
		View first = list.getChildAt(1);
		TextView name = first.findViewById(R.id.state_name);
		assertEquals("Tinderbox 200", name.getText().toString());
		for (int line = 0; line < name.getLineCount(); ++line) {
			assertEquals(0, name.getLayout().getEllipsisCount(line));
		}
		assertTrue(first.isClickable() && first.isFocusable());
		first.performClick();
		assertEquals(List.of("Tinderbox 200"), opened);
		assertFalse(sheet.isShowing());
	}

	// Title and buttons can fill a small phone: they scroll away.
	@Test
	@Config(qualifiers = "de-w320dp-h500dp-port-xhdpi", fontScale = 2f)
	public void withTheLargestTextTheTilesCanBeScrolledIntoSight() {
		var screen = screens.build(MainActivity.class).setup();
		var tiles = List.of(new StatesSheet.Tile("Paint", "Läuft",
				() -> null, () -> {
		}));
		var sheet = StatesSheet.show(screen.get(),
				"Gespeicherte Stände", List.of(
						act("Neu"), act("Duplizieren"), act("Teilen")),
				tiles);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		RecyclerView list = sheet.findViewById(R.id.states);
		list.scrollBy(0, 100_000);
		ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS);
		View tile = (View) list.findViewById(R.id.state_when).getParent();
		int[] at = new int[2];
		list.getLocationInWindow(at);
		int window = sheet.getWindow().getDecorView().getHeight();
		assertTrue(tile.getTop() + ".." + tile.getBottom() + " in " +
				list.getHeight(), tile.getHeight() > 0 &&
				tile.getTop() >= 0 && tile.getBottom() <= list.getHeight() &&
				at[1] + list.getHeight() <= window);
	}

	private static Act act(String title) {
		return new Act(title, R.drawable.ic_add, () -> {
		});
	}
}
