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
		assertTrue(list.getChildCount() > 1);
		assertTrue(list.getChildCount() + " made", list.getChildCount() < 60);
		assertTrue(read.get() < 60);

		View first = list.getChildAt(0);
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
}
