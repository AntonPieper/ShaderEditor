package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Shot;

/** Which pictures of a long list are read, and in what order. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w412dp-h915dp-xhdpi")
public class RowPicturesTest {
	private static final int ROWS = 5000;

	@Rule
	public final Screens screens = new Screens();

	// The rows whose pictures were read, in that order.
	private final List<Integer> read =
			Collections.synchronizedList(new ArrayList<>());
	private final byte[] png = png();
	private ThreadPoolExecutor decoders;
	private int threads;
	private RecyclerView list;

	// One decoder, so that there is one order.
	@Before
	public void oneDecoder() {
		decoders = ReflectionHelpers.getStaticField(NavigationAdapter.class,
				"DECODERS");
		threads = decoders.getCorePoolSize();
		decoders.setCorePoolSize(1);
		decoders.setMaximumPoolSize(1);
	}

	@After
	public void allDecoders() {
		decoders.setMaximumPoolSize(threads);
		decoders.setCorePoolSize(threads);
	}

	@Test
	public void aLongListReadsThePicturesOfTheRowsItMade() throws Exception {
		show(ROWS);
		settle();
		assertEquals(rows(false), new HashSet<>(read));
		assertEquals(read.size(), new HashSet<>(read).size());
		assertTrue("" + read.size(), read.size() <= 24);
	}

	@Test
	public void afterAThrowTheRowsInViewComeFirstAndThoseGoneNotAtAll()
			throws Exception {
		CountDownLatch held = hold();
		show(ROWS);
		for (int i = 0; i < 200; ++i) {
			list.scrollBy(0, list.getHeight() / 3);
			idle();
		}
		Set<Integer> seen = rows(true);
		held.countDown();
		settle();

		assertTrue(read.toString(), read.size() >= seen.size());
		assertEquals(seen, new HashSet<>(read.subList(0, seen.size())));
		// The one that came last leaves last.
		assertEquals(Collections.max(seen), read.get(0));
		// Beyond them only what the list made ahead.
		assertTrue(read.toString(), rows(false).containsAll(read));
		assertPictured();
	}

	// The list keeps the rows just off it, and does not bind them again.
	@Test
	public void aRowThatLeftAndComesBackGetsItsPicture() throws Exception {
		CountDownLatch held = hold();
		show(30);
		int line = list.getChildAt(0).getHeight();
		list.scrollBy(0, line + 20);
		idle();
		list.scrollBy(0, -line - 20);
		idle();
		held.countDown();
		settle();
		assertPictured();
	}

	@Test
	public void whatIsNoPictureHoldsNothingUp() throws Exception {
		show(30, 1);
		settle();
		for (int i = 0; i < list.getChildCount(); ++i) {
			assertEquals(i != 1, pictured(list.getChildAt(i)));
		}
	}

	private void assertPictured() {
		for (int i = 0; i < list.getChildCount(); ++i) {
			assertTrue("row " + i, pictured(list.getChildAt(i)));
		}
	}

	private static boolean pictured(View row) {
		return row.<ImageView>findViewById(R.id.navigation_picture)
				.getDrawable() instanceof BitmapDrawable drawn &&
				drawn.getBitmap() != null;
	}

	// The rows on screen, or all that are bound.
	private Set<Integer> rows(boolean inView) {
		Set<Integer> rows = new HashSet<>();
		if (inView) {
			for (int i = 0; i < list.getChildCount(); ++i) {
				rows.add(list.getChildAdapterPosition(list.getChildAt(i)));
			}
			return rows;
		}
		Set<RecyclerView.ViewHolder> bound = ReflectionHelpers.getField(
				list.getAdapter(), "bound");
		for (RecyclerView.ViewHolder row : bound) {
			rows.add(row.getLayoutPosition());
		}
		return rows;
	}

	private CountDownLatch hold() {
		CountDownLatch held = new CountDownLatch(1);
		decoders.execute(() -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		return held;
	}

	// What was asked for is there, and what that asked for.
	private void settle() throws Exception {
		int before;
		do {
			before = read.size();
			decoders.submit(() -> {
			}).get();
			idle();
		} while (read.size() != before);
	}

	private void show(int rows, int... broken) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		NavigationAdapter adapter = new NavigationAdapter(
				NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setHasStableIds(true);
		adapter.setTiles(true);
		List<Item> items = new ArrayList<>();
		for (int i = 0; i < rows; ++i) {
			int row = i;
			boolean gone = broken.length > 0 && broken[0] == i;
			Shot shot = () -> {
				read.add(row);
				return gone ? null : png;
			};
			items.add(new Item(null, -1, false, new Row("s" + i,
					Row.Kind.SHADER, Row.Picture.png(shot), "s" + i, null, 0,
					null, Set.of(), Set.of()), true, false, Set.of(),
					Tap.ENTER, null));
		}
		adapter.setItems(items, true, null);
		list = new RecyclerView(activity);
		list.setItemAnimator(null);
		list.setLayoutManager(new GridLayoutManager(activity, 3));
		list.setAdapter(adapter);
		activity.setContentView(list);
		idle();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static byte[] png() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		Bitmap.createBitmap(60, 75, Bitmap.Config.ARGB_8888)
				.compress(Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}
}
