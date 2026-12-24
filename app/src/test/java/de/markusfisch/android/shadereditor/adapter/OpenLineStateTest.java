package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.os.Build;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

/** How TalkBack hears a line that opens and closes. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35},
		qualifiers = "w360dp-h640dp")
public class OpenLineStateTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void aLineThatOpensSaysItsStateOnceAndTellsWhenItChanges() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						OpenLineStateTest.class.getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		// As the drawer's list is set up.
		adapter.setHasStableIds(true);
		RecyclerView list = new RecyclerView(activity);
		list.setItemAnimator(null);
		list.setLayoutManager(new LinearLayoutManager(activity));
		list.setAdapter(adapter);
		activity.setContentView(list);
		Shadows.shadowOf(activity.getSystemService(AccessibilityManager.class))
				.setEnabled(true);

		adapter.setItems(List.of(line(Row.Picture.Icon.CLOSED)), false, null);
		idle();
		View line = list.getChildAt(0);
		assertState(activity, line, R.string.a11y_collapsed);

		int before = Shadows.shadowOf(activity.getSystemService(
						AccessibilityManager.class))
				.getSentAccessibilityEvents().size();
		// The tap: the line is another, and rows stand under it.
		adapter.setItems(List.of(line(Row.Picture.Icon.OPENED), file()),
				false, null);
		idle();
		assertSame(line, list.getChildAt(0));
		assertState(activity, line, R.string.a11y_expanded);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			assertTrue(Shadows.shadowOf(activity.getSystemService(
							AccessibilityManager.class))
					.getSentAccessibilityEvents().stream().skip(before)
					.anyMatch(event -> event.getEventType() ==
							AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
							(event.getContentChangeTypes() & AccessibilityEvent
									.CONTENT_CHANGE_TYPE_STATE_DESCRIPTION)
									!= 0));
		}

		// The view used for a file has no state left.
		adapter.setItems(List.of(file()), false, null);
		idle();
		for (int i = 0; i < list.getChildCount(); ++i) {
			assertNull(ViewCompat.getStateDescription(list.getChildAt(i)));
		}
		RecyclerView.ViewHolder holder = list.getChildViewHolder(
				list.getChildAt(0));
		adapter.setItems(List.of(line(Row.Picture.Icon.OPENED)), false, null);
		idle();
		adapter.onBindViewHolder(holder, 0);
		idle();
		adapter.setItems(List.of(file()), false, null);
		adapter.onBindViewHolder(holder, 0);
		idle();
		assertNull(ViewCompat.getStateDescription(holder.itemView));
	}

	// From Android 11 the state is the view's own; before, a part of what
	// the line says, as older screen readers read no state.
	private static void assertState(AppCompatActivity activity, View line,
			int state) {
		String said = activity.getString(state);
		boolean own = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R;
		assertEquals(own ? said : null, own
				? String.valueOf(ViewCompat.getStateDescription(line))
				: ViewCompat.getStateDescription(line));
		String description = String.valueOf(line.getContentDescription());
		if (own) {
			assertFalse(description, description.contains(said));
		} else {
			assertTrue(description, description.endsWith(said));
		}
	}

	// Changes of a view are told a moment later.
	private static void idle() {
		Shadows.shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofSeconds(1));
	}

	private static Item line(Row.Picture.Icon icon) {
		return item(new Row("\0lib/noise", Row.Kind.MORE,
				Row.Picture.of(icon), "Also in 2 other shaders", null, 0, null,
				Set.of(), Set.of()), Tap.MORE);
	}

	private static Item file() {
		return item(new Row("a/noise.glsl", Row.Kind.TEXT,
				Row.Picture.of(Row.Picture.Icon.FILE), "noise.glsl", null, 0,
				null, Set.of(), Set.of()), Tap.OPEN);
	}

	private static Item item(Row row, Tap tap) {
		return new Item(null, row, false, Set.of(), tap);
	}
}
