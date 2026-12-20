package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.graphics.Bitmap;
import android.text.format.DateUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.text.BidiFormatter;
import androidx.core.util.Consumer;
import androidx.core.util.Supplier;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.community.BuiltIn;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Face;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Order;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Source;

/**
 * The levels of Community: All shaders, By kind and the lists behind
 * them, as {@link Catalog} has them. A shader that comes with the app is
 * the example's own row and opens as it does; every other only says that
 * it cannot be opened yet. Call it on the main thread.
 */
final class CommunitySource implements FolderSource.Decoration {
	// No file name holds the character these keys start with.
	private static final String KEY = "\u0000community ";
	private static final String ALL = "all";
	private static final String KINDS = "kinds";

	// The groups of the site, in the order they are listed.
	private enum Kind {
		WALLPAPER("wallpaper", R.string.community_wallpapers,
				R.string.community_wallpapers_line),
		TOUCH("touch", R.string.community_touch,
				R.string.community_touch_line),
		TILT("tilt", R.string.community_tilt, R.string.community_tilt_line),
		SOUND("sound", R.string.community_sound,
				R.string.community_sound_line),
		CAMERA("camera", R.string.community_camera,
				R.string.community_camera_line),
		CLOCK("clock", R.string.community_clock,
				R.string.community_clock_line),
		PHONE("phone", R.string.community_phone,
				R.string.community_phone_line),
		MULTIPASS("multipass", R.string.community_multipass,
				R.string.community_multipass_line);

		private final String key;
		private final int name;
		private final int line;

		Kind(String key, int name, int line) {
			this.key = key;
			this.name = name;
			this.line = line;
		}
	}

	private final Context context;
	private final Catalog catalog;
	private final CommunityPictures pictures;
	private final Consumer<String> message;
	// The addresses of the pictures of the rows listed, by their keys.
	private final Map<String, String> squares = new HashMap<>();
	@Nullable
	private String examples;
	// How many pages were shown before the process died.
	private int pages;

	/** @param message shows a short message */
	CommunitySource(@NonNull Context context, @NonNull CommunityHold hold,
			@NonNull Consumer<String> message) {
		this.context = context;
		this.message = message;
		catalog = hold.catalog(context);
		pictures = hold.pictures(context);
	}

	/** Takes who is told that what a level lists changed. */
	void setChanged(@NonNull Runnable changed) {
		catalog.setListener(changed);
	}

	/** Takes the session of the examples, which lead into Community. */
	void setExamples(@Nullable String key) {
		examples = key;
	}

	boolean isExamples(@NonNull String key) {
		return key.equals(examples);
	}

	/** Somebody goes to level, a list of Community: the site is asked. */
	void enter(@NonNull Level level) {
		letGo();
		catalog.enter(list(level));
	}

	/** Another level than one of Community is gone to. */
	void leave() {
		letGo();
		catalog.leave();
	}

	private void letGo() {
		pages = 0;
		pictures.stop();
		squares.clear();
	}

	/** The screen goes; what it showed stays for the next one. */
	void destroy() {
		catalog.setListener(() -> {
		});
		pictures.stop();
	}

	/** How many pages are shown, to show as many again. */
	int pages() {
		return Math.max(pages, catalog.pages());
	}

	void setPages(int pages) {
		this.pages = pages;
	}

	void more() {
		catalog.more();
	}

	void again() {
		catalog.again();
	}

	/** The list was scrolled or touched: nothing moves under the finger. */
	void touched() {
		catalog.touched();
	}

	/** The name of level, as its row says it. */
	@NonNull
	String title(@NonNull Level level) {
		String list = level.community();
		if (ALL.equals(list)) {
			return context.getString(R.string.community_all);
		} else if (KINDS.equals(list)) {
			return context.getString(R.string.community_kinds);
		}
		String key = list(level);
		for (Kind kind : Kind.values()) {
			if (kind.key.equals(key)) {
				return context.getString(kind.name);
			}
		}
		return Catalog.POPULAR.equals(key)
				? context.getString(R.string.community_popular)
				: "";
	}

	// The key of the site's list, or null for the kinds.
	@Nullable
	private static String list(@NonNull Level level) {
		String list = level.community();
		return list.equals(KINDS)
				? null
				: list.equals(ALL)
				? Catalog.NEW
				: list.substring(list.indexOf('/') + 1);
	}

	/**
	 * The level of Community that is shown. What it lists is what was
	 * gone to with {@link #enter}; after the process died it is what is
	 * stored, and nobody is asked.
	 *
	 * @param files the examples' root, which opens what is built in
	 */
	@NonNull
	Source at(@NonNull Level level, @NonNull Supplier<Source> files) {
		return new Source() {
			@Override
			public Listing list(Order order) {
				return CommunitySource.this.listing(level);
			}

			@Override
			public boolean open(Row row, boolean run) {
				if (row.key().startsWith(KEY)) {
					message.accept(context.getString(
							R.string.community_not_yet));
					return false;
				}
				return files.get().open(row, run);
			}

			@Override
			public void act(Row row, Row.Action action) {
				// Its rows have no menu.
			}
		};
	}

	@NonNull
	private Listing listing(@NonNull Level level) {
		catalog.restore(list(level), pages);
		// Null while there is nothing of the list, not even that it is empty.
		List<Row> rows = catalog.kinds() != null
				? kinds(level)
				: catalog.shaders() != null ? shaders() : null;
		String stale = stale();
		return new Listing(title(level), stale != null
				? stale
				: context.getString(R.string.nav_read_only),
				// The site gives the order.
				true, false, Listing.Bar.NEW_SHADER,
				rows == null || rows.isEmpty()
						? List.of()
						: List.of(new Listing.Section(null, rows)),
				rows == null
						? notice()
						: rows.isEmpty()
						? new Notice(Notice.Kind.EMPTY, null)
						: null);
	}

	// When what is shown is from, if the site could not be asked.
	@Nullable
	private String stale() {
		return catalog.failure() != null && catalog.at() > 0 &&
				(catalog.shaders() != null || catalog.kinds() != null)
				? context.getString(R.string.community_as_of,
						why(catalog.failure()), DateUtils.formatDateTime(
								context, catalog.at(),
								DateUtils.FORMAT_SHOW_DATE))
				: null;
	}

	/**
	 * What TalkBack says when it changes while the list is shown, or
	 * null; a notice says itself.
	 */
	@Nullable
	String state() {
		return catalog.isAskingMore()
				? loading()
				: catalog.moreFailure() != null
				? why(catalog.moreFailure())
				: stale();
	}

	@NonNull
	private Notice notice() {
		Site.Failure failure = catalog.failure();
		return catalog.isReading()
				? new Notice(Notice.Kind.LOADING, null)
				: catalog.isAsking()
				? new Notice(Notice.Kind.LOADING, loading())
				: failure != null && failure.needsNewerApp()
				? new Notice(Notice.Kind.NEEDS_NEWER_APP, null)
				: new Notice(Notice.Kind.NOT_LOADED, failure != null
						? why(failure)
						: null);
	}

	@NonNull
	private String loading() {
		Site site = catalog.site();
		return context.getString(R.string.community_loading,
				(site != null ? site.root() : BuiltIn.HOME).getHost());
	}

	@NonNull
	private String why(@NonNull Site.Failure failure) {
		return switch (failure.why()) {
			case OFFLINE, CUT_OFF ->
					context.getString(R.string.community_no_connection);
			case STATUS -> context.getString(R.string.community_status,
					failure.status());
			default -> context.getString(R.string.community_unreadable);
		};
	}

	@NonNull
	private List<Row> shaders() {
		Catalog.Shaders shaders = catalog.shaders();
		List<Row> rows = new ArrayList<>(shaders.entries().size() + 1);
		for (Catalog.Entry entry : shaders.entries()) {
			Row row = shader(entry, by(entry.shader()));
			rows.add(row);
			if (entry.shader().square() != null) {
				squares.put(row.key(), entry.shader().square());
			}
		}
		if (shaders.more()) {
			String line = state();
			if (!catalog.isAskingMore() && catalog.moreFailure() == null) {
				line = context.getString(R.string.nav_shown_of,
						shaders.entries().size(), shaders.total());
			}
			rows.add(new Row("", Row.Kind.MORE, Face.of(Row.Kind.MORE, "",
					null), context.getString(R.string.nav_show_more), line,
					0, null, EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)));
		}
		return rows;
	}

	/**
	 * The row of a shader: one that comes with the app has the key of its
	 * file among the examples, so it is marked and opens like it.
	 */
	@NonNull
	static Row shader(@NonNull Catalog.Entry entry, @NonNull String by) {
		Index.Shader shader = entry.shader();
		return new Row(entry.builtIn() != null
				? entry.builtIn()
				: KEY + shader.id(), Row.Kind.SHADER, Row.Picture.loaded(),
				shader.name(), shader.line().isEmpty() ? null : shader.line(),
				by, 0, null, EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	// The name is a stranger's: it must not turn the text around it.
	@NonNull
	private String by(@NonNull Index.Shader shader) {
		StringBuilder by = new StringBuilder(context.getString(
				R.string.community_by, BidiFormatter.getInstance()
						.unicodeWrap(shader.author())));
		if (shader.likes() > 0) {
			by.append(" \u00b7 ").append(context.getResources()
					.getQuantityString(R.plurals.community_likes,
							shader.likes(), shader.likes()));
		}
		if (shader.comments() > 0) {
			by.append(" \u00b7 ").append(context.getResources()
					.getQuantityString(R.plurals.community_comments,
							shader.comments(), shader.comments()));
		}
		return by.toString();
	}

	@NonNull
	private List<Row> kinds(@NonNull Level level) {
		Catalog.Kinds kinds = catalog.kinds();
		List<Row> rows = new ArrayList<>();
		if (kinds.liked()) {
			rows.add(folder(level.enter(Catalog.POPULAR),
					context.getString(R.string.community_popular),
					context.getString(R.string.community_popular_line)));
		}
		for (Kind kind : Kind.values()) {
			Integer count = kinds.counts().get(kind.key);
			if (count != null && count > 0) {
				rows.add(folder(level.enter(kind.key),
						context.getString(kind.name), context.getString(
								R.string.community_kind_line, count,
								context.getString(kind.line))));
			}
		}
		return rows;
	}

	@NonNull
	private static Row folder(@NonNull Level into, @NonNull String name,
			@NonNull String line) {
		return new Row(KEY + into.community(), Row.Kind.FOLDER,
				Face.of(Row.Kind.FOLDER, name, null), name, line, 0, into,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/**
	 * The way into Community for now: two folders over the examples.
	 * Where Community starts is still to be decided, and replaces this.
	 */
	@NonNull
	@Override
	public Listing decorate(@NonNull Level level, @NonNull Listing listing) {
		return withFolders(level, listing,
				folder(level.ofCommunity(ALL),
						context.getString(R.string.community_all),
						context.getString(R.string.community_all_line)),
				folder(level.ofCommunity(KINDS),
						context.getString(R.string.community_kinds),
						context.getString(R.string.community_kinds_line)));
	}

	@NonNull
	static Listing withFolders(@NonNull Level level,
			@NonNull Listing listing, @NonNull Row... folders) {
		if (level.path() != null) {
			return listing;
		}
		List<Listing.Section> sections = new ArrayList<>();
		sections.add(new Listing.Section(null, List.of(folders)));
		sections.addAll(listing.sections());
		return listing.with(sections, listing.notice());
	}

	/** The picture of row, or null while it is not loaded. */
	@Nullable
	Bitmap picture(@NonNull Row row) {
		String url = squares.get(row.key());
		return url != null ? pictures.get(url) : null;
	}

	void want(@NonNull Row row, @NonNull Runnable ready) {
		String url = squares.get(row.key());
		if (url != null) {
			pictures.want(url, ready);
		}
	}

	void unwant(@NonNull Row row) {
		String url = squares.get(row.key());
		if (url != null) {
			pictures.unwant(url);
		}
	}
}
