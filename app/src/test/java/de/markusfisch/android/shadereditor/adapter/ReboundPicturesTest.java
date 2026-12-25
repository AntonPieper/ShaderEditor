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
import java.util.List;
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

	private int waiting;

	@Test
	public void aRowBoundTwiceAndRecycledWaitsForNothing() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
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
				return null;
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
			public void want(@NonNull Row row, @NonNull Runnable ready) {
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
		adapter.setItems(List.of(new Item(null, 0, false, new Row("s",
				Row.Kind.SHADER, new Row.Picture(Row.Picture.Icon.FILE, null, 0, true, false,
				false, Row.Picture.Spoken.NONE), "s", null, 0, null,
				Set.of(), Set.of()), true, false, Set.of(), Tap.ENTER,
				null)), false, null);
		RecyclerView.ViewHolder holder = adapter.createViewHolder(
				new FrameLayout(activity), adapter.getItemViewType(0));
		adapter.bindViewHolder(holder, 0);
		adapter.bindViewHolder(holder, 0);
		assertEquals(1, waiting);
		adapter.onViewRecycled(holder);
		assertEquals(0, waiting);
	}
}
