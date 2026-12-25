package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;

import android.app.Application;
import android.graphics.Bitmap;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

// A row bound again while its picture is on its way waits for it once, so
// that nothing is waited for when the row goes.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class ReboundPicturesTest {
	@Rule
	public final Screens screens = new Screens();

	private AppCompatActivity activity;
	private int waiting;
	// What each row's picture is waited for with, and told it by.
	private final Map<String, Runnable> ready = new HashMap<>();
	private final Set<String> there = new HashSet<>();

	@Test
	public void aRowBoundTwiceAndRecycledWaitsForNothing() {
		NavigationAdapter adapter = adapter();
		adapter.setItems(List.of(item(row("s", null))), false, null);
		RecyclerView.ViewHolder holder = holder(adapter);
		adapter.bindViewHolder(holder, 0);
		adapter.bindViewHolder(holder, 0);
		assertEquals(1, waiting);
		adapter.onViewRecycled(holder);
		assertEquals(0, waiting);
	}

	@Test
	public void aRowBoundToAnotherLineLetsTheFirstGo() {
		NavigationAdapter adapter = adapter();
		adapter.setItems(List.of(item(row("s", null)), item(row("t", null))),
				false, null);
		RecyclerView.ViewHolder holder = holder(adapter);
		adapter.bindViewHolder(holder, 0);
		adapter.bindViewHolder(holder, 1);
		assertEquals(1, waiting);
		adapter.onViewRecycled(holder);
		assertEquals(0, waiting);
	}

	// The row asks again for the other when one of a folder's two comes.
	@Test
	public void theOtherPictureOfAFolderIsWaitedForOnce() {
		NavigationAdapter adapter = adapter();
		adapter.setItems(List.of(item(row("f", new Row.Inside(false, true,
				null, List.of(row("f/a", null), row("f/b", null)))))),
				false, null);
		RecyclerView.ViewHolder holder = holder(adapter);
		adapter.bindViewHolder(holder, 0);
		int asked = waiting;
		there.add("f/a");
		--waiting;
		ready.get("f/a").run();
		assertEquals(asked - 1, waiting);
		adapter.onViewRecycled(holder);
		assertEquals(0, waiting);
	}

	private NavigationAdapter adapter() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setImages(new NavigationAdapter.Images() {
			@Nullable
			@Override
			public Bitmap image(@NonNull Row row) {
				return there.contains(row.key())
						? Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
						: null;
			}

			@Nullable
			@Override
			public String size(@NonNull Row row) {
				return null;
			}

			@Nullable
			@Override
			public String spoken(@NonNull Row row) {
				return null;
			}

			@Override
			public void want(@NonNull Row row, @NonNull Runnable done) {
				ready.put(row.key(), done);
				++waiting;
			}

			// Who counts is not told twice.
			@Override
			public void again(@NonNull Row row, @NonNull Runnable ready) {
			}

			@Override
			public void unwant(@NonNull Row row) {
				--waiting;
			}
		});
		return adapter;
	}

	private static Row row(@NonNull String key, @Nullable Row.Inside inside) {
		return new Row(key, inside == null ? Row.Kind.SHADER : Row.Kind.FOLDER,
				new Row.Picture(Row.Picture.Icon.FILE, null, 0, true, false,
						false, Row.Picture.Spoken.NONE, null, inside),
				key, null, 0, null, Set.of(), Set.of());
	}

	private static Item item(@NonNull Row row) {
		return new Item(null, 0, false, row, true, false, Set.of(), Tap.ENTER,
				null);
	}

	private RecyclerView.ViewHolder holder(@NonNull NavigationAdapter adapter) {
		return adapter.createViewHolder(new FrameLayout(activity),
				adapter.getItemViewType(0));
	}
}
