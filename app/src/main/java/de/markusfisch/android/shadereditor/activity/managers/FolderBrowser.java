package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcelable;
import android.util.LruCache;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.CodeSearch;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.navigation.TagWords;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.navigation.Tiles;
import de.markusfisch.android.shadereditor.project.Copies;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.project.Shot;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.LiveWallpaper;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.Breadcrumbs;
import de.markusfisch.android.shadereditor.widget.KeptFocusLayout;
import de.markusfisch.android.shadereditor.widget.PageRows;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * One column of levels, the path to the level shown on top: folders go
 * in, the path goes up. It is the same list wherever folders are shown;
 * its host says what else a tap does and what stands around it. Call it
 * on the main thread.
 */
final class FolderBrowser {
	interface Host {
		/** The level shown from now on is to. */
		default void onGo(@NonNull Level to) {
		}

		/** What was tapped before does not open anymore. */
		default void onForgetTap() {
		}

		/** Show listing, what level lists now, through adapter. */
		void onListed(@NonNull NavigationAdapter adapter,
				@NonNull Level level, @NonNull Listing listing);

		/** The top is gone to: its counts are to be read again. */
		void onTop();

		/** A row was tapped that neither goes in nor shows more. */
		void onTap(@NonNull Item item);

		/** What the folders of the folder opened hold was read anew. */
		default void onContents() {
		}

		/**
		 * Whether its levels are shown in pictures, with what the folders
		 * hold: the drawer's.
		 */
		default boolean showsPictures() {
			return false;
		}

		/** The order of a level of Explore was tapped at view. */
		default void onOrder(@NonNull View view) {
		}

		/** A way out was chosen that is more than to read on or again. */
		void onNotice(@NonNull Notice.Action action);
	}

	private static final String LEVEL = "level";
	private static final String SCROLL = "scroll";
	private static final String LINES = "navigationWords";
	private static final String SHOWN = "shown_of_all";
	private static final long SLIDE_MILLIS = 200;

	private final Context context;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Executor listings;
	private final Handler handler;
	private final StorageRoot storageRoot;
	private final LibraryRoot libraryRoot;
	// The shaders of other people in Explore, or null where none are.
	@Nullable
	private OtherShaders others;
	// Puts a repository's address under the path, or null.
	@Nullable
	private GitDrawer git;
	@Nullable
	private final FolderSource.Opener opener;
	private final Host host;
	private final Breadcrumbs path;
	// Where the line of words of each level was scrolled to.
	private final Bundle lines = new Bundle();
	private final View readOnly;
	private final TextView subtitle;
	private final TextView lineAction;
	// Null where the path has no header of its own, as in the chooser.
	private final View header;
	private final View hairline;
	private final View lists;
	// What the lists are part of in the open sheet, or null.
	@Nullable
	private final SheetPage page;
	// The images of the folder shown, read small for its rows.
	private final ImageFaces imageFaces;
	private final LruCache<NavigationAdapter.Decoded, Bitmap> bitmaps =
			NavigationAdapter.bitmaps();

	// The list in view and the one the next level slides in with.
	private RecyclerView list;
	private RecyclerView nextList;
	private Level level = Level.TOP;
	private Listing listing;
	// The folder gone up from, until its row is listed: the list is
	// scrolled to it, and keys stand on it.
	@Nullable
	private Level left;
	// The folder opened before whose levels are shown, or null.
	@Nullable
	private FolderSource folder;
	// The examples' source, read before they are entered and kept after
	// they are left, or null.
	@Nullable
	private FolderSource kept;
	// Where the list was scrolled to before a rotation or a search, until
	// it is listed again.
	@Nullable
	private Parcelable pendingScroll;
	// The key of a row to bring into sight once it is listed.
	@Nullable
	private String coming;
	// Whether the list was dragged since a row was last asked for.
	private boolean dragged;
	// Finds files below the level, or null where nothing is searched.
	@Nullable
	private final GoToFile search;
	// Whether the list shows what it found, and where the level's was
	// scrolled to before.
	private boolean finding;
	private boolean restored;
	// How many of all shaders showed then, which the place in them needs.
	private int restoredShown;
	@Nullable
	private Parcelable scrollBefore;
	// The row found that was tapped, until the project of its level is
	// open.
	@Nullable
	private Item tapped;
	private int taps;
	// The search the tapped row was found by, until it is taken.
	@Nullable
	private OpenedFrom foundIn;
	@Nullable
	private CodeSearch.Place landing;

	/**
	 * @param view   holds the path and the lists
	 * @param opener opens the files of the folders in the editor, or null
	 */
	FolderBrowser(@NonNull View view, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull StorageRoot storageRoot,
			@NonNull LibraryRoot libraryRoot,
			@Nullable FolderSource.Opener opener,
			@NonNull Host host) {
		header = view.findViewById(R.id.navigation_header);
		hairline = view.findViewById(R.id.navigation_hairline);
		context = view.getContext();
		this.holds = holds;
		projects = holds.projects();
		this.listings = listings;
		this.handler = handler;
		this.storageRoot = storageRoot;
		this.libraryRoot = libraryRoot;
		this.opener = opener;
		this.host = host;
		imageFaces = new ImageFaces(context, projects.sessions());
		path = view.findViewById(R.id.navigation_path);
		readOnly = view.findViewById(R.id.navigation_read_only);
		subtitle = view.findViewById(R.id.navigation_subtitle);
		lineAction = view.findViewById(R.id.navigation_line_action);
		lists = view.findViewById(R.id.navigation_lists);
		page = view instanceof SheetPage sheet ? sheet : null;
		list = initList(R.id.navigation_list);
		nextList = initList(R.id.navigation_list_next);
		search = page != null
				? new GoToFile(page, holds, handler, this)
				: null;
	}

	/** Takes what lists the shaders of other people in Explore. */
	void setOthers(@Nullable OtherShaders others) {
		this.others = others;
	}

	void setGit(@Nullable GitDrawer git) {
		this.git = git;
	}

	@Nullable
	OtherShaders others() {
		return others;
	}

	/** The session of the examples, which list them too, is key. */
	void setExamples(@Nullable String key) {
		if (others != null && !others.isIn(key)) {
			others.setExamples(key);
			// A level kept from before the places were known.
			level = shown(level);
			if (folder != null && folder.key().equals(key)) {
				folder.setDecoration(others);
			}
		}
	}

	@NonNull
	Level level() {
		return level;
	}

	/** What the level lists, or null before it is listed first. */
	Listing listing() {
		return listing;
	}

	/** The folder whose levels are shown, or null at a top without one. */
	@Nullable
	FolderSource folder() {
		return folder;
	}

	// The examples' source may have read before their pictures were there,
	// or before the wallpaper was what it is.
	void examplesAgain() {
		if (kept != null) {
			kept.readAll();
		}
		if (folder != null && folder != kept && folder.isExamples()) {
			folder.readAll();
		}
	}

	@NonNull
	RecyclerView list() {
		return list;
	}

	@NonNull
	ImageFaces imageFaces() {
		return imageFaces;
	}

	void save(@NonNull Bundle state) {
		state.putString(LEVEL, level.name());
		state.putParcelable(SCROLL, scroll());
		state.putBundle(LINES, lines);
		state.putInt(SHOWN, folder != null ? folder.shownOfAll()
				: restoredShown);
		if (search != null) {
			search.save(state);
		}
	}

	@Nullable
	private Parcelable scroll() {
		RecyclerView.LayoutManager layout = list.getLayoutManager();
		return pendingScroll != null || layout == null
				? pendingScroll
				: layout.onSaveInstanceState();
	}

	/**
	 * Takes the level that was saved, listed with the next
	 * {@link #refresh()}, scrolled to where it was once it is read.
	 */
	void restore(@NonNull Bundle state) {
		Level restored = Level.of(state.getString(LEVEL));
		// The database's list, which was a level, is none any more.
		if (restored != null) {
			level = restored;
			this.restored = true;
			Bundle kept = state.getBundle(LINES);
			if (kept != null) {
				lines.putAll(kept);
			}
			restoredShown = state.getInt(SHOWN);
			pendingScroll = BundleCompat.getParcelable(state, SCROLL,
					Parcelable.class);
			if (search != null) {
				search.restore(state);
			}
		}
	}

	/**
	 * Whether the screen was made again with a level it had: whoever turned
	 * the phone looked at a place, which stays until the drawer is opened.
	 */
	boolean wasRestored() {
		return restored;
	}

	/** The drawer was opened: the place from before the turn was shown. */
	void arrived() {
		restored = false;
		adapter(list).cameIntoSight();
		adapter(nextList).cameIntoSight();
	}

	/** Whether the place it was scrolled to is still to come. */
	boolean isRestoring() {
		return pendingScroll != null;
	}

	void refresh() {
		Listing found = null;
		if (search != null && listing != null) {
			search.mount();
			found = search.found(listing);
		}
		if (found != null && !finding) {
			scrollBefore = pendingScroll == null ? scroll() : null;
		} else if (found == null && finding) {
			pendingScroll = scrollBefore;
		}
		finding = found != null;
		listing = finding ? found : list(level);
		show();
	}

	/** Takes what knows which rows are chosen. */
	void setChoice(@NonNull NavigationAdapter.Choice choice) {
		adapter(list).setChoice(choice);
		adapter(nextList).setChoice(choice);
	}

	/** Other rows are chosen now. */
	void choiceChanged() {
		adapter(list).choiceChanged();
	}

	/** Whether the field to search with is in the header's place. */
	boolean isSearching() {
		return search != null && search.isOpen();
	}

	/** Whether one goes on typing in the field after a turn. */
	boolean typeOn() {
		return search != null && search.typeOn();
	}

	/** Searches once more, as what may be listed changed. */
	void searchAgain() {
		if (isSearching()) {
			search.again();
		}
	}

	/** Ends the search; return whether there was one. */
	boolean endSearch() {
		if (search == null || !search.close()) {
			return false;
		}
		refresh();
		return true;
	}

	/** The rows among those shown that lead into folders of their own. */
	@NonNull
	List<Row> mounts() {
		return finding ? search.mounts() : List.of();
	}

	/**
	 * The places a search looks through, as rows that lead into them: the
	 * place shown, where it lies elsewhere, then the library, then Explore.
	 */
	@NonNull
	List<Row> places() {
		List<Row> places = new ArrayList<>();
		// One of the places of Explore leads into the folder of both.
		List<Row> explore = storageRoot.mounts().subList(0, 1);
		String library = projects.libraryKey();
		String shown = level.key();
		if (shown != null && !shown.equals(library) &&
				(explore.get(0).enters() == null ||
						!shown.equals(explore.get(0).enters().key()))) {
			places.add(place(shown));
		}
		places.add(place(library));
		places.addAll(explore);
		return places;
	}

	// A row that leads into the folder opened before with key, or into
	// none yet when key is null.
	@NonNull
	private static Row place(@Nullable String key) {
		return new Row("\u0000" + key, Row.Kind.FOLDER,
				Row.Picture.of(Row.Picture.Icon.FOLDER), "", null, 0,
				key != null ? Level.root(key) : null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/** Run shows, which opens a menu at a row, with the list as it is. */
	void stay(@NonNull Runnable shows) {
		((KeptFocusLayout) list.getLayoutManager()).stay(shows);
	}

	/** A row will be asked for: a drag from now on is not undone. */
	void awaits() {
		dragged = false;
	}

	/** The row with key comes into sight once it is listed here. */
	void comes(@NonNull String key) {
		if (!dragged) {
			coming = key;
		}
	}

	private void showComing() {
		NavigationAdapter rows = adapter(list);
		int at = coming != null ? rows.positionOf(coming) : -1;
		if (at >= 0) {
			((KeptFocusLayout) list.getLayoutManager())
					.goTo(rows.getItemId(at));
			coming = null;
		}
	}

	/**
	 * Scroll as far as needed to show the selected row, with its heading
	 * when both fit, and not at all when the row is in view: pinned a third
	 * down, a short list lost the heading above it off the top.
	 */
	void scrollToSelected() {
		NavigationAdapter adapter = adapter(list);
		int position = adapter.getSelectedPosition();
		if (position < 0 || page != null && !page.takesRows()) {
			return;
		}
		int heads = page != null ? SheetPage.HEADS : 0;
		LinearLayoutManager layout =
				(LinearLayoutManager) list.getLayoutManager();
		int first = layout.findFirstCompletelyVisibleItemPosition();
		int last = layout.findLastCompletelyVisibleItemPosition();
		int heading = adapter.getHeadingPosition(position) + heads;
		position += heads;
		if (first != RecyclerView.NO_POSITION && position < first &&
				position - heading <= last - first) {
			layout.scrollToPositionWithOffset(heading, 0);
		} else if (position < first || position > last) {
			// Aligned to the nearer edge, as much as it takes.
			layout.scrollToPosition(position);
		}
	}

	void toTop() {
		pendingScroll = null;
		begin(false);
	}

	// Where a level begins, and which list shows it.
	private void begin(boolean slides) {
		coming = null;
		if (page != null) {
			page.show(list, isTop(), slides);
		} else {
			list.scrollToPosition(0);
		}
	}

	/**
	 * Does what a tap on row, which was found, does in the folder it is
	 * in: that is gone to, which ends the search.
	 */
	void tap(@NonNull Row row) {
		if (row.enters() != null) {
			go(row.enters());
			return;
		}
		CodeSearch.Place found = CodeSearch.place(row.key());
		Item.Place at = placeOf(row);
		foundIn = finding ? OpenedFrom.of(OpenedFrom.Kind.SEARCH,
				search.query(), rows(), level, mounts(), at) : null;
		if (Others.id(row.key()) != null) {
			Level root = storageRoot.mounts().get(0).enters().up();
			go(others != null ? others.levelOf(root) : root);
			host.onTap(new Item(null, row, false, row.marks(),
					Tap.of(row.kind(), false)));
			return;
		}
		go(at.level());
		landing = found;
		tapped = new Item(null, new Row(at.key(), row.kind(), row.picture(),
				row.name(), null, row.changed(), null, row.marks(),
				row.actions()), false, row.marks(), Tap.of(row.kind(), false));
		tapWhenOpen();
	}

	/** Where row, which is listed, is: where a tap on it goes. */
	@NonNull
	Item.Place placeOf(@NonNull Row row) {
		// A line of code stands for its file.
		return Item.Place.of(level, CodeSearch.file(row.key()), mounts());
	}

	/** The line of code the row tapped last was of, once. */
	@Nullable
	CodeSearch.Place takeLanding() {
		CodeSearch.Place taken = landing;
		landing = null;
		return taken;
	}

	/** The search the row tapped last was found by, once. */
	@Nullable
	OpenedFrom takeFoundIn() {
		OpenedFrom taken = foundIn;
		foundIn = null;
		return taken;
	}

	/** The rows the level lists, in the order they stand. */
	@NonNull
	List<Row> rows() {
		List<Row> rows = new ArrayList<>();
		for (Listing.Section section : listing.sections()) {
			rows.addAll(section.rows());
		}
		return rows;
	}

	private void tapWhenOpen() {
		Item item = tapped;
		if (item != null && folder != null && folder.project() != null) {
			tapped = null;
			host.onTap(item);
		}
	}

	/** Whether the level shown is the top. */
	boolean isTop() {
		return outer(level).equals(Level.TOP);
	}

	// Goes into the folder of row, or runs it where it is a project that is
	// not known to be one yet, unless another tap or level came meanwhile.
	private void enter(@NonNull Row row) {
		FolderSource in = folder;
		Row.Inside inside = row.picture().inside();
		if (in == null || inside == null || inside.known()) {
			visit(row.enters());
			return;
		}
		Level from = level;
		int tap = taps;
		in.findMain(row.key(), () -> {
			if (tap != taps || !level.equals(from)) {
				return;
			}
			refresh();
			for (Row now : rows()) {
				if (now.key().equals(row.key()) && now.main() != null) {
					host.onTap(new Item(null, now, false, now.marks(),
							Tap.of(Row.Kind.SHADER, false)));
					return;
				}
			}
			visit(row.enters());
		});
	}

	/** The last tap counts: what was tapped before does not open anymore. */
	void forgetTap() {
		++taps;
		tapped = null;
		if (folder != null) {
			folder.forgetTap();
		}
		host.onForgetTap();
	}

	/** Goes to a level somebody tapped: what it lists may be asked for. */
	void visit(@NonNull Level to) {
		if (others != null && others.isIn(to.key())) {
			// The examples are on the phone: going there asks nothing.
			others.look(!Explore.EXAMPLES.equals(Explore.place(
					shown(to).path())));
		}
		go(to);
	}

	/** Goes one folder up; whether there was one. */
	boolean goUp() {
		Level up = isTop() ? null : level.up();
		if (up == null) {
			return false;
		}
		visit(up);
		return true;
	}

	// Slides the next level in from the side it lies on; a level
	// beside this one, or one shown while the list is not in view, just
	// replaces it.
	void go(@NonNull Level to) {
		if (others != null) {
			// While the level it was tapped in is still the one listed.
			others.cancel();
		}
		Level from = outer(level);
		to = shown(to);
		restored = false;
		if (search != null && search.close() || !to.equals(from)) {
			// The place is of the level left.
			pendingScroll = null;
		}
		// The focus belongs to the level shown. Read after the search,
		// which gives its own to the list.
		boolean focused = list.hasFocus() || path.hasFocus();
		finding = false;
		forgetTap();
		int direction = to.isBelow(from) ? 1 : from.isBelow(to) ? -1 : 0;
		if (to.equals(Level.TOP)) {
			if (!from.equals(to)) {
				// Its counts are what storage has, as a folder's rows are:
				// files may have gone, here or elsewhere, since they were
				// read.
				host.onTop();
			}
			String library = projects.libraryKey();
			to = library != null ? Level.root(library) : to;
		}
		left = leftBelow(level, to);
		level = to;
		host.onGo(to);
		if (folder != null && !folder.key().equals(to.key())) {
			// The one way a source is let go: the examples' stay.
			closeFolder();
		} else if (folder != null) {
			folder.enter(to);
		}
		// What the level left wanted is not read any more.
		imageFaces.stop();
		listing = list(to);
		list.animate().cancel();
		nextList.animate().cancel();
		// Where it shows now, also amid the last slide.
		int stood = lists.getTop() + Math.round(lists.getTranslationY());
		if (header != null) {
			lists.animate().cancel();
			lists.setTranslationY(0);
			cut();
		}
		list.setTranslationX(0);
		nextList.setTranslationX(0);
		nextList.setVisibility(View.GONE);
		boolean slides = direction != 0 && lists.isShown() &&
				(page == null || page.isAtList());
		RecyclerView out = list;
		if (slides) {
			list = nextList;
			nextList = out;
			list.setVisibility(View.VISIBLE);
			if (header != null) {
				grow(stood);
			}
		}
		if (focused) {
			((KeptFocusLayout) list.getLayoutManager()).hold();
		}
		show();
		begin(slides);
		if (!slides) {
			return;
		}
		int width = lists.getWidth();
		list.setTranslationX(direction * width);
		list.animate().translationX(0).setDuration(SLIDE_MILLIS);
		out.animate().translationX(-direction * width)
				.setDuration(SLIDE_MILLIS)
				.withEndAction(() -> {
					out.setVisibility(View.GONE);
					out.setTranslationX(0);
					if (page != null) {
						page.stands();
					}
				});
	}

	// The folder in to that from is in, or is: null unless from is below.
	@Nullable
	private Level leftBelow(@NonNull Level from, @NonNull Level to) {
		for (Level at = from; at.up() != null; at = at.up()) {
			if (outer(at.up()).equals(outer(to))) {
				return at;
			}
		}
		return null;
	}

	private void showLeft() {
		if (left == null || pendingScroll != null) {
			return;
		}
		for (Row row : rows()) {
			if (row.enters() != null && shown(row.enters()).equals(left)) {
				NavigationAdapter rows = adapter(list);
				int at = rows.positionOf(row.key());
				if (at >= 0) {
					((KeptFocusLayout) list.getLayoutManager())
							.goTo(rows.getItemId(at));
					left = null;
				}
				return;
			}
		}
		// Read, and without it: a later listing must not jump to it.
		if (isRead()) {
			left = null;
		}
	}

	// Whether the listing is all of the level, not what is there so far.
	private boolean isRead() {
		Notice notice = listing.notice();
		return (notice == null || notice.kind() != Notice.Kind.READING) &&
				(folder == null || !folder.awaitsRows(level)) &&
				(others == null || !others.isReading(level)) &&
				(search == null || !search.isSettling());
	}

	// What the next level adds to the header, a line under the path, or
	// takes from it comes with the slide: what is under the header goes from
	// where it stood, and the header is cut there.
	private void grow(int from) {
		OneShotPreDrawListener.add(lists, () -> {
			lists.setTranslationY(from - lists.getTop());
			lists.animate().translationY(0).setDuration(SLIDE_MILLIS)
					.setUpdateListener(at -> cut());
			cut();
		});
	}

	private void cut() {
		int by = Math.round(lists.getTranslationY());
		hairline.setTranslationY(by);
		header.setClipBounds(by < 0
				? new Rect(0, 0, header.getWidth(), header.getHeight() + by)
				: null);
	}

	/** The parts of the path to level, which need not be shown. */
	@NonNull
	List<Crumb> path(@NonNull Level level) {
		String key = level.key();
		List<Crumb> crumbs = Crumb.path(level, UserFilesProvider.TITLE,
				key == null || projects.isLibrary(key)
						? null
						: name(key),
				context.getString(R.string.nav_all_shaders));
		for (int i = 0; folder != null && folder.key().equals(key) &&
				i < crumbs.size(); ++i) {
			Level at = crumbs.get(i).level();
			String called = folder.called(at.path());
			if (called != null) {
				crumbs.set(i, new Crumb(called, at));
			}
		}
		if (others != null && others.isIn(key)) {
			for (int i = 0; i < crumbs.size(); ++i) {
				Crumb crumb = crumbs.get(i);
				String path = crumb.level().path();
				int name = Explore.EXAMPLES.equals(path)
						? R.string.nav_examples
						: Explore.COMMUNITY.equals(path)
						? R.string.nav_community
						: (Explore.COMMUNITY + "/" + Explore.KEPT).equals(path)
						? R.string.nav_kept
						: 0;
				String below = Explore.below(path);
				if (WordLine.isLevel(below)) {
					List<String> chosen = WordLine.chosen(below);
					crumbs.set(i, new Crumb(TagWords.name(
							chosen.get(chosen.size() - 1),
							TagWords.language(Locale.getDefault())),
							crumb.level()));
				}
				if (name != 0) {
					crumbs.set(i, new Crumb(context.getString(name),
							crumb.level()));
				}
			}
		}
		return crumbs;
	}

	@NonNull
	private String name(@NonNull String key) {
		if (folder != null && folder.key().equals(key) &&
				!folder.name().isEmpty()) {
			return folder.name();
		}
		Recent known = storageRoot.find(key);
		return known != null ? known.name() : "";
	}

	/**
	 * Reads the examples' root before it is shown: they are kept as long
	 * as the drawer lives, so that entering them again shows what was
	 * read.
	 */
	void warm(@NonNull String key) {
		if (kept == null || !kept.key().equals(key)) {
			if (kept != null) {
				if (folder == kept) {
					folder = null;
				}
				kept.close();
			}
			kept = make(key, Level.root(key));
			kept.warm();
		}
		// A level restored before the examples were known has a source
		// that took them for a folder.
		if (folder != null && folder.key().equals(key) &&
				!folder.isExamples()) {
			closeFolder();
		}
	}

	/** The source of the folder with key, whose levels are shown now. */
	@NonNull
	FolderSource source(@NonNull String key) {
		if (folder == null || !folder.key().equals(key)) {
			closeFolder();
			if (kept != null && kept.key().equals(key)) {
				folder = kept;
				// As a source made anew is entered: again where the screen
				// was made again, so that what stood there stands.
				if (restored) {
					folder.again(level, restoredShown);
				} else {
					folder.enter(level);
				}
				return folder;
			}
			folder = make(key, level);
		}
		return folder;
	}

	/**
	 * The folder with key, open as project, for one thing done in it while
	 * another may be shown: close it after.
	 */
	@NonNull
	FolderSource beside(@NonNull String key, @NonNull OpenProject project) {
		FolderSource beside = new FolderSource(context, holds, listings,
				handler, key, storageRoot, null, looks(key), null,
				() -> {
		});
		beside.adopt(project, null, false);
		return beside;
	}

	@NonNull
	private FolderSource make(@NonNull String key, @NonNull Level at) {
		ContentsReader holdings = host.showsPictures()
				? new ContentsReader(key, host::onContents)
				: null;
		FolderSource made = new FolderSource(context, holds, listings,
				handler, key, storageRoot, opener,
				// Asked where it is known, not of what the drawer
				// was told so far: a level listed before the start
				// told it is the library's all the same.
				looks(key), holdings,
				() -> {
			if (folder != null && folder.key().equals(level.key())) {
				refresh();
			}
		});
		made.setDecoration(projects.isLibrary(key)
				? libraryRoot
				: others != null && others.isIn(key) ? others : null);
		if (restored) {
			made.again(at, restoredShown);
		} else {
			made.enter(at);
		}
		return made;
	}

	/** Lets the folder go: shown again, it opens anew. */
	void closeFolder() {
		if (folder != null) {
			// The examples stay, read.
			if (folder != kept) {
				folder.close();
			} else {
				kept.away();
			}
			folder = null;
			imageFaces.stop();
		}
	}

	/**
	 * The library's session is key: a level of it listed before that was
	 * known lists it as the library from now on, and the top lists it.
	 */
	void setLibrary(@NonNull String key) {
		if (folder != null && folder.key().equals(key)) {
			folder.setLooks(looks(key, true, null), level);
			folder.setDecoration(libraryRoot);
		}
		if (level.equals(Level.TOP)) {
			go(level);
		}
	}

	void destroy() {
		if (search != null) {
			search.destroy();
		}
		closeFolder();
		if (kept != null) {
			kept.close();
			kept = null;
		}
		imageFaces.destroy();
	}

	@NonNull
	static NavigationAdapter adapter(@NonNull RecyclerView list) {
		return (NavigationAdapter) (list.getAdapter() instanceof
				ConcatAdapter all
				? all.getAdapters().get(SheetPage.HEADS)
				: list.getAdapter());
	}

	/** Where level is shown: the examples' files in their place. */
	@NonNull
	Level shown(@NonNull Level level) {
		return outer(others != null
				? Explore.shown(level, others.examples())
				: level);
	}

	// The root of the library is the top.
	@NonNull
	private Level outer(@NonNull Level level) {
		String library = projects.libraryKey();
		return library != null && level.equals(Level.root(library))
				? Level.TOP
				: level;
	}

	@NonNull
	private Listing list(@NonNull Level level) {
		Listing listed = level.key() == null
				? storageRoot.list()
				: source(level.key()).at(level).list();
		// Before Git, whose line has signs of its own.
		showSign(null);
		return git != null
				? git.decorate(level, listed, subtitle, lineAction)
				: listed;
	}

	private void show() {
		if (page != null) {
			// Also of a level put back, before the list goes to its place.
			page.setTop(isTop());
		}
		path.show(path(level), this::visit);
		// Explore says Example, not the lock.
		readOnly.setVisibility(listing.readOnly() &&
				listing.bar() != Listing.Bar.SEARCH
				? View.VISIBLE
				: View.GONE);
		subtitle.setText(listing.subtitle());
		boolean hasLine = others != null && others.areIn(level);
		if (hasLine) {
			showSign(Explore.place(level.path()));
		}
		// Where a line can come, the room of one is kept, so that the list
		// does not move when it does. At font 1.8 and larger the words can
		// need a second one, and the list moves by it: better than cut.
		((View) subtitle.getParent()).setVisibility(
				listing.subtitle() != null
						? View.VISIBLE
						: hasLine ? View.INVISIBLE : View.GONE);
		adapter(list).setOf(Arrays.asList(folder, level));
		adapter(list).setLinePlaces(lines, level.name());
		adapter(list).setQuery(finding ? search.query() : null);
		adapter(list).setPlaceComes(pendingScroll != null);
		boolean tiles = host.showsPictures();
		adapter(list).setTiles(tiles);
		adapter(list).setOrder(tiles && hasLine
				? context.getString(OtherShaders.title(others.order(level)))
				: null);
		((GridLayoutManager) list.getLayoutManager()).setSpanCount(
				tiles && page != null ? page.perLine() : 1);
		View row = list.getFocusedChild();
		host.onListed(adapter(list), level, listing);
		// A place put back, as after a turn, goes before it.
		if (row != null && pendingScroll == null) {
			((KeptFocusLayout) list.getLayoutManager()).follow(row);
		}
		showLeft();
		showComing();
		tapWhenOpen();
		// Back where it was before a rotation, once there is something
		// to scroll: not on the empty list of a folder still read.
		if (pendingScroll != null && listing.size() > 0 && isRead()) {
			RecyclerView.LayoutManager layout = list.getLayoutManager();
			if (layout != null) {
				layout.onRestoreInstanceState(pendingScroll);
			}
			pendingScroll = null;
		}
	}

	// The sign of the place the line under the path is of.
	private void showSign(@Nullable String place) {
		subtitle.setCompoundDrawablesRelativeWithIntrinsicBounds(
				place == null
						? 0
						: Explore.EXAMPLES.equals(place)
						? R.drawable.ic_place_examples
						: R.drawable.ic_place_community, 0, 0, 0);
	}

	@NonNull
	private RecyclerView initList(int id) {
		RecyclerView recyclerView = lists.findViewById(id);
		// The place is saved here (save). A list would put back what the
		// one with its id had, which may have been the one out of view.
		recyclerView.setSaveEnabled(false);
		recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView list,
					int state) {
				// Who scrolls is not taken elsewhere afterwards.
				if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
					dragged = true;
					left = null;
					coming = null;
				}
			}
		});
		NavigationAdapter adapter = new NavigationAdapter(bitmaps,
				new NavigationAdapter.Listener() {
					@Override
					public void onTap(@NonNull Item item) {
						forgetTap();
						switch (item.tap()) {
							case ENTER -> {
								// A word of the empty search leads
								// nowhere: it is typed.
								if (finding && item.row().enters() == null) {
									search.type(item.row());
								} else {
									if (WordLine.isWord(item.row())) {
										list.announceForAccessibility(
												item.row().name());
									}
									enter(item.row());
								}
							}
							case MORE -> {
								if (finding) {
									search.more(item.row().key());
								} else if (folder != null) {
									folder.more(level);
								}
							}
							case SAY_WHY -> host.onTap(item);
							default -> {
								if (finding) {
									tap(item.row());
								} else {
									host.onTap(item);
								}
							}
						}
					}

					@Override
					public void onOrder(@NonNull View view) {
						host.onOrder(view);
					}

					@Override
					public void onEnter(@NonNull Level level) {
						visit(level);
					}

					@Override
					public void onLink() {
						if (others != null && others.areIn(level)) {
							others.showAllNew();
							refresh();
						} else {
							go(level.enter(Level.ALL));
						}
					}

					@Override
					public void onNewShader() {
						host.onNotice(Notice.Action.NEW_SHADER);
					}

					@Override
					public void onShowExamples() {
						host.onNotice(Notice.Action.EXAMPLES);
					}

					@Override
					public void onNotice(@NonNull Notice.Action action) {
						if (finding && action == Notice.Action.STOP) {
							search.stop();
						} else if (finding) {
							search.again();
						} else if (action == Notice.Action.TRY_AGAIN &&
								others != null && others.areIn(level)) {
							others.look(true);
							refresh();
						} else if (folder != null &&
								action == Notice.Action.STOP) {
							folder.stop(level);
						} else if (folder != null &&
								action == Notice.Action.TRY_AGAIN) {
							folder.reread(level);
						} else {
							host.onNotice(action);
						}
					}
				});
		adapter.setImages(images());
		// A row still there is the same one, and nothing moves.
		adapter.setHasStableIds(true);
		recyclerView.setItemAnimator(null);
		// A grid of one is the list.
		GridLayoutManager layout = page != null
				? new PageRows(recyclerView, page)
				: new KeptFocusLayout(recyclerView);
		int heads = page != null ? SheetPage.HEADS : 0;
		GridLayoutManager.SpanSizeLookup spans =
				new GridLayoutManager.SpanSizeLookup() {
					@Override
					public int getSpanSize(int position) {
						int at = position - heads;
						return at >= 0 && at < adapter.getItemCount() &&
								adapter.isTile(at)
								? 1
								: layout.getSpanCount();
					}
				};
		// Else each place is counted from the start of the list.
		spans.setSpanIndexCacheEnabled(true);
		spans.setSpanGroupIndexCacheEnabled(true);
		layout.setSpanSizeLookup(spans);
		recyclerView.setLayoutManager(layout);
		recyclerView.addItemDecoration(new TileGaps());
		if (page != null) {
			page.take(recyclerView, adapter);
			NavigationAdapter.keepRows(recyclerView);
		} else {
			recyclerView.setAdapter(adapter);
		}
		return recyclerView;
	}

	// The pictures of tiles begin and end where the words of rows do, a gap
	// between two tiles, each as wide as the others.
	private static final class TileGaps extends RecyclerView.ItemDecoration {
		@Override
		public void getItemOffsets(@NonNull Rect out, @NonNull View view,
				@NonNull RecyclerView parent,
				@NonNull RecyclerView.State state) {
			GridLayoutManager.LayoutParams at =
					(GridLayoutManager.LayoutParams) view.getLayoutParams();
			int count = ((GridLayoutManager) parent.getLayoutManager())
					.getSpanCount();
			if (count == 1 || at.getSpanSize() == count) {
				return;
			}
			int edge = parent.getResources().getDimensionPixelSize(
					R.dimen.tile_edge);
			int gap = parent.getResources().getDimensionPixelSize(
					R.dimen.tile_gap);
			int[] sides = Tiles.sides(at.getSpanIndex(), count, edge, gap);
			boolean mirrored = parent.getLayoutDirection() ==
					View.LAYOUT_DIRECTION_RTL;
			out.set(sides[mirrored ? 1 : 0], 0, sides[mirrored ? 0 : 1], gap);
		}
	}

	// The images rows of the folder shown stand for, read small.
	@NonNull
	private NavigationAdapter.Images images() {
		return new NavigationAdapter.Images() {
			@Nullable
			@Override
			public Bitmap image(@NonNull Row row) {
				if (isOther(row)) {
					return others.image(row);
				}
				ImageFaces.Small small = small(row);
				return small != null ? small.bitmap() : null;
			}

			@Nullable
			@Override
			public String size(@NonNull Row row) {
				ImageFaces.Small small = small(row);
				return small != null
						? context.getString(R.string.nav_image_size,
								small.format(), small.width(), small.height())
						: null;
			}

			@Nullable
			@Override
			public String spoken(@NonNull Row row) {
				ImageFaces.Small small = small(row);
				return small != null
						? context.getString(R.string.nav_kind_image_size,
								small.width(), small.height())
						: null;
			}

			@Override
			public void want(@NonNull Row row, @NonNull Runnable ready) {
				if (isOther(row)) {
					// The first level asks the network for nothing.
					others.want(row, ready, level.equals(Level.TOP));
					return;
				}
				String id = imageId(row);
				Item.Place at = Item.Place.of(level, row.key(), mounts());
				OpenProject project = finding
						? search.project(at.level().key())
						: folder != null ? folder.project() : null;
				var path = ProjectPath.parse(at.key());
				if (id != null && project != null && path.isSuccess()) {
					imageFaces.want(id, project, path.value(), ready);
				}
			}

			// Community counts who waits and asks again by itself.
			@Override
			public void again(@NonNull Row row, @NonNull Runnable ready) {
				if (!isOther(row)) {
					want(row, ready);
				}
			}

			@Override
			public void unwant(@NonNull Row row) {
				if (isOther(row)) {
					others.unwant(row);
					return;
				}
				String id = imageId(row);
				if (id != null) {
					imageFaces.unwant(id);
				}
			}

			private boolean isOther(@NonNull Row row) {
				return others != null && Others.id(row.key()) != null;
			}

			@Nullable
			private ImageFaces.Small small(@NonNull Row row) {
				String id = imageId(row);
				return id != null ? imageFaces.get(id) : null;
			}
		};
	}

	// An image of the folder shown, as it was when listed.
	@Nullable
	private String imageId(@NonNull Row row) {
		return folder != null
				? folder.key() + "\n" + row.key() + "\n" + row.changed()
				: null;
	}

	// What the rows of the folder opened before with key show besides
	// names: the pictures of its shaders, and which of its files the
	// wallpaper shows. Read off the main thread.
	@NonNull
	FolderSource.Looks looks(@NonNull String key) {
		return looks(key, projects.isLibrary(key), null);
	}

	@NonNull
	private FolderSource.Looks looks(@NonNull String key, boolean library,
			@Nullable Previews listed) {
		Context app = context.getApplicationContext();
		return new FolderSource.Looks() {
			@Nullable
			@Override
			public Shot picture(@NonNull ProjectPath path) {
				Previews previews = listed != null
						? listed
						: projects.previews(key);
				return previews != null ? previews.shot(path) : null;
			}

			@NonNull
			@Override
			public FolderSource.Looks listed() {
				Previews previews = projects.previews(key);
				return previews != null
						? looks(key, library, previews.listed())
						: this;
			}

			@Nullable
			@Override
			public Shown wallpaper() {
				// Only while the system shows this app's wallpaper.
				if (!ShaderWallpaperService.isActive(app)) {
					return null;
				}
				Copies copies = projects.copies(
						ShaderEditorApp.preferences.getWallpaperShader());
				return LiveWallpaper.shown(app,
						library ? copies : copies.in(key));
			}
		};
	}
}
