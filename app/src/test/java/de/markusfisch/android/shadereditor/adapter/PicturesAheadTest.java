package de.markusfisch.android.shadereditor.adapter;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.util.LruCache;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Shot;

// A list that is not in sight yet has its first tiles' pictures read, so
// that they are there with the rows' first binding.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class PicturesAheadTest {
	@Rule
	public final Screens screens = new Screens();

	@Test
	public void theFirstTilesHaveTheirPicturesAtOnce() {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		LruCache<NavigationAdapter.Decoded, Bitmap> cache =
				NavigationAdapter.bitmaps();
		NavigationAdapter adapter = new NavigationAdapter(cache,
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setTiles(true);
		// In no window: no row is bound.
		new RecyclerView(activity).setAdapter(adapter);
		List<Item> items = new ArrayList<>();
		for (int i = 0; i < 40; ++i) {
			items.add(item(i));
		}
		adapter.setItems(items, false, null);
		until("the pictures", () -> cache.snapshot().size() == 12);
		for (int i : new int[]{0, 11}) {
			RecyclerView.ViewHolder holder = adapter.createViewHolder(
					new FrameLayout(activity), adapter.getItemViewType(i));
			adapter.bindViewHolder(holder, i);
			ImageView picture = holder.itemView.findViewById(
					R.id.navigation_picture);
			assertTrue(picture.getDrawable() instanceof BitmapDrawable);
		}
	}

	private static Item item(int i) {
		Bitmap bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xff000000 | i * 7919);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		return new Item(null, 0, false, new Row("s" + i, Row.Kind.SHADER,
				Row.Picture.png(Shot.of(out.toByteArray())), "s" + i, null, 0,
				null, Set.of(), Set.of()), true, false, Set.of(), Tap.ENTER,
				null);
	}
}
