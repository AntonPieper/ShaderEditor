package de.markusfisch.android.shadereditor.activity.managers;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.util.Consumer;
import androidx.lifecycle.ViewModelProvider;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.adapter.NavigationAdapter;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.community.Catalog;
import de.markusfisch.android.shadereditor.community.CommunityOpening;
import de.markusfisch.android.shadereditor.community.CommunityShaders;
import de.markusfisch.android.shadereditor.community.Index;
import de.markusfisch.android.shadereditor.community.Link;
import de.markusfisch.android.shadereditor.community.Site;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.Item;
import de.markusfisch.android.shadereditor.navigation.Latest;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.OpenedFrom;
import de.markusfisch.android.shadereditor.navigation.Others;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.TagWords;
import de.markusfisch.android.shadereditor.navigation.Tags;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.project.AssetProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Projects;

/**
 * The shaders of other people in the levels of Explore, among the
 * examples: their rows, the line under the path that says what goes on,
 * their pictures, and a tap on one, which fetches it when it is not on
 * the phone. Call it on the main thread.
 */
final class OtherShaders implements FolderSource.Decoration,
		NavigationAdapter.Images {
	private final AppCompatActivity activity;
	private final CommunityHold hold;
	private final Catalog catalog;
	private final CommunityOpening opening;
	private final Consumer<String> tell;
	private final Offer offer;
	private final Projects projects;
	private final Executor main = new Handler(Looper.getMainLooper())::post;
	private Runnable changed;
	private final Link link;
	// What a link that is waited for is opened and, if it cannot be, left by.
	private Consumer<Projects.Shown> linkedDone;
	private Runnable linkedMissing;
	// Whether somebody sees what is listed: the drawer is open.
	private boolean seen;

	/**
	 * Those of activity, or null where nothing may be loaded.
	 *
	 * @param tell    shows why a shader cannot be opened
	 * @param offer   says what happened, with something to do about it
	 * @param changed lists the level shown again
	 */
	@Nullable
	static OtherShaders of(@NonNull AppCompatActivity activity,
			@NonNull Projects projects, @NonNull Consumer<String> tell,
			@NonNull Offer offer, @NonNull Runnable changed) {
		return CommunityHold.isOffered(activity)
				? new OtherShaders(activity, projects, tell, offer, changed)
				: null;
	}

	private OtherShaders(@NonNull AppCompatActivity activity,
			@NonNull Projects projects, @NonNull Consumer<String> tell,
			@NonNull Offer offer, @NonNull Runnable changed) {
		this.offer = offer;
		this.activity = activity;
		this.projects = projects;
		this.tell = tell;
		this.changed = changed;
		hold = new ViewModelProvider(activity).get(CommunityHold.class);
		catalog = hold.catalog(activity.getApplicationContext(), projects);
		opening = new CommunityOpening(projects::community,
				new CommunityOpening.Phone() {
					@Override
					public void versions(Index.Shader shader,
							Consumer<CommunityShaders.Versions> done) {
						projects.communityVersions(shader, done);
					}

					@Override
					public void reopen(String session,
							Consumer<Projects.Shown> done) {
						projects.communityReopen(session, done);
					}
				},
				main,
				() -> this.changed.run());
		link = new Link(catalog, hold.linked, this::fetch, new Link.Out() {
			@Override
			public void opened(@NonNull Projects.Shown shown) {
				linkedDone.accept(shown);
			}

			@Override
			public void failed(@NonNull String id,
					@Nullable Site.Failure failure, boolean told) {
				if (!told) {
					tell.accept(activity.getString(failure != null
							? why(failure)
							: R.string.nav_other_gone, nameOf(id)));
				}
				OtherShaders.this.changed.run();
				linkedMissing.run();
			}
		});
		catalog.setListener(() -> {
			link.changed();
			this.changed.run();
		});
	}

	/**
	 * The shader a link names is opened as a tap on it in Explore opens
	 * it, once the list says the site has it; the list is asked for it
	 * if it does not. A link before it replaces. done gets the shader;
	 * why it cannot be is told, and then missing is called.
	 *
	 * @param id null to go on with the link a screen before this one was
	 *           waiting for, if there was one
	 * @return whether there is a link to wait for
	 */
	boolean openLinked(@Nullable String id,
			@NonNull Consumer<Projects.Shown> done,
			@NonNull Runnable missing) {
		if (id == null && !link.isPending()) {
			return false;
		}
		linkedDone = done;
		linkedMissing = missing;
		if (id != null) {
			opening.cancel();
			link.start(id);
		} else {
			link.resume();
		}
		this.changed.run();
		return true;
	}

	// What a shader is called before the list says so.
	@NonNull
	private static String nameOf(@NonNull String id) {
		return id.substring(id.lastIndexOf('/') + 1);
	}

	/** Takes the session of the examples. */
	void setExamples(@Nullable String key) {
		hold.examples = key;
	}

	/** The session of the examples, whose levels hold both places. */
	@Nullable
	String examples() {
		return hold.examples;
	}

	/** Whether key is the session whose levels list them. */
	boolean isIn(@Nullable String key) {
		return key != null && key.equals(hold.examples);
	}

	/** Whether level is Explore, one of its places or one of their subjects. */
	boolean areIn(@NonNull Level level) {
		if (!isIn(level.key())) {
			return false;
		}
		String below = Explore.below(level.path());
		return below.isEmpty() || Explore.place(level.path()) != null &&
				(Others.subject(below) != null || WordLine.isLevel(below) ||
						Explore.COMMUNITY.equals(Explore.place(level.path())) &&
								Explore.KEPT.equals(below));
	}

	/** The drawer is opened. */
	void opening() {
		hold.pictures.shown(true);
		catalog.reopen();
		look(false);
	}

	/** Somebody looks anew, having gone into one of the levels or not. */
	void look(boolean entered) {
		seen = true;
		hold.asked = entered;
		hold.answered = null;
		hold.allNew &= entered;
		catalog.look(entered);
	}

	/**
	 * Ask the site at once, and say under the path what it brought; done
	 * gets that once it answered or did not, null where nothing is said.
	 */
	void reload(@NonNull Consumer<String> done) {
		seen = true;
		hold.asked = true;
		hold.answered = null;
		catalog.reload((fresh, updates) -> {
			if (fresh != null) {
				hold.answered = came(fresh, updates);
				changed.run();
			}
			done.accept(answered());
		});
	}

	@NonNull
	private CommunityHold.Came came(@NonNull List<Index.Shader> fresh,
			int updates) {
		// An example of the app's own is not listed as new.
		int listed = 0;
		for (Index.Shader shader : fresh) {
			listed += Others.comes(shader.id(), hold.names) ? 0 : 1;
		}
		return new CommunityHold.Came(listed, updates);
	}

	// Said in the words of this screen, which may be of another language
	// than the one that asked.
	@Nullable
	private String answered() {
		CommunityHold.Came came = hold.answered;
		if (came == null) {
			return null;
		}
		int listed = came.listed();
		int updates = came.updates();
		List<String> parts = new ArrayList<>();
		if (listed > 0) {
			parts.add(activity.getString(R.string.nav_new_count, listed));
		}
		if (updates > 0) {
			parts.add(activity.getResources().getQuantityString(
					R.plurals.nav_updates, updates, updates));
		}
		return parts.isEmpty()
				? activity.getString(R.string.nav_nothing_new)
				: String.join(", ", parts);
	}

	/** The drawer is open without having been opened, as after a turn. */
	void seen() {
		hold.pictures.shown(true);
		seen = true;
		wake();
	}

	/** They are shown without the drawer having been opened. */
	void wake() {
		if (!catalog.isLooked()) {
			catalog.look(false);
		}
	}

	/** Whether the rows of level are still to come. */
	boolean isReading(@NonNull Level level) {
		if (!areIn(level)) {
			return false;
		}
		// The line and what words narrow to wait for what the examples say.
		return Explore.EXAMPLES.equals(Explore.place(level.path()))
				? hold.words == null &&
				!isSubject(Explore.below(level.path()))
				: catalog.isReading();
	}

	/** The drawer closed: what is listed from now on nobody sees. */
	void leave() {
		hold.pictures.shown(false);
		seen = false;
	}

	/** Shows all that is new, not the first of it. */
	void showAllNew() {
		hold.allNew = true;
	}

	/**
	 * The row of Community on the first level: how much is new as long as
	 * it lists it, until the drawer is opened again after it was shown,
	 * and the first two pictures of what it has.
	 */
	@NonNull
	Row block(@Nullable Level root) {
		Catalog.Wanted listed = shader ->
				!Others.comes(shader.id(), hold.names) &&
						(!catalog.isOffline() || catalog.isKept(shader));
		int news = 0;
		for (Index.Shader shader : catalog.news()) {
			news += listed.is(shader) ? 1 : 0;
		}
		// Only what is shown is made into rows: the list is long.
		List<Row> shown = rows(catalog.newest(2, listed));
		return Explore.block(Explore.COMMUNITY,
				activity.getString(R.string.nav_community),
				activity.getString(R.string.nav_community_line),
				news > 0
						? activity.getString(R.string.nav_new_count, news)
						: null,
				root, shown);
	}

	/** Where a shader of somebody else is listed below root. */
	@NonNull
	Level levelOf(@NonNull Level root) {
		return root.enter(Explore.COMMUNITY);
	}

	/**
	 * The list row, tapped in level at the place at, stands in: all that
	 * is new, or what listing lists, called label.
	 */
	@Nullable
	OpenedFrom listOf(@NonNull Row row, @NonNull Listing listing,
			@Nullable String label, @NonNull Level level,
			@NonNull Item.Place at) {
		String heading = activity.getString(R.string.nav_new_since);
		List<Row> news = news();
		if (news.isEmpty()) {
			heading = activity.getString(R.string.nav_new_heading);
			for (Listing.Section section : listing.sections()) {
				if (heading.equals(section.heading())) {
					news = section.rows();
				}
			}
		}
		List<Row> rows = Others.listOf(row, listing, heading, news);
		return OpenedFrom.of(OpenedFrom.Kind.EXPLORE, rows == news
				? heading
				: label, rows, level, List.of(), at);
	}

	/** See {@link Catalog#search}. */
	void search() {
		catalog.search();
	}

	/** See {@link Catalog#list}. */
	@Nullable
	Object list() {
		return catalog.list();
	}

	/**
	 * Has finding look through all of them, beside the examples of root, in
	 * the place of those it has.
	 */
	@NonNull
	Runnable into(@NonNull Finding finding, @NonNull Finding.Root root) {
		List<Index.Shader> shaders = new ArrayList<>(catalog.standing(
				Catalog.Order.NEWEST, null));
		shaders.addAll(catalog.later(Catalog.Order.NEWEST, null));
		List<Row> rows = had(Others.among(List.of(), rows(shaders), List.of(),
				hold.names));
		// The examples are found where the app has them.
		return () -> {
			finding.forgetOthers(root);
			Map<String, Row> byKey = new HashMap<>();
			for (Row row : rows) {
				byKey.put(row.key(), row);
			}
			for (Index.Shader shader : shaders) {
				Row row = byKey.get(Others.key(shader.id()));
				if (row != null) {
					finding.add(root, row, shader.author(), shader.line(),
							shader.tags());
				}
			}
		};
	}

	// An example comes with the app, whenever the site got it.
	@NonNull
	private List<Row> news() {
		return had(Others.among(List.of(), rows(catalog.news()), List.of(),
				hold.names));
	}

	/**
	 * The shader being fetched is not wanted anymore, as a level was left
	 * or another file came into the editor; the one a link named is.
	 */
	void cancel() {
		if (link.mayStop()) {
			opening.cancel();
		}
	}

	@Nullable
	CommunityHold.Left left() {
		return hold.left;
	}

	void left(@Nullable CommunityHold.Left left) {
		hold.left = left;
	}

	// A link that is waited for is not given up: the next screen goes on.
	void destroy() {
		// Nothing is listed anymore.
		changed = () -> {
		};
		hold.pictures.forget();
		// It would keep this screen.
		hold.read = () -> {
		};
		opening.cancel();
		link.leave();
		catalog.setListener(null);
		// A message that went with the screen deletes nothing. After a turn
		// the next screen says it again.
		if (hold.left == null || !activity.isChangingConfigurations()) {
			hold.left = null;
			catalog.stayAll();
		}
	}

	/** The orders to choose from: likes are none until somebody liked one. */
	@NonNull
	List<Catalog.Order> orders() {
		List<Catalog.Order> orders = new ArrayList<>(List.of(
				Catalog.Order.values()));
		if (!catalog.isLiked()) {
			orders.remove(Catalog.Order.LIKES);
		}
		return orders;
	}

	/**
	 * The one of them the list of level is in: the chosen one, else by
	 * name, but newest first in a subject of Community.
	 */
	@NonNull
	Catalog.Order order(@NonNull Level level) {
		List<Catalog.Order> orders = orders();
		Catalog.Order chosen = ShaderEditorApp.preferences.exploreOrder();
		return chosen != null && orders.contains(chosen)
				? chosen
				: Explore.COMMUNITY.equals(Explore.place(level.path())) &&
				isSubject(Explore.below(level.path()))
				? orders.get(0)
				: Catalog.Order.NAME;
	}

	// Whether below is a subject or "On this phone", not a place or words.
	private static boolean isSubject(@NonNull String below) {
		return !below.isEmpty() && !WordLine.isLevel(below);
	}

	@StringRes
	static int title(@NonNull Catalog.Order order) {
		return switch (order) {
			case LIKES -> R.string.nav_order_liked;
			case NEWEST -> R.string.nav_order_newest;
			case NAME -> R.string.nav_order_name;
		};
	}

	/**
	 * Open the shader the site knows by id, as a tap on it does: fetched
	 * first if it is not on the phone, in place of one on its way and of
	 * a link. done gets it; why it cannot be is told.
	 */
	void open(@NonNull String id, @NonNull Consumer<Projects.Shown> done) {
		link.replace();
		fetch(id, done, () -> {
		});
	}

	/** A message with one thing to do about it. */
	interface Offer {
		void offer(@NonNull String message, @StringRes int action,
				@NonNull Runnable run);
	}

	/** Open the newest version of the shader the site knows by id. */
	void openUpdate(@NonNull String id,
			@NonNull Consumer<Projects.Shown> done) {
		link.replace();
		fetch(id, true, done, () -> {
		});
	}

	/** Open the version before it, of session. */
	void openPrevious(@NonNull String session,
			@NonNull Consumer<Projects.Shown> done) {
		link.replace();
		opening.cancel();
		projects.communityReopen(session, shown -> {
			if (shown != null) {
				done.accept(shown);
			}
		});
	}

	/** What the phone holds of the shader the site knows by id, or null. */
	void versions(@NonNull String id,
			@NonNull Consumer<CommunityShaders.Versions> done) {
		Index.Shader shader = catalog.latest(id);
		if (shader == null) {
			shader = unlisted(id);
		}
		if (shader == null) {
			done.accept(null);
		} else {
			projects.communityVersions(shader, done);
		}
	}

	/** See {@link Catalog#isRemovable}. */
	boolean isRemovable(@NonNull CommunityShaders.Versions versions) {
		return catalog.isRemovable(versions);
	}

	/** What "On this phone" lists, as far as it is on the phone. */
	void onPhone(@NonNull Consumer<List<CommunityShaders.Versions>> done) {
		List<Index.Shader> known = new ArrayList<>(catalog.standing(
				Catalog.Order.NAME, null));
		known.addAll(catalog.later(Catalog.Order.NAME, null));
		List<Index.Shader> listed = new ArrayList<>();
		for (Index.Shader shader : known) {
			if (catalog.isKept(shader) &&
					!Others.comes(shader.id(), hold.names)) {
				listed.add(shader);
			}
		}
		listed.addAll(catalog.unlisted());
		projects.communityHeld(listed, done);
	}

	/**
	 * Lists the shaders of going as gone from the phone. Nothing is
	 * deleted before {@link #remove} is run for them, which {@link #keep}
	 * forestalls.
	 */
	void leaveOut(@NonNull List<CommunityShaders.Versions> going) {
		for (CommunityShaders.Versions one : going) {
			catalog.leave(one.shader());
			Index.Shader loading = opening.loading();
			if (loading != null && loading.id().equals(one.shader().id())) {
				opening.cancel();
			}
		}
		changed.run();
	}

	void keep(@NonNull List<CommunityShaders.Versions> kept) {
		for (CommunityShaders.Versions one : kept) {
			catalog.stay(one.shader());
		}
		changed.run();
	}

	/**
	 * Deletes those of going that were neither kept nor opened since they
	 * were asked for.
	 */
	void remove(@NonNull List<CommunityShaders.Versions> going) {
		List<CommunityShaders.Versions> leaving = new ArrayList<>();
		for (CommunityShaders.Versions one : going) {
			if (catalog.isLeaving(one.shader())) {
				leaving.add(one);
			}
		}
		if (leaving.isEmpty()) {
			return;
		}
		projects.communityRemove(leaving, removed -> {
			for (CommunityShaders.Versions one : leaving) {
				catalog.stay(one.shader());
			}
			catalog.left(removed);
			changed.run();
		});
	}

	private void fetch(@NonNull String id,
			@NonNull Consumer<Projects.Shown> done,
			@NonNull Runnable failed) {
		fetch(id, false, done, failed);
	}

	private void fetch(@NonNull String id, boolean newest,
			@NonNull Consumer<Projects.Shown> done,
			@NonNull Runnable failed) {
		Index.Shader shader = catalog.latest(id);
		if (shader == null) {
			// Taken off the site: what the phone has of it.
			Index.Shader dropped = unlisted(id);
			if (dropped == null) {
				failed.run();
			} else {
				// Its ZIP may have gone since it was listed.
				projects.communityVersions(dropped, versions -> {
					if (versions.older() == null) {
						failed.run();
						return;
					}
					projects.communityReopen(versions.older(), shown -> {
						if (shown != null) {
							done.accept(shown);
						} else {
							failed.run();
						}
					});
				});
			}
			return;
		}
		boolean here = catalog.isHere(shader);
		CommunityOpening.Done answer = new CommunityOpening.Done() {
			@Override
			public void opened(Projects.Shown shown, Index.Shader now,
					CommunityShaders.Versions versions,
					Site.Failure instead) {
				// Null: an older version, which asked the site nothing.
				if (now != null) {
					catalog.keep(shader);
					if (!here) {
						catalog.setFailure(null);
					}
				}
				// One that was about to be removed is wanted after all.
				catalog.stay(shader);
				changed.run();
				done.accept(shown);
				if (instead != null) {
					// Without a connection an older one is what one expects.
					if (instead.why() != Site.Failure.Why.OFFLINE) {
						tell.accept(activity.getString(why(instead),
								shader.name()));
					}
				} else if (versions != null && versions.waits()) {
					offer.offer(activity.getString(now == null
									? R.string.nav_update_waits
									: R.string.nav_updated, shader.name()),
							now == null
									? R.string.nav_open_update
									: R.string.nav_previous_version,
							now == null
									? () -> openUpdate(id, done)
									: () -> openPrevious(versions.older(),
											done));
				}
			}

			@Override
			public void failed(Site.Failure failure) {
				catalog.setFailure(failure.why() ==
						Site.Failure.Why.OFFLINE ? failure : null);
				tell.accept(activity.getString(why(failure), shader.name()));
				failed.run();
			}
		};
		if (newest) {
			opening.openEntry(catalog.site(), shader, answer);
		} else {
			opening.open(catalog.site(), shader, answer);
		}
	}

	/** The entry of the shader the site knows by id, or null. */
	@Nullable
	Index.Shader find(@NonNull String id) {
		return catalog.find(id);
	}

	interface Taken {
		/** Exactly one of the two is null. */
		void taken(@Nullable Projects.Whole whole, @Nullable String why);
	}

	/**
	 * The shader the site knows by id as one answer, kept or fetched, and
	 * what the site has under that id now where no list has it; nothing
	 * is opened. done gets it on the main thread, or why there is none;
	 * nothing is told here.
	 */
	void take(@NonNull String id, @NonNull Taken done) {
		catalog.read(() -> {
			Index.Shader shader = catalog.latest(id);
			String name = shader != null ? shader.name() : nameOf(id);
			Site site = catalog.site();
			// On the site's thread: the ZIP is read there, not on main.
			Site.ShaderDone fetched = (got, failure) -> {
				Projects.Whole whole = null;
				Site.Failure why = failure;
				if (why == null) {
					try {
						whole = CommunityShaders.whole(got,
								site.root().toString());
					} catch (Site.Failure problem) {
						why = problem;
					}
				}
				Projects.Whole answer = whole;
				Site.Failure refused = why;
				main.execute(() -> {
					// Also one refused: its ZIP may be kept.
					projects.trimCommunity();
					if (refused == null && shader != null) {
						catalog.keep(shader);
						changed.run();
					}
					if (refused != null) {
						done.taken(null, activity.getString(why(refused),
								name));
					} else {
						done.taken(answer, null);
					}
				});
			};
			if (shader != null) {
				site.shader(shader, fetched);
			} else {
				site.shader(id, fetched);
			}
		});
	}

	/**
	 * What a copy of the open shader the site knows by id says of it:
	 * the licence only where the list's entry is of the version open, the
	 * ZIP with checksum version; name where the list has no entry.
	 */
	@NonNull
	Credit credit(@NonNull String id, @NonNull String version,
			@Nullable String name) {
		Index.Shader shader = catalog.latest(id);
		if (shader == null || !version.equals(shader.zip().sha256())) {
			// The one open may be the version that still stands.
			shader = catalog.find(id);
		}
		String called = shader != null ? shader.name()
				: name != null ? name : nameOf(id);
		String folder = shader != null && !shader.folder().isEmpty()
				? shader.folder()
				: called;
		return new Credit(CommunityShaders.about(called, shader != null
				? shader.id()
				: id, shader != null && version.equals(shader.zip().sha256())
				? shader.licence()
				: "", catalog.site().root().toString()), folder);
	}

	record Credit(@NonNull String about, @NonNull String name) {
	}

	/** The one the phone has under id and the list read has not, or null. */
	@Nullable
	Index.Shader dropped(@NonNull String id) {
		return catalog.isKnown() ? unlisted(id) : null;
	}

	// The one the phone has under id and no list has.
	@Nullable
	private Index.Shader unlisted(@NonNull String id) {
		for (Index.Shader shader : catalog.unlisted()) {
			if (shader.id().equals(id)) {
				return shader;
			}
		}
		return null;
	}

	/** See {@link Catalog#isHidden(String)}. */
	boolean isHidden(@NonNull String id) {
		return catalog.isHidden(id);
	}

	/** See {@link Catalog#read}. */
	void read(@NonNull Runnable then) {
		catalog.read(then);
	}

	/** Where the shader the site knows by id is reported, or null. */
	@Nullable
	String report(@NonNull String id) {
		return catalog.report(id);
	}

	/** See {@link Catalog#hide}. */
	void hide(@NonNull String what, boolean hide,
			@NonNull Catalog.Hidden done) {
		catalog.hide(what, hide, done);
	}

	/** What says that a shader is being fetched, or null when none is. */
	@Nullable
	String loading() {
		Index.Shader shader = opening.loading();
		String waiting = link.waiting();
		return shader != null && !catalog.isHere(shader)
				? activity.getString(R.string.nav_other_loading,
						shader.name())
				// A link waits for the list, which says what it is called.
				: waiting != null
				? activity.getString(R.string.nav_other_loading,
						nameOf(waiting))
				: null;
	}

	/**
	 * The row of the shader the site knows by id, also where no list was
	 * shown since the start: it is called by its id until that is read.
	 */
	@NonNull
	Row row(@NonNull String id) {
		Index.Shader shader = catalog.find(id);
		if (shader != null) {
			return rows(List.of(shader)).get(0);
		}
		wake();
		return Others.row(id, nameOf(id),
				activity.getString(R.string.nav_by, id.split("/")[0]),
				false, false);
	}

	/** The picture of row, or null while it is not loaded. */
	@Nullable
	@Override
	public Bitmap image(@NonNull Row row) {
		String url = url(row);
		return url != null ? hold.pictures.get(url) : null;
	}

	@Nullable
	@Override
	public String size(@NonNull Row row) {
		return null;
	}

	@Nullable
	@Override
	public String spoken(@NonNull Row row) {
		return null;
	}

	@Override
	public void want(@NonNull Row row, @NonNull Runnable ready) {
		want(row, ready, false);
	}

	/** The same, but where kept is set only what is stored. */
	void want(@NonNull Row row, @NonNull Runnable ready, boolean kept) {
		String url = url(row);
		if (url != null) {
			hold.pictures.want(kept ? catalog.site().stored() : catalog.site(),
					url, activity.getResources()
					.getDisplayMetrics().widthPixels / 4, !kept, ready);
		}
	}

	@Override
	public void unwant(@NonNull Row row) {
		String url = url(row);
		if (url != null) {
			hold.pictures.unwant(url);
		}
	}

	@Nullable
	private String url(@NonNull Row row) {
		Index.Shader shader = catalog.find(Others.id(row.key()));
		return shader != null ? shader.picture() : null;
	}

	@NonNull
	@Override
	public Listing decorate(@NonNull Level level, @NonNull Listing listing) {
		if (!areIn(level)) {
			return listing;
		}
		String place = Explore.place(level.path());
		// The examples are on the phone. Everywhere else of Explore asks,
		// also where nobody went in: at a first start, after a restart.
		if (seen && !hold.asked && !Explore.EXAMPLES.equals(place)) {
			look(true);
		}
		if (place == null) {
			return explore(level, listing);
		} else if (Explore.EXAMPLES.equals(place)) {
			return examples(level, listing);
		}
		return community(level, listing);
	}

	// Explore: the two places, each with the first three of its shaders.
	@NonNull
	private Listing explore(@NonNull Level root, @NonNull Listing listing) {
		List<Row> examples = examplesIn(listing);
		List<Row> first = new ArrayList<>();
		for (String subject : Explore.SUBJECTS.subList(0, Explore.PICTURES)) {
			for (Row row : examples) {
				if (row.key().startsWith(subject + "/")) {
					first.add(Others.about(row));
					break;
				}
			}
		}
		List<Row> others = community(Catalog.Order.NEWEST, null);
		List<Listing.Section> sections = new ArrayList<>();
		sections.add(Listing.Section.listed(null, List.of(Explore.block(
				Explore.EXAMPLES, activity.getString(R.string.nav_examples),
				activity.getString(R.string.nav_examples_line),
				examples.isEmpty() ? null : allCount(examples.size()),
				root, List.of()))));
		sections.add(new Listing.Section(null, first));
		sections.add(Listing.Section.listed(null, List.of(Explore.block(
				Explore.COMMUNITY, activity.getString(R.string.nav_community),
				activity.getString(R.string.nav_community_line),
				others.isEmpty() ? null : allCount(others.size()),
				root, List.of()))));
		sections.add(new Listing.Section(null, others.subList(0,
				Math.min(Explore.PICTURES, others.size()))));
		String line = line();
		return new Listing(listing.title(), line != null
				? line
				: listing.subtitle(), listing.readOnly(), false,
				listing.bar(), null, sections, listing.notice());
	}

	// The examples: the line of words, then all of them in the chosen
	// order. A subject, where an older link or place leads, lists its own.
	@NonNull
	private Listing examples(@NonNull Level level, @NonNull Listing listing) {
		String below = Explore.below(level.path());
		List<Row> examples = examplesIn(listing);
		Catalog.Order order = order(level);
		List<Listing.Section> sections = new ArrayList<>();
		String title = activity.getString(R.string.nav_examples);
		Listing.Intro intro = null;
		if (isSubject(below)) {
			title = listing.title();
			intro = listing.intro();
			for (Listing.Section section : listing.sections()) {
				if (!examples.isEmpty() &&
						section.rows().contains(examples.get(0))) {
					List<Row> about = about(ordered(examples, order));
					section = list(holds(about.size()), -1, about);
				}
				sections.add(section);
			}
		} else {
			List<String> chosen = WordLine.chosen(below);
			Map<String, Set<String>> said = examplesSay();
			boolean waits = examples.isEmpty() ||
					!chosen.isEmpty() && said == null;
			List<Row> rows = waits ? Latest.waiting() : new ArrayList<>();
			if (!waits) {
				List<Set<String>> shown = new ArrayList<>();
				for (Row row : ordered(examples, order)) {
					Set<String> words = said == null ? null : said.get(
							row.key().substring(0, row.key().lastIndexOf('/')));
					words = words != null ? words : Collections.emptySet();
					if (WordLine.has(words, chosen)) {
						rows.add(Others.about(row));
						shown.add(words);
					}
				}
				addLine(sections, level, shown, chosen);
			}
			sections.add(chosen.isEmpty()
					? list(activity.getString(R.string.nav_explore_all),
					waits ? -1 : rows.size(), rows)
					: list(waits ? title : holds(rows.size()), -1, rows));
			if (!chosen.isEmpty()) {
				title = TagWords.name(chosen.get(chosen.size() - 1),
						TagWords.language(Locale.getDefault()));
			}
		}
		return new Listing(title,
				activity.getString(R.string.nav_examples_line),
				listing.readOnly(), listing.sortable(), listing.bar(),
				intro, sections, listing.notice());
	}

	@NonNull
	private static List<Row> about(@NonNull List<Row> rows) {
		List<Row> about = new ArrayList<>(rows.size());
		for (Row row : rows) {
			about.add(Others.about(row));
		}
		return about;
	}

	private void addLine(@NonNull List<Listing.Section> sections,
			@NonNull Level level, @NonNull List<Set<String>> said,
			@NonNull List<String> chosen) {
		Row line = WordLine.row(WordLine.line(said, chosen),
				TagWords.language(Locale.getDefault()), level);
		if (line != null) {
			sections.add(0, WordLine.section(line));
		}
	}

	// What each example says, by its folder, or null while that is read:
	// once, off the main thread, as they change only with the app.
	@Nullable
	private Map<String, Set<String>> examplesSay() {
		CommunityHold hold = this.hold;
		hold.read = () -> changed.run();
		if (hold.words == null && !hold.reading) {
			hold.reading = true;
			AssetProjectFiles files = AssetProjectFiles.of(activity
					.getApplicationContext().getAssets(), Projects.EXAMPLES);
			Executor main = this.main;
			FolderSource.LOOKS.execute(() -> {
				Map<String, Set<String>> words = words(files);
				main.execute(() -> {
					hold.words = words;
					hold.read.run();
				});
			});
		}
		return hold.words;
	}

	@NonNull
	private static Map<String, Set<String>> words(
			@NonNull AssetProjectFiles files) {
		Map<String, Set<String>> words = new HashMap<>();
		List<String> paths;
		try {
			paths = files.files();
		} catch (IOException e) {
			return words;
		}
		for (String path : paths) {
			// Subject, example, file.
			String[] names = path.split("/", 3);
			ProjectPath at = ProjectPath.parse(path).value();
			if (names.length < 3 || at == null || !Tags.reads(path)) {
				continue;
			}
			byte[] text = files.head(at, GoToFile.TAGGED);
			if (text != null) {
				String folder = names[0] + "/" + names[1];
				Set<String> one = words.get(folder);
				if (one == null) {
					one = new LinkedHashSet<>();
					words.put(folder, one);
				}
				one.addAll(Tags.of(new String(text, StandardCharsets.UTF_8)));
			}
		}
		return words;
	}

	// What other people made: the line of words, what is new, and all of
	// it.
	@NonNull
	private Listing community(@NonNull Level level,
			@NonNull Listing listing) {
		String below = Explore.below(level.path());
		boolean root = below.isEmpty();
		boolean onPhone = Explore.KEPT.equals(below);
		boolean stranded = catalog.isOffline();
		Catalog.Order order = order(level);
		List<String> chosen = WordLine.chosen(below);
		boolean narrowed = !chosen.isEmpty();
		String subject = root || onPhone || narrowed
				? null
				: Others.subject(below);
		List<Row> every = every(order, subject);
		if (narrowed) {
			List<Row> having = new ArrayList<>();
			for (Row row : every) {
				if (WordLine.has(said(row), chosen)) {
					having.add(row);
				}
			}
			every = having;
		}
		List<Row> all = had(every);
		List<Row> kept = marked(every);
		int need = every.size() - kept.size();
		if (subject == null && !narrowed) {
			// And what the site has no more, which only the phone lists.
			for (Index.Shader shader : catalog.unlisted()) {
				kept.add(Others.kept(Others.row(shader.id(), shader.name(),
						activity.getString(R.string.nav_by, shader.author()),
						false, false), false));
			}
		}
		List<Listing.Section> sections = new ArrayList<>();
		if (onPhone || stranded) {
			all = Collections.emptyList();
			if (!kept.isEmpty()) {
				sections.add(list(onPhone && !stranded
						? holds(kept.size())
						: activity.getString(R.string.nav_kept),
						onPhone && !stranded ? -1 : kept.size(), kept));
			}
		} else if (root) {
			if (!kept.isEmpty()) {
				sections.add(Listing.Section.listed(null, List.of(Explore.block(
						Explore.KEPT, activity.getString(R.string.nav_kept), null,
						String.valueOf(kept.size()), level, List.of()))));
			}
			List<Row> news = news();
			if (!news.isEmpty()) {
				boolean whole = hold.allNew || news.size() <= Explore.PICTURES;
				sections.add(new Listing.Section(activity.getString(
						R.string.nav_new_since), whole ? news.size() : -1,
						false, false, whole
						? news
						: news.subList(0, Explore.PICTURES), whole
						? null
						: allCount(news.size())));
			} else if (all.size() > Explore.PICTURES) {
				sections.add(new Listing.Section(activity.getString(
						R.string.nav_new_heading), community(Catalog.Order.NEWEST, null)
						.subList(0, Explore.PICTURES)));
			}
			if (seen) {
				catalog.see();
			}
		}
		if (catalog.isReading()) {
			all = Latest.waiting();
		}
		// What the words shown narrow to, also where that is nothing.
		if (!all.isEmpty() || narrowed && !stranded) {
			sections.add(list(root
					? activity.getString(R.string.nav_explore_all)
					: holds(all.size()), root ? all.size() : -1, all));
		}
		if ((root || narrowed) && !catalog.isReading()) {
			List<Set<String>> shown = new ArrayList<>();
			for (Row row : stranded ? kept : all) {
				shown.add(said(row));
			}
			addLine(sections, level, shown, chosen);
		}
		Notice notice = stranded && !onPhone && need > 0
				? new Notice(Notice.Kind.OFFLINE, activity.getResources()
						.getQuantityString(R.plurals.nav_need_one, need, need))
				: stranded && !catalog.isKnown()
				? new Notice(Notice.Kind.UNANSWERED,
						activity.getString(R.string.nav_others_offline))
				: unanswered();
		if (notice == null && sections.isEmpty()) {
			notice = nothing();
		}
		String line = line();
		return new Listing(root
				? activity.getString(R.string.nav_community)
				: onPhone ? activity.getString(R.string.nav_kept)
				: narrowed ? TagWords.name(chosen.get(chosen.size() - 1),
				TagWords.language(Locale.getDefault()))
				: listing.title(),
				line != null
						? line
						: activity.getString(communityLine(onPhone,
						catalog.isOffline())),
				listing.readOnly(), true, listing.bar(), null, sections,
				notice);
	}

	// What the list says of the shader of row, as its words.
	@NonNull
	private Set<String> said(@NonNull Row row) {
		Index.Shader shader = catalog.find(Others.id(row.key()));
		return shader != null ? words(shader) : Collections.emptySet();
	}

	// The site's list says no words yet: this is where they will come in.
	@NonNull
	private static Set<String> words(@NonNull Index.Shader shader) {
		return Collections.emptySet();
	}

	// What stands under the path: what is true of the level shown. What
	// is on the phone is there, whatever the connection.
	static int communityLine(boolean onPhone, boolean offline) {
		return onPhone ? R.string.nav_community_line_kept
				: offline ? R.string.nav_community_line_offline
				: R.string.nav_community_line;
	}

	// A level with nothing to list says so: without a notice the drawer
	// says that no shader was made yet. Before there is a list, nothing.
	@NonNull
	private Notice nothing() {
		return !catalog.isKnown()
				? new Notice(Notice.Kind.SEARCHED, null)
				: new Notice(Notice.Kind.EMPTY, catalog.hidesAny()
				? activity.getString(R.string.nav_others_hidden)
				: null);
	}

	@NonNull
	private static Listing.Section list(@NonNull String heading, int count,
			@NonNull List<Row> rows) {
		return new Listing.Section(heading, count, true, false, rows);
	}

	@NonNull
	private String allCount(int count) {
		return activity.getString(R.string.nav_all_link, count);
	}

	@NonNull
	private String holds(int count) {
		return activity.getResources().getQuantityString(
				R.plurals.nav_holds_shaders, count, count);
	}

	// The examples among what the folders of listing list.
	@NonNull
	private static List<Row> examplesIn(@NonNull Listing listing) {
		List<Row> examples = new ArrayList<>();
		for (Listing.Section section : listing.sections()) {
			for (Row row : section.rows()) {
				if (Others.example(row.key()) != null) {
					examples.add(row);
				}
			}
		}
		return examples;
	}

	// By name, or as the site has them, those it does not know after.
	@NonNull
	private List<Row> ordered(@NonNull List<Row> examples,
			@NonNull Catalog.Order order) {
		if (order == Catalog.Order.NAME) {
			List<Row> named = new ArrayList<>(examples);
			Collections.sort(named,
					(a, b) -> a.name().compareToIgnoreCase(b.name()));
			return named;
		}
		List<Row> among = Others.among(examples, rows(catalog.standing(order,
				null)), List.of(), hold.names);
		List<Row> own = new ArrayList<>();
		for (Row row : among) {
			if (Others.id(row.key()) == null) {
				own.add(row);
			}
		}
		return own;
	}

	// Those of the site that are not the app's own, of subject or of all,
	// as far as they are listed.
	@NonNull
	private List<Row> community(@NonNull Catalog.Order order,
			@Nullable String subject) {
		return had(every(order, subject));
	}

	@NonNull
	private List<Row> every(@NonNull Catalog.Order order,
			@Nullable String subject) {
		return Others.among(List.of(), rows(catalog.standing(order, subject)),
				rows(catalog.later(order, subject)), hold.names);
	}

	@NonNull
	private List<Row> had(@NonNull List<Row> rows) {
		return catalog.isOffline() ? marked(rows) : rows;
	}

	@NonNull
	private static List<Row> marked(@NonNull List<Row> rows) {
		List<Row> marked = new ArrayList<>();
		for (Row row : rows) {
			if (row.marks().contains(Row.Mark.KEPT)) {
				marked.add(row);
			}
		}
		return marked;
	}

	@NonNull
	private List<Row> rows(@NonNull List<Index.Shader> shaders) {
		List<Row> rows = new ArrayList<>();
		for (Index.Shader shader : shaders) {
			boolean kept = catalog.isKept(shader);
			boolean update = kept && !catalog.isHere(shader);
			Row row = Others.row(shader.id(), shader.name(),
					update
							? activity.getString(R.string.nav_update)
							: activity.getString(R.string.nav_by,
							shader.author()),
					shader.picture() != null, !kept &&
							(catalog.isOffline() || catalog.isUnreached()));
			rows.add(kept ? Others.kept(row, update) : row);
		}
		return rows;
	}

	// Why there is no list to show, with a way to ask again, or null.
	@Nullable
	private Notice unanswered() {
		Site.Failure failure = catalog.failure();
		if (catalog.isKnown() || failure == null || catalog.isAsking() ||
				catalog.isReading()) {
			return null;
		}
		return new Notice(Notice.Kind.UNANSWERED, activity.getString(
				failure.needsNewerApp()
						? R.string.nav_others_newer_app
						: R.string.nav_others_failed));
	}

	// What goes on, as far as it matters to what is seen, or null.
	@Nullable
	private String line() {
		boolean others = catalog.isKnown();
		Site.Failure failure = catalog.failure();
		String loading = loading();
		String answered = answered();
		if (loading != null) {
			return loading;
		} else if (answered != null) {
			return answered;
		} else if (catalog.isAsking()) {
			// What stands is asked for anew without a word.
			return others
					? null
					: activity.getString(R.string.nav_others_loading);
		} else if (failure == null || !others || catalog.isOffline() ||
				!catalog.isUnreached()) {
			// Without a list or a connection the level itself says so.
			return null;
		}
		return activity.getString(R.string.nav_others_grey);
	}

	// Why a shader, by its name, cannot be had.
	@StringRes
	private static int why(@NonNull Site.Failure failure) {
		return switch (failure.why()) {
			case OFFLINE -> R.string.nav_other_offline;
			case GONE -> R.string.nav_other_gone;
			case DAMAGED, CUT_OFF, UNUSABLE -> R.string.nav_other_damaged;
			case TOO_LARGE -> R.string.nav_other_too_large;
			case STORAGE -> R.string.nav_other_storage;
			default -> R.string.nav_other_failed;
		};
	}
}
