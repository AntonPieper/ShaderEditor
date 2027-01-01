package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import de.markusfisch.android.shadereditor.BuildConfig;
import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.navigation.Contents;
import de.markusfisch.android.shadereditor.navigation.Explore;
import de.markusfisch.android.shadereditor.navigation.CodeSearch;
import de.markusfisch.android.shadereditor.navigation.Finding;
import de.markusfisch.android.shadereditor.navigation.FolderListing;
import de.markusfisch.android.shadereditor.navigation.Kept;
import de.markusfisch.android.shadereditor.navigation.Level;
import de.markusfisch.android.shadereditor.navigation.Listing;
import de.markusfisch.android.shadereditor.navigation.Notice;
import de.markusfisch.android.shadereditor.navigation.Readme;
import de.markusfisch.android.shadereditor.navigation.Reading;
import de.markusfisch.android.shadereditor.navigation.Row;
import de.markusfisch.android.shadereditor.navigation.Shown;
import de.markusfisch.android.shadereditor.navigation.TagWords;
import de.markusfisch.android.shadereditor.navigation.Tags;
import de.markusfisch.android.shadereditor.navigation.WordLine;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.project.SafProjectFiles;
import de.markusfisch.android.shadereditor.view.SoftKeyboard;
import de.markusfisch.android.shadereditor.widget.KeptFocusLayout;
import de.markusfisch.android.shadereditor.widget.SaidWords;
import de.markusfisch.android.shadereditor.widget.SheetPage;

/**
 * Search: a field in the place of the buttons beside it, as the layout has it,
 * that finds what is mine and what is in Explore by the words typed, from
 * whichever level; the place shown, where it lies elsewhere, is searched
 * too, and first. The first key begins one walk through the folders, off
 * the main thread, which reads none that the drawer has read; every key
 * asks what was collected until then ({@link Finding}), one question at
 * a time, and an answer to an older query is dropped. The
 * {@link FolderBrowser} lists the answer. Call it on the main thread.
 */
final class GoToFile {
	private static final String QUERY = "query";
	private static final String SHOWN = "shown";
	private static final String KEYBOARD = "keyboard";
	private static final String TYPED = "typed";
	private static final String OPENED = "opened";
	// After so many files and folders, each some 200 bytes kept, no other
	// folder is read: 90,000 were more than a heap of 48 MB holds.
	private static final int MOST = 50_000;
	// So many rows of a library's other copies are shown at once, and so
	// many more each time, so that what stands below stays near.
	private static final int COPIES = 20;
	// So much of a file is read for its tags, and after so many files what
	// their tags say is told.
	static final int TAGGED = 256 * 1024;
	private static final int BATCH = 100;
	// At most so often what was found in the texts so far is shown.
	private static final long TELL_MILLIS = 300;
	// So long what Explore holds waits for mine, which goes above it. What
	// comes later goes below: a slow folder holds nothing back. A test has
	// it wait until it says.
	static long WAIT_MILLIS = 700;

	// A place read, with the files of it that are read for their words and
	// those saved since they were listed.
	private record Source(Finding.Root root, OpenProject project,
			List<OpenProject.Item> files, Map<String, Long> touched) {
		// The order it is searched in: mine, the folder shown, which can be
		// slow to read, the examples.
		private int rank() {
			return root.explore() ? 2 : root.here() != null ? 1 : 0;
		}
	}

	// One reading of the folders, and the projects it holds open.
	private static final class Walk {
		private final Finding finding;
		private final Map<String, OpenProject> projects = new HashMap<>();
		// The rows that lead into folders of their own that are searched.
		private final List<Row> mounts = new ArrayList<>();
		// What finding has not taken yet, which is asked off this thread.
		private List<Runnable> found = new ArrayList<>();
		private boolean asking;
		// Whether the words of what finding took are asked.
		private boolean worded;
		private int reading;
		// Whether something was asked, and whether since then it had its
		// time to read all before Explore is shown.
		private boolean asked;
		private boolean waited;
		// Whether it had that before the words of the empty search are.
		private boolean waitedForWords;
		private final long began = SystemClock.uptimeMillis();
		// Folders that cannot be read, and places not known yet.
		private int unread;
		private int waiting;
		// How much was read, by a thread for each place searched, and
		// whether that was too much to go on.
		private final AtomicInteger read = new AtomicInteger();
		private boolean cut;
		private volatile boolean stopped;
		// The places searched for their text, those of mine that are still
		// read, and which are the examples'.
		private final List<Source> sources = new ArrayList<>();
		private final Set<String> explores = new HashSet<>();
		private int mine;
		// The search of the texts for one query, what it has found so far,
		// the places it went through, whether it reads now and is done.
		private volatile CodeSearch code;
		private String coding;
		private List<CodeSearch.Hit> hits = List.of();
		private final Set<Source> searched =
				Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		private boolean busy;
		private boolean coded;
		// The examples' root, once read, and the list of Community that
		// was taken beside it.
		@Nullable
		private Finding.Root examples;
		@Nullable
		private Object listed;
		// The steps on the way to the first row, each logged once.
		private final Set<String> steps = new HashSet<>();

		private Walk(@NonNull Finding finding) {
			this.finding = finding;
		}

		// How long after it began, for a debug build's logcat.
		private void log(@NonNull String step) {
			if (BuildConfig.DEBUG && steps.add(step)) {
				Log.d("Search", step + " after " +
						(SystemClock.uptimeMillis() - began) + " ms");
			}
		}
	}

	private final Context context;
	private final ProjectHolds holds;
	private final Handler handler;
	private final FolderBrowser browser;
	// The buttons, which the field takes the place of.
	private final View buttons;
	// What holds the list, and makes room for the field.
	private final SheetPage column;
	private final View search;
	private final EditText field;

	private String query = "";
	private int shown = Reading.PAGE;
	// The words of all, listed while nothing is typed.
	private List<String> words = List.of();
	// How many rows are shown under each line of copies that is open.
	private Map<String, Integer> opened = Map.of();
	@Nullable
	private Walk walk;
	// To query, or to the one before it until that is answered.
	@Nullable
	private Finding.Result result;
	// Whether result is without what Explore holds, as more of mine, which
	// goes above it, can still come.
	private boolean held;
	// Enter was pressed: what query names exactly opens once it is found.
	private boolean entered;
	// Whether result holds all the files whose text holds its query.
	private boolean coded;
	@Nullable
	private String said;
	// One typed in the field before a turn.
	private boolean typed;

	/** @param view holds the list, the buttons and the field */
	GoToFile(@NonNull SheetPage view, @NonNull ProjectHolds holds,
			@NonNull Handler handler, @NonNull FolderBrowser browser) {
		context = view.getContext();
		this.holds = holds;
		this.handler = handler;
		this.browser = browser;
		column = view;
		buttons = view.findViewById(R.id.navigation_actions);
		search = view.findViewById(R.id.navigation_search_bar);
		field = view.findViewById(R.id.navigation_search_field);
		View.OnClickListener opens = v -> {
			open();
			OtherShaders others = browser.others();
			if (others != null) {
				others.search();
			}
			// Its words are what all of it says.
			if (walk == null) {
				begin();
			}
			browser.refresh();
			SoftKeyboard.show(context, field);
		};
		view.findViewById(R.id.navigation_search).setOnClickListener(opens);
		view.findViewById(R.id.navigation_search_close).setOnClickListener(
				v -> browser.endSearch());
		field.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start,
					int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				type(s.toString());
			}
		});
		// The keyboard's action, and Enter on a hardware one.
		field.setOnEditorActionListener((v, action, event) -> {
			entered = true;
			enter();
			return true;
		});
	}

	boolean isOpen() {
		return search.getVisibility() == View.VISIBLE;
	}

	/** Whether more is to come of what is shown. */
	boolean isSettling() {
		return walk != null && !query.isEmpty() && settling(walk.stopped,
				result != null, walk.reading, walk.waiting,
				walk.found.size() + (held ? 1 : 0) +
				(CodeSearch.searches(query) && !coded ? 1 : 0));
	}

	/**
	 * Whether more is to come: an answer, a folder still read, a place not
	 * known yet, or what was read since the answer shown, which is not in
	 * it, and has to be when the place of a rotation is back: that place
	 * can be further down than the rows of an answer so far.
	 */
	static boolean settling(boolean stopped, boolean answered, int reading,
			int waiting, int unasked) {
		return !stopped && (!answered || reading > 0 || waiting > 0 ||
				unasked > 0);
	}

	/**
	 * What is found, in place of listing, or what is searched while there
	 * is nothing to show yet; null while no search is open.
	 */
	@Nullable
	Listing found(@NonNull Listing listing) {
		if (!isOpen()) {
			return null;
		}
		// The list came, or another one, while the search is open.
		if (walk != null && !walk.stopped && walk.examples != null &&
				browser.others() != null &&
				browser.others().list() != walk.listed) {
			takeOthers(walk);
			ask();
		}
		boolean answered = result != null && walk != null;
		Row line = query.isEmpty()
				? WordLine.row(words, TagWords.language(Locale.getDefault()), null)
				: null;
		return new Listing(listing.title(), listing.subtitle(),
				listing.readOnly(), false, listing.bar(),
				answered ? placed(result.sections())
						: line != null ? List.of(WordLine.section(line))
						: List.of(),
				answered ? notice(walk, result) : line != null
						? null
						: query.isEmpty()
						? new Notice(Notice.Kind.SEARCH_WHAT,
						context.getString(R.string.nav_search_what))
						: new Notice(Notice.Kind.SEARCHING, null));
	}

	/** Types the word of row, as a tap on one of the empty search does. */
	void type(@NonNull Row row) {
		// A name of more than one word would be looked for as two.
		String word = row.name().indexOf(' ') < 0 ? row.name() : row.detail();
		field.setText(Tags.SIGN + word + " ");
		field.setSelection(field.length());
	}

	/** What the rows found are marked with, or null. */
	@Nullable
	String query() {
		return result != null ? result.query() : null;
	}

	/** See {@link de.markusfisch.android.shadereditor.navigation.Item.Place#of}. */
	@NonNull
	List<Row> mounts() {
		return walk != null ? walk.mounts : List.of();
	}

	@Nullable
	OpenProject project(@NonNull String key) {
		return walk != null ? walk.projects.get(key) : null;
	}

	/** Searches the places that are known by now, as the browser says. */
	void mount() {
		Walk walk = this.walk;
		if (walk == null || walk.stopped) {
			return;
		}
		walk.waiting = 0;
		for (Row mount : browser.places()) {
			Level level = browser.level();
			if (mount.enters() == null) {
				++walk.waiting;
			} else if (!searches(mount)) {
				walk.mounts.add(mount);
				read(walk, mount.enters().key(), mount.key() + "/",
						Explore.isLine(mount), !mount.enters().key().equals(
								level.key()) ? null
								: level.path() != null ? level.path() : "");
			}
		}
		// A place known by now may have been all that was waited for. Only
		// then: an answer comes back here.
		if (held && !holds(walk)) {
			ask();
		}
	}

	/** Shows more, of a line of copies too, or opens or closes that. */
	void more(@NonNull String key) {
		if (key.isEmpty()) {
			shown += Reading.PAGE;
		} else {
			// Another set: the one before is read off this thread.
			opened = new HashMap<>(opened);
			String line = Finding.line(key);
			Integer rows = line != null ? opened.get(line) : null;
			if (rows != null) {
				opened.put(line, rows + COPIES);
			} else if (opened.remove(key) == null) {
				opened.put(key, COPIES);
			}
		}
		ask();
	}

	void stop() {
		if (walk != null) {
			walk.stopped = true;
			standing(false);
			browser.refresh();
			if (held) {
				ask();
			}
		}
	}

	/** Reads the folders once more, after it was stopped. */
	void again() {
		end();
		begin();
		ask();
	}

	/**
	 * The screen goes: nothing more is read. The keyboard is not put down,
	 * as {@link #close()} does: with the screen made again it is kept or
	 * not as {@link #restore} says.
	 */
	void destroy() {
		end();
	}

	/** Ends the search; return whether there was one. */
	boolean close() {
		if (!isOpen()) {
			return false;
		}
		end();
		query = "";
		result = null;
		held = false;
		coded = false;
		entered = false;
		said = null;
		field.setText("");
		buttons.setVisibility(View.VISIBLE);
		column.setSearching(false);
		if (browser.list().isShown()) {
			// Its first row, scrolled away, would take them into sight.
			((KeptFocusLayout) browser.list().getLayoutManager()).hold();
		}
		SoftKeyboard.hide(context, field);
		search.setVisibility(View.GONE);
		return true;
	}

	void save(@NonNull Bundle state) {
		if (isOpen()) {
			state.putString(QUERY, field.getText().toString());
			state.putInt(SHOWN, shown);
			state.putSerializable(OPENED, new HashMap<>(opened));
			state.putBoolean(TYPED, field.hasFocus());
			state.putBoolean(KEYBOARD,
					SoftKeyboard.isOpenOrReturning(field));
		}
	}

	void restore(@NonNull Bundle state) {
		String typed = state.getString(QUERY);
		if (typed == null) {
			return;
		}
		open();
		if (walk == null) {
			begin();
		}
		field.setText(typed);
		field.setSelection(typed.length());
		shown = state.getInt(SHOWN);
		opened = opened(state);
		this.typed = state.getBoolean(TYPED);
		SoftKeyboard.restore(field, state.getBoolean(KEYBOARD));
	}

	/**
	 * The list is there again after a turn: the field has the focus again
	 * if it had it, whatever the code took meanwhile; whether it had.
	 */
	boolean typeOn() {
		boolean on = typed && isOpen();
		typed = false;
		return on && field.requestFocus();
	}

	@SuppressWarnings("unchecked")
	@NonNull
	private static Map<String, Integer> opened(@NonNull Bundle state) {
		var opened = (Map<String, Integer>) state.getSerializable(OPENED);
		// What the app saved before an update has none.
		return opened != null ? opened : Map.of();
	}

	private void open() {
		search.setVisibility(View.VISIBLE);
		field.requestFocus();
		buttons.setVisibility(View.GONE);
		column.setSearching(true);
	}

	private void type(@NonNull String text) {
		String typed = Finding.words(text).isEmpty() ? ""
				: Normalizer.normalize(text.trim(), Normalizer.Form.NFC);
		if (typed.equals(query)) {
			return;
		}
		query = typed;
		shown = Reading.PAGE;
		opened = Map.of();
		entered = false;
		if (typed.isEmpty()) {
			standing(false);
			result = null;
			browser.refresh();
		} else if (walk == null) {
			begin();
		}
		ask();
	}

	// Whether what Explore holds waits: for its own tags too, which would
	// else come under Community.
	private static boolean holds(@NonNull Walk walk) {
		return !walk.stopped && !walk.waited &&
				(walk.reading > 0 || walk.waiting > 0);
	}

	// The results of a place stand under its sign and line.
	@NonNull
	private List<Listing.Section> placed(
			@NonNull List<Listing.Section> sections) {
		List<Listing.Section> placed = new ArrayList<>();
		for (Listing.Section section : sections) {
			boolean examples = context.getString(R.string.nav_examples)
					.equals(section.heading());
			if (examples || context.getString(R.string.nav_community)
					.equals(section.heading())) {
				placed.add(Listing.Section.listed(null, List.of(Explore.heading(
						examples ? Explore.EXAMPLES : Explore.COMMUNITY,
						section.heading(), context.getString(examples
								? R.string.nav_examples_line
								: R.string.nav_community_line)))));
				section = section.with(null);
			}
			placed.add(section);
		}
		return placed;
	}

	private void begin() {
		Finding finding = new Finding(new Finding.Words(
				context.getString(R.string.nav_my_shaders),
				context.getString(R.string.nav_examples),
				context.getString(R.string.nav_community),
				context.getString(R.string.nav_show_more),
				context.getString(R.string.nav_shown_of),
				context.getString(R.string.nav_in_folder),
				shaders -> context.getResources().getQuantityString(
						R.plurals.nav_search_copies, shaders, shaders),
				shaders -> context.getResources().getQuantityString(
						R.plurals.nav_search_differ, shaders, shaders),
				context.getString(R.string.nav_search_code)));
		finding.speak(TagWords.language(Locale.getDefault()));
		Walk walk = new Walk(finding);
		this.walk = walk;
		handler.postDelayed(() -> {
			walk.waitedForWords = true;
			if (walk == this.walk && query.isEmpty()) {
				ask();
			}
		}, WAIT_MILLIS);
		mount();
	}

	// What Explore holds waited long enough for the rest.
	private void waited(@NonNull Walk walk) {
		walk.waited = true;
		if (walk == this.walk && held) {
			ask();
		}
	}

	private void end() {
		standing(false);
		words = List.of();
		if (walk != null) {
			walk.stopped = true;
			for (OpenProject project : walk.projects.values()) {
				holds.release(project);
			}
			walk = null;
		}
	}

	private boolean searches(@NonNull Row mount) {
		for (Row searched : mounts()) {
			if (searched.key().equals(mount.key())) {
				return true;
			}
		}
		return false;
	}

	// Collects what is in the folder opened before with id, which the keys
	// of its rows start with key: what the drawer read of it already, else
	// by one walk.
	private void read(@NonNull Walk walk, @NonNull String id,
			@NonNull String key, boolean explore, @Nullable String here) {
		++walk.reading;
		// It is to be searched too.
		walk.coded &= !CodeSearch.searches(query);
		if (explore) {
			walk.explores.add(id);
		} else {
			++walk.mine;
		}
		holds.look(id, opened -> {
			OpenProject project = opened.project();
			if (walk != this.walk) {
				if (project != null) {
					holds.release(project);
				}
				return;
			} else if (project == null) {
				++walk.unread;
				--walk.reading;
				walk.mine -= explore ? 0 : 1;
				ask();
				return;
			}
			OpenProject before = walk.projects.put(id, project);
			if (before != null) {
				holds.release(before);
			}
			walk.log((explore ? "Explore" : "mine") + " opened");
			FolderSource.Looks looks = browser.looks(id);
			Set<String> unsaved = FolderSource.paths(project.stuck());
			Set<String> outside = FolderSource.paths(
					project.conflicts().keySet());
			Set<String> passes = FolderListing.passes(
					FolderSource.used(project));
			// What the drawer read already, taken here: Kept is the main
			// thread's. It counts, as what a walk reads does.
			Kept place = Kept.of(id);
			List<OpenProject.Item> kept = place.items;
			Map<String, String> known = place.called;
			Map<String, Kept.Named> named = place.named;
			// The drawer does not read through a provider of the system.
			boolean reads = !(project.files().stored() instanceof SafProjectFiles);
			if (kept != null) {
				walk.read.addAndGet(kept.size());
			}
			FolderSource.LOOKS.execute(() -> {
				Shown wallpaper = looks.wallpaper();
				// Asked for up to 200 rows before the first name is shown.
				FolderSource.Looks pictures = looks.listed();
				Finding.Root root = new Finding.Root(id, key, unsaved, outside,
						passes, wallpaper,
						item -> FolderSource.picture(pictures, item), explore,
						here, project.noProject() == null);
				List<OpenProject.Item> items = new ArrayList<>();
				if (kept != null) {
					Map<String, ProjectPath> entries =
							ContentsReader.named(project, kept, named);
					handler.post(() -> take(walk, root, kept, entries, null));
					items.addAll(kept);
				} else {
					// A folder is told with what is in it: a shader takes the
					// place of its folder, which was seen in it else.
					ArrayDeque<OpenProject.Item> folders = new ArrayDeque<>();
					project.walk(null, folder -> {
						List<OpenProject.Item> told = new ArrayList<>();
						if (!folders.isEmpty()) {
							told.add(folders.remove());
						}
						for (OpenProject.Item item : folder.items()) {
							// No ?: of the two: their common type is newer than
							// most Androids.
							if (item.folder()) {
								folders.add(item);
							} else {
								told.add(item);
							}
						}
						Map<String, ProjectPath> entries = reads
								? ContentsReader.named(project,
										folder.items(), named)
								: Map.of();
						handler.post(() -> take(walk, root, told,
								entries, folder.said() != null
								? SaidWords.of(context, folder.said())
								: null));
						items.addAll(folder.items());
						return walk.read.addAndGet(folder.items().size()) <=
								MOST && !walk.stopped;
					});
					// It was too much to go into these.
					List<OpenProject.Item> rest = new ArrayList<>(folders);
					if (!rest.isEmpty()) {
						handler.post(() -> take(walk, root, rest, Map.of(),
								null));
					}
				}
				// As the drawer calls them, which reads no names through a
				// provider of the system.
				Map<String, String> called = kept != null
						? known
						: !reads || items.size() > MOST
						? Map.of()
						: ContentsReader.called(project, items,
								new Contents("", items, ContentsReader.named(
										project, items, named)));
				Map<String, String> said = explore
						? sentences(project, items, Locale.getDefault())
						: Map.of();
				// No README is in Locale.ROOT: the one without a language.
				Map<String, String> english = explore
						? sentences(project, items, Locale.ROOT)
						: Map.of();
				if (!called.isEmpty() || explore) {
					handler.post(() -> {
						walk.found.add(() -> {
							walk.finding.say(root, said);
							walk.finding.also(root, english);
							walk.finding.call(root, called);
						});
						if (explore && browser.others() != null) {
							walk.examples = root;
							takeOthers(walk);
						}
						ask();
					});
				}
				List<OpenProject.Item> files = readable(root, items, reads);
				tags(walk, root, project, files, place);
				handler.post(() -> {
					// Not the place shown, read before it was known to be
					// the examples'.
					if (explore || !walk.explores.contains(id)) {
						walk.sources.add(new Source(root, project, files,
								place.touched));
					}
					--walk.reading;
					walk.mine -= explore ? 0 : 1;
					walk.cut = walk.read.get() > MOST;
					ask();
				});
			});
		});
	}

	private void takeOthers(@NonNull Walk walk) {
		OtherShaders others = browser.others();
		walk.listed = others.list();
		walk.found.add(others.into(walk.finding, walk.examples));
	}

	// The shader files among items, whose text is read, in the order in
	// which they rank, as what is told later comes below what was told
	// before. A folder of Android's dialog is read slowly, which reads is
	// false for: there only the shaders in the folder shown are.
	@NonNull
	private static List<OpenProject.Item> readable(@NonNull Finding.Root root,
			@NonNull List<OpenProject.Item> items, boolean reads) {
		String here = root.here();
		List<OpenProject.Item> files = new ArrayList<>();
		if (!reads && here == null) {
			return files;
		}
		Set<String> shaderFolders = new HashSet<>();
		if (!reads) {
			for (OpenProject.Item item : items) {
				if (item.path().getFileName().equals(
						ProjectManifest.MAIN.toString())) {
					shaderFolders.add(item.path().getFolder());
				}
			}
		}
		for (OpenProject.Item item : items) {
			if (!item.folder() && Tags.isShader(item.path().toString()) &&
					(reads || isShown(item.path(), here, shaderFolders))) {
				files.add(item);
			}
		}
		Collections.sort(files, (a, b) -> {
			int order = Integer.compare(depth(a), depth(b));
			return order != 0 ? order : String.CASE_INSENSITIVE_ORDER.compare(
					a.path().toString(), b.path().toString());
		});
		return files;
	}

	// Reads files for their tags, off the main thread. What place keeps of
	// a file that is listed as it was is not read again.
	private void tags(@NonNull Walk walk, @NonNull Finding.Root root,
			@NonNull OpenProject project,
			@NonNull List<OpenProject.Item> files, @NonNull Kept place) {
		// It keeps what it listed: else every file lists its folders again.
		ProjectStore store = project.files().walk();
		Map<String, Set<String>> batch = new HashMap<>();
		// Most shaders have the same few.
		Map<Set<String>, Set<String>> same = new HashMap<>();
		int seen = 0;
		for (OpenProject.Item item : files) {
			if (walk.stopped) {
				return;
			}
			if (++seen % BATCH == 0 && !batch.isEmpty()) {
				tell(walk, root, batch);
				batch = new HashMap<>();
			}
			String path = item.path().toString();
			if (!Tags.reads(path)) {
				continue;
			}
			// Saved since it was listed: neither its size nor what is kept
			// is right.
			boolean saved = place.touched.containsKey(path);
			Kept.Tagged known = place.tagged.get(path);
			if (saved || known == null || !known.file().equals(item)) {
				byte[] text = head(store, item, saved);
				if (text == null) {
					continue;
				}
				Set<String> words = Tags.of(new String(text,
						StandardCharsets.UTF_8));
				Set<String> one = same.get(words);
				if (one == null) {
					same.put(words, words);
					one = words;
				}
				known = new Kept.Tagged(item, one);
				// Without a time only the app's own examples stay as they are.
				if (!saved && (root.explore() ||
						item.modified() != ProjectStore.UNKNOWN)) {
					place.tagged.put(path, known);
				}
			}
			if (known.words().isEmpty()) {
				continue;
			}
			batch.put(path, known.words());
		}
		if (!batch.isEmpty()) {
			tell(walk, root, batch);
		}
	}

	// What of a file is read; saved says that its listed size is not right.
	@Nullable
	private static byte[] head(@NonNull ProjectStore store,
			@NonNull OpenProject.Item item, boolean saved) {
		return store.head(item.path(), !saved && item.size() >= 0
				? (int) Math.min(item.size(), TAGGED)
				: TAGGED);
	}

	// Searches the text of the files for query, a place at a time as they
	// are read, mine before the examples, and anew for other words. Off the
	// main thread, and no further once the query is another or the search
	// stopped.
	private void code(@NonNull Walk walk) {
		if (walk.stopped) {
			return;
		}
		if (!query.equals(walk.coding)) {
			walk.coding = query;
			walk.code = new CodeSearch(query);
			walk.hits = List.of();
			walk.searched.clear();
			walk.busy = false;
			walk.coded = !CodeSearch.searches(query);
		}
		if (walk.busy || walk.coded) {
			return;
		}
		Source next = null;
		for (Source source : walk.sources) {
			if (!walk.searched.contains(source) &&
					(!source.root().explore() || walk.mine == 0) &&
					(next == null || source.rank() < next.rank())) {
				next = source;
			}
		}
		if (next == null) {
			if (walk.reading == 0) {
				walk.coded = true;
				ask();
			}
			return;
		}
		walk.busy = true;
		walk.searched.add(next);
		Source source = next;
		CodeSearch search = walk.code;
		// With what is typed and not saved yet, taken on this thread.
		ProjectStore store =
				((ProjectStore) source.project().edited()).walk();
		List<CodeSearch.Hit> hits = new ArrayList<>(walk.hits);
		FolderSource.LOOKS.execute(() -> {
			List<OpenProject.Item> files = new ArrayList<>(source.files());
			// One's own before the copies of libraries.
			Collections.sort(files, (a, b) -> Boolean.compare(
					CodeSearch.isCopy(a.path().toString()),
					CodeSearch.isCopy(b.path().toString())));
			long told = SystemClock.uptimeMillis();
			int toldOf = hits.size();
			for (OpenProject.Item item : files) {
				if (walk.stopped || walk.code != search ||
						hits.size() == CodeSearch.MOST) {
					break;
				}
				byte[] text = head(store, item, source.touched().containsKey(
						item.path().toString()));
				CodeSearch.Hit hit = text != null
						? search.read(source.root(), item, text) : null;
				if (hit != null) {
					hits.add(hit);
				}
				// What is there shows while the rest of a big one is read.
				if (hits.size() > toldOf &&
						SystemClock.uptimeMillis() - told > TELL_MILLIS) {
					toldOf = hits.size();
					told = SystemClock.uptimeMillis();
					tellCode(walk, search, hits, false);
				}
			}
			tellCode(walk, search, hits, true);
		});
	}

	private void tellCode(@NonNull Walk walk, @NonNull CodeSearch search,
			@NonNull List<CodeSearch.Hit> hits, boolean done) {
		List<CodeSearch.Hit> now = new ArrayList<>(hits);
		handler.post(() -> {
			if (walk == this.walk && walk.code == search) {
				walk.hits = now;
				walk.busy = !done;
				walk.coded = now.size() == CodeSearch.MOST;
				ask();
			}
		});
	}

	private static int depth(@NonNull OpenProject.Item item) {
		String path = item.path().toString();
		int depth = 0;
		for (int i = path.indexOf('/'); i > -1; i = path.indexOf('/', i + 1)) {
			++depth;
		}
		return depth;
	}

	// Whether the shader the file at path is part of stands in the folder
	// at here: the file itself, or a folder with a main.frag.
	static boolean isShown(@NonNull ProjectPath path,
			@NonNull String here, @NonNull Set<String> shaderFolders) {
		String folder = path.getFolder();
		if (folder.equals(here)) {
			return true;
		}
		int slash = folder.lastIndexOf('/');
		return shaderFolders.contains(folder) &&
				folder.substring(0, Math.max(0, slash)).equals(here);
	}

	private void tell(@NonNull Walk walk, @NonNull Finding.Root root,
			@NonNull Map<String, Set<String>> files) {
		handler.post(() -> {
			walk.found.add(() -> walk.finding.tag(root, files));
			ask();
		});
	}

	// What the README of each subject of Explore says of its examples, by
	// their paths, for reader: the line after the link to one.
	@NonNull
	private static Map<String, String> sentences(
			@NonNull OpenProject project,
			@NonNull List<OpenProject.Item> items,
			@NonNull Locale reader) {
		Set<String> names = new HashSet<>();
		for (OpenProject.Item item : items) {
			names.add(item.path().getFileName());
		}
		Map<String, String> said = new HashMap<>();
		List<String> readmes = Readme.of(names, reader);
		for (String subject : Explore.SUBJECTS) {
			Readme.Page page = Readme.page(readmes, names, name ->
					project.files().head(ProjectPath.parse(
							subject + "/" + name).value(), Readme.HEAD));
			if (page == null) {
				continue;
			}
			for (Readme.Linked linked : page.linked()) {
				if (linked.line() != null) {
					said.put(subject + "/" + linked.name(), linked.line());
				}
			}
		}
		return said;
	}

	private void take(@NonNull Walk walk, @NonNull Finding.Root root,
			@NonNull List<OpenProject.Item> items,
			@NonNull Map<String, ProjectPath> entries,
			@Nullable String problem) {
		if (!walk.stopped) {
			walk.log((root.explore() ? "Explore" : "mine") + " listed");
			walk.unread += problem != null ? 1 : 0;
			walk.found.add(() -> walk.finding.add(root, items, entries));
			ask();
		}
	}

	// What comes while it is asked is asked when it was answered.
	private void ask() {
		Walk walk = this.walk;
		if (walk == null || walk.asking) {
			return;
		}
		if (query.isEmpty()) {
			askWords(walk);
			return;
		}
		walk.asking = true;
		if (!walk.asked) {
			walk.asked = true;
			walk.log("first words asked");
			handler.postDelayed(() -> waited(walk), WAIT_MILLIS);
		}
		walk.worded = false;
		String asked = query;
		int most = shown;
		Map<String, Integer> open = opened;
		List<Runnable> found = walk.found;
		walk.found = new ArrayList<>();
		// All that was read by now is in found or taken already.
		boolean partial = holds(walk);
		boolean current = asked.equals(walk.coding);
		List<CodeSearch.Hit> had = current ? walk.hits : List.of();
		boolean done = current && walk.coded;
		// Lines of code come after the examples' names had their time.
		List<CodeSearch.Hit> hits = partial ? List.of() : had;
		boolean all = !partial && done;
		FolderSource.LOOKS.execute(() -> {
			walk.finding.hold(partial);
			walk.finding.code(hits);
			for (Runnable add : found) {
				add.run();
			}
			Finding.Result answer = walk.finding.find(asked, most, open);
			handler.post(() -> {
				walk.asking = false;
				boolean newest = asked.equals(query) && most == shown &&
						open.equals(opened);
				if (walk == this.walk && newest) {
					answered(answer, partial, all);
					code(walk);
				}
				// Or more of the texts was read meanwhile.
				if (walk == this.walk && (!newest || !walk.found.isEmpty() ||
						partial && !holds(walk) ||
						asked.equals(walk.coding) &&
								(walk.hits != had && !walk.hits.isEmpty() ||
										walk.coded != done))) {
					ask();
				}
			});
		});
	}

	// The words of what was read, off the main thread. Not before all of it
	// is, or a slow place had its time: with every folder they would come
	// in another order. Those that come later stand behind them.
	private void askWords(@NonNull Walk walk) {
		if (walk.reading > 0 && !walk.stopped && !walk.waitedForWords ||
				walk.worded && walk.found.isEmpty()) {
			return;
		}
		walk.asking = true;
		walk.worded = true;
		List<Runnable> found = walk.found;
		walk.found = new ArrayList<>();
		List<String> stood = words;
		FolderSource.LOOKS.execute(() -> {
			for (Runnable add : found) {
				add.run();
			}
			List<String> said = walk.finding.words(stood);
			handler.post(() -> {
				walk.asking = false;
				if (walk != this.walk) {
					return;
				}
				if (!said.equals(words)) {
					words = said;
					if (query.isEmpty()) {
						browser.refresh();
					}
				}
				ask();
			});
		});
	}

	private void answered(@NonNull Finding.Result answer, boolean partial,
			boolean all) {
		boolean searched = all || !CodeSearch.searches(answer.query());
		held = partial;
		// Nothing by name, and the texts are still read for this word: what
		// stands stays until that has something, or the list would blink
		// with every letter.
		if (!searched && answer.count() == 0 && result != null &&
				result.count() > 0 && walk != null && !walk.stopped) {
			standing(true);
			return;
		}
		standing(false);
		coded = searched;
		boolean other = result == null ||
				!result.query().equals(answer.query());
		// The first one after a rotation goes back to where it was.
		boolean stays = !other || result == null && browser.isRestoring();
		result = answer;
		if (walk != null && answer.count() > 0) {
			Walk first = walk;
			first.log("first rows found");
			OneShotPreDrawListener.add(browser.list(),
					() -> first.log("first rows drawn"));
		}
		browser.refresh();
		if (!stays) {
			browser.toTop();
		}
		enter();
		if (walk != null && (walk.stopped ||
				walk.reading == 0 && walk.found.isEmpty() && coded)) {
			say(answer.count());
		}
	}

	// The thin bar of a level read again, while the lines of the word before
	// stand: no notice then, which would move under them.
	private void standing(boolean still) {
		column.findViewById(R.id.page_reloading)
				.setVisibility(still ? View.VISIBLE : View.GONE);
	}

	private void enter() {
		if (entered && result != null && result.exact() != null &&
				result.query().equals(query)) {
			browser.tap(result.exact());
		}
	}

	// How many there are, when that changed and the folders are read.
	private void say(int count) {
		String now = count > 0
				? context.getString(R.string.a11y_find_matches,
						String.valueOf(count))
				: context.getString(R.string.a11y_find_none);
		if (!now.equals(said)) {
			said = now;
			field.announceForAccessibility(now);
		}
	}

	@Nullable
	private Notice notice(@NonNull Walk walk, @NonNull Finding.Result found) {
		int unread = walk.unread + walk.waiting;
		String line = unread > 0
				? context.getResources().getQuantityString(
						R.plurals.nav_search_unread, unread, unread)
				: null;
		if (walk.stopped) {
			return new Notice(Notice.Kind.SEARCH_STOPPED, line);
		} else if (walk.reading > 0 || !coded) {
			return new Notice(Notice.Kind.SEARCHING, line);
		}
		if (found.count() == 0) {
			String none = context.getString(CodeSearch.searches(found.query())
					? R.string.nav_search_none_code
					: R.string.nav_search_none, found.query());
			line = line != null ? none + "\n" + line : none;
		}
		if (walk.cut) {
			String cut = context.getString(R.string.nav_search_cut);
			line = line != null ? line + "\n" + cut : cut;
		}
		return line != null ? new Notice(Notice.Kind.SEARCHED, line) : null;
	}
}
