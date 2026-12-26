package de.markusfisch.android.shadereditor.adapter;

import static de.markusfisch.android.shadereditor.Screens.until;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.util.LruCache;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Shot;

// A list that was not in sight yet has its first tiles' pictures read, so
// that they are there with the rows' first binding.
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = {23, 35})
public class PicturesAheadTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<Integer> reads =
			Collections.synchronizedList(new ArrayList<>());
	// A permit lets one read through; one that began is told.
	private final Semaphore gate = new Semaphore(Integer.MAX_VALUE);
	private final Semaphore begun = new Semaphore(0);
	private AppCompatActivity activity;
	private LruCache<NavigationAdapter.Decoded, Bitmap> cache;
	private NavigationAdapter adapter;
	private final List<Item> items = new ArrayList<>();

	@Test
	public void theFirstTilesHaveTheirPicturesAtOnce() {
		make(NavigationAdapter.bitmaps());
		adapter.setItems(items, false, null);
		until("the pictures", () -> cache.snapshot().size() == 12);
		for (int i : new int[]{0, 11}) {
			ImageView picture = bind(i).itemView.findViewById(
					R.id.navigation_picture);
			assertTrue(picture.getDrawable() instanceof BitmapDrawable);
		}
	}

	@Test
	public void readingAheadPushesNothingOut() {
		// Room for two pictures, both taken by rows further down.
		make(new LruCache<>(2 * 8 * 8 * 4) {
			@Override
			protected int sizeOf(NavigationAdapter.Decoded key,
					Bitmap bitmap) {
				return bitmap.getByteCount();
			}
		});
		for (int i = 30; i < 32; ++i) {
			cache.put(new NavigationAdapter.Decoded(
					items.get(i).row().picture().shot(), true),
					Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888));
		}
		var held = cache.snapshot();
		adapter.setItems(items, false, null);
		until("a read", () -> !reads.isEmpty());
		drain();
		assertEquals(held, cache.snapshot());
	}

	@Test
	public void aListThatCameIntoSightReadsNothingAhead() {
		make(NavigationAdapter.bitmaps());
		adapter.cameIntoSight();
		adapter.setItems(items, false, null);
		drain();
		assertEquals(List.of(), reads);
	}

	@Test
	public void aRowIsDecodedBeforeWhatIsReadAhead() throws Exception {
		make(NavigationAdapter.bitmaps());
		int decoders = ((ThreadPoolExecutor) decoders()).getCorePoolSize();
		gate.drainPermits();
		try {
			adapter.setItems(items, false, null);
			awaitReads(decoders);
			bind(30);
			// One decoder goes on, so what begins next is what it took: in
			// which order several of them begin says nothing.
			gate.release();
			awaitReads(1);
			assertEquals(reads.toString(), 30, (int) reads.get(decoders));
		} finally {
			gate.release(items.size());
			drain();
		}
	}

	private void awaitReads(int count) throws InterruptedException {
		assertTrue(reads.toString(), begun.tryAcquire(count, 2,
				TimeUnit.MINUTES));
	}

	private static ExecutorService decoders() {
		return ReflectionHelpers.getStaticField(
				NavigationAdapter.class, "DECODERS");
	}

	private static void drain() {
		Screens.finish(decoders());
		Shadows.shadowOf(Looper.getMainLooper()).idle();
	}

	private void make(LruCache<NavigationAdapter.Decoded, Bitmap> bitmaps) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		activity = controller.setup().get();
		cache = bitmaps;
		adapter = new NavigationAdapter(cache,
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setTiles(true);
		// In no window: no row is bound.
		RecyclerView list = new RecyclerView(activity);
		list.setLayoutManager(new GridLayoutManager(activity, 3));
		list.setAdapter(adapter);
		for (int i = 0; i < 40; ++i) {
			items.add(item(i));
		}
	}

	private RecyclerView.ViewHolder bind(int i) {
		RecyclerView.ViewHolder holder = adapter.createViewHolder(
				new FrameLayout(activity), adapter.getItemViewType(i));
		adapter.bindViewHolder(holder, i);
		return holder;
	}

	private Item item(int i) {
		Bitmap bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
		bitmap.eraseColor(0xff000000 | i * 7919);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		byte[] png = out.toByteArray();
		Shot shot = () -> {
			reads.add(i);
			begun.release();
			try {
				gate.acquire();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
			return png;
		};
		return new Item(null, 0, false, new Row("s" + i, Row.Kind.SHADER,
				Row.Picture.png(shot), "s" + i, null, 0, null, Set.of(),
				Set.of()), true, false, Set.of(), Tap.ENTER, null);
	}
}
