package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.snackbar.Snackbar;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.app.ShaderEditorApp;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

/**
 * Uses: every place a word is written in the folder of the file shown,
 * in a sheet, and Rename in it. The places are found off the main thread
 * in the texts of the moment the sheet is shown, and the sheet shows
 * once the syntax trees of what runs said what each place in code
 * means. After a tap on a place,
 * the strip's key leads back to where Uses was asked and shows the
 * sheet again, found again. A rename changes the places ticked in every
 * file in one turn, one step in each file, all of which one Undo takes
 * back; it changes nothing where a text is no longer the one its places
 * were found in, and finds them again instead.
 */
final class WordUses {
	interface Host {
		/** The files around the file shown, or null outside a folder. */
		@Nullable
		FileLinks links();

		@NonNull
		Document document();

		/**
		 * What the document's last analysis knows of its text, or null
		 * while that is of an older text.
		 */
		@Nullable
		Knowledge known();

		/**
		 * Go to column, from 0, of line, from 1, of file, a path of the
		 * project, or of the file shown for null; the key back leads to
		 * where the caret was, then runs back, if not null.
		 */
		void jump(@Nullable String file, int line, int column,
				@Nullable Runnable back);

		/** The code takes the focus again, and the keyboard if it was up. */
		void refocus(boolean keyboard);

		/** Run what runs from the texts now, if edits run it. */
		void run();
	}

	// The places of a word, the texts they were found in by file, and
	// the scope a rename stays in: for a local the functions that hold
	// what a rename changes, else the files connected to the shown one.
	private record Found(@NonNull UsesSheet.Content content,
			@NonNull Map<String, Text> texts,
			@Nullable List<WordPlaces.Function> functions,
			@NonNull Set<String> connected) {
	}

	/**
	 * A rename of from, and the word and the word left that were listed
	 * before it: Undo in any file it changed takes back all of it.
	 */
	static final class Rename implements Document.Link {
		private final String from;
		private final String word;
		@Nullable
		private final String left;
		private final Map<Document, ProjectPath> changed =
				new LinkedHashMap<>();

		private Rename(@NonNull String from, @NonNull String word,
				@Nullable String left) {
			this.from = from;
			this.word = word;
			this.left = left;
		}
	}

	// A sheet shown, kept over a rotation: what it was asked for and
	// what was done in it.
	private record Kept(@NonNull String word, @Nullable String left,
			@Nullable String declared, int at, boolean keyboard,
			boolean renamable, @Nullable Set<String> regions,
			@NonNull Document asking, @NonNull UsesSheet.State sheet) {
	}

	private static final Executor FINDER = Executors.newSingleThreadExecutor();
	// How long a rename that broke the build is told.
	private static final int BROKE_MILLIS = 10_000;

	private final View view;
	private final Host host;
	// Counts the requests: the answer to an older one is dropped.
	private int asked;
	// The sheet of the word asked about last, the word, the word a
	// rename left in places, else null, where the word is declared,
	// null for the file shown, and the document it was asked in, which
	// the key back returns to.
	@Nullable
	private UsesSheet sheet;
	@NonNull
	private String word = "";
	@Nullable
	private String left;
	@Nullable
	private String declared;
	@Nullable
	private Document asking;
	private boolean renamable;
	private boolean keyboard;
	// Where the name asked is written in the shown file, else -1 for
	// at the caret; the functions a rename that left the word left was
	// in, by name, or null.
	private int at = -1;
	@Nullable
	private Set<String> regions;
	// What the sheet lists, or null before it does.
	@Nullable
	private Found found;
	// Shows the sheet again once asking is shown, or null.
	@Nullable
	private Runnable back;

	WordUses(@NonNull View view, @NonNull Host host) {
		this.view = view;
		this.host = host;
	}

	boolean offered() {
		return host.links() != null;
	}

	/**
	 * Show the places of word, declared in file, a path of the project,
	 * or in the file shown for null, and written at offset at, or at the
	 * caret for -1; keyboard tells whether the keyboard comes back when
	 * the sheet goes; renamable whether Rename is offered; rename
	 * whether the sheet opens renaming.
	 */
	void show(@NonNull String word, @Nullable String file, int at,
			boolean keyboard, boolean renamable, boolean rename) {
		show(word, file, at, keyboard, renamable, rename, null, null);
	}

	/**
	 * Return the sheet shown, for {@link #restore} after a rotation, or
	 * null.
	 */
	@Nullable
	Object kept() {
		return sheet != null && sheet.isShowing() && asking != null
				? new Kept(word, left, declared, at, keyboard, renamable,
				regions, asking, sheet.state())
				: null;
	}

	/**
	 * Show the sheet of kept again, as it was, once the document it was
	 * asked in is shown.
	 */
	void restore(@Nullable Object kept) {
		if (kept instanceof Kept k) {
			asking = k.asking();
			back = () -> {
				show(k.word(), k.declared(), k.at(), k.keyboard(),
						k.renamable(), false, k.left(), k.regions());
				sheet.restore(k.sheet());
			};
		}
	}

	// Shows the places of word, and of left, a word a rename left in
	// regions, the functions it was in by name.
	private void show(@NonNull String word, @Nullable String file, int at,
			boolean keyboard, boolean renamable, boolean rename,
			@Nullable String left, @Nullable Set<String> regions) {
		this.word = word;
		this.at = at;
		this.left = left;
		this.regions = regions;
		declared = file;
		this.renamable = renamable;
		this.keyboard = keyboard;
		asking = host.document();
		found = null;
		back = null;
		UsesSheet shown = new UsesSheet(view.getContext(),
				ShaderEditorApp.preferences.getFont(), new UsesSheet.Actions() {
			@Override
			public void go(@NonNull WordPlaces.Place place) {
				WordUses.this.go(place);
			}

			@Nullable
			@Override
			public String problem(@NonNull String name) {
				int problem = WordUses.problem(name, WordUses.this.word);
				return problem < 0 ? "" : problem == 0 ? null
						: context().getString(problem, name);
			}

			@Override
			public void used(@NonNull String name,
					@NonNull UsesSheet.Warn warn) {
				WordUses.this.used(name, warn);
			}

			@Override
			public void rename(@NonNull String name,
					@NonNull Set<WordPlaces.Place> places) {
				apply(WordUses.this.word, name, places);
			}

			@Override
			public void renameLeft(@NonNull WordPlaces.Place place) {
				if (left != null) {
					apply(left, WordUses.this.word,
							Collections.singleton(place));
				}
			}
		});
		shown.setOnDismiss(() -> view.post(() -> host.refocus(keyboard)));
		if (rename) {
			shown.renameFirst();
		}
		sheet = shown;
		find();
	}

	/** The editor shows document now. */
	void shown(@NonNull Document document) {
		Runnable again = back;
		if (again != null && document == asking) {
			back = null;
			// Once the file links know the file shown too.
			view.post(again);
		}
	}

	/**
	 * Return the text of why name cannot replace word: -1 when it is
	 * no other name, 0 when it can.
	 */
	static int problem(@NonNull String name, @NonNull String word) {
		if (name.isEmpty() || name.equals(word)) {
			return -1;
		}
		for (int i = 0, length = name.length(); i < length; ++i) {
			char c = name.charAt(i);
			if (!(c == '_' || (c >= 'a' && c <= 'z') ||
					(c >= 'A' && c <= 'Z') ||
					(i > 0 && c >= '0' && c <= '9'))) {
				return R.string.name_not_glsl;
			}
		}
		if (GlslWords.style(name, 0, name.length()) != Style.IDENTIFIER) {
			return R.string.name_word_of_glsl;
		} else if (name.startsWith("gl_")) {
			return R.string.name_gl;
		} else if (name.contains("__")) {
			return R.string.name_reserved;
		}
		return 0;
	}

	// Finds the places of the word, and of the word left in the scope of
	// the rename that left them, and lists them in the sheet.
	private void find() {
		FileLinks links = host.links();
		UsesSheet shown = sheet;
		if (links == null || shown == null) {
			return;
		}
		Document document = host.document();
		String file = links.file().toString();
		Text text = document.text();
		int offset = at >= 0 ? at : document.selection().start();
		String word = this.word;
		String left = this.left;
		String declared = this.declared != null ? this.declared : file;
		boolean renamable = this.renamable;
		Set<String> regions = this.regions;
		Knowledge analysed = host.known();
		int ask = ++asked;
		links.folderTexts(folder -> FINDER.execute(() -> {
			Map<String, Text> texts = new LinkedHashMap<>();
			Map<String, List<String>> names = new LinkedHashMap<>();
			for (Map.Entry<ProjectPath, Text> entry :
					folder.texts().entrySet()) {
				String path = entry.getKey().toString();
				texts.put(path, entry.getValue());
				List<String> named = new ArrayList<>();
				for (ProjectPath to : folder.names().get(entry.getKey())) {
					named.add(to.toString());
				}
				names.put(path, named);
			}
			// The shown file as the caret's offset belongs to it.
			texts.put(file, text);
			List<WordPlaces.Place> places = places(texts, word);
			boolean glued = false;
			for (Text one : texts.values()) {
				glued |= WordPlaces.glues(one);
			}
			// The analysis' reading of the text, or one as the analysis
			// will read it.
			Knowledge known = analysed != null ? analysed
					: GlslKnowledge.of(text.toString());
			WordPlaces.Function function = WordPlaces.functionOf(known,
					offset, word);
			if (function == null && left != null) {
				function = WordPlaces.functionOf(known, offset, left);
			}
			Set<String> connected = WordPlaces.connected(names, file);
			List<WordPlaces.Group> groups = WordPlaces.group(places, file,
					declared, function, connected);
			List<WordPlaces.Place> leftOver = new ArrayList<>();
			List<WordPlaces.Function> scopes = functions(known, regions,
					null, file);
			for (WordPlaces.Function in : left == null ? List.<WordPlaces.Function>of()
					: scopes.isEmpty() ? Collections.singletonList(function)
					: scopes) {
				for (WordPlaces.Place place : WordPlaces.inScope(
						places(texts, left), file, in, connected)) {
					if (!leftOver.contains(place)) {
						leftOver.add(place);
					}
				}
			}
			if (!leftOver.isEmpty()) {
				groups.add(0, new WordPlaces.Group(
						WordPlaces.Group.Kind.LEFT, left, leftOver));
			}
			// What each place means and what a rename of the one asked
			// changes, told by the trees of the texts it was found in.
			List<WordPlaces.Place> rows = new ArrayList<>();
			List<BuiltTrees.Place> spelled = new ArrayList<>();
			Map<ProjectPath, Text> read = new HashMap<>();
			for (Map.Entry<String, Text> entry : texts.entrySet()) {
				ProjectParseResult<ProjectPath> path = ProjectPath.parse(
						entry.getKey());
				if (path.isSuccess()) {
					read.put(path.value(), entry.getValue());
				}
			}
			int caret = -1;
			for (WordPlaces.Group group : groups) {
				boolean leftGroup = group.kind() == WordPlaces.Group.Kind.LEFT;
				int length = (leftGroup ? group.name() : word).length();
				for (WordPlaces.Place place : group.places()) {
					ProjectParseResult<ProjectPath> path = ProjectPath.parse(
							place.file());
					if (!path.isSuccess()) {
						continue;
					} else if (!leftGroup && place.file().equals(file) &&
							place.start() <= offset &&
							offset <= place.start() + length) {
						caret = rows.size();
					}
					rows.add(place);
					spelled.add(new BuiltTrees.Place(path.value(),
							place.line(), place.column(),
							place.column() + length, place.code()));
				}
			}
			boolean glues = glued;
			WordPlaces.Function in = function;
			int anchor = caret;
			view.post(() -> links.uses(folder, read, spelled, anchor, uses -> {
				if (ask != asked || !view.isAttachedToWindow()) {
					return;
				} else if (document.text() != text) {
					// The text changed on the way: find them again.
					find();
					return;
				}
				Map<WordPlaces.Place, BuiltTrees.Definition> means =
						new HashMap<>();
				for (int i = 0; uses != null && i < rows.size(); ++i) {
					BuiltTrees.Definition d = uses.meanings().get(i);
					if (d != null && (!rows.get(i).comment() ||
							d.why() == null ||
							(d.why() != BuiltTrees.Why.NO_NAME &&
									d.why() != BuiltTrees.Why.NOT_COMPILED))) {
						means.put(rows.get(i), d);
					}
				}
				Set<WordPlaces.Place> ticked = new HashSet<>();
				for (int i : uses != null ? uses.renamed() : Set.<Integer>of()) {
					ticked.add(rows.get(i));
				}
				List<WordPlaces.Function> held = in == null ? null
						: functions(known, null, ticked, file);
				if (held != null && held.isEmpty()) {
					held.add(in);
				}
				// Empty where nothing could be read, null where nothing
				// is told.
				found = new Found(new UsesSheet.Content(word, file, groups,
						folder.unread(), glues, renamable, uses == null
						? Map.of() : means.isEmpty() ? null : means, ticked,
						uses != null ? uses.refused() : null), texts, held,
						connected);
				shown.show(found.content());
			}));
		}));
	}

	// The functions of known, the analysis of file, that are named in
	// names, or that hold one of places, in order.
	@NonNull
	static List<WordPlaces.Function> functions(
			@NonNull Knowledge known, @Nullable Set<String> names,
			@Nullable Collection<WordPlaces.Place> places,
			@NonNull String file) {
		List<WordPlaces.Function> functions = new ArrayList<>();
		// The starts of places in file, sorted: a function holds one when
		// the first start from its beginning on lies before its end.
		int[] starts = new int[places != null ? places.size() : 0];
		int count = 0;
		for (WordPlaces.Place place : places != null ? places
				: List.<WordPlaces.Place>of()) {
			if (place.file().equals(file)) {
				starts[count++] = place.start();
			}
		}
		Arrays.sort(starts, 0, count);
		for (Knowledge.Symbol symbol : known.symbols()) {
			int first = Arrays.binarySearch(starts, 0, count, symbol.from());
			first = first < 0 ? -first - 1 : first;
			boolean holds = (names != null && names.contains(symbol.name())) ||
					(first < count && starts[first] < symbol.to());
			if (holds && symbol.kind() == Knowledge.Kind.FUNCTION) {
				functions.add(new WordPlaces.Function(symbol.name(),
						symbol.from(), symbol.to()));
			}
		}
		return functions;
	}

	@NonNull
	private static List<WordPlaces.Place> places(
			@NonNull Map<String, Text> texts, @NonNull String word) {
		List<WordPlaces.Place> places = new ArrayList<>();
		for (Map.Entry<String, Text> entry : texts.entrySet()) {
			places.addAll(WordPlaces.in(entry.getKey(), entry.getValue(),
					word));
		}
		return places;
	}

	// Goes to place; the key back shows the sheet again.
	private void go(@NonNull WordPlaces.Place place) {
		FileLinks links = host.links();
		UsesSheet was = sheet;
		if (links == null) {
			return;
		}
		host.jump(place.file().equals(links.file().toString())
				? null
				: place.file(), place.line() + 1, place.column(), () -> {
			if (sheet == was) {
				back = this::find;
				shown(host.document());
			}
		});
	}

	// Tells warn where name is written in the scope of the rename.
	private void used(@NonNull String name, @NonNull UsesSheet.Warn warn) {
		Found now = found;
		if (now == null) {
			return;
		}
		String shown = now.content().shown();
		FINDER.execute(() -> {
			WordPlaces.Place first = null;
			for (WordPlaces.Function in : now.functions() != null
					? now.functions() : Collections.<WordPlaces.Function>singletonList(null)) {
				WordPlaces.Place one = WordPlaces.firstInScope(
						places(now.texts(), name), shown, in, now.connected());
				first = first != null ? first : one;
			}
			Context context = context();
			String where = first == null
					? null
					: now.functions() != null
					? context.getString(R.string.name_used_function, name,
					first.line() + 1)
					: first.file().equals(shown)
					? context.getString(R.string.name_used_here, name,
					first.line() + 1)
					: context.getString(R.string.name_used_in, name,
					first.file(), first.line() + 1);
			view.post(() -> warn.warn(where));
		});
	}

	// Writes to in places of from, found in what is listed; then lists
	// the places of to, with what was left of from. Files not in memory
	// are loaded first; nothing changes when one cannot be, or when a
	// text is no longer the one its places were found in.
	private void apply(@NonNull String from, @NonNull String to,
			@NonNull Set<WordPlaces.Place> places) {
		FileLinks links = host.links();
		Found was = found;
		if (links == null || was == null || places.isEmpty()) {
			return;
		}
		Map<String, List<WordPlaces.Place>> byFile = new LinkedHashMap<>();
		List<ProjectPath> paths = new ArrayList<>();
		for (WordPlaces.Place place : places) {
			List<WordPlaces.Place> inFile = byFile.get(place.file());
			if (inFile == null) {
				ProjectParseResult<ProjectPath> path = ProjectPath.parse(
						place.file());
				if (!path.isSuccess()) {
					return;
				}
				inFile = new ArrayList<>();
				byFile.put(place.file(), inFile);
				paths.add(path.value());
			}
			inFile.add(place);
		}
		links.load(paths, problem -> {
			if (found != was) {
				return;
			} else if (problem != null) {
				tell(context().getString(R.string.uses_not_renamed, problem));
				return;
			}
			links.folderTexts(folder -> write(links, was, from, to, places,
					paths, byFile, folder));
		});
	}

	// Writes to in places of from, by file, unless a text of folder, or
	// of a document of paths now, is not the one it was found in.
	private void write(@NonNull FileLinks links, @NonNull Found was,
			@NonNull String from, @NonNull String to,
			@NonNull Set<WordPlaces.Place> places,
			@NonNull List<ProjectPath> paths,
			@NonNull Map<String, List<WordPlaces.Place>> byFile,
			@NonNull OpenProject.FolderTexts folder) {
		if (found != was) {
			return;
		}
		Map<String, Text> now = new HashMap<>();
		for (Map.Entry<ProjectPath, Text> entry : folder.texts().entrySet()) {
			now.put(entry.getKey().toString(), entry.getValue());
		}
		now.put(links.file().toString(), host.document().text());
		List<Document> documents = new ArrayList<>();
		for (ProjectPath path : paths) {
			Document document = links.document(path);
			if (document == null) {
				tell(context().getString(R.string.uses_not_renamed, path));
				return;
			}
			documents.add(document);
			now.put(path.toString(), document.text());
		}
		if (!unchanged(was.texts(), now)) {
			find();
			tell(context().getString(R.string.uses_changed));
			return;
		}
		boolean built = links.builtWithoutErrors();
		Rename rename = new Rename(from, word, left);
		for (int i = 0; i < paths.size(); ++i) {
			write(documents.get(i), byFile.get(paths.get(i).toString()),
					from, to, rename);
			rename.changed.put(documents.get(i), paths.get(i));
		}
		renamed(rename, places.size(), false);
		// What built before and fails now says so, with Undo.
		if (built) {
			links.afterBuild(builds -> {
				if (!builds && rename.changed.keySet().iterator().next()
						.endsWith(rename)) {
					renamed(rename, places.size(), true);
				}
			});
		}
		host.run();
		// Where the name was asked moves with the places renamed before
		// it, and into the name it was in.
		if (at >= 0) {
			List<WordPlaces.Place> shown = byFile.get(links.file().toString());
			int shift = 0;
			int in = -1;
			for (WordPlaces.Place place : shown != null ? shown
					: List.<WordPlaces.Place>of()) {
				if (place.start() + from.length() <= at) {
					shift += to.length() - from.length();
				} else if (place.start() <= at) {
					in = place.start();
				}
			}
			at = (in >= 0 ? in : at) + shift;
		}
		word = to;
		left = from;
		regions = new HashSet<>();
		for (WordPlaces.Function function : was.functions() != null
				? was.functions() : List.<WordPlaces.Function>of()) {
			regions.add(function.name());
		}
		find();
	}

	/** Return whether now has the texts of then, by file, and no other. */
	static boolean unchanged(@NonNull Map<String, Text> then,
			@NonNull Map<String, Text> now) {
		for (Map.Entry<String, Text> entry : now.entrySet()) {
			Text was = then.get(entry.getKey());
			if (was == null || (was != entry.getValue() &&
					!was.toString().equals(entry.getValue().toString()))) {
				return false;
			}
		}
		return then.size() == now.size();
	}

	/**
	 * Write to in places of from in document, as one step of link,
	 * from the last place on, so that the offsets before stay.
	 */
	static void write(@NonNull Document document,
			@NonNull List<WordPlaces.Place> places, @NonNull String from,
			@NonNull String to, @NonNull Document.Link link) {
		List<WordPlaces.Place> sorted = new ArrayList<>(places);
		Collections.sort(sorted, (a, b) -> Integer.compare(b.start(),
				a.start()));
		document.beginBatch();
		for (WordPlaces.Place place : sorted) {
			document.replace(place.start(), place.start() + from.length(),
					Text.of(to));
		}
		document.link(link);
		document.endBatch();
	}

	/**
	 * Take back the step of link in every one of documents, or in none
	 * when one has another step after it: return that one, else null.
	 */
	@Nullable
	static Document takeBack(@NonNull Collection<Document> documents,
			@NonNull Document.Link link) {
		for (Document document : documents) {
			if (!document.endsWith(link)) {
				return document;
			}
		}
		for (Document document : documents) {
			document.undoLinked(link);
		}
		return null;
	}

	/**
	 * Take back all of rename in the files around the file shown now,
	 * or nothing, and say which.
	 */
	void undo(@NonNull Rename rename) {
		FileLinks links = host.links();
		Document stuck = null;
		for (Map.Entry<Document, ProjectPath> entry :
				rename.changed.entrySet()) {
			if (links == null ||
					links.document(entry.getValue()) != entry.getKey()) {
				stuck = entry.getKey();
				break;
			}
		}
		if (stuck == null) {
			stuck = takeBack(rename.changed.keySet(), rename);
		}
		if (stuck != null) {
			tell(context().getString(R.string.rename_not_undone, rename.from,
					rename.changed.get(stuck).getFileName()));
			return;
		}
		tell(context().getString(R.string.rename_undone, rename.from));
		// As the rename ran: the file shown may not be one it changed,
		// and only a change of that one runs by itself.
		host.run();
		if (sheet != null && sheet.isShowing()) {
			word = rename.word;
			left = rename.left;
			find();
		}
	}

	// Says that count places were renamed, and that the shader no
	// longer builds when broke, with Undo.
	private void renamed(@NonNull Rename rename, int count, boolean broke) {
		message(context().getResources().getQuantityString(broke
						? R.plurals.uses_renamed_broke
						: R.plurals.uses_renamed, count, count),
				broke ? BROKE_MILLIS : Snackbar.LENGTH_LONG).setAction(
				R.string.undo, v -> undo(rename)).show();
	}

	private void tell(@NonNull String message) {
		message(message, Snackbar.LENGTH_LONG).show();
	}

	// Over the sheet while it is shown, above its buttons.
	@NonNull
	private Snackbar message(@NonNull CharSequence text, int duration) {
		boolean onSheet = sheet != null && sheet.isShowing();
		Snackbar snackbar = Snackbar.make(onSheet ? sheet.getView() : view,
				text, duration);
		if (onSheet) {
			snackbar.setAnchorView(sheet.getBar());
		}
		return snackbar;
	}

	@NonNull
	private Context context() {
		return view.getContext();
	}
}
