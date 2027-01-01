package de.markusfisch.android.shadereditor.adapter;

import static androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK;

import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.graphics.ColorUtils;
import androidx.core.content.ContextCompat;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.core.widget.TextViewCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListUpdateCallback;
import androidx.recyclerview.widget.OrientationHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.graphics.PictureSize;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.CodeSearch;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.PathName;
import de.markusfisch.android.shadereditor.navigation.PathText;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.navigation.Tiles;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.project.Naming;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.view.Mouse;
import de.markusfisch.android.shadereditor.widget.FileNameView;
import de.markusfisch.android.shadereditor.widget.FixedPicture;
import de.markusfisch.android.shadereditor.widget.HeldPictures;
import de.markusfisch.android.shadereditor.widget.KeptFocusLayout;
import de.markusfisch.android.shadereditor.widget.TilePlace;

public class NavigationAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
	public interface Listener {
		void onTap(@NonNull Item item);

		void onNewShader();

		void onShowExamples();

		void onNotice(@NonNull Notice.Action action);

		/** The order was tapped, at view, a heading's end. */
		default void onOrder(@NonNull View view) {
		}

		/** A tap on Explore or one of its subjects: go into level. */
		default void onEnter(@NonNull Level level) {
		}

		/** What stands at the end of a heading to go on was tapped. */
		default void onLink() {
		}
	}

	/** Which rows are chosen, while some are. */
	public interface Choice {
		/** Whether a tap chooses, and opens nothing. */
		boolean isOn();

		/** Whether row is something one can choose. */
		boolean can(@NonNull Row row);

		boolean has(@NonNull Row row);

		/** Choose row, or no longer; the first turns it on. */
		void toggle(@NonNull Row row);
	}

	/**
	 * The images rows stand for, read small while the rows are shown.
	 */
	public interface Images {
		/** The image of row read small, or null while it is not. */
		@Nullable
		Bitmap image(@NonNull Row row);

		/** The format and size of the image of row, as its line, or null. */
		@Nullable
		String size(@NonNull Row row);

		/** What the row is, with the size of its image, or null. */
		@Nullable
		String spoken(@NonNull Row row);

		/** Read the image of row small; ready is called when it is. */
		void want(@NonNull Row row, @NonNull Runnable ready);

		/**
		 * Read it once more for a row that waits already, where the first
		 * read may have been dropped; not where reads are counted.
		 */
		default void again(@NonNull Row row, @NonNull Runnable ready) {
			want(row, ready);
		}

		/** The row is not shown anymore. */
		void unwant(@NonNull Row row);
	}

	private static final int HEADING = 0;
	private static final int ROW = 1;
	private static final int EMPTY = 2;
	private static final int NOTICE = 3;
	private static final int INTRO = 4;
	private static final int TILE = 5;
	private static final int PLACE = 6;
	private static final int WORDS_LINE = 7;

	// As many lines of tiles as a phone held upright shows of the list.
	private static final int AHEAD_LINES = 4;

	// The line that says there is nothing.
	private static final Object NOTHING = new Object();
	// What of a line that stays is new: its pictures alone, more than
	// that, or a notice that what was awaited has ended.
	private static final Object PICTURES = new Object();
	private static final Object WORDS = new Object();
	private static final Object ENDED = new Object();

	// Where pictures are read and decoded: on up to three threads, as a
	// screen of them comes at once, and half the cores are left to draw.
	private static final Executor DECODERS = Executors.newFixedThreadPool(
			Math.max(1, Math.min(3,
					Runtime.getRuntime().availableProcessors() / 2)),
			job -> {
				Thread thread = new Thread(job, "row pictures");
				thread.setDaemon(true);
				return thread;
			});

	private final Listener listener;
	@Nullable
	private Images images;
	@Nullable
	private Choice choice;
	private final LruCache<Decoded, Bitmap> bitmaps;
	// Those that were read and are no picture, as one cut short.
	private final Set<Shot> lost = new HashSet<>();
	private final Handler handler = new Handler(Looper.getMainLooper());
	// The pictures each row waits for; two rows may wait for the same. Only
	// the main thread changes it, and holds it for that, as decoders do to
	// look for the next.
	private final Map<RowHolder, List<Decoded>> wanted = new LinkedHashMap<>();
	// The pictures of the first tiles, read while no row waits, and those of
	// them a decoder has. Held as wanted is.
	private final Deque<Decoded> ahead = new ArrayDeque<>();
	private final Set<Decoded> early = new HashSet<>();
	private boolean cameIntoSight;
	// Those a decoder has, until they are there.
	private final Set<Decoded> taken = new HashSet<>();
	private boolean tiles;
	// The rows bound, which may show pictures read for them.
	private final Set<Pictured> bound = new HashSet<>();
	// What the order chosen is called, or null where none is chosen.
	@Nullable
	private String order;
	private List<Item> items = List.of();
	private Bundle linePlaces = new Bundle();
	private String lineOf = "";
	private long[] ids = {};
	private boolean empty;
	private Notice notice;
	private int noticeAt;
	@Nullable
	private String query;
	// What the rows are of, and whether those set next are told anew, as
	// they are of something else or drawn in another way.
	@Nullable
	private Object of;
	private boolean anew = true;
	// Whether a place is put back once the rows set next are there.
	private boolean placeComes;
	@Nullable
	private RecyclerView list;

	public NavigationAdapter(@NonNull LruCache<Decoded, Bitmap> bitmaps,
			@NonNull Listener listener) {
		this.bitmaps = bitmaps;
		this.listener = listener;
	}

	// A line that changes while it stands, mostly as its pictures are read.
	private interface Pictured {
		// Asks for those that are not there.
		default void askAgain() {
		}

		// Shows whether it is chosen, or cannot be while others are.
		void bindChoice();
	}

	/** A picture and how it is decoded: as kept for a tile, else small. */
	public record Decoded(@NonNull Shot shot, boolean tile) {
	}

	/**
	 * Decoded pictures, for the lists that share it. Bounded, as on API
	 * 23 bitmaps take the Java heap and a library can have hundreds, but
	 * with room for the tiles of a screen, some 13 to 20 of 350 to 650 KB
	 * as they are decoded to their width: else they
	 * would be decoded again at every refresh.
	 */
	@NonNull
	public static LruCache<Decoded, Bitmap> bitmaps() {
		return new LruCache<>(8 << 20) {
			@Override
			protected int sizeOf(Decoded picture, Bitmap bitmap) {
				return bitmap.getByteCount();
			}
		};
	}

	/**
	 * Keep the views of a whole screen of rows for the next time list comes
	 * into sight: where it goes with them, making them anew is most of what
	 * that takes.
	 */
	public static void keepRows(@NonNull RecyclerView list) {
		for (int type : new int[]{ROW, TILE}) {
			list.getRecycledViewPool().setMaxRecycledViews(type, 32);
		}
	}

	/** Takes what reads the images rows stand for. */
	public void setImages(@Nullable Images images) {
		this.images = images;
	}

	/** Takes what knows which rows are chosen; else none can be. */
	public void setChoice(@Nullable Choice choice) {
		this.choice = choice;
	}

	/** Others are chosen now. The rows stay, and nothing is laid out. */
	public void choiceChanged() {
		for (Pictured line : bound) {
			line.bindChoice();
		}
	}

	private boolean isChoosing() {
		return choice != null && choice.isOn();
	}

	@Override
	public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
		list = recyclerView;
	}

	@Override
	public void onDetachedFromRecyclerView(
			@NonNull RecyclerView recyclerView) {
		list = null;
	}

	@Override
	public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
		bound.remove(holder);
		if (holder instanceof RowHolder row && row.item != null) {
			// Kept for another row: the cache alone says which pictures
			// stay, as on API 23 bitmaps take the Java heap.
			row.picture.setImageDrawable(null);
			row.shown.clear();
			row.dropped = false;
			synchronized (wanted) {
				wanted.remove(row);
			}
			row.letGo();
		}
	}

	@Override
	public void onViewAttachedToWindow(
			@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof RowHolder row) {
			synchronized (wanted) {
				row.inView = true;
			}
			if (row.dropped) {
				row.dropped = false;
				row.arrived();
			}
		}
	}

	// The list keeps a few such rows as they are, to show them again
	// without binding them: then they ask for what they still lack.
	@Override
	public void onViewDetachedFromWindow(
			@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof RowHolder row) {
			synchronized (wanted) {
				row.inView = false;
				List<Decoded> waits = wanted.remove(row);
				row.dropped |= waits != null && !waits.isEmpty();
			}
		}
	}

	/**
	 * Takes whether the items set next are shown in pictures, as
	 * {@link Tiles} says, or all as rows.
	 */
	public void setTiles(boolean tiles) {
		if (this.tiles != tiles) {
			this.tiles = tiles;
			anew = true;
		}
	}

	/**
	 * Takes what the items set next are of: those of the same are told only
	 * where they differ, others all anew.
	 */
	public void setOf(@NonNull Object of) {
		if (!of.equals(this.of)) {
			this.of = of;
			anew = true;
		}
	}

	/** Whether what is at position is a tile, with others beside it. */
	public boolean isTile(int position) {
		return getItemViewType(position) == TILE;
	}

	/**
	 * Takes whether the list is put back where it was once the rows set
	 * next are there: until then they set no place of their own, as a
	 * scroll on its way drops the one put back.
	 */
	public void setPlaceComes(boolean comes) {
		placeComes = comes;
	}

	/** Takes what the order is called where it can be chosen, or null. */
	public void setOrder(@Nullable String order) {
		anew |= !Objects.equals(order, this.order);
		this.order = order;
	}

	/** Takes what the words of the rows set next were found by, or null. */
	public void setQuery(@Nullable String query) {
		anew |= !Objects.equals(query, this.query);
		this.query = query;
	}

	/**
	 * Lines that are there already are kept, with their views, and told only
	 * where they differ: so the list stays where it is scrolled to, and the
	 * focus of keys and of a screen reader on its line.
	 *
	 * @param empty  whether to say that there is nothing, when there is
	 *               nothing to show and no notice
	 * @param notice what stands under the rows shown, or null
	 */
	public void setItems(@NonNull List<Item> items, boolean empty,
			Notice notice) {
		// Its own copy: what stands is compared with what comes, also where
		// the caller fills one list anew.
		items = tiles ? Tiles.arrange(items) : new ArrayList<>(items);
		List<Object> was = lines();
		long[] wasIds = ids;
		boolean awaited = this.notice != null && notice != null &&
				(this.notice.kind() == Notice.Kind.READING ||
						notice.kind() == Notice.Kind.SEARCH_STOPPED);
		this.items = items;
		this.notice = notice;
		noticeAt = noticeAt(items);
		this.empty = empty && items.isEmpty() && notice == null;
		ids = ids();
		if (anew) {
			anew = false;
			notifyDataSetChanged();
		} else {
			tell(wasIds, was, awaited);
			// A read may have been dropped or have failed for now, and a line
			// that is the same is not bound again. Who is gone does not ask.
			for (Pictured line : new ArrayList<>(bound)) {
				if (((RecyclerView.ViewHolder) line).getBindingAdapterPosition()
						!= RecyclerView.NO_POSITION) {
					line.askAgain();
				}
			}
		}
		readAhead();
	}

	/**
	 * The list is on its way into sight: from now on only its rows ask for
	 * pictures.
	 */
	public void cameIntoSight() {
		cameIntoSight = true;
		synchronized (wanted) {
			ahead.clear();
		}
	}

	// Until the list first comes into sight, the tiles of a first screen
	// have their pictures read: read only as their rows are bound, they are
	// empty for some frames of its way up.
	private void readAhead() {
		if (cameIntoSight || !tiles || list == null ||
				!(list.getLayoutManager() instanceof GridLayoutManager lines)) {
			return;
		}
		List<Decoded> first = new ArrayList<>();
		int left = AHEAD_LINES * lines.getSpanCount();
		for (int i = 0; i < getItemCount() && left > 0; ++i) {
			if (getItemViewType(i) != TILE) {
				continue;
			}
			--left;
			Row.Picture picture = item(i).row().picture();
			addMissing(first, picture, true);
			for (Row file : held(picture)) {
				addMissing(first, file.picture(), false);
			}
		}
		synchronized (wanted) {
			ahead.clear();
			ahead.addAll(first);
		}
		decodeNext(first.size(), list.getResources());
	}

	private void addMissing(@NonNull List<Decoded> missing,
			@NonNull Row.Picture picture, boolean tile) {
		Shot shot = picture.shot();
		if (shot != null && !isLost(picture)) {
			Decoded decoded = new Decoded(shot, tile);
			if (bitmaps.get(decoded) == null) {
				missing.add(decoded);
			}
		}
	}

	// Has the decoders take count pictures, those next() says then.
	private void decodeNext(int count, @NonNull Resources resources) {
		int tile = width(true, resources);
		int small = width(false, resources);
		for (int i = 0; i < count; ++i) {
			DECODERS.execute(() -> {
				Decoded picture = next();
				if (picture != null) {
					read(picture, picture.tile() ? tile : small);
				}
			});
		}
	}

	// How wide a picture is decoded: for a tile, else small.
	private static int width(boolean tile, @NonNull Resources resources) {
		return tile ? tileWidth(resources)
				: resources.getDimensionPixelSize(R.dimen.se_thumbnail);
	}

	// On a decoder's thread.
	private void read(@NonNull Decoded picture, int width) {
		byte[] png = picture.shot().read();
		Bitmap bitmap = png != null ? PictureSize.decode(png, width) : null;
		handler.post(() -> decoded(picture, bitmap));
	}

	// What stands in each line.
	@NonNull
	private List<Object> lines() {
		List<Object> lines = new ArrayList<>(getItemCount());
		for (int i = 0; i < getItemCount(); ++i) {
			lines.add(empty
					? NOTHING
					: notice != null && i == noticeAt ? notice : item(i));
		}
		return lines;
	}

	private void tell(@NonNull long[] wasIds, @NonNull List<Object> was,
			boolean awaited) {
		List<Object> now = lines();
		boolean moved = !Arrays.equals(wasIds, ids);
		if (!moved && was.equals(now)) {
			return;
		}
		// Where the list is laid out and no other place is on its way.
		boolean placed = moved && !placeComes && list != null &&
				!list.isLayoutRequested() && list.getChildCount() > 0 &&
				!(list.getLayoutManager() instanceof KeptFocusLayout kept &&
						kept.keepsPlace());
		// Whether the top is what is seen: rows that come there are too.
		boolean top = placed && !list.canScrollVertically(-1);
		int[] stays = placed && !top ? staying(wasIds) : null;
		DiffUtil.calculateDiff(new DiffUtil.Callback() {
			@Override
			public int getOldListSize() {
				return wasIds.length;
			}

			@Override
			public int getNewListSize() {
				return ids.length;
			}

			@Override
			public boolean areItemsTheSame(int from, int to) {
				return wasIds[from] == ids[to];
			}

			@Override
			public boolean areContentsTheSame(int from, int to) {
				return was.get(from).equals(now.get(to));
			}

			@Override
			public Object getChangePayload(int from, int to) {
				if (now.get(to) instanceof Notice) {
					return awaited ? ENDED : WORDS;
				}
				return getItemViewType(to) == TILE &&
						was.get(from) instanceof Item before &&
						now.get(to) instanceof Item after &&
						before.unpictured().equals(after.unpictured())
						? PICTURES
						: WORDS;
			}
		}).dispatchUpdatesTo(new ListUpdateCallback() {
			@Override
			public void onInserted(int position, int count) {
				notifyItemRangeInserted(position, count);
			}

			@Override
			public void onRemoved(int position, int count) {
				notifyItemRangeRemoved(position, count);
			}

			@Override
			public void onMoved(int from, int to) {
				notifyItemMoved(from, to);
			}

			@Override
			public void onChanged(int position, int count, Object payload) {
				// With a payload a line keeps its view.
				notifyItemRangeChanged(position, count, payload);
			}
		});
		if (moved && list != null) {
			// Where a tile stands in its line may be another now.
			list.invalidateItemDecorations();
			if (top) {
				list.scrollToPosition(0);
			} else if (stays != null && list.getLayoutManager()
					instanceof LinearLayoutManager layout) {
				layout.scrollToPositionWithOffset(stays[0], stays[1]);
			}
		}
	}

	// A line seen that stays among its neighbours, where it comes to and
	// how high it stands; null where none is left. Else the list goes after
	// its first line, wherever that goes. It is one that moves as far as
	// most do.
	@Nullable
	private int[] staying(@NonNull long[] wasIds) {
		Map<Long, Integer> to = new HashMap<>();
		for (int i = 0; i < ids.length; ++i) {
			to.put(ids[i], i);
		}
		// The page has rows of its own over and under these.
		int heads = list.getLayoutManager() instanceof KeptFocusLayout kept
				? kept.heads() : 0;
		List<int[]> seen = new ArrayList<>();
		for (int i = 0; i < list.getChildCount(); ++i) {
			View child = list.getChildAt(i);
			int from = list.getChildAdapterPosition(child) - heads;
			Integer at = from >= 0 && from < wasIds.length
					? to.get(wasIds[from])
					: null;
			if (at != null && child.getBottom() > list.getPaddingTop()) {
				seen.add(new int[]{at + heads,
						list.getLayoutManager().getDecoratedTop(child) -
								list.getPaddingTop(), at - from});
			}
		}
		if (seen.isEmpty()) {
			return null;
		}
		int[] by = new int[seen.size()];
		for (int i = 0; i < by.length; ++i) {
			by[i] = seen.get(i)[2];
		}
		Arrays.sort(by);
		for (int[] line : seen) {
			if (line[2] == by[by.length / 2]) {
				return line;
			}
		}
		return null;
	}

	// What each line is, whatever stands around it. A file listed twice is
	// one of Recent first: from the end, its own row is not told by that.
	// Show more is another line once more are shown: the focus stays there.
	// A heading said again further down is another one: the first keeps its id.
	@NonNull
	private long[] ids() {
		long[] ids = new long[getItemCount()];
		Set<Long> taken = new HashSet<>();
		for (int i = 0; i < ids.length; ++i) {
			if (isHeading(i)) {
				ids[i] = id(i, taken);
			}
		}
		for (int i = ids.length - 1; i >= 0; --i) {
			if (!isHeading(i)) {
				ids[i] = id(i, taken);
			}
		}
		return ids;
	}

	// Whether it is a heading, or the line of a place, which is one.
	private boolean isHeading(int i) {
		int type = getItemViewType(i);
		if (type == EMPTY || type == NOTICE) {
			return false;
		}
		Row row = item(i).row();
		return row == null || Explore.isLine(row);
	}

	private long id(int i, @NonNull Set<Long> taken) {
		int type = getItemViewType(i);
		Item item = type == EMPTY || type == NOTICE ? null : item(i);
		long id = (long) (item == null ? 0 : Objects.hashCode(
				item.row() == null ? item.heading()
						: item.row().kind() == Row.Kind.MORE &&
						item.row().key().isEmpty()
						? item.row().detail() : item.row().key()))
				<< 32 | (long) type << 24;
		while (!taken.add(id)) {
			++id;
		}
		return id;
	}

	@Override
	public long getItemId(int position) {
		return ids[position];
	}

	// Under the rows, over Show more: seen where the rows shown end.
	static int noticeAt(@NonNull List<Item> items) {
		int last = items.size() - 1;
		Row row = last >= 0 ? items.get(last).row() : null;
		return row != null && row.kind() == Row.Kind.MORE &&
				row.key().isEmpty() ? last : last + 1;
	}

	/** The position of the row with key, or -1. */
	public int positionOf(@NonNull String key) {
		for (int i = 0; !empty && i < items.size(); ++i) {
			Row row = items.get(i).row();
			if (row != null && row.key().equals(key)) {
				return i;
			}
		}
		return -1;
	}

	/** The position of the selected row, or -1. */
	public int getSelectedPosition() {
		return empty ? -1 : Item.selectedAt(items);
	}

	/** The position of the heading over position, or position. */
	public int getHeadingPosition(int position) {
		for (int i = position; i >= 0; --i) {
			if (items.get(i).row() == null) {
				return i;
			}
		}
		return position;
	}

	@Override
	public int getItemCount() {
		return empty ? 1 : items.size() + (notice != null ? 1 : 0);
	}

	@Override
	public int getItemViewType(int position) {
		if (empty) {
			return EMPTY;
		} else if (notice != null && position == noticeAt) {
			return NOTICE;
		}
		Item item = item(position);
		return item.tap() == Tap.READ_README || item.tap() == Tap.COMPARE ||
				item.tap() == Tap.UPDATE || item.tap() == Tap.GO_ON ||
				item.tap() == Tap.MERGE_ON
				? INTRO
				: item.row() == null
				? HEADING
				: WordLine.isLine(item.row())
				? WORDS_LINE
				: Explore.isLine(item.row())
				? PLACE
				: tiles && item.tile() ? TILE : ROW;
	}

	@NonNull
	@Override
	public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent,
			int viewType) {
		LayoutInflater inflater = LayoutInflater.from(parent.getContext());
		if (viewType == EMPTY) {
			View view = inflater.inflate(R.layout.row_navigation_empty,
					parent, false);
			view.findViewById(R.id.navigation_empty_new).setOnClickListener(
					v -> listener.onNewShader());
			view.findViewById(R.id.navigation_empty_examples)
					.setOnClickListener(v -> listener.onShowExamples());
			return new RecyclerView.ViewHolder(view) {
			};
		}
		if (viewType == NOTICE) {
			return new NoticeHolder(inflater.inflate(
					R.layout.row_navigation_notice, parent, false));
		}
		if (viewType == WORDS_LINE) {
			return new WordsHolder(new FrameLayout(parent.getContext()));
		}
		if (viewType == INTRO) {
			return new IntroHolder(inflater.inflate(
					R.layout.row_navigation_intro, parent, false));
		}
		if (viewType == PLACE) {
			return new PlaceHolder(inflater.inflate(
					R.layout.row_navigation_place, parent, false));
		}
		if (viewType == HEADING) {
			return new HeadingHolder(inflater.inflate(
					R.layout.row_navigation_section, parent, false), parent);
		}
		return new RowHolder(inflater.inflate(viewType == TILE
				? R.layout.row_navigation_tile
				: R.layout.row_navigation, parent, false));
	}

	// What reading came to is said where its row stands.
	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
			int position, @NonNull List<Object> payloads) {
		if (holder instanceof RowHolder row && !payloads.isEmpty() &&
				payloads.size() == Collections.frequency(payloads, PICTURES)) {
			row.item = item(position);
			row.arrived();
			return;
		}
		onBindViewHolder(holder, position);
		if (payloads.contains(ENDED) &&
				holder instanceof NoticeHolder noticeHolder) {
			// Once the list has the row back: while it is bound it has no
			// parent, and what it says then reaches nobody.
			holder.itemView.post(noticeHolder::say);
		}
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
			int position) {
		if (holder instanceof NoticeHolder noticeHolder) {
			noticeHolder.bind(notice);
		} else if (holder instanceof WordsHolder words) {
			words.bind(item(position).row().picture().inside().shown());
		} else if (holder instanceof PlaceHolder placeHolder) {
			placeHolder.bind(item(position));
		} else if (holder instanceof RowHolder rowHolder) {
			rowHolder.bind(item(position));
		} else if (holder instanceof HeadingHolder headingHolder) {
			headingHolder.bind(item(position));
		} else if (holder instanceof IntroHolder introHolder) {
			Item intro = item(position);
			introHolder.text.setText(intro.heading());
			introHolder.read.setText(intro.tap() == Tap.COMPARE
					? R.string.library_compare
					: intro.tap() == Tap.GO_ON
					? R.string.library_go_on
					: intro.tap() == Tap.MERGE_ON
					? R.string.library_merge_go_on
					: intro.tap() == Tap.UPDATE
					? R.string.library_look_update : R.string.nav_read_readme);
			introHolder.read.setOnClickListener(v -> listener.onTap(intro));
		}
	}

	/**
	 * Takes where the line of words of what the items set next are of was,
	 * in places by of: which word stood first, and how far in.
	 */
	public void setLinePlaces(@NonNull Bundle places, @NonNull String of) {
		linePlaces = places;
		lineOf = of;
	}

	private void tapWord(@NonNull Row word) {
		listener.onTap(new Item(null, -1, false, word, false, false,
				word.marks(), Tap.ENTER));
	}

	private Chip chip(@NonNull ViewGroup parent, @NonNull Row word) {
		Chip chip = (Chip) LayoutInflater.from(parent.getContext()).inflate(
				R.layout.chip_word, parent, false);
		chip.setText(word.name());
		chip.setOnClickListener(v -> tapWord(word));
		return chip;
	}

	// The words over the pictures, in one line that scrolls sideways; in
	// the empty search, where they lead nowhere and there is room, in as
	// many lines as they need.
	private final class WordsHolder extends RecyclerView.ViewHolder {
		private final int gap;
		private final int side;
		private RecyclerView line;
		private ChipGroup group;
		private List<Row> words = List.of();
		private String of;

		private WordsHolder(@NonNull FrameLayout view) {
			super(view);
			view.setLayoutParams(new RecyclerView.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
			Resources resources = view.getResources();
			gap = Math.round(8 * resources.getDisplayMetrics().density);
			side = resources.getDimensionPixelSize(R.dimen.se_margin_screen);
		}

		private void bind(@NonNull List<Row> words) {
			this.words = words;
			of = lineOf;
			FrameLayout view = (FrameLayout) itemView;
			view.removeAllViews();
			if (words.get(0).enters() == null) {
				group = new ChipGroup(view.getContext());
				group.setChipSpacingHorizontal(gap);
				group.setChipSpacingVertical(0);
				group.setPaddingRelative(side, gap, side, 0);
				for (Row word : words) {
					group.addView(chip(group, word));
				}
				view.addView(group);
				return;
			}
			line = new RecyclerView(view.getContext());
			line.setContentDescription(view.getResources().getString(
					R.string.nav_words));
			line.setClipToPadding(false);
			// It scrolls sideways only: the sheet has nothing to follow.
			line.setNestedScrollingEnabled(false);
			line.setPaddingRelative(side, gap / 2, side, 0);
			line.setHorizontalFadingEdgeEnabled(true);
			line.setFadingEdgeLength(2 * gap);
			line.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
			LinearLayoutManager layout = new LinearLayoutManager(
					view.getContext(), RecyclerView.HORIZONTAL, false);
			line.setLayoutManager(layout);
			line.addItemDecoration(new RecyclerView.ItemDecoration() {
				@Override
				public void getItemOffsets(@NonNull Rect out,
						@NonNull View child, @NonNull RecyclerView parent,
						@NonNull RecyclerView.State state) {
					if (parent.getChildAdapterPosition(child) > 0) {
						out.left = gap;
					}
				}
			});
			line.setAdapter(new RecyclerView.Adapter<>() {
				@NonNull
				@Override
				public RecyclerView.ViewHolder onCreateViewHolder(
						@NonNull ViewGroup parent, int type) {
					return new RecyclerView.ViewHolder(LayoutInflater.from(
							parent.getContext()).inflate(R.layout.chip_word,
							parent, false)) {
					};
				}

				@Override
				public void onBindViewHolder(
						@NonNull RecyclerView.ViewHolder holder, int at) {
					Chip chip = (Chip) holder.itemView;
					Row word = words.get(at);
					chip.setText(word.name());
					chip.setOnClickListener(v -> tapWord(word));
				}

				@Override
				public int getItemCount() {
					return words.size();
				}
			});
			int[] place = linePlaces.getIntArray(of);
			if (place != null && place[0] < words.size()) {
				layout.scrollToPositionWithOffset(place[0], place[1]);
			}
			line.addOnScrollListener(new RecyclerView.OnScrollListener() {
				@Override
				public void onScrolled(@NonNull RecyclerView list, int dx,
						int dy) {
					keep(layout);
				}
			});
			view.addView(line, new FrameLayout.LayoutParams(
					ViewGroup.LayoutParams.MATCH_PARENT,
					ViewGroup.LayoutParams.WRAP_CONTENT));
		}

		// The first word in view and where it starts: it stands there again
		// after a turn too.
		private void keep(@NonNull LinearLayoutManager layout) {
			View first = null;
			int at = words.size();
			for (int i = 0; i < layout.getChildCount(); ++i) {
				View child = layout.getChildAt(i);
				int position = layout.getPosition(child);
				if (position < at) {
					at = position;
					first = child;
				}
			}
			if (first == null) {
				return;
			}
			OrientationHelper helper =
					OrientationHelper.createHorizontalHelper(layout);
			linePlaces.putIntArray(of, new int[]{at,
					helper.getDecoratedStart(first) -
							helper.getStartAfterPadding()});
		}
	}

	// The most lines of what a README says of an entry: a sentence of the
	// examples is whole on them at any font size.
	private static final int SENTENCE = 7;

	private static final class IntroHolder extends RecyclerView.ViewHolder {
		private final TextView text;
		private final TextView read;

		private IntroHolder(@NonNull View view) {
			super(view);
			text = view.findViewById(R.id.navigation_intro);
			read = view.findViewById(R.id.navigation_read_readme);
		}
	}

	private Item item(int position) {
		return items.get(index(position));
	}

	// The index in items of what the adapter shows at position.
	private int index(int position) {
		return notice != null && position > noticeAt
				? position - 1
				: position;
	}

	// The files whose pictures a folder shows.
	@NonNull
	private static List<Row> held(@NonNull Row.Picture picture) {
		return picture.inside() != null ? picture.inside().shown() : List.of();
	}

	// What a decoder does next, or null: what the row waits for that came
	// into view last, as in a throw those before it leave first; then what
	// the list has made ahead, the nearest first; then, with no row waiting,
	// what is read before the list comes into sight. Nothing of rows that
	// are gone, so a long throw leaves no work behind.
	@Nullable
	private Decoded next() {
		synchronized (wanted) {
			Decoded seen = null;
			Decoded made = null;
			for (Map.Entry<RowHolder, List<Decoded>> waits :
					wanted.entrySet()) {
				for (Decoded picture : waits.getValue()) {
					if (taken.contains(picture)) {
						continue;
					} else if (waits.getKey().inView) {
						seen = picture;
					} else if (made == null) {
						made = picture;
					}
					break;
				}
			}
			Decoded next = seen != null ? seen : made;
			while (next == null && !ahead.isEmpty()) {
				Decoded first = ahead.poll();
				if (!taken.contains(first)) {
					next = first;
					early.add(first);
				}
			}
			if (next != null) {
				taken.add(next);
			}
			return next;
		}
	}

	private boolean isLost(@NonNull Row.Picture picture) {
		return picture.shot() != null && lost.contains(picture.shot());
	}

	private void decoded(@NonNull Decoded picture, @Nullable Bitmap bitmap) {
		List<RowHolder> rows = new ArrayList<>();
		boolean unasked;
		synchronized (wanted) {
			taken.remove(picture);
			unasked = early.remove(picture);
			for (Map.Entry<RowHolder, List<Decoded>> waits :
					wanted.entrySet()) {
				if (waits.getValue().remove(picture)) {
					rows.add(waits.getKey());
				}
			}
		}
		if (bitmap == null) {
			lost.add(picture.shot());
		} else if (unasked && rows.isEmpty() && bitmaps.size() +
				bitmap.getByteCount() > bitmaps.maxSize()) {
			// What is read ahead pushes nothing out.
			synchronized (wanted) {
				ahead.clear();
			}
		} else {
			bitmaps.put(picture, bitmap);
		}
		for (RowHolder row : rows) {
			row.arrived();
		}
	}

	// One of Explore's places: its sign, name and what it is, and at its
	// end two of its pictures, or how many it has. Large text keeps the
	// words alone.
	private final class PlaceHolder extends RecyclerView.ViewHolder
			implements Pictured {
		private final ImageView sign;
		private final TextView name;
		private final TextView detail;
		private final TextView count;
		private final View chevron;
		private final ImageView[] shown;
		private final boolean large;
		private Item bound;

		private PlaceHolder(@NonNull View view) {
			super(view);
			sign = view.findViewById(R.id.place_sign);
			name = view.findViewById(R.id.place_name);
			detail = view.findViewById(R.id.place_detail);
			count = view.findViewById(R.id.place_count);
			chevron = view.findViewById(R.id.place_chevron);
			shown = new ImageView[]{
					view.findViewById(R.id.place_picture_0),
					view.findViewById(R.id.place_picture_1)};
			for (ImageView picture : shown) {
				picture.setClipToOutline(true);
			}
			large = Tiles.isLarge(view.getResources().getConfiguration()
					.fontScale);
		}

		@Override
		public void askAgain() {
			List<Row> pictures = bound.row().picture().inside().shown();
			for (int i = 0; i < shown.length && i < pictures.size(); ++i) {
				Row row = pictures.get(i);
				if (!large && row.picture().own() && images != null &&
						images.image(row) == null) {
					show(i, row);
				}
			}
		}

		private void bind(@NonNull Item item) {
			NavigationAdapter.this.bound.add(this);
			bound = item;
			Row row = item.row();
			Level place = row.enters();
			name.setText(row.name());
			detail.setText(row.detail());
			detail.setVisibility(row.detail() != null
					? View.VISIBLE
					: View.GONE);
			String end = row.picture().under();
			count.setText(end);
			count.setVisibility(end != null ? View.VISIBLE : View.GONE);
			// The line of what is on the phone is no place: it is as quiet
			// as the mark it has for a sign.
			boolean onPhone = row.picture().icon() == Row.Picture.Icon.KEPT;
			sign.setImageResource(onPhone
					? R.drawable.ic_on_phone
					: row.picture().icon() == Row.Picture.Icon.EXAMPLES
					? R.drawable.ic_place_examples
					: R.drawable.ic_place_community);
			// Its count is no link to more, so not in the colour of one.
			count.setTextColor(onPhone
					? ContextCompat.getColor(itemView.getContext(),
							R.color.navigation_row_mark)
					: MaterialColors.getColor(count,
							androidx.appcompat.R.attr.colorPrimary));
			ImageViewCompat.setImageTintList(sign, onPhone
					? AppCompatResources.getColorStateList(itemView.getContext(),
							R.color.navigation_row_mark)
					: null);
			List<Row> pictures = row.picture().inside().shown();
			for (int i = 0; i < shown.length; ++i) {
				boolean there = !large && i < pictures.size();
				shown[i].setVisibility(there ? View.VISIBLE : View.GONE);
				if (there) {
					show(i, pictures.get(i));
				}
			}
			// Over results it is a heading and leads nowhere.
			boolean heading = row.kind() == Row.Kind.OTHER;
			chevron.setVisibility(heading ? View.GONE : View.VISIBLE);
			ViewCompat.setAccessibilityHeading(itemView, heading);
			if (heading) {
				Mouse.offTile(itemView);
			} else {
				Mouse.onTile(itemView);
			}
			itemView.setOnClickListener(heading ? null : v -> {
				// Where it is not known yet, the first tap waits for it.
				if (place != null) {
					listener.onEnter(place);
				} else {
					listener.onShowExamples();
				}
			});
			// As every row says what it is first.
			itemView.setContentDescription(TextUtils.join(", ", Explore.spoken(
					heading ? null : itemView.getContext()
							.getString(R.string.nav_kind_folder), row)));
			itemView.setClickable(!heading);
			itemView.setFocusable(!heading);
			ViewCompat.setScreenReaderFocusable(itemView, true);
			bindChoice();
		}

		// It leads away from those chosen.
		@Override
		public void bindChoice() {
			itemView.setEnabled(!isChoosing());
			itemView.setAlpha(isChoosing() ? .38f : 1);
		}

		// One that does not come with the app stands once it is loaded.
		private void show(int slot, @NonNull Row row) {
			ImageView view = shown[slot];
			Bitmap loaded = row.picture().own() && images != null
					? images.image(row)
					: null;
			if (loaded != null) {
				view.setImageBitmap(loaded);
				return;
			}
			view.setImageResource(row.picture().resource());
			if (row.picture().own() && images != null) {
				// Bound again meanwhile, the slot may show another: only
				// the first that asked is told.
				images.want(row, () -> {
					List<Row> now = bound.row().picture().inside().shown();
					if (slot < now.size() &&
							now.get(slot).key().equals(row.key())) {
						show(slot, row);
					}
				});
			}
		}
	}

	// How a heading's line takes over more height than it is given, for
	// the tap target of its order: its margins, how far its words are
	// shifted, and the order's paddings.
	record HeadingPlace(int top, int bottom, int shift, int orderTop,
			int orderBottom) {
	}

	// All of over more on each side would be taken, but nothing may reach
	// up: Tab and TalkBack take lines that overlap for one and go through
	// it from the left, so a heading came before the end of the line above
	// it. So both reach down, the words are drawn over higher than the line
	// has them, and the order's are too by its paddings, which leave it no
	// taller than before. Where nothing is taken, all is as laid out.
	static HeadingPlace headingPlace(int over, int orderTop,
			int orderBottom) {
		return over == 0
				? new HeadingPlace(0, 0, 0, orderTop, orderBottom)
				: new HeadingPlace(0, -2 * over, -over, 0,
						orderBottom + 2 * over - orderTop);
	}

	private final class HeadingHolder extends RecyclerView.ViewHolder
			implements Pictured {
		private final TextView heading;
		private final TextView order;
		// Whether what stands at the end goes on, not chooses the order.
		private boolean link;
		// The arrow of a menu, which only the order has.
		private final Drawable arrow;
		private final int endPadding;
		private final int topPadding;
		private final int bottomPadding;

		private final ViewGroup list;

		private HeadingHolder(@NonNull View view, @NonNull ViewGroup list) {
			super(view);
			this.list = list;
			heading = view.findViewById(R.id.navigation_section);
			ViewCompat.setAccessibilityHeading(heading, true);
			order = view.findViewById(R.id.navigation_order);
			arrow = TextViewCompat.getCompoundDrawablesRelative(order)[2];
			endPadding = order.getPaddingEnd();
			topPadding = order.getPaddingTop();
			bottomPadding = order.getPaddingBottom();
			order.setOnClickListener(tapped -> {
				if (link) {
					listener.onLink();
				} else {
					listener.onOrder(tapped);
				}
			});
			ViewCompat.setAccessibilityDelegate(order,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								@NonNull View host,
								@NonNull AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							if (!link) {
								info.setRoleDescription(host.getContext()
										.getString(R.string.nav_pop_up_menu));
							} else {
								// It says what it opens, and that it is
								// a button.
								info.setClassName(Button.class.getName());
								info.setContentDescription(host.getContext()
										.getString(R.string.nav_all_link_spoken,
												((TextView) host).getText()));
							}
						}
					});
			// Over the line below, where its order reaches into it.
			view.setTranslationZ(1);
		}

		@NonNull
		private CharSequence text(@NonNull Item item) {
			String title = item.heading();
			if (item.count() < 0) {
				return title;
			}
			SpannableString text = new SpannableString(String.format(
					Locale.getDefault(), "%s  %d", title, item.count()));
			text.setSpan(new ForegroundColorSpan(MaterialColors.getColor(
					heading, com.google.android.material.R.attr
							.colorOnSurfaceVariant)), title.length(),
					text.length(), 0);
			return text;
		}

		// Whether the heading and what stands at its end have a line to
		// themselves together: two lines only where they do not.
		private boolean fitsBeside(@NonNull CharSequence title) {
			int width = list.getWidth();
			if (width <= 0) {
				return true;
			}
			float end = order.getPaint().measureText(
					order.getText().toString())
					+ order.getPaddingStart() + order.getPaddingEnd();
			if (arrow != null && !link) {
				end += arrow.getIntrinsicWidth()
						+ order.getCompoundDrawablePadding();
			}
			float start = heading.getPaint().measureText(title.toString())
					+ heading.getPaddingStart() + heading.getPaddingEnd();
			return start + end <= width - itemView.getPaddingStart()
					- itemView.getPaddingEnd();
		}

		@Override
		public void bindChoice() {
			order.setEnabled(!isChoosing());
			order.setAlpha(isChoosing() ? .38f : 1);
		}

		private void bind(@NonNull Item item) {
			bound.add(this);
			bindChoice();
			heading.setText(text(item));
			link = item.link() != null;
			boolean chooses = link || item.ordered() &&
					NavigationAdapter.this.order != null;
			order.setText(link ? item.link() : NavigationAdapter.this.order);
			TextViewCompat.setCompoundDrawablesRelative(order, null, null,
					link ? null : arrow, null);
			order.setPaddingRelative(order.getPaddingStart(),
					order.getPaddingTop(), link ? order.getPaddingStart()
					: endPadding, order.getPaddingBottom());
			order.setVisibility(chooses ? View.VISIBLE : View.GONE);
			// The line is no higher for what is tapped in it: what that
			// takes more lies over the free space below.
			boolean stacked = chooses && !fitsBeside(text(item));
			((LinearLayout) itemView).setOrientation(stacked
					? LinearLayout.VERTICAL
					: LinearLayout.HORIZONTAL);
			heading.getLayoutParams().width = stacked
					? ViewGroup.LayoutParams.MATCH_PARENT
					: 0;
			int over = chooses && !stacked
					? itemView.getResources().getDimensionPixelSize(
							R.dimen.navigation_order_over)
					: 0;
			HeadingPlace place = headingPlace(over, topPadding,
					bottomPadding);
			ViewGroup.MarginLayoutParams line =
					(ViewGroup.MarginLayoutParams) itemView.getLayoutParams();
			line.topMargin = place.top();
			line.bottomMargin = place.bottom();
			heading.setTranslationY(place.shift());
			order.setPaddingRelative(order.getPaddingStart(), place.orderTop(),
					order.getPaddingEnd(), place.orderBottom());
		}
	}

	private final class NoticeHolder extends RecyclerView.ViewHolder {
		private final View progress;
		private final TextView title;
		private final TextView reason;
		private final TextView main;
		private final TextView action;

		private NoticeHolder(@NonNull View view) {
			super(view);
			progress = view.findViewById(R.id.navigation_notice_progress);
			title = view.findViewById(R.id.navigation_notice_title);
			reason = view.findViewById(R.id.navigation_notice_reason);
			main = view.findViewById(R.id.navigation_notice_main);
			action = view.findViewById(R.id.navigation_notice_action);
			ViewCompat.setScreenReaderFocusable(view, true);
		}

		private void say() {
			itemView.announceForAccessibility(reason.length() > 0
					? title.getText() + ", " + reason.getText()
					: title.getText());
		}

		private void bind(@NonNull Notice notice) {
			Notice.Kind kind = notice.kind();
			// What a search looks through, why the site gave nothing and
			// what needs a connection are plain lines, high up.
			boolean plain = kind == Notice.Kind.SEARCH_WHAT ||
					kind == Notice.Kind.UNANSWERED ||
					kind == Notice.Kind.OFFLINE;
			((LinearLayout) itemView).setGravity(plain
					? Gravity.START
					: Gravity.CENTER_HORIZONTAL);
			reason.setGravity(plain ? Gravity.START : Gravity.CENTER);
			itemView.setPaddingRelative(itemView.getPaddingStart(),
					(int) ((plain ? 16 : 48) * itemView.getResources()
							.getDisplayMetrics().density),
					itemView.getPaddingEnd(), itemView.getPaddingBottom());
			boolean reading = kind == Notice.Kind.READING;
			progress.setVisibility(reading || kind == Notice.Kind.SEARCHING
					? View.VISIBLE
					: View.GONE);
			// The spinner has no text to read.
			itemView.setContentDescription(reading &&
					notice.reason() == null
					? itemView.getContext().getString(R.string.nav_reading)
					: null);
			int text = switch (kind) {
				case STOPPED -> R.string.nav_stopped;
				case EMPTY -> R.string.nav_empty_folder;
				case NO_SHADERS -> R.string.nav_library_empty;
				case FAILED -> R.string.nav_cannot_read;
				case LOST_FOLDER -> R.string.nav_lost_folder;
				case LOST_FILE -> R.string.nav_lost_file;
				case SEARCHING -> R.string.nav_searching;
				case SEARCH_STOPPED -> R.string.nav_search_stopped;
				case OFFLINE -> R.string.nav_no_connection;
				default -> 0;
			};
			title.setVisibility(text != 0 ? View.VISIBLE : View.GONE);
			if (text != 0) {
				title.setText(text);
			}
			reason.setVisibility(notice.reason() != null
					? View.VISIBLE
					: View.GONE);
			reason.setText(notice.reason());
			// Choosing again is the one main way out; the other is beside.
			List<Notice.Action> actions = notice.actions();
			// Set once: hidden in between, one would lose the focus.
			boolean hasMain = actions.contains(Notice.Action.CHOOSE_AGAIN) ||
					actions.contains(Notice.Action.NEW_SHADER);
			main.setVisibility(hasMain ? View.VISIBLE : View.GONE);
			action.setVisibility(actions.size() > (hasMain ? 1 : 0)
					? View.VISIBLE
					: View.GONE);
			for (Notice.Action way : actions) {
				TextView button = way == Notice.Action.CHOOSE_AGAIN ||
						way == Notice.Action.NEW_SHADER
						? main
						: action;
				button.setText(itemView.getContext().getString(switch (way) {
					case STOP -> R.string.nav_stop;
					case TRY_AGAIN -> R.string.nav_try_again;
					case CHOOSE_AGAIN -> kind == Notice.Kind.LOST_FILE
							? R.string.nav_choose_file_again
							: R.string.nav_choose_folder_again;
					case REMOVE -> R.string.nav_remove_from_list;
					case NEW_SHADER -> R.string.add_shader;
					case EXAMPLES -> R.string.nav_explore;
				}));
				button.setOnClickListener(v -> listener.onNotice(way));
			}
			// Read as one thing, and a double tap on it takes its one way.
			boolean one = actions.size() == 1;
			ViewCompat.replaceAccessibilityAction(itemView, ACTION_CLICK,
					one ? action.getText() : null,
					one ? (v, arguments) -> action.performClick() : null);
			action.setImportantForAccessibility(one
					? View.IMPORTANT_FOR_ACCESSIBILITY_NO
					: View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
		}
	}

	// A row, or a tile: the same parts in another place, but that a tile
	// has no arrow nor folder mark, as its frame says that it goes in.
	private final class RowHolder extends RecyclerView.ViewHolder
			implements Pictured {
		// Where a tile's picture is, or null in a row.
		@Nullable
		private final TilePlace place;
		// Holds the marks of a tile, or null in a row.
		@Nullable
		private final View marks;
		private final ImageView picture;
		private final View frame;
		@Nullable
		private final ImageView folderMark;
		private final FileNameView name;
		private final TextView detail;
		private final Typeface quiet;
		private final ColorStateList quietColor;
		private final View unsaved;
		private final View outside;
		private final View wallpaper;
		private final View readOnly;
		private final View running;
		private final View kept;
		private final View chosen;
		@Nullable
		private final ImageView enters;
		private Item item;
		// The decoded pictures it shows, by the key of the row each is of,
		// and what row of what level they were bound for.
		private final Map<String, Bitmap> shown = new HashMap<>();
		@Nullable
		private Object shownFor;
		// The rows whose pictures were asked for and are not there yet.
		private final Map<String, Row> asked = new HashMap<>();
		// Whether it is on screen, not only made ahead of that.
		private boolean inView;
		// Whether it left the screen still waiting for a picture.
		private boolean dropped;

		private RowHolder(@NonNull View view) {
			super(view);
			picture = view.findViewById(R.id.navigation_picture);
			picture.setClipToOutline(true);
			frame = view.findViewById(R.id.navigation_tile);
			place = frame instanceof TilePlace tile ? tile : null;
			marks = view.findViewById(R.id.navigation_marks);
			folderMark = view.findViewById(R.id.navigation_folder_mark);
			name = view.findViewById(R.id.navigation_name);
			name.setTwoLines(place != null);
			detail = view.findViewById(R.id.navigation_detail);
			quiet = detail.getTypeface();
			quietColor = detail.getTextColors();
			unsaved = view.findViewById(R.id.navigation_unsaved);
			outside = view.findViewById(R.id.navigation_outside);
			wallpaper = view.findViewById(R.id.navigation_wallpaper);
			readOnly = view.findViewById(R.id.navigation_read_only_mark);
			running = view.findViewById(R.id.navigation_running);
			kept = view.findViewById(R.id.navigation_kept);
			enters = view.findViewById(R.id.navigation_enters);
			chosen = view.findViewById(R.id.navigation_chosen);
			view.setOnClickListener(v -> {
				if (!isChoosing() || item.row().kind() == Row.Kind.MORE) {
					listener.onTap(item);
				} else if (choice.can(item.row())) {
					choice.toggle(item.row());
				}
			});
			view.setOnLongClickListener(v -> choose());
			Mouse.onTile(view);
			// Return opens it as a tap does; Space chooses, as in any list
			// of files.
			view.setOnKeyListener((v, code, event) -> {
				if (code != KeyEvent.KEYCODE_SPACE || !v.isLongClickable()) {
					return false;
				} else if (event.getAction() == KeyEvent.ACTION_DOWN &&
						event.getRepeatCount() == 0) {
					choose();
				}
				return true;
			});
			// Else TalkBack knows a row again only by its words, and those
			// say how long ago it changed: a minute on, Home and back lost
			// its place.
			ViewCompat.setAccessibilityDelegate(view,
					new AccessibilityDelegateCompat() {
						@Override
						public void onInitializeAccessibilityNodeInfo(
								@NonNull View host,
								@NonNull AccessibilityNodeInfoCompat info) {
							super.onInitializeAccessibilityNodeInfo(host,
									info);
							if (getItemId() != RecyclerView.NO_ID) {
								info.setUniqueId(Long.toString(getItemId()));
							}
							if (host.isLongClickable()) {
								sayChoice(host, info);
							}
						}
					});
		}

		private boolean choose() {
			boolean can = choice != null && choice.can(item.row());
			if (can) {
				choice.toggle(item.row());
			}
			return can;
		}

		private void sayChoice(@NonNull View host,
				@NonNull AccessibilityNodeInfoCompat info) {
			info.addAction(new AccessibilityNodeInfoCompat
					.AccessibilityActionCompat(
							AccessibilityNodeInfoCompat.ACTION_LONG_CLICK,
							host.getContext().getString(
									R.string.nav_choose)));
			info.setCheckable(isChoosing());
			info.setChecked(isChoosing() && choice.has(item.row()));
		}

		@Override
		public void bindChoice() {
			Row row = item.row();
			boolean on = isChoosing() && row.kind() != Row.Kind.MORE;
			boolean can = choice != null && choice.can(row);
			boolean has = on && can && choice.has(row);
			// Which one is open does not matter then, and looks as chosen.
			itemView.setSelected(item.selected() && !on);
			chosen.setVisibility(on && can ? View.VISIBLE : View.GONE);
			chosen.setActivated(has);
			if (place != null) {
				place.setChosen(has);
			}
			// TalkBack says that a row that does nothing is disabled, and
			// offers a long press only where it chooses.
			itemView.setEnabled(on ? can : item.tap() != Tap.NOTHING);
			itemView.setLongClickable(can);
			// What cannot be opened is dimmed, its picture and marks too,
			// and what cannot be chosen while others are.
			ViewGroup parts = (ViewGroup) itemView;
			for (int i = 0; i < parts.getChildCount(); ++i) {
				parts.getChildAt(i).setAlpha(row.picture().dim() ||
						on && !can ? 0.38f : 1f);
			}
		}

		// Reads the image row stands for, which this line shows. Bound again
		// meanwhile, it may be the same line: only the first that asked is
		// told. It is waited for once, and let go once.
		private void ask(@NonNull Row row) {
			String line = item.row().key();
			Runnable ready = () -> {
				if (item.row().key().equals(line)) {
					asked.remove(row.key());
					arrived();
				}
			};
			if (asked.containsKey(row.key())) {
				images.again(row, ready);
			} else {
				asked.put(row.key(), row);
				images.want(row, ready);
			}
		}

		private void letGo() {
			if (images != null) {
				for (Row row : asked.values()) {
					images.unwant(row);
				}
			}
			asked.clear();
		}

		@Override
		public void askAgain() {
			if (images == null || item.row() == null) {
				return;
			}
			Row row = item.row();
			if (row.picture().own() && images.image(row) == null) {
				ask(row);
			}
			for (Row file : NavigationAdapter.held(row.picture())) {
				if (file.picture().own() && images.image(file) == null) {
					ask(file);
				}
			}
		}

		private void bind(@NonNull Item item) {
			if (this.item != null &&
					!this.item.row().key().equals(item.row().key())) {
				letGo();
			}
			bound.add(this);
			this.item = item;
			Row row = item.row();
			boolean home = item.marks().contains(Row.Mark.HOME_SCREEN);
			boolean lock = item.marks().contains(Row.Mark.LOCK_SCREEN);
			// Before the row is told what to say.
			wallpaper.setContentDescription(wallpaper.getContext().getString(
					home ? R.string.home_screen
							: lock ? R.string.the_lock_screen
							: R.string.wallpaper));
			if (place != null) {
				bindTile(place, item, row);
			} else {
				bindRow(item, row);
			}
			bindChoice();
			unsaved.setVisibility(visibleIf(item, Row.Mark.UNSAVED));
			outside.setVisibility(visibleIf(item, Row.Mark.CHANGED_OUTSIDE));
			wallpaper.setVisibility(home || lock ? View.VISIBLE
					: visibleIf(item, Row.Mark.WALLPAPER));
			readOnly.setVisibility(visibleIf(item, Row.Mark.READ_ONLY));
			running.setVisibility(visibleIf(item, Row.Mark.RUNNING));
			kept.setVisibility(visibleIf(item, Row.Mark.KEPT));
		}

		// A picture of it came. A tile takes that alone: words set again are
		// laid out again, and so is the list around them. A row may say
		// more with its picture, and is bound anew.
		private void arrived() {
			if (place == null) {
				bind(item);
				return;
			}
			((FixedPicture) picture).change(() ->
					bindPicture(item, item.row().picture()));
			speak(item, item.row(), item.row().detail());
		}

		// The whole name under the picture, and a folder's line under it.
		// Read as one thing in the order of a row, wherever the marks are.
		private void bindTile(@NonNull TilePlace place, @NonNull Item item,
				@NonNull Row row) {
			place.setFolder(isFolder(row));
			bindPicture(item, row.picture());
			// A picture is a shader without its ending, too.
			name.setName(marked(Naming.shown(row.name()), 0));
			name.setTextColor(color(item, R.color.navigation_row_text));
			// A shader has nothing under its name but that it is the main
			// one, or what a README says of it; its line is only said, or
			// what a search found it by.
			String line = row.picture().under() != null
					? row.picture().under()
					: row.kind() == Row.Kind.FOLDER ? row.detail() : null;
			detail.setEllipsize(row.placeAt() > 0
					? TextUtils.TruncateAt.START
					: TextUtils.TruncateAt.END);
			detail.setMaxLines(row.picture().said()
					? SENTENCE
					: 1);
			detail.setText(marked(line, row.placeAt()));
			detail.setVisibility(line == null ? View.GONE : View.VISIBLE);
			stress(item);
			marks.setVisibility(item.marks().isEmpty()
					? View.GONE
					: View.VISIBLE);
			speak(item, row, row.detail());
		}

		// That there is an update stands out where the author stood.
		private void stress(@NonNull Item item) {
			boolean update = item.marks().contains(Row.Mark.UPDATE);
			detail.setTypeface(update
					? Typeface.create("sans-serif-medium", Typeface.NORMAL)
					: quiet);
			if (update) {
				detail.setTextColor(color(item, R.color.navigation_row_text));
			} else {
				detail.setTextColor(quietColor);
			}
		}

		private void bindRow(@NonNull Item item, @NonNull Row row) {
			// Two lines or a 40 dp tile: a picture or an empty frame.
			Row.Picture face = row.picture();
			boolean tile = face.shot() != null || face.inside() != null ||
					face.resource() != 0 || face.own() || face.frame();
			itemView.setMinimumHeight(itemView.getResources()
					.getDimensionPixelSize(row.detail() == null && !tile
							? R.dimen.se_row_height
							: R.dimen.se_row_height_two_line));
			bindPicture(item, row.picture());
			// Its place stays, so that the text lines up with the names.
			// A line that opens begins where the headings do.
			boolean opens = row.opens();
			frame.setVisibility(opens
					? View.GONE
					: row.kind() == Row.Kind.MORE
					? View.INVISIBLE
					: View.VISIBLE);
			// Beside the name when there is a second line, else centred.
			LinearLayout.LayoutParams beside =
					(LinearLayout.LayoutParams) frame.getLayoutParams();
			beside.gravity = row.detail() == null
					? Gravity.CENTER_VERTICAL
					: Gravity.TOP;
			beside.topMargin = row.detail() == null
					? 0
					: itemView.getResources().getDimensionPixelSize(
							R.dimen.se_row_padding_vertical);
			bindName(item, row);
			// The scale's medium weight for the selected row.
			TextViewCompat.setTextAppearance(name, item.selected()
					? com.google.android.material.R.style.TextAppearance_Material3_TitleMedium
					: com.google.android.material.R.style.TextAppearance_Material3_BodyLarge);
			name.setTextColor(color(item, R.color.navigation_row_text));
			// An image without a line of its own, such as its role in
			// the running shader, says its format and size once read.
			String size = row.picture().own() && images != null &&
					row.detail() == null
					? images.size(row)
					: null;
			String line = size != null ? size : row.detail();
			// The line of a row found, with what it was found by marked; a
			// line of code with the match as its file writes it.
			CodeSearch.Place code = CodeSearch.place(row.key());
			CharSequence said = code != null
					? marked(line, Finding.whole(line, code.word()))
					: marked(line, row.placeAt());
			// What a folder holds is cut at one line: it comes when it was
			// read, and the row is as high before. The folder a file is in
			// is cut at its beginning, on one line.
			detail.setEllipsize(row.placeAt() > 0
					? TextUtils.TruncateAt.START
					: TextUtils.TruncateAt.END);
			detail.setMaxLines(face.said()
					? SENTENCE
					: row.placeAt() > 0 || face.inside() != null
					? 1
					: said instanceof Spannable ? Integer.MAX_VALUE : 2);
			detail.setText(said);
			detail.setVisibility(line == null ? View.GONE : View.VISIBLE);
			stress(item);
			enters.setImageResource(!opens
					? R.drawable.ic_chevron_right
					: face.icon() == Row.Picture.Icon.OPENED
					? R.drawable.ic_keyboard_arrow_up
					: R.drawable.ic_keyboard_arrow_down);
			enters.setVisibility(opens || row.enters() != null
					? View.VISIBLE
					: View.GONE);
			// "+4" is said in words.
			speak(item, row, code != null && code.more() > 0
					? line.substring(0, line.lastIndexOf('+')).trim() + ", " +
							itemView.getResources().getQuantityString(
									R.plurals.nav_search_more_lines,
									code.more(), code.more())
					: line);
		}

		// A name on one line, cut in its middle where it does not fit. The
		// name of a file listed from deeper down is its path from here: the
		// part that tells it bright, the rest dim, on as many lines as it
		// needs and never cut. What a search found in a name is marked.
		private void bindName(@NonNull Item item, @NonNull Row row) {
			String shown = row.name();
			boolean file = row.kind() != Row.Kind.FOLDER &&
					row.kind() != Row.Kind.MORE;
			boolean path = file && PathName.is(shown);
			List<int[]> found = query != null && row.kind() != Row.Kind.MORE
					? Finding.marks(shown, query)
					: List.of();
			// A sentence, as the way to another folder, is no name to cut.
			boolean sentence = item.tap() == Tap.ELSEWHERE;
			name.setMaxLines(path || sentence ? Integer.MAX_VALUE : 1);
			if (sentence) {
				name.setText(shown);
				return;
			} else if (!path && found.isEmpty()) {
				name.setName(shown);
				return;
			}
			// A path in reading order, whichever the names are in.
			String line = path ? PathText.embed(shown) : shown;
			SpannableString text = new SpannableString(line);
			if (path) {
				ColorStateList marks = color(item, R.color.navigation_row_mark);
				int dim = marks.getColorForState(itemView.getDrawableState(),
						marks.getDefaultColor());
				int start = PathName.start(shown);
				int end = PathName.end(shown);
				if (start > 0) {
					text.setSpan(new ForegroundColorSpan(dim), 0,
							PathText.shift(shown, start), 0);
				}
				if (end < shown.length()) {
					text.setSpan(new ForegroundColorSpan(dim),
							PathText.shift(shown, end), line.length(), 0);
				}
			}
			for (int[] mark : found) {
				text.setSpan(highlight(), path ? PathText.shift(shown, mark[0])
						: mark[0], path ? PathText.shift(shown, mark[1])
						: mark[1], 0);
			}
			name.setText(text);
		}

		@NonNull
		private BackgroundColorSpan highlight() {
			return new BackgroundColorSpan(ColorUtils.setAlphaComponent(
					MaterialColors.getColor(detail,
							androidx.appcompat.R.attr.colorPrimary), 0x4d));
		}

		// text, with what a search found in it marked.
		@Nullable
		private CharSequence marked(@Nullable String text, int start) {
			return marked(text, query != null && text != null
					? Finding.marks(text, query, start)
					: List.of());
		}

		@Nullable
		private CharSequence marked(@Nullable String text,
				@NonNull List<int[]> found) {
			if (found.isEmpty()) {
				return text;
			}
			SpannableString marked = new SpannableString(text);
			for (int[] mark : found) {
				marked.setSpan(highlight(), mark[0], mark[1], 0);
			}
			return marked;
		}

		private void bindPicture(@NonNull Item item,
				@NonNull Row.Picture picture) {
			Shot shot = picture.shot();
			Row row = item.row();
			Object bound = Arrays.asList(of, row.key());
			if (!bound.equals(shownFor)) {
				shownFor = bound;
				shown.clear();
			}
			List<Decoded> missing = new ArrayList<>();
			Bitmap bitmap = stored(row, place != null, missing);
			boolean none = bitmap == null && isLost(picture);
			List<Bitmap> held = held(item, picture, missing);
			Set<String> keys = new HashSet<>();
			keys.add(row.key());
			for (Row file : NavigationAdapter.held(picture)) {
				keys.add(file.key());
			}
			shown.keySet().retainAll(keys);
			decode(missing);
			String spoken = spoken(picture.spoken());
			if (picture.own() && images != null) {
				bitmap = images.image(row);
				if (bitmap == null) {
					ask(row);
				}
				// One too large for a picture still has a size.
				String said = images.spoken(row);
				spoken = said != null ? said : spoken;
			}
			// What the row is, said with its name and line.
			this.picture.setImportantForAccessibility(spoken != null
					? View.IMPORTANT_FOR_ACCESSIBILITY_YES
					: View.IMPORTANT_FOR_ACCESSIBILITY_NO);
			this.picture.setContentDescription(spoken);
			// Whether it is drawn as a sign, with no picture to show.
			boolean isIcon = held.isEmpty() && shot == null && bitmap == null &&
					picture.resource() == 0;
			markFolder(picture, row.kind() == Row.Kind.FOLDER && !isIcon,
					!held.isEmpty() || !isFolder(row));
			if (!held.isEmpty()) {
				this.picture.setBackgroundResource(0);
				this.picture.setScaleType(ImageView.ScaleType.FIT_XY);
				ImageViewCompat.setImageTintList(this.picture, null);
				this.picture.setImageDrawable(new HeldPictures(
						itemView.getResources(), held));
				return;
			}
			if (none || picture.frame() && bitmap == null) {
				// The empty place of a shader's picture: nothing in it.
				this.picture.setBackgroundResource(
						R.drawable.picture_empty_frame);
				ImageViewCompat.setImageTintList(this.picture, null);
				this.picture.setImageDrawable(null);
				return;
			}
			int icon = switch (picture.icon()) {
				case FOLDER -> R.drawable.ic_folder;
				case LIBRARY -> R.drawable.ic_package;
				case ELSEWHERE -> R.drawable.ic_folder_open;
				case IMAGE -> R.drawable.ic_image;
				case CODE -> R.drawable.ic_code;
				case SETTINGS -> R.drawable.ic_tune;
				case DATA -> R.drawable.ic_data_object;
				case NOTES -> R.drawable.ic_description;
				case FILE -> R.drawable.ic_draft;
				case WARNING -> R.drawable.ic_warning;
				case EXAMPLES -> R.drawable.ic_place_examples;
				case COMMUNITY -> R.drawable.ic_place_community;
				case KEPT -> R.drawable.ic_on_phone;
				// Lines without a picture; their arrow says it.
				case OPENED, CLOSED -> 0;
			};
			// A shader's tile is one without a picture, too.
			// A folder of shaders that never ran is a tile too, its frame
			// empty as a shader's.
			boolean emptyFolder = isIcon && place != null &&
					row.kind() == Row.Kind.FOLDER &&
					picture.inside() != null && picture.inside().tile();
			this.picture.setBackgroundResource(!isIcon
					? place != null && isFolder(row)
							? R.drawable.tile_picture_in_folder
							: R.drawable.picture_placeholder
					: place != null && (row.kind() != Row.Kind.FOLDER ||
							emptyFolder)
							? R.drawable.picture_empty_frame
							: 0);
			this.picture.setScaleType(isIcon
					? ImageView.ScaleType.CENTER
					: ImageView.ScaleType.CENTER_CROP);
			ImageViewCompat.setImageTintList(this.picture, isIcon
					? color(item, R.color.navigation_row_mark)
					: null);
			if (bitmap != null) {
				this.picture.setImageBitmap(bitmap);
			} else if (picture.resource() != 0) {
				this.picture.setImageResource(picture.resource());
			} else {
				// Its place is there until the picture is decoded, and a
				// folder's frame until it is known what the folder holds.
				this.picture.setImageResource(isIcon && !emptyFolder &&
						(place == null || picture.inside() == null ||
								picture.inside().known())
						? icon
						: 0);
			}
		}

		// A folder that shows one picture is told from a file by its mark;
		// without one its icon says it, and one drawn from the pictures of
		// its files does by that. A library has the package, as its icon
		// and as a mark on whatever picture it shows.
		private void markFolder(@NonNull Row.Picture picture,
				boolean pictured, boolean ofItsFiles) {
			if (folderMark == null) {
				return;
			}
			boolean library = picture.icon() == Row.Picture.Icon.LIBRARY;
			folderMark.setImageResource(library
					? R.drawable.ic_package
					: R.drawable.ic_folder);
			folderMark.setVisibility(pictured && (library || !ofItsFiles)
					? View.VISIBLE
					: View.GONE);
		}

		// The pictures a folder shows, null for those still to come: those
		// not decoded yet are added to missing.
		@NonNull
		private List<Bitmap> held(@NonNull Item item,
				@NonNull Row.Picture picture, @NonNull List<Decoded> missing) {
			List<Bitmap> held = new ArrayList<>();
			for (Row file : NavigationAdapter.held(picture)) {
				Bitmap bitmap = file.picture().own() && images != null
						? images.image(file)
						: null;
				if (bitmap == null && file.picture().own() &&
						images != null) {
					ask(file);
				}
				if (bitmap == null) {
					bitmap = stored(file, false, missing);
				}
				held.add(bitmap);
			}
			return held;
		}

		// The stored picture of row, or null where it has none. While it is
		// decoded, it is added to missing and the one shown of row before
		// stands in: a decode always answers, also where there is no
		// picture.
		@Nullable
		private Bitmap stored(@NonNull Row row, boolean tile,
				@NonNull List<Decoded> missing) {
			Shot shot = row.picture().shot();
			Bitmap bitmap = null;
			if (shot != null && !isLost(row.picture())) {
				Decoded decoded = new Decoded(shot, tile);
				bitmap = bitmaps.get(decoded);
				if (bitmap == null) {
					missing.add(decoded);
					return shown.get(row.key());
				}
			}
			if (bitmap != null) {
				shown.put(row.key(), bitmap);
			} else {
				shown.remove(row.key());
			}
			return bitmap;
		}

		// What starts something else stands out, as a button does.
		private ColorStateList color(@NonNull Item item, int color) {
			return item.tap() == Tap.ELSEWHERE || item.row().opens()
					? MaterialColors.getColorStateList(itemView.getContext(),
							androidx.appcompat.R.attr.colorPrimary,
							ColorStateList.valueOf(0))
					: AppCompatResources.getColorStateList(
							itemView.getContext(), color);
		}

		@Nullable
		private String spoken(@NonNull Row.Picture.Spoken spoken) {
			int id = switch (spoken) {
				case NONE -> 0;
				case FOLDER -> R.string.nav_kind_folder;
				case SHADER, SHADER_NOT_RUN, SHADER_FAILED ->
						R.string.nav_kind_shader;
				case PASS -> R.string.nav_kind_pass;
				case IMAGE -> R.string.nav_kind_image;
				case INCLUDE -> R.string.nav_kind_include;
				case SETTINGS -> R.string.nav_kind_settings;
				case JSON -> R.string.nav_kind_json;
				case MARKDOWN -> R.string.nav_kind_markdown;
				case OTHER_LANGUAGE -> R.string.nav_kind_other_language;
				case FILE -> R.string.nav_kind_file;
				case CANNOT_OPEN -> R.string.nav_kind_cannot_open;
			};
			return id != 0 ? itemView.getContext().getString(id) : null;
		}

		// How far a shader came, said after its name and line, as the
		// state of the running one is: never in front of its name.
		@Nullable
		private String state(@NonNull Row.Picture picture) {
			int id = switch (picture.spoken()) {
				case SHADER -> isLost(picture) ? R.string.nav_state_not_run : 0;
				case SHADER_NOT_RUN -> R.string.nav_state_not_run;
				case SHADER_FAILED -> R.string.nav_state_failed;
				default -> 0;
			};
			return id != 0 ? itemView.getContext().getString(id) : null;
		}

		// What a row says, always in this order: what it is, its name,
		// what it holds or its day, where it lies, how it is, and its
		// marks (unsaved, changed outside, wallpaper, read only,
		// running). detail is what stands under the name; the place is
		// part of it. A tile of the row behind the name says where it
		// stands in it before its marks.
		private void speak(@NonNull Item item, @NonNull Row row,
				@Nullable CharSequence detail) {
			List<CharSequence> said = new ArrayList<>();
			CharSequence kind = picture.getContentDescription();
			if (kind == null && row.kind() == Row.Kind.FOLDER) {
				kind = itemView.getContext().getString(
						R.string.nav_kind_folder);
			}
			if (kind != null) {
				said.add(kind);
			}
			said.add(row.name());
			if (!TextUtils.isEmpty(detail)) {
				said.add(detail);
			}
			String state = row.opens()
					? Build.VERSION.SDK_INT < Build.VERSION_CODES.R
							? openState(row)
							: null
					: state(row.picture());
			if (state != null) {
				said.add(state);
			}
			for (Row.Mark mark : Row.Mark.values()) {
				View icon = mark(mark);
				if (icon != null && item.marks().contains(mark)) {
					said.add(icon.getContentDescription());
				}
			}
			itemView.setContentDescription(TextUtils.join(", ", said));
			// From Android 11 whether a line is open is the view's own
			// state: a screen reader says its change under the focus.
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
				if (row.opens()) {
					// Once the list has the row back, as for a notice.
					itemView.post(this::tellState);
				} else {
					ViewCompat.setStateDescription(itemView, null);
				}
			}
		}

		private void tellState() {
			// The view may be another row's by now.
			if (item.row() != null && item.row().opens()) {
				ViewCompat.setStateDescription(itemView,
						openState(item.row()));
			}
		}

		@NonNull
		private String openState(@NonNull Row row) {
			return itemView.getContext().getString(
					row.picture().icon() == Row.Picture.Icon.OPENED
							? R.string.a11y_expanded
							: R.string.a11y_collapsed);
		}

		// Off the main thread, unless the row is gone by then.
		private void decode(@NonNull List<Decoded> pictures) {
			synchronized (wanted) {
				// The one bound last stands last.
				wanted.remove(this);
				wanted.put(this, pictures);
			}
			decodeNext(pictures.size(), itemView.getResources());
		}

		@Nullable
		private View mark(@NonNull Row.Mark mark) {
			return switch (mark) {
				case UNSAVED -> unsaved;
				case CHANGED_OUTSIDE -> outside;
				case WALLPAPER, HOME_SCREEN, LOCK_SCREEN -> wallpaper;
				case READ_ONLY -> readOnly;
				case RUNNING -> running;
				case KEPT -> kept;
				case UPDATE -> null;
			};
		}
	}

	// A folder that is one shader is shown as that.
	private static boolean isFolder(@NonNull Row row) {
		return row.kind() == Row.Kind.FOLDER && row.main() == null;
	}

	// How wide a tile's picture is shown where the list has the window; in a
	// part of that it is nearly the same, with fewer of them.
	private static int tileWidth(@NonNull Resources resources) {
		DisplayMetrics metrics = resources.getDisplayMetrics();
		return Math.round(metrics.density * Tiles.picture(
				metrics.widthPixels / metrics.density,
				resources.getConfiguration().fontScale));
	}

	private static int visibleIf(@NonNull Item item, @NonNull Row.Mark mark) {
		return item.marks().contains(mark) ? View.VISIBLE : View.GONE;
	}
}
