package de.markusfisch.android.shadereditor.activity.managers;

import android.content.res.Resources;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Steps;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;

/**
 * The row of pictures under the toolbar that the shader's name opens: the
 * shaders of the list the open one was opened from, the running one in
 * the middle. It lies over the code and the picture and moves nothing.
 * A tile is the drawer's own, and a tap on it opens the shader as a tap
 * in the drawer does (the host). Only the name, Back, Escape, the eye,
 * the drawer, Full screen and a touch on the code close it; a build that
 * fails leaves it as it is. What is still there comes from what the
 * drawer read of each place last, and a place it did not read stands as
 * the list had it. Main thread only.
 */
final class StepRow implements UIManager.Stepping {
	interface Host {
		/** Open the shader as a tap on its tile in the drawer does. */
		void open(@NonNull OpenedFrom.Entry entry,
				@NonNull OpenedFrom list);

		/** Whether the name has a row now, or not anymore. */
		void changed();

		/** The row closed with the focus in it: it goes back to the name. */
		void focusName();

		/** Whether the code is in sight, over the picture. */
		boolean codeShown();
	}

	/** What the rows of the folder with key show besides their names. */
	interface Looks {
		@NonNull
		FolderSource.Looks of(@NonNull String key);
	}

	// How many tiles on each side of the one running read their pictures
	// first, and as the row is scrolled.
	private static final int AROUND = 24;

	private final AppCompatActivity activity;
	private final Looks looks;
	// The shaders of other people, or null where none are.
	@Nullable
	private final OtherShaders others;
	private final Host host;
	private final View view;
	private final TextView heading;
	private final RecyclerView list;
	private final NavigationAdapter adapter;
	private final LinearLayoutManager layout;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final OnBackPressedCallback back =
			new OnBackPressedCallback(false) {
				@Override
				public void handleOnBackPressed() {
					close();
				}
			};
	private final Map<OpenedFrom.Entry, byte[]> pictures = new HashMap<>();
	private final Set<OpenedFrom.Entry> asked = new HashSet<>();
	private final int tileWidth;

	// The list the shader in the editor was opened from, or null; the list
	// the row has, which for null is that of the shader's folder; and its
	// shaders that are still there, in their order.
	@Nullable
	private OpenedFrom given;
	@Nullable
	private OpenedFrom from;
	private List<OpenedFrom.Entry> left = List.of();
	@Nullable
	private OpenedFrom.Entry open;
	// The file of it: for a shader of somebody else the one fetched.
	@Nullable
	private OpenedFrom.Entry file;
	private boolean runs;
	private boolean shown;
	// The shader the row was open for before a turn, while it is not shown
	// again: only that one brings it back.
	@Nullable
	private OpenedFrom.Entry reopenFor;
	// What the row shows: the tiles and the shaders they stand for.
	private List<Item> items = List.of();
	private List<OpenedFrom.Entry> tiles = List.of();
	private boolean destroyed;
	// The tile that takes the focus once it is laid out, or -1.
	private int focusAt = -1;

	StepRow(@NonNull AppCompatActivity activity, @NonNull Looks looks,
			@Nullable OtherShaders others, @NonNull Host host) {
		this.activity = activity;
		this.looks = looks;
		this.others = others;
		this.host = host;
		view = activity.findViewById(R.id.step_row);
		heading = view.findViewById(R.id.step_heading);
		ViewCompat.setAccessibilityHeading(heading, true);
		list = view.findViewById(R.id.step_list);
		Resources resources = activity.getResources();
		// Wider where the text is larger, so that names keep their ends.
		tileWidth = Math.round(resources.getDimension(R.dimen.step_tile) *
				(1f + .6f * Math.max(0f,
				resources.getConfiguration().fontScale - 1f)));
		layout = new LinearLayoutManager(activity,
				LinearLayoutManager.HORIZONTAL, false);
		list.setLayoutManager(layout);
		adapter = new NavigationAdapter(NavigationAdapter.bitmaps(),
				new NavigationAdapter.Listener() {
					@Override
					public void onTap(@NonNull Item item) {
						step(item);
					}

					@Override
					public void onLongPress(@NonNull Item item,
							@NonNull View view) {
					}

					@Override
					public void onNewShader() {
					}

					@Override
					public void onShowExamples() {
					}

					@Override
					public void onNotice(@NonNull Notice.Action action) {
					}
				});
		adapter.setTiles(true);
		adapter.setStepping(true);
		adapter.setImages(others);
		list.setAdapter(adapter);
		list.addOnChildAttachStateChangeListener(
				new RecyclerView.OnChildAttachStateChangeListener() {
					@Override
					public void onChildViewAttachedToWindow(
							@NonNull View child) {
						child.getLayoutParams().width = tileWidth;
						if (focusAt >= 0 &&
								list.getChildAdapterPosition(child) ==
										focusAt) {
							focusAt = -1;
							child.post(() -> focus(child));
						}
					}

					@Override
					public void onChildViewDetachedFromWindow(
							@NonNull View child) {
					}
				});
		// A first layout, a turn and a split screen change the width: the
		// running one stays in the middle.
		list.addOnLayoutChangeListener((v, left, top, right, bottom,
				oldLeft, oldTop, oldRight, oldBottom) -> {
			if (right - left != oldRight - oldLeft) {
				centre(false);
			}
		});
		list.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView list,
					int state) {
				if (state == RecyclerView.SCROLL_STATE_IDLE) {
					read(Math.max(0, layout.findFirstVisibleItemPosition() +
							layout.findLastVisibleItemPosition() >> 1));
				}
			}
		});
		activity.getOnBackPressedDispatcher().addCallback(activity, back);
	}

	/**
	 * The shader in the editor, the list it was opened from, or null, and
	 * whether it is the one that runs. A shader opened from none has the
	 * list of its folder. other is what the site knows it by, or null
	 * when it is not somebody else's.
	 */
	void setOpen(@NonNull String key, @NonNull ProjectPath path,
			@Nullable String other, @Nullable OpenedFrom list,
			boolean runs) {
		file = new OpenedFrom.Entry(key, path.toString());
		open = other != null
				? new OpenedFrom.Entry(Others.PLACE, other)
				: file;
		given = list;
		this.runs = runs;
		update(true);
	}

	/** The list of the shader in the editor has other names now. */
	void follow(@NonNull OpenedFrom list) {
		given = list;
		update(false);
	}

	/**
	 * A walk of a place ended: a list read before it, of files that had
	 * just come, is whole only now.
	 */
	void listedAnew() {
		update(false);
	}

	/** Whether the shader in the editor runs, as is found out for a tap. */
	void setRuns(boolean runs) {
		if (open != null && this.runs != runs) {
			this.runs = runs;
			update(false);
		}
	}

	/** Something is different about the shaders of other people. */
	void othersChanged() {
		if (shown) {
			render();
		}
	}

	/**
	 * A picture of a shader was kept, as one that ran gets its own: it
	 * stands in its tile at once, also while the row is open.
	 */
	void setPicture(@NonNull String key, @NonNull ProjectPath path,
			@NonNull byte[] png) {
		OpenedFrom.Entry entry = new OpenedFrom.Entry(key, path.toString());
		if (tiles.contains(entry) || left.contains(entry)) {
			pictures.put(entry, png);
			asked.add(entry);
			if (shown) {
				render();
			}
		}
	}

	// Solid where the code is behind it, as lines must not shine through
	// the names; over the picture alone, as the bars are. It follows the
	// code at every moment: a row restored is shown before the code is.
	@Override
	public void codeShown(boolean shown) {
		view.setBackgroundColor(ContextCompat.getColor(activity, shown
				? R.color.se_surface
				: R.color.se_level_bar));
	}

	/** Nothing is open: no row. */
	void clear() {
		open = null;
		given = null;
		from = null;
		left = List.of();
		reopenFor = null;
		hide();
		host.changed();
	}

	/** Whether a turn left it open, and for which shader. */
	void restore(boolean wasOpen, @Nullable String key,
			@Nullable String path) {
		reopenFor = wasOpen && key != null && path != null
				? new OpenedFrom.Entry(key, path)
				: null;
	}

	@Override
	public boolean isOpen() {
		return shown;
	}

	@Override
	public boolean canStep() {
		return open != null && Steps.canStep(left, open, runs);
	}

	/** What the name opens, as the row says it on top, or null. */
	@Override
	@Nullable
	public String heading() {
		OpenedFrom now = from;
		if (now == null || !canStep()) {
			return null;
		}
		String label = now.label() != null ? now.label() : "";
		return switch (now.kind()) {
			case RECENT -> activity.getString(R.string.nav_recent);
			case ALL -> activity.getString(R.string.nav_all_shaders);
			case SEARCH -> activity.getString(R.string.step_search, label);
			case EXPLORE -> label.isEmpty()
					? activity.getString(R.string.nav_explore)
					: label;
			case FOLDER -> label;
		};
	}

	@Override
	public void toggle() {
		if (shown) {
			close();
		} else if (canStep()) {
			show();
		}
	}

	@Override
	public void close() {
		if (shown) {
			hide();
			host.changed();
		}
	}

	/**
	 * A touch on the window: it closes the row only where it is on the
	 * code, below the bar that holds the name and not on the row itself.
	 */
	void onTouch(@NonNull MotionEvent event, boolean codeShown) {
		if (!shown || event.getActionMasked() != MotionEvent.ACTION_DOWN) {
			return;
		}
		int[] at = new int[2];
		view.getLocationOnScreen(at);
		float x = event.getRawX();
		float y = event.getRawY();
		boolean overRow = x >= at[0] && x < at[0] + view.getWidth() &&
				y >= at[1] && y < at[1] + view.getHeight();
		if (y >= at[1] && Steps.closesOnTouch(overRow, codeShown)) {
			close();
		}
	}

	void destroy() {
		destroyed = true;
		handler.removeCallbacksAndMessages(null);
	}

	// What the open shader and its list say now: the row follows it.
	// another: the shader is another one, so the row stands on it.
	private void update(boolean another) {
		OpenedFrom.Entry now = open;
		if (now == null) {
			return;
		}
		OpenedFrom incoming = given != null ? given : runs ? folderOf(now)
				: null;
		if (incoming == null || !incoming.equals(from)) {
			pictures.clear();
			asked.clear();
			from = incoming;
		}
		left = incoming != null ? incoming.left(incoming.read(known(
				incoming)), now) : List.of();
		if (reopenFor != null && !reopenFor.equals(file)) {
			reopenFor = null;
		}
		if (!canStep()) {
			hide();
		} else if (reopenFor != null) {
			reopenFor = null;
			show();
		} else if (shown && another) {
			render();
			centre(false);
		} else if (shown) {
			render();
		}
		host.changed();
	}

	// What the drawer read last of the places the list lies in.
	private static Map<String, Contents> known(
			@NonNull OpenedFrom incoming) {
		Map<String, Contents> known = new HashMap<>();
		for (OpenedFrom.Entry entry : incoming.entries()) {
			if (!known.containsKey(entry.key())) {
				known.put(entry.key(), Kept.of(entry.key()).known);
			}
		}
		return known;
	}

	// The shaders of the folder a shader opened from no list lies in.
	@Nullable
	private OpenedFrom folderOf(@NonNull OpenedFrom.Entry now) {
		return Steps.ofFolder(now.key(), Kept.of(now.key()).known, now,
				activity.getString(R.string.app_name),
				!ShaderEditorApp.preferences.sortByLastModification());
	}

	private void show() {
		// The files may have changed since the row was last shown.
		OpenedFrom now = from;
		if (now != null && open != null) {
			left = now.left(now.read(known(now)), open);
		}
		if (!canStep()) {
			hide();
			host.changed();
			return;
		}
		shown = true;
		// A shader may have run since and have a picture now.
		asked.clear();
		// The code's keyboard does not stay over the row, as it does not
		// over the drawer; the caret stays where it is.
		SoftKeyboard.hide(activity, view);
		view.setVisibility(View.VISIBLE);
		back.setEnabled(true);
		render();
		centre(true);
		host.changed();
	}

	private void hide() {
		boolean focused = shown && list.hasFocus();
		shown = false;
		view.setVisibility(View.GONE);
		back.setEnabled(false);
		if (focused) {
			host.focusName();
		}
	}

	// A tap on a tile opens its shader as the drawer does and leaves the
	// row as it is: the shader that is shown moves it.
	private void step(@NonNull Item item) {
		OpenedFrom now = from;
		for (int at = 0; at < items.size(); ++at) {
			if (items.get(at) == item) {
				OpenedFrom.Entry entry = tiles.get(at);
				if (now != null && !entry.equals(open)) {
					host.open(entry, now);
				}
				return;
			}
		}
	}

	// The tiles as they are now. It never scrolls: pictures that come in
	// while the row is swiped must not take the place away.
	private void render() {
		OpenedFrom now = from;
		OpenedFrom.Entry here = open;
		if (now == null || here == null) {
			return;
		}
		String loading = others != null ? others.loading() : null;
		heading.setText(loading != null ? loading : heading());
		// A shader hidden goes, unless it is the one open.
		tiles = new ArrayList<>();
		Map<OpenedFrom.Entry, Row> theirs = new HashMap<>();
		for (OpenedFrom.Entry entry : left) {
			boolean other = others != null &&
					entry.key().equals(Others.PLACE);
			if (other && !entry.equals(here) &&
					others.isHidden(entry.path())) {
				continue;
			}
			tiles.add(entry);
			if (other) {
				theirs.put(entry, others.row(entry.path()));
			}
		}
		items = Steps.items(tiles, here, pictures, theirs,
				activity.getString(R.string.nav_in_folder),
				now.kind() != OpenedFrom.Kind.FOLDER);
		codeShown(host.codeShown());
		// A keyboard's or a screen reader's focus stays on its tile when
		// the tiles are set again, as for a picture that came.
		View held = list.getFocusedChild();
		int heldAt = held != null ? list.getChildAdapterPosition(held) : -1;
		adapter.setItems(items, false, null);
		if (heldAt >= 0) {
			list.post(() -> {
				View child = layout.findViewByPosition(heldAt);
				if (shown && child != null && !child.hasFocus()) {
					focus(child);
				}
			});
		}
		read(tiles.indexOf(here));
	}

	// The running tile in the middle, once the row has its width, also
	// where it is the first or the last: the list has as much room beside
	// its tiles as the middle leaves. There TalkBack and a keyboard start.
	private void centre(boolean focus) {
		int at = tiles.indexOf(open);
		list.post(() -> {
			if (!shown || at < 0) {
				return;
			}
			int side = Math.max(0, (list.getWidth() - tileWidth) / 2);
			list.setPadding(side, list.getPaddingTop(), side,
					list.getPaddingBottom());
			if (focus) {
				View child = layout.findViewByPosition(at);
				if (child != null) {
					child.post(() -> focus(child));
				} else {
					// It takes it when it is laid out for the scroll.
					focusAt = at;
				}
			}
			layout.scrollToPositionWithOffset(at, 0);
		});
	}

	private void focus(@NonNull View child) {
		if (shown) {
			child.requestFocus();
			child.performAccessibilityAction(
					AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null);
		}
	}

	// The pictures of the tiles around at, which are not read yet, off the
	// main thread.
	private void read(int at) {
		List<OpenedFrom.Entry> want = new ArrayList<>();
		for (int i = Math.max(0, at - AROUND); i < Math.min(tiles.size(),
				at + AROUND + 1); ++i) {
			// Those of other people are loaded while their tiles are shown.
			if (!tiles.get(i).key().equals(Others.PLACE) &&
					asked.add(tiles.get(i))) {
				want.add(tiles.get(i));
			}
		}
		if (want.isEmpty()) {
			return;
		}
		OpenedFrom of = from;
		FolderSource.LOOKS.execute(() -> {
			Map<OpenedFrom.Entry, byte[]> read = new HashMap<>();
			for (OpenedFrom.Entry entry : want) {
				ProjectPath path = ProjectPath.parse(entry.path()).value();
				byte[] png = path != null
						? looks.of(entry.key()).listed().picture(path)
						: null;
				if (png != null) {
					read.put(entry, png);
				}
			}
			handler.post(() -> {
				if (!destroyed && of == from && !read.isEmpty()) {
					pictures.putAll(read);
					if (shown) {
						render();
					}
				}
			});
		});
	}
}
