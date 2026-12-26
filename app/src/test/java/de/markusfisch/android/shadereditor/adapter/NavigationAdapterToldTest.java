package de.markusfisch.android.shadereditor.adapter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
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
import java.util.concurrent.ThreadPoolExecutor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Shot;

/** What the list is told when it is read again, or a picture comes. */
@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, qualifiers = "w412dp-h915dp-xhdpi")
public class NavigationAdapterToldTest {
	@Rule
	public final Screens screens = new Screens();

	private final List<String> told = new ArrayList<>();
	private final List<CountDownLatch> held = new ArrayList<>();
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
	public void aPictureThatArrivesLaysNothingOut() throws Exception {
		ThreadPoolExecutor decoders = decoders();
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
		awaitDecoders(decoders);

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

	// As after a shader ran: the one it had stands while the new one is
	// decoded.
	@Test
	public void aTileKeepsItsPictureUntilTheNewOneIsThere() throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());
		Bitmap old = shown(0);
		CountDownLatch held = hold();

		adapter.setItems(List.of(item("s", "s", png(2))), true, null);
		idle();

		assertSame(old, shown(0));
		held.countDown();
		awaitDecoders(decoders());
		assertNotSame(old, shown(0));
	}

	// As one that left the cache for others.
	@Test
	public void aTileBoundAgainKeepsThePictureTheCacheLost() throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());
		Bitmap old = shown(0);
		CountDownLatch held = hold();
		bitmaps.evictAll();

		adapter.notifyItemChanged(0, "again");
		idle();

		assertSame(old, shown(0));
		held.countDown();
		awaitDecoders(decoders());
	}

	@Test
	public void aTileWhoseNewPictureIsNoneShowsTheEmptyFrame()
			throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());

		adapter.setItems(List.of(item("s", "s", new byte[]{1, 2, 3})), true,
				null);
		idle();
		awaitDecoders(decoders());

		assertNull(shown(0));
	}

	@Test
	public void aTileThatLosesItsPictureShowsNone() throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());

		adapter.setItems(List.of(item("s", "s", null)), true, null);
		idle();

		assertNull(shown(0));
	}

	// Two folders may each have a file of one name.
	@Test
	public void aTileOfSomethingElseShowsNoOldPicture() throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());
		CountDownLatch held = hold();

		adapter.setOf("another folder");
		adapter.setItems(List.of(item("s", "s", png(2))), true, null);
		idle();

		assertNull(shown(0));
		held.countDown();
		awaitDecoders(decoders());
	}

	@Test
	public void aFolderTileKeepsThePictureThatIsReplaced() throws Exception {
		show(List.of(folder(png(1), png(2))));
		awaitDecoders(decoders());
		List<Bitmap> old = folderShows();
		CountDownLatch held = hold();

		adapter.setItems(List.of(folder(png(1), png(3))), true, null);
		idle();

		assertEquals(old, folderShows());
		held.countDown();
		awaitDecoders(decoders());
		assertSame(old.get(0), folderShows().get(0));
		assertNotSame(old.get(1), folderShows().get(1));
	}

	// One of them cannot be read: the others show, and its place is free.
	@Test
	public void aFolderTileLeavesThePlaceOfAPictureThatIsNoneFree()
			throws Exception {
		show(List.of(folder(png(1), png(2))));
		awaitDecoders(decoders());

		adapter.setItems(List.of(folder(png(1), new byte[]{1, 2, 3})), true,
				null);
		idle();
		awaitDecoders(decoders());

		assertNotNull(folderShows().get(0));
		assertNull(folderShows().get(1));
	}

	// Its files change, as after new ones: what it showed before is the
	// cache's to keep or not.
	@Test
	public void aFolderTileHoldsOnlyThePicturesItShows() throws Exception {
		show(List.of(folder(png(1), png(2))));
		awaitDecoders(decoders());

		for (int n = 0; n < 3; ++n) {
			adapter.setItems(List.of(folderOf(List.of(
					item("n" + n, "n" + n, png(n + 3)).row()))), true, null);
			idle();
			awaitDecoders(decoders());
		}

		assertEquals(1, held().size());
	}

	@Test
	public void aRecycledTileHoldsNoPicture() throws Exception {
		show(List.of(item("s", "s", png(1))));
		awaitDecoders(decoders());
		Map<?, ?> held = held();
		assertEquals(1, held.size());

		adapter.onViewRecycled(list.getChildViewHolder(list.getChildAt(0)));

		assertEquals(0, held.size());
	}

	private Map<?, ?> held() {
		return ReflectionHelpers.getField(
				list.getChildViewHolder(list.getChildAt(0)), "shown");
	}

	@Nullable
	private Bitmap shown(int at) {
		ImageView picture = list.getChildAt(at)
				.findViewById(R.id.navigation_picture);
		return picture.getDrawable() instanceof BitmapDrawable drawable
				? drawable.getBitmap()
				: null;
	}

	private List<Bitmap> folderShows() {
		ImageView picture = list.getChildAt(0)
				.findViewById(R.id.navigation_picture);
		return ReflectionHelpers.getField(picture.getDrawable(), "pictures");
	}

	private static Item folder(byte[]... pngs) {
		List<Row> files = new ArrayList<>();
		for (int i = 0; i < pngs.length; ++i) {
			files.add(item("s" + i, "s" + i, pngs[i]).row());
		}
		return folderOf(files);
	}

	private static Item folderOf(List<Row> files) {
		return new Item(null, -1, false, new Row("folder", Row.Kind.FOLDER,
				new Row.Picture(Row.Picture.Icon.FOLDER, null, 0, false,
						false, false, Row.Picture.Spoken.FOLDER, "2 shaders",
						new Row.Inside(true, true, null, files)),
				"folder", "2 shaders", 0, null, Set.of(), Set.of()), true,
				false, Set.of(), Tap.ENTER, null);
	}

	private static ThreadPoolExecutor decoders() {
		return ReflectionHelpers.getStaticField(NavigationAdapter.class,
				"DECODERS");
	}

	// Also where a test failed: the decoders are all tests'.
	@After
	public void letGo() {
		held.forEach(CountDownLatch::countDown);
	}

	// Keeps every decoder busy until the latch is counted down. Returns once
	// they are: a picture that came may have left them a job, which would
	// take one that is wanted only later.
	private CountDownLatch hold() throws InterruptedException {
		CountDownLatch latch = new CountDownLatch(1);
		held.add(latch);
		ThreadPoolExecutor decoders = decoders();
		int threads = decoders.getCorePoolSize();
		CountDownLatch busy = new CountDownLatch(threads);
		for (int i = 0; i < threads; ++i) {
			decoders.execute(() -> {
				busy.countDown();
				try {
					latch.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			});
		}
		busy.await();
		return latch;
	}

	private static void awaitDecoders(ThreadPoolExecutor decoders)
			throws InterruptedException {
		int threads = decoders.getCorePoolSize();
		CountDownLatch done = new CountDownLatch(threads);
		for (int i = 0; i < threads; ++i) {
			// Each thread is at its own: all before them is done.
			decoders.execute(() -> {
				done.countDown();
				try {
					done.await();
				} catch (InterruptedException e) {
					throw new AssertionError(e);
				}
			});
		}
		done.await();
		shadowOf(Looper.getMainLooper()).idle();
	}

	// Its file was cut short: it is as if the shader had not run.
	@Test
	public void aPictureThatIsNoneShowsTheEmptyFrame() throws Exception {
		show(List.of(new Item(null, -1, false, new Row("s", Row.Kind.SHADER,
				Row.Picture.png(() -> null), "s", null, 0, null, Set.of(),
				Set.of()), true, false, Set.of(), Tap.ENTER, null)));
		awaitDecoders(ReflectionHelpers.getStaticField(
				NavigationAdapter.class, "DECODERS"));

		View row = list.getChildAt(0);
		assertEquals(R.drawable.picture_empty_frame,
				shadowOf(row.findViewById(R.id.navigation_picture)
						.getBackground()).getCreatedFromResId());
		assertEquals("shader, s, not run yet",
				row.getContentDescription().toString());
	}

	private NavigationAdapter.Images images;
	private LruCache<NavigationAdapter.Decoded, Bitmap> bitmaps;

	private void show(List<Item> items) {
		var controller = screens.build(AppCompatActivity.class);
		controller.get().setTheme(R.style.Theme_ShaderEditor);
		AppCompatActivity activity = controller.setup().get();
		bitmaps = NavigationAdapter.bitmaps();
		adapter = new NavigationAdapter(bitmaps,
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
				Row.Picture.png(Shot.of(png)), name, null, 0, null, Set.of(),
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
