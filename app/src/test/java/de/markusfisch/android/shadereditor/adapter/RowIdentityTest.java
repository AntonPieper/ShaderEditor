package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;

import android.app.Application;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

/** By what TalkBack finds the row it stood on when the app comes back. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35},
		qualifiers = "w360dp-h640dp")
public class RowIdentityTest {
	@Rule
	public final Screens screens = new Screens();

	private RecyclerView list;

	// A search says My shaders again under the examples.
	@Test
	public void aHeadingSaidAgainFurtherDownIsNotTheFirst() {
		NavigationAdapter adapter = shown();
		adapter.setItems(List.of(heading(), file("a", null)), false, null);
		long first = adapter.getItemId(0);

		adapter.setItems(List.of(heading(), file("a", null), heading(),
				file("b", null)), false, null);
		assertEquals(first, adapter.getItemId(0));
		assertNotEquals(first, adapter.getItemId(2));
	}

	private static Item heading() {
		return new Item("My shaders", null, false, Set.of(), Tap.NOTHING);
	}

	@Test
	public void aRowIsTheSameOneAMinuteLaterAndNoOtherIs() {
		NavigationAdapter adapter = shown();
		adapter.setItems(List.of(file("a", "1 minute ago"),
				file("b", "1 minute ago")), false, null);
		AccessibilityNodeInfoCompat a = node(0);
		AccessibilityNodeInfoCompat b = node(1);
		assertNotNull(a.getUniqueId());
		assertNotEquals(a.getUniqueId(), b.getUniqueId());

		// A new file came before them, too.
		adapter.setItems(List.of(file("c", "1 minute ago"),
				file("a", "2 minutes ago"), file("b", "2 minutes ago")),
				false, null);
		AccessibilityNodeInfoCompat later = node(1);
		assertNotEquals(a.getContentDescription(),
				later.getContentDescription());
		assertEquals(a.getUniqueId(), later.getUniqueId());
		assertEquals(b.getUniqueId(), node(2).getUniqueId());
	}

	private NavigationAdapter shown() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						RowIdentityTest.class.getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		// As the drawer's list is set up.
		adapter.setHasStableIds(true);
		list = new RecyclerView(activity);
		list.setItemAnimator(null);
		list.setLayoutManager(new LinearLayoutManager(activity));
		list.setAdapter(adapter);
		activity.setContentView(list);
		return adapter;
	}

	private AccessibilityNodeInfoCompat node(int position) {
		Shadows.shadowOf(Looper.getMainLooper()).idle();
		View row = list.findViewHolderForAdapterPosition(position).itemView;
		return AccessibilityNodeInfoCompat.wrap(
				row.createAccessibilityNodeInfo());
	}

	private static Item file(String name, String changed) {
		return new Item(null, new Row(name, Row.Kind.TEXT,
				Row.Picture.of(Row.Picture.Icon.FILE), name, changed, 0,
				null, Set.of(), Set.of()), false, Set.of(), Tap.OPEN);
	}
}
