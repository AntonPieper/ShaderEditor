package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;

/** What the list is told when it is read again, or a picture comes. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w412dp-h915dp-xhdpi")
public class NavigationAdapterToldTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<String> told = new ArrayList<>();
	private NavigationAdapter adapter;
	private RecyclerView list;
	private int layouts;

	@Test
	public void aReadThatEqualsWhatIsShownTellsNothing() {
		show(items(60, "s"));
		int before = layouts;

		adapter.setItems(items(60, "s"), true, null);
		idle();

		assertEquals(List.of(), told);
		assertEquals(before, layouts);
	}

	@Test
	public void aReadThatDiffersTellsOnlyWhatDiffers() {
		show(items(60, "s"));

		List<Item> read = items(60, "s");
		read.set(3, item("s3", "renamed", null));
		read.remove(10);
		read.add(20, item("new", "new", null));
		adapter.setItems(read, true, null);

		assertEquals(Set.of("changed 3+1", "removed 10+1", "inserted 21+1"),
				Set.copyOf(told));
	}

	@Test
	public void aReadAmidTheListKeepsWhatIsSeenWhereItIs() {
		show(items(60, "s"));
		list.scrollBy(0, 2000);
		idle();
		View seen = list.getChildAt(4);
		int top = seen.getTop();

		List<Item> read = items(60, "s");
		for (int i = 0; i < 3; ++i) {
			read.add(0, item("new" + i, "new", null));
		}
		adapter.setItems(read, true, null);
		idle();

		assertTrue(seen.getParent() == list);
		assertEquals(top, seen.getTop());
	}

	@Test
	public void rowsThatComeToTheTopOfAListThatIsThereAreSeen() {
		show(items(60, "s"));

		List<Item> read = items(60, "s");
		// A whole line of them: less would stand beside the first that was
		// there, and be seen without anything done for it.
		for (int i = 0; i < 3; ++i) {
			read.add(0, item("new" + i, "new", null));
		}
		adapter.setItems(read, true, null);
		idle();

		assertEquals(0, ((GridLayoutManager) list.getLayoutManager())
				.findFirstCompletelyVisibleItemPosition());
	}

	// The one it had stays while the new one is decoded.
	@Test
	public void aTileIsNotBlankWhileItsNewPictureComes() {
		show(List.of(item("s", "s", png(1))));
		Screens.finish(decoder());
		idle();
		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.navigation_picture);
		Bitmap old = ((BitmapDrawable) picture.getDrawable()).getBitmap();
		CountDownLatch held = hold();

		adapter.setItems(List.of(item("s", "s", png(2))), true, null);
		idle();

		assertSame(old, ((BitmapDrawable) picture.getDrawable()).getBitmap());
		held.countDown();
		Screens.finish(decoder());
		idle();
		assertNotSame(old,
				((BitmapDrawable) picture.getDrawable()).getBitmap());
	}

	// Nothing of it is left once there is no picture.
	@Test
	public void aTileThatLosesItsPictureShowsNone() {
		show(List.of(item("s", "s", png(1))));
		Screens.finish(decoder());
		idle();

		adapter.setItems(List.of(item("s", "s", null)), true, null);
		idle();

		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.navigation_picture);
		assertFalse(picture.getDrawable() instanceof BitmapDrawable);
	}

	// Keeps the decoder busy until the latch is counted down.
	private static CountDownLatch hold() {
		CountDownLatch held = new CountDownLatch(1);
		decoder().execute(() -> {
			try {
				held.await();
			} catch (InterruptedException e) {
				throw new AssertionError(e);
			}
		});
		return held;
	}

	private static ExecutorService decoder() {
		return ReflectionHelpers.getStaticField(NavigationAdapter.class,
				"DECODER");
	}

	// As after a shader of a list by date was edited.
	@Test
	public void theFirstRowSeenMayMoveToTheTop() {
		show(items(200, "s"));
		list.scrollBy(0, 4000);
		idle();
		GridLayoutManager grid = (GridLayoutManager) list.getLayoutManager();
		int first = grid.findFirstCompletelyVisibleItemPosition();
		View stays = grid.findViewByPosition(first + 4);
		int top = stays.getTop();

		List<Item> read = items(200, "s");
		read.add(0, read.remove(first));
		adapter.setItems(read, true, null);
		idle();

		assertEquals(first, grid.findFirstCompletelyVisibleItemPosition());
		assertEquals(top, stays.getTop());
	}

	// What filled the list may fill it anew, as a search does.
	@Test
	public void theCallersListMayChangeAfterItWasSet() {
		List<Item> items = items(12, "s");
		show(items);

		items.clear();
		items.add(item("s7", "s7", null));
		adapter.setItems(items, true, null);
		idle();

		assertEquals(1, adapter.getItemCount());
		assertEquals(1, list.getChildCount());
	}

	// One dropped as its level was left, or that failed offline.
	@Test
	public void aReadAsksAgainForAPictureThatIsNotThere() {
		List<Runnable> asked = new ArrayList<>();
		images = images(asked, null);
		show(List.of(own("a", null)));
		int before = asked.size();
		int laid = layouts;

		adapter.setItems(List.of(own("a", null)), true, null);
		idle();

		assertEquals(before + 1, asked.size());
		assertEquals(List.of(), told);
		assertEquals(laid, layouts);
	}

	// Only the first that asked is told, as ImageFaces has it.
	@Test
	public void aPictureAskedForBeforeARowChangedStillShows() {
		List<Runnable> asked = new ArrayList<>();
		Bitmap[] read = {null};
		images = images(asked, read);
		show(List.of(own("a", null)));
		adapter.setItems(List.of(own("a", "another line")), true, null);
		idle();

		read[0] = Bitmap.createBitmap(60, 75, Bitmap.Config.ARGB_8888);
		asked.get(0).run();

		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.navigation_picture);
		assertTrue(picture.getDrawable() instanceof BitmapDrawable);
	}

	// A place of Explore shows another picture since one was asked for.
	@Test
	public void aPlaceShowsNoPictureItLeft() {
		Map<String, Runnable> asked = new HashMap<>();
		Map<String, Bitmap> read = new HashMap<>();
		images = new NavigationAdapter.Images() {
			@Override
			public Bitmap image(@NonNull Row row) {
				return read.get(row.key());
			}

			@Override
			public String size(@NonNull Row row) {
				return null;
			}

			@Override
			public String spoken(@NonNull Row row) {
				return null;
			}

			@Override
			public void want(@NonNull Row row, @NonNull Runnable ready) {
				asked.putIfAbsent(row.key(), ready);
			}

			@Override
			public void unwant(@NonNull Row row) {
			}
		};
		show(List.of(place("a")));
		adapter.setItems(List.of(place("c")), true, null);
		idle();

		// The one it left comes last.
		for (String key : new String[]{"c", "a"}) {
			read.put(key,
					Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888));
			asked.get(key).run();
		}

		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.place_picture_0);
		assertSame(read.get("c"),
				((BitmapDrawable) picture.getDrawable()).getBitmap());
	}

	// A place of Explore that shows the picture of the shader key.
	private static Item place(String key) {
		return new Item(null, -1, false, new Row("\u0000explore/Community",
				Row.Kind.FOLDER, new Row.Picture(Row.Picture.Icon.COMMUNITY,
						null, 0, false, false, false, Row.Picture.Spoken.NONE,
						null, new Row.Inside(false, true, null,
						List.of(own(key, null).row()))),
				"Community", "d", 0, null, Set.of(), Set.of()), false, false,
				Set.of(), Tap.ENTER, null);
	}

	private static NavigationAdapter.Images images(List<Runnable> asked,
			Bitmap[] read) {
		return new NavigationAdapter.Images() {
			@Override
			public Bitmap image(@NonNull Row row) {
				return read != null ? read[0] : null;
			}

			@Override
			public String size(@NonNull Row row) {
				return null;
			}

			@Override
			public String spoken(@NonNull Row row) {
				return null;
			}

			@Override
			public void want(@NonNull Row row, @NonNull Runnable ready) {
				asked.add(ready);
			}

			@Override
			public void unwant(@NonNull Row row) {
			}
		};
	}

	private static Item own(String key, String line) {
		return new Item(null, -1, false, new Row(key, Row.Kind.SHADER,
				new Row.Picture(Row.Picture.Icon.FILE, null, 0, true, true,
						false, Row.Picture.Spoken.SHADER), key, line, 0, null,
				Set.of(), Set.of()), true, false, Set.of(), Tap.ENTER, null);
	}

	// A tile's picture is as large as its place: nothing is measured anew,
	// and its name is not set again.
	@Test
	public void aPictureThatArrivesLaysNothingOut() {
		CountDownLatch held = hold();
		List<Item> items = new ArrayList<>();
		for (int i = 0; i < 12; ++i) {
			items.add(item("s" + i, "s" + i, png(i)));
		}
		show(items);
		int before = layouts;
		TextView name = list.getChildAt(0).findViewById(R.id.navigation_name);
		name.setText("untouched");
		idle();
		before = layouts;

		held.countDown();
		Screens.finish(decoder());
		shadowOf(Looper.getMainLooper()).idle();

		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.navigation_picture);
		assertTrue(picture.getDrawable() instanceof BitmapDrawable);
		assertEquals(before, layouts);
		assertEquals("untouched", name.getText().toString());
	}

	// One that was taken anew, as after a shader ran.
	@Test
	public void aReadWithAnotherPictureOfATileSetsThatAlone() {
		List<Item> items = new ArrayList<>(List.of(item("s", "s", png(1))));
		show(items);
		TextView name = list.getChildAt(0).findViewById(R.id.navigation_name);
		name.setText("untouched");

		adapter.setItems(List.of(item("s", "s", png(2))), true, null);
		idle();

		assertEquals(List.of("changed 0+1"), told);
		assertEquals("untouched", name.getText().toString());
	}

	private NavigationAdapter.Images images;

	private void show(List<Item> items) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		adapter = new NavigationAdapter(NavigationAdapter.bitmaps(),
				(NavigationAdapter.Listener) Proxy.newProxyInstance(
						getClass().getClassLoader(),
						new Class<?>[]{NavigationAdapter.Listener.class},
						(proxy, method, args) -> null));
		adapter.setHasStableIds(true);
		adapter.setImages(images);
		adapter.setTiles(true);
		adapter.setItems(items, true, null);
		list = new RecyclerView(activity);
		list.setItemAnimator(null);
		list.setLayoutManager(new GridLayoutManager(activity, 3) {
			@Override
			public void onLayoutChildren(RecyclerView.Recycler recycler,
					RecyclerView.State state) {
				++layouts;
				super.onLayoutChildren(recycler, state);
			}
		});
		list.setAdapter(adapter);
		activity.setContentView(list, new ViewGroup.LayoutParams(
				ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.MATCH_PARENT));
		idle();
		adapter.registerAdapterDataObserver(new Told());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private final class Told extends RecyclerView.AdapterDataObserver {
		@Override
		public void onChanged() {
			told.add("all");
		}

		@Override
		public void onItemRangeChanged(int start, int count, Object payload) {
			told.add("changed " + start + "+" + count);
		}

		@Override
		public void onItemRangeInserted(int start, int count) {
			told.add("inserted " + start + "+" + count);
		}

		@Override
		public void onItemRangeRemoved(int start, int count) {
			told.add("removed " + start + "+" + count);
		}

		@Override
		public void onItemRangeMoved(int from, int to, int count) {
			told.add("moved " + from + " " + to);
		}
	}

	private static List<Item> items(int count, String prefix) {
		List<Item> items = new ArrayList<>();
		for (int i = 0; i < count; ++i) {
			items.add(item(prefix + i, prefix + i, null));
		}
		return items;
	}

	// Read anew each time: equal, and not the same.
	private static Item item(@NonNull String key, @NonNull String name,
			byte[] png) {
		return new Item(null, -1, false, new Row(key, Row.Kind.SHADER,
				Row.Picture.png(png), name, null, 0, null, Set.of(),
				Set.of()), true, false, Set.of(), Tap.ENTER, null);
	}

	@NonNull
	private static byte[] png(int i) {
		Bitmap bitmap = Bitmap.createBitmap(60, 75, Bitmap.Config.ARGB_8888);
		new Canvas(bitmap).drawColor(0xff000000 | i * 7919);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		bitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
		return out.toByteArray();
	}
}
