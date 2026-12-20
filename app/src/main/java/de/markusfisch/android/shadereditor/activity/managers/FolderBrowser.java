package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.Handler;
import android.os.Parcelable;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.os.BundleCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.graphics.OldPlaceholder;
import de.markusfisch.android.shadereditor.navigation.Crumb;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Recent;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Source;
import de.markusfisch.android.shadereditor.navigation.Tap;
import de.markusfisch.android.shadereditor.project.Library;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Previews;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;
import de.markusfisch.android.shadereditor.provider.UserFilesProvider;
import de.markusfisch.android.shadereditor.service.ShaderWallpaperService;
import de.markusfisch.android.shadereditor.widget.Breadcrumbs;

/**
 * One column of levels, the path to the level shown on top: folders go
 * in, the path goes up. It is the same list wherever folders are shown;
 * its host says what else a tap does and what stands around it. Call it
 * on the main thread.
 */
final class FolderBrowser {
	interface Host {
		/** Show listing, what level lists now, through adapter. */
		void onListed(@NonNull NavigationAdapter adapter,
				@NonNull Level level, @NonNull Listing listing);

		/** The top is gone to: its counts are to be read again. */
		void onTop();

		/** A row was tapped that neither goes in nor shows more. */
		void onTap(@NonNull Item item);

		void onLongPress(@NonNull Item item, @NonNull View view);

		/** A way out was chosen that is more than to read on or again. */
		void onNotice(@NonNull Notice.Action action);
	}

	private static final String LEVEL = "level";
	private static final String SCROLL = "scroll";
	private static final String PAGES = "pages";
	private static final long SLIDE_MILLIS = 200;

	private final Context context;
	private final ProjectHolds holds;
	private final Projects projects;
	private final Executor listings;
	private final Handler handler;
	private final StorageRoot storageRoot;
	private final LibraryRoot libraryRoot;
	@Nullable
	private final FolderSource.Opener opener;
	@Nullable
	private final FolderSource.Actor actor;
	// The lists of Community, in the examples, or null without them.
	@Nullable
	private final CommunitySource community;
	// What a list of Community said of itself last, or null.
	@Nullable
	private String said;
	private final Host host;
	private final Breadcrumbs path;
	private final View readOnly;
	private final TextView subtitle;
	private final View lists;
	// The images of the folder shown, read small for its rows.
	private final ImageFaces imageFaces;
	private final LruCache<byte[], Bitmap> bitmaps =
			NavigationAdapter.bitmaps();

	// The list in view and the one the next level slides in with.
	private RecyclerView list;
	private RecyclerView nextList;
	private Level level = Level.TOP;
	private Listing listing;
	// The folder opened before whose levels are shown, or null.
	@Nullable
	private FolderSource folder;
	// Where the list was scrolled to before a rotation or a search, until
	// it is listed again.
	@Nullable
	private Parcelable pendingScroll;
	// Finds files below the level, or null where nothing is searched.
	@Nullable
	private final GoToFile search;
	// Whether the list shows what it found, and where the level's was
	// scrolled to before.
	private boolean finding;
	@Nullable
	private Parcelable scrollBefore;
	// The row found that was tapped, until the project of its level is
	// open.
	@Nullable
	private Item tapped;

	/**
	 * @param view   holds the path and the lists
	 * @param opener opens the files of the folders in the editor, or null
	 * @param actor  does what the menus of the rows offer, or null
	 * @param community lists the levels of Community, or null
	 */
	FolderBrowser(@NonNull View view, @NonNull ProjectHolds holds,
			@NonNull Executor listings, @NonNull Handler handler,
			@NonNull StorageRoot storageRoot,
			@NonNull LibraryRoot libraryRoot,
			@Nullable FolderSource.Opener opener,
			@Nullable FolderSource.Actor actor,
			@Nullable CommunitySource community, @NonNull Host host) {
		context = view.getContext();
		this.holds = holds;
		projects = holds.projects();
		this.listings = listings;
		this.handler = handler;
		this.storageRoot = storageRoot;
		this.libraryRoot = libraryRoot;
		this.opener = opener;
		this.actor = actor;
		this.community = community;
		this.host = host;
		imageFaces = new ImageFaces(context, projects.sessions());
		path = view.findViewById(R.id.navigation_path);
		readOnly = view.findViewById(R.id.navigation_read_only);
		subtitle = view.findViewById(R.id.navigation_subtitle);
		lists = view.findViewById(R.id.navigation_lists);
		list = initList(R.id.navigation_list);
		nextList = initList(R.id.navigation_list_next);
		search = view.findViewById(R.id.navigation_search) != null
				? new GoToFile(view, holds, handler, this)
				: null;
		if (community != null) {
			community.setChanged(this::communityChanged);
		}
	}

	private void communityChanged() {
		if (level.community() == null) {
			return;
		}
		refresh();
		String state = community.state();
		if (state != null && !state.equals(said)) {
			list.announceForAccessibility(state);
		}
		said = state;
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
		if (level.community() != null) {
			state.putInt(PAGES, community.pages());
		}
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
		if (restored != null && restored.community() != null) {
			if (community != null) {
				community.setPages(state.getInt(PAGES));
			} else {
				restored = Level.root(restored.key());
			}
		}
		if (restored != null) {
			level = restored;
			pendingScroll = BundleCompat.getParcelable(state, SCROLL,
					Parcelable.class);
			if (search != null) {
				search.restore(state);
			}
		}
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

	/** Whether the field to search with is in the header's place. */
	boolean isSearching() {
		return search != null && search.isOpen();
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

	/** The places that are searched with the level. */
	@NonNull
	List<Row> places() {
		return isTop() ? storageRoot.mounts() : List.of();
	}

	void toTop() {
		pendingScroll = null;
		list.scrollToPosition(0);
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
		Item.Place at = Item.Place.of(level, row.key(), mounts());
		go(at.level());
		tapped = new Item(null, new Row(at.key(), row.kind(), row.picture(),
				row.name(), null, row.changed(), null, row.marks(),
				row.actions()), false, row.marks(), Tap.of(row.kind(), false));
		tapWhenOpen();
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

	// Slides the next level in from the side it lies on; a level
	// beside this one, or one shown while the list is not in view, just
	// replaces it.
	void go(@NonNull Level to) {
		Level from = outer(level);
		to = outer(at(to));
		if (search != null && search.close()) {
			pendingScroll = null;
		}
		finding = false;
		tapped = null;
		int direction = to.isBelow(from) ? 1 : from.isBelow(to) ? -1 : 0;
		if (to.equals(Level.TOP)) {
			if (!from.equals(to)) {
				// Its counts are what storage has, as a folder's rows are:
				// files may have gone, here or elsewhere, since they were
				// read.
				host.onTop();
			}
			String storage = projects.storageKey();
			to = storage != null ? Level.root(storage) : to;
		}
		level = to;
		if (folder != null && !folder.key().equals(to.key())) {
			folder.close();
			folder = null;
		} else if (folder != null) {
			folder.keep(to);
		}
		// What the level left wanted is not read any more.
		imageFaces.stop();
		said = null;
		if (to.community() != null) {
			community.enter(to);
		} else if (community != null) {
			community.leave();
		}
		listing = list(to);
		list.animate().cancel();
		nextList.animate().cancel();
		list.setTranslationX(0);
		nextList.setTranslationX(0);
		nextList.setVisibility(View.GONE);
		if (direction == 0 || !lists.isShown()) {
			show();
			list.scrollToPosition(0);
			return;
		}
		RecyclerView out = list;
		list = nextList;
		nextList = out;
		show();
		list.scrollToPosition(0);
		int width = lists.getWidth();
		list.setTranslationX(direction * width);
		list.setVisibility(View.VISIBLE);
		list.animate().translationX(0).setDuration(SLIDE_MILLIS);
		out.animate().translationX(-direction * width)
				.setDuration(SLIDE_MILLIS)
				.withEndAction(() -> {
					out.setVisibility(View.GONE);
					out.setTranslationX(0);
				});
	}

	/** Where the file at path of the folder with key is listed. */
	@NonNull
	Item.Place place(@NonNull String key, @NonNull ProjectPath path) {
		Projects.Shown at = projects.shown(key, path);
		return Item.Place.file(at.id(), at.path().toString());
	}

	/** The level of the folder of level where it is listed. */
	@NonNull
	Level at(@NonNull Level level) {
		var inside = ProjectPath.parse(level.path() + "/-");
		return level.path() != null && inside.isSuccess()
				? place(level.key(), inside.value()).level()
				: level;
	}

	/** The parts of the path to level, which need not be shown. */
	@NonNull
	List<Crumb> path(@NonNull Level level) {
		if (level.community() != null) {
			List<Crumb> crumbs = new ArrayList<>(path(level.up()));
			crumbs.add(new Crumb(community.title(level), level));
			return crumbs;
		}
		String key = level.key();
		return Crumb.path(level, UserFilesProvider.TITLE,
				key == null || key.equals(projects.storageKey())
						? null
						: name(key));
	}

	@NonNull
	private String name(@NonNull String key) {
		if (folder != null && folder.key().equals(key) &&
				!folder.name().isEmpty()) {
			return folder.name();
		}
		Recent known = storageRoot.find(key);
		return known != null
				? known.name()
				: projects.isLibrary(key) ? Library.FOLDER : "";
	}

	/** The source of the level shown, which is not the top. */
	@NonNull
	Source at() {
		Level shown = level;
		return source(shown, shown.key());
	}

	@NonNull
	private Source source(@NonNull Level level, @NonNull String key) {
		return level.community() != null
				? community.at(level, () -> source(key).at(Level.root(key)))
				: source(key).at(level);
	}

	/** Takes the session of the examples, or null when there is none. */
	void setExamples(@Nullable String key) {
		if (community == null) {
			return;
		}
		community.setExamples(key);
		if (folder != null && folder.key().equals(key)) {
			folder.setDecoration(community);
		}
	}

	/** The source of the folder with key, whose levels are shown now. */
	@NonNull
	FolderSource source(@NonNull String key) {
		if (folder == null || !folder.key().equals(key)) {
			closeFolder();
			folder = new FolderSource(context, holds, listings, handler,
					key, storageRoot, opener, actor,
					// Asked where it is known, not of what the drawer
					// was told so far: a level listed before the start
					// told it is the library's all the same.
					looks(key),
					() -> {
				if (folder != null && folder.key().equals(level.key())) {
					refresh();
				}
			});
			folder.setDecoration(projects.isLibrary(key)
					? libraryRoot
					: key.equals(projects.storageKey())
					? storageRoot
					: community != null && community.isExamples(key)
					? community
					: null);
		}
		return folder;
	}

	/** Lets the folder go: shown again, it opens anew. */
	void closeFolder() {
		if (folder != null) {
			folder.close();
			folder = null;
			imageFaces.stop();
		}
	}

	/**
	 * The library's session is key: a level of it listed before that was
	 * known lists it as the library from now on.
	 */
	void setLibrary(@NonNull String key) {
		if (folder != null && folder.key().equals(key)) {
			folder.setLooks(looks(key, true));
			folder.setDecoration(libraryRoot);
		}
	}

	/** The storage's session is key, or cannot be kept when null. */
	void setStorage(@Nullable String key) {
		if (folder != null && folder.key().equals(key)) {
			folder.setDecoration(storageRoot);
		}
		if (level.equals(Level.TOP)) {
			go(level);
		}
	}

	void destroy() {
		if (search != null) {
			search.destroy();
		}
		if (community != null) {
			community.destroy();
		}
		closeFolder();
		imageFaces.destroy();
	}

	@NonNull
	static NavigationAdapter adapter(@NonNull RecyclerView list) {
		return (NavigationAdapter) list.getAdapter();
	}

	// The root of the app's own storage is the top.
	@NonNull
	private Level outer(@NonNull Level level) {
		String storage = projects.storageKey();
		return storage != null && level.equals(Level.root(storage))
				? Level.TOP
				: level;
	}

	@NonNull
	private Listing list(@NonNull Level level) {
		Order order = ShaderEditorApp.preferences.sortByLastModification()
				? Order.CHANGED
				: Order.BY_NAME;
		return level.key() == null
				? storageRoot.list(order)
				: source(level, level.key()).list(order);
	}

	private void show() {
		path.show(path(level), this::go);
		readOnly.setVisibility(listing.readOnly() ? View.VISIBLE : View.GONE);
		subtitle.setText(listing.subtitle());
		((View) subtitle.getParent()).setVisibility(
				listing.subtitle() == null ? View.GONE : View.VISIBLE);
		adapter(list).setQuery(finding ? search.query() : null);
		host.onListed(adapter(list), level, listing);
		tapWhenOpen();
		// Back where it was before a rotation, once there is something
		// to scroll: not on the empty list of a folder still read.
		Notice notice = listing.notice();
		if (pendingScroll != null && listing.size() > 0 && (notice == null ||
				notice.kind() != Notice.Kind.READING) &&
				(search == null || !search.isSettling())) {
			RecyclerView.LayoutManager layout = list.getLayoutManager();
			if (layout != null) {
				layout.onRestoreInstanceState(pendingScroll);
			}
			pendingScroll = null;
		}
	}

	@NonNull
	private RecyclerView initList(int id) {
		RecyclerView recyclerView = lists.findViewById(id);
		recyclerView.setLayoutManager(new LinearLayoutManager(context));
		NavigationAdapter adapter = new NavigationAdapter(bitmaps,
				new NavigationAdapter.Listener() {
					@Override
					public void onTap(@NonNull Item item) {
						switch (item.tap()) {
							case ENTER -> go(item.row().enters());
							case MORE -> {
								if (finding) {
									search.more();
								} else if (level.community() != null) {
									community.more();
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
					public void onLongPress(@NonNull Item item,
							@NonNull View view) {
						host.onLongPress(item, view);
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
						} else if (finding &&
								action == Notice.Action.SEARCH_ALL) {
							search.widen();
						} else if (finding) {
							search.again();
						} else if (level.community() != null) {
							community.again();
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
		recyclerView.setAdapter(adapter);
		if (community != null) {
			keepStill(recyclerView);
		}
		return recyclerView;
	}

	// A list of Community is not replaced under a finger.
	private void keepStill(@NonNull RecyclerView shown) {
		shown.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@NonNull RecyclerView view, int dx,
					int dy) {
				if (dy != 0) {
					touched(view);
				}
			}
		});
		shown.addOnItemTouchListener(
				new RecyclerView.SimpleOnItemTouchListener() {
					@Override
					public boolean onInterceptTouchEvent(
							@NonNull RecyclerView view,
							@NonNull MotionEvent event) {
						touched(view);
						return false;
					}
				});
	}

	private void touched(@NonNull RecyclerView view) {
		if (view == list && level.community() != null) {
			community.touched();
		}
	}

	// Whether the rows are those of a list of Community.
	private boolean showsCommunity() {
		return level.community() != null && !finding;
	}

	// The images rows of the folder shown stand for, read small.
	@NonNull
	private NavigationAdapter.Images images() {
		return new NavigationAdapter.Images() {
			@Nullable
			@Override
			public Bitmap image(@NonNull Row row) {
				if (showsCommunity()) {
					return community.picture(row);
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
				if (showsCommunity()) {
					community.want(row, ready);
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

			@Override
			public void unwant(@NonNull Row row) {
				if (community != null) {
					community.unwant(row);
				}
				String id = imageId(row);
				if (id != null) {
					imageFaces.unwant(id);
				}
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
	// names: the pictures of its shaders, and for the library, of
	// library, the file the wallpaper shows. Read off the main thread.
	@NonNull
	FolderSource.Looks looks(@NonNull String key) {
		return looks(key, projects.isLibrary(key));
	}

	@NonNull
	private FolderSource.Looks looks(@NonNull String key, boolean library) {
		Context app = context.getApplicationContext();
		return new FolderSource.Looks() {
			@Nullable
			@Override
			public byte[] picture(@NonNull ProjectPath path) {
				Previews previews = projects.previews(key);
				Previews.Picture picture = previews != null
						? previews.get(path)
						: null;
				return picture != null
						? OldPlaceholder.real(app, picture.png())
						: null;
			}

			@Nullable
			@Override
			public ProjectPath wallpaper() {
				// Only while the system shows this app's wallpaper.
				return library && ShaderWallpaperService.isActive(app)
						? projects.library().wallpaperFile(
								projects.wallpaper().current(),
								ShaderEditorApp.preferences
										.getWallpaperShader())
						: null;
			}
		};
	}
}
