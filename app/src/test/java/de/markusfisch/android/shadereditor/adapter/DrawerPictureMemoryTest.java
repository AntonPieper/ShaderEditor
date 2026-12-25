package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Shot;

/**
 * What the list's pictures take of the heap (Java's on Android 6): the
 * cache, what is shown, and no more than the two rows a list keeps just
 * off it.
 */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class)
public class DrawerPictureMemoryTest {
	@Rule
	public final Screens screens = new Screens();

	// A tile's picture as wide as its place: a third of the page, 1236 px,
	// less 16 dp at its sides and 12 between, 356 x 445 of 4 bytes, though
	// it is stored at 576 x 720.
	private static final long PICTURE = 356 * 445 * 4;

	@Test
	public void rowsScrolledAwayLeaveTheirPicturesToTheCache() {
		RuntimeEnvironment.setQualifiers("w412dp-h915dp-xxhdpi");
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		LruCache<NavigationAdapter.Decoded, Bitmap> cache =
				NavigationAdapter.bitmaps();
		List<RecyclerView.ViewHolder> made = new ArrayList<>();
		NavigationAdapter adapter = new NavigationAdapter(cache,
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null)) {
			@Override
			public RecyclerView.ViewHolder onCreateViewHolder(
					android.view.ViewGroup parent, int type) {
				RecyclerView.ViewHolder holder =
						super.onCreateViewHolder(parent, type);
				made.add(holder);
				return holder;
			}
		};
		adapter.setTiles(true);
		List<Item> items = new ArrayList<>();
		for (int i = 0; i < 90; ++i) {
			items.add(item(i));
		}
		adapter.setItems(items, false, null);
		RecyclerView list = new RecyclerView(activity);
		list.setLayoutManager(new GridLayoutManager(activity, 3));
		list.setAdapter(adapter);
		activity.setContentView(list);
		shadowOf(Looper.getMainLooper()).idle();
		settle(list);
		// Two screens down and back, twice.
		for (int i = 0; i < 64; ++i) {
			list.scrollBy(0, (i / 16 % 2 == 0 ? 1 : -1) *
					list.getHeight() / 8);
			settle(list);
			List<RecyclerView.ViewHolder> shown = new ArrayList<>(made);
			shown.removeIf(holder -> !holder.itemView.isAttachedToWindow());
			long off = held(cache, made) - held(cache, shown);
			assertTrue("held off screen: " + off, off <= 2 * PICTURE);
			for (Bitmap bitmap : cache.snapshot().values()) {
				assertTrue("cached: " + bitmap.getByteCount(),
						bitmap.getByteCount() <= PICTURE);
			}
		}
	}

	private static void settle(RecyclerView list) {
		shadowOf(Looper.getMainLooper()).idle();
		while (!pictured(list)) {
			Thread.yield();
			shadowOf(Looper.getMainLooper()).idle();
		}
	}

	private static boolean pictured(RecyclerView list) {
		for (int i = 0; i < list.getChildCount(); ++i) {
			ImageView view = list.getChildAt(i)
					.findViewById(R.id.navigation_picture);
			if (!(view.getDrawable() instanceof BitmapDrawable)) {
				return false;
			}
		}
		return true;
	}

	// The bytes of every picture that the cache or a view still reaches.
	private static long held(LruCache<?, Bitmap> cache,
			List<RecyclerView.ViewHolder> holders) {
		Set<Bitmap> all = Collections.newSetFromMap(new IdentityHashMap<>());
		all.addAll(cache.snapshot().values());
		for (RecyclerView.ViewHolder holder : holders) {
			ImageView view = holder.itemView
					.findViewById(R.id.navigation_picture);
			if (view != null
					&& view.getDrawable() instanceof BitmapDrawable drawn) {
				all.add(drawn.getBitmap());
			}
		}
		long bytes = 0;
		for (Bitmap bitmap : all) {
			bytes += bitmap.getByteCount();
		}
		return bytes;
	}

	@SuppressWarnings("deprecation")
	private static Item item(int i) {
		Bitmap bitmap = Bitmap.createBitmap(576, 720, Bitmap.Config.ARGB_8888);
		new Canvas(bitmap).drawColor(0xff000000 | i * 7919);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		return new Item(null, 0, false, new Row("s" + i, Row.Kind.SHADER,
				Row.Picture.png(Shot.of(out.toByteArray())), "s" + i, null, 0, null,
				Set.of(), Set.of()), true, false, Set.of(), Tap.ENTER, null);
	}
}
