package de.markusfisch.android.shadereditor.fragment;

import android.content.Context;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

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
import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.editor.WordPlaces;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.project.BuiltTrees;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectParseResult;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.syntax.FunctionDoc;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.tree.OneText;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.Message;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

/**
 * Uses, and Rename in its sheet. The places are found off the main thread
 * in the texts of the moment the sheet is shown. A rename changes every
 * file in one turn, one step in each, all of which one Undo takes back;
 * where a text is no longer the one its places were found in, it changes
 * nothing and finds them again instead. A text without a folder is asked
 * of its analysis' tree, on the thread that owns it.
 */
final class WordUses {
	interface Analysed {
		void run(@NonNull Analysis analysis);
	}

	interface Host {
		// null outside a folder.
		@Nullable
		FileLinks links();

		@NonNull
		Document document();

		// null while the last analysis is of an older text.
		@Nullable
		Knowledge known();

		// line from 1, column from 0, file null for the file shown; the key
		// back leads to where the caret was, then runs back, if not null.
		void jump(@Nullable String file, int line, int column,
				@Nullable Runnable back);

		// As jump, to another file, shown over this one: see FileLinks.look.
		void look(@NonNull String file, int line, int column,
				@Nullable String note, @Nullable LookSheet.Origin from);

		void refocus(boolean keyboard);

		// Runs what runs from the texts now, if edits run it.
		void run();

		// On this thread, once the last analysis is of the text now.
		void whenAnalysed(@NonNull Analysed then);

		void onAnalysisThread(@NonNull Runnable task);
	}

	// The places of a word, the texts they were found in by file, and
	// the scope a rename stays in: for a local the functions that hold
	// what a rename changes, else the files connected to the shown one.
	record Found(@NonNull UsesSheet.Content content,
			@NonNull Map<String, Text> texts,
			@Nullable List<WordPlaces.Function> functions,
			@Nullable Set<String> connected) {
	}

	// The groups of places a sheet lists, the function of the local
	// asked, and whether a text glues names with ##.
	private record Listed(@NonNull List<WordPlaces.Group> groups,
			@Nullable WordPlaces.Function function, boolean glues) {
	}

	// word and left are what was listed before it. Undo in any file it
	// changed takes back all of it.
	static final class Rename implements Document.Link {
		private final String from;
		private final String to;
		private final String word;
		@Nullable
		private final String left;
		private final Map<Document, ProjectPath> changed =
				new LinkedHashMap<>();

		private Rename(@NonNull String from, @NonNull String to,
				@NonNull String word, @Nullable String left) {
			this.from = from;
			this.to = to;
			this.word = word;
			this.left = left;
		}
	}

	// A sheet shown, kept over a rotation: what it was asked for and
	// what was done in it.
	private record Kept(@NonNull String word, @Nullable String left,
			@Nullable String declared, int at, boolean keyboard,
			@Nullable Set<String> regions,
			@NonNull Document asking, @NonNull UsesSheet.State sheet) {
	}

	private static final Executor FINDER = Executors.newSingleThreadExecutor();
	// The file of a text without a folder: its places name none.
	static final String ONE = "";
	private static final Set<String> UNIFORMS = UniformTable.builtins().names();

	private final View view;
	private final Host host;
	// Counts the requests, and the sheet's going: the search of an older
	// one ends, and its answer is dropped.
	private volatile int asked;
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
	// What a rotation kept, until its sheet shows again: another rotation
	// may come before the file is shown.
	@Nullable
	private Kept pending;

	WordUses(@NonNull View view, @NonNull Host host) {
		this.view = view;
		this.host = host;
	}

	// file is null for the file shown, at -1 for the caret; keyboard tells
	// whether the keyboard comes back when the sheet goes.
	void show(@NonNull String word, @Nullable String file, int at,
			boolean keyboard, boolean rename) {
		show(word, file, at, keyboard, rename, null, null);
	}

	// For restore after a rotation; null when none is shown.
	@Nullable
	Object kept() {
		if (pending != null) {
			return pending;
		}
		return sheet != null && sheet.isShowing() && asking != null
				? new Kept(word, left, declared, at, keyboard, regions,
				asking, sheet.state())
				: null;
	}

	// The screen goes, after kept(): a sheet left showing would hold it.
	void close() {
		++asked;
		pending = null;
		if (sheet != null) {
			sheet.close();
		}
	}

	// Another document is to be shown: a sheet of the one before goes, as
	// its folder may be closed, which answers no search anymore.
	void leave(@NonNull Document next) {
		if (next != asking && sheet != null && sheet.isShowing()) {
			close();
		}
	}

	// Once the document it was asked in is shown.
	void restore(@Nullable Object kept) {
		if (kept instanceof Kept k) {
			asking = k.asking();
			pending = k;
			back = () -> {
				if (pending != k) {
					// Asked anew, or gone with the screen.
					return;
				}
				show(k.word(), k.declared(), k.at(), k.keyboard(), false,
						k.left(), k.regions());
				sheet.restore(k.sheet());
			};
		}
	}

	// Shows the places of word, and of left, a word a rename left in
	// regions, the functions it was in by name.
	private void show(@NonNull String word, @Nullable String file, int at,
			boolean keyboard, boolean rename,
			@Nullable String left, @Nullable Set<String> regions) {
		this.word = word;
		this.at = at;
		this.left = left;
		this.regions = regions;
		declared = file;
		this.keyboard = keyboard;
		asking = host.document();
		found = null;
		back = null;
		pending = null;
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
		shown.setOnDismiss(() -> {
			if (sheet == shown) {
				++asked;
			}
			view.post(() -> host.refocus(keyboard));
		});
		if (rename) {
			shown.renameFirst();
		}
		sheet = shown;
		find();
	}

	void shown(@NonNull Document document) {
		Runnable again = back;
		if (again != null && document == asking) {
			back = null;
			// Once the file links know the file shown too.
			view.post(again);
		}
	}

	// A string's id; -1 when name is empty or word itself, 0 when it can
	// replace word.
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
		if (shown == null) {
			return;
		}
		shown.searching(word);
		if (links == null) {
			int ask = ++asked;
			host.whenAnalysed(analysis -> findOne(ask, shown, analysis));
			return;
		}
		Document document = host.document();
		String file = links.file().toString();
		Text text = document.text();
		int offset = at >= 0 ? at : document.selection().start();
		String word = this.word;
		String left = this.left;
		String declared = this.declared != null ? this.declared : file;
		Set<String> regions = this.regions;
		Knowledge analysed = host.known();
		int ask = ++asked;
		OpenProject.Wanted wanted = () -> ask == asked;
		links.folderTexts(wanted, folder -> FINDER.execute(
				orTooLarge(ask, shown, file, () -> {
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
			String over = tooLarge(texts, word);
			if (over != null) {
				tellTooLarge(ask, shown, over);
				return;
			}
			// The analysis' reading of the text, or one as the analysis
			// will read it.
			Knowledge known = analysed != null ? analysed
					: GlslKnowledge.of(text.toString());
			Set<String> connected = WordPlaces.connected(names, file);
			Listed listed = list(texts, file, declared, known, offset, word,
					left, regions, connected);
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
			for (WordPlaces.Group group : listed.groups()) {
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
			int anchor = caret;
			view.post(() -> links.uses(wanted, folder, read, spelled, anchor, uses -> {
				if (ask != asked || !view.isAttachedToWindow()) {
					return;
				} else if (document.text() != text && shown.isShowing()) {
					// The text changed on the way: find them again. In a
					// sheet closed meanwhile they are dropped, below.
					find();
					return;
				}
				found = found(listed, word, file, folder.unread(), rows,
						uses, known, texts, connected);
				shown.show(found.content());
			}));
		})));
	}

	private Runnable orTooLarge(int ask, @NonNull UsesSheet shown,
			@NonNull String file, @NonNull Runnable task) {
		return () -> {
			try {
				task.run();
			} catch (OutOfMemoryError e) {
				tellTooLarge(ask, shown, file);
			}
		};
	}

	private void tellTooLarge(int ask, @NonNull UsesSheet shown,
			@NonNull String file) {
		view.post(() -> {
			if (ask == asked && view.isAttachedToWindow()) {
				// The message is for over the editor.
				shown.dismiss();
				tell(tooLarge(file));
			}
		});
	}

	private String tooLarge(@NonNull String file) {
		return file.equals(ONE)
				? context().getString(R.string.names_too_large)
				: context().getString(R.string.names_too_large_in, file);
	}

	// The first file of texts that writes word and is too large for a
	// tree, or for a string of it now, else null: its places are not looked
	// for, so a rename changes no file.
	@Nullable
	static String tooLarge(@NonNull Map<String, Text> texts, @NonNull String word) {
		for (Map.Entry<String, Text> entry : texts.entrySet()) {
			if (Room.orElse(() -> {
				String text = entry.getValue().toString();
				return text.contains(word) && ShaderTree.large(text);
			}, true)) {
				return entry.getKey();
			}
		}
		return null;
	}

	// The places of a text without a folder, on the thread that owns the
	// tree of analysis, which is of the text now.
	private void findOne(int ask, @NonNull UsesSheet shown,
			@NonNull Analysis analysis) {
		if (ask != asked) {
			return;
		}
		Document document = host.document();
		Text text = document.text();
		int offset = at >= 0 ? at : document.selection().start();
		String word = this.word;
		String left = this.left;
		Set<String> regions = this.regions;
		Executor main = ContextCompat.getMainExecutor(context());
		host.onAnalysisThread(orTooLarge(ask, shown, ONE, () -> {
			Found one = one(text, analysis, offset, word, left, regions,
					UNIFORMS);
			main.execute(() -> {
				if (ask != asked || !view.isAttachedToWindow()) {
					return;
				} else if (document.text() != text && shown.isShowing()) {
					// As above.
					find();
					return;
				}
				found = one;
				shown.show(one.content());
			});
		}));
	}

	// What the sheet lists of word in text, whose analysis is analysis,
	// asked at offset; left is a word a rename left in the functions of
	// regions. Reads the analysis' tree: on the thread that owns it.
	@NonNull
	static Found one(@NonNull Text text, @NonNull Analysis analysis,
			int offset, @NonNull String word, @Nullable String left,
			@Nullable Set<String> regions, @NonNull Set<String> uniforms) {
		Map<String, Text> texts = Map.of(ONE, text);
		Knowledge known = analysis.knowledge();
		Listed listed = list(texts, ONE, ONE, known, offset, word, left,
				regions, null);
		List<WordPlaces.Place> rows = new ArrayList<>();
		List<OneText.Place> spelled = new ArrayList<>();
		int anchor = -1;
		for (WordPlaces.Group group : listed.groups()) {
			boolean leftGroup = group.kind() == WordPlaces.Group.Kind.LEFT;
			int length = (leftGroup ? group.name() : word).length();
			for (WordPlaces.Place place : group.places()) {
				if (!leftGroup && place.start() <= offset &&
						offset <= place.start() + length) {
					anchor = rows.size();
				}
				rows.add(place);
				spelled.add(new OneText.Place(place.start(),
						place.start() + length));
			}
		}
		ShaderTree tree = GlslSyntax.tree(analysis.reading());
		BuiltTrees.Uses uses = tree == null ? null : told(text,
				OneText.uses(tree, spelled, anchor, uniforms));
		return found(listed, word, ONE, List.of(), rows, uses, known, texts, null);
	}

	// The places of word in texts, grouped, and those of left, a word a
	// rename left in the functions of regions, before them.
	@NonNull
	private static Listed list(@NonNull Map<String, Text> texts,
			@NonNull String file, @NonNull String declared,
			@NonNull Knowledge known, int offset, @NonNull String word,
			@Nullable String left, @Nullable Set<String> regions,
			@Nullable Set<String> connected) {
		List<WordPlaces.Place> places = places(texts, word);
		boolean glued = false;
		for (Text one : texts.values()) {
			glued |= WordPlaces.glues(one);
		}
		WordPlaces.Function function = WordPlaces.functionOf(known,
				offset, word);
		if (function == null && left != null) {
			function = WordPlaces.functionOf(known, offset, left);
		}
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
		return new Listed(groups, function, glued);
	}

	// What the sheet lists, with what uses tells of rows, the places of
	// listed in order.
	@NonNull
	private static Found found(@NonNull Listed listed, @NonNull String word,
			@NonNull String file, @NonNull List<String> unread,
			@NonNull List<WordPlaces.Place> rows,
			@Nullable BuiltTrees.Uses uses, @NonNull Knowledge known,
			@NonNull Map<String, Text> texts,
			@Nullable Set<String> connected) {
		Map<WordPlaces.Place, BuiltTrees.Definition> means = new HashMap<>();
		for (int i = 0; uses != null && i < rows.size(); ++i) {
			BuiltTrees.Definition d = uses.meanings().get(i);
			if (d != null && (!rows.get(i).comment() || d.why() == null ||
					(d.why() != OneText.Why.NO_NAME &&
							d.why() != OneText.Why.NOT_COMPILED))) {
				means.put(rows.get(i), d);
			}
		}
		Set<WordPlaces.Place> ticked = new HashSet<>();
		for (int i : uses != null ? uses.renamed() : Set.<Integer>of()) {
			ticked.add(rows.get(i));
		}
		WordPlaces.Function in = listed.function();
		if (in != null && renamesParameter(known, in, word, file, ticked)) {
			// Its description goes with it.
			List<Integer> named = FunctionDoc.named(texts.get(file),
					in.from(), word);
			for (WordPlaces.Place place : rows) {
				if (place.comment() && place.file().equals(file) &&
						named.contains(place.start())) {
					ticked.add(place);
				}
			}
		}
		List<WordPlaces.Function> held = in == null ? null
				: functions(known, null, ticked, file);
		if (held != null && held.isEmpty()) {
			held.add(in);
		}
		// Empty where nothing could be read, null where nothing is told.
		return new Found(new UsesSheet.Content(word, file, listed.groups(),
				unread, listed.glues(), true, uses == null ? Map.of()
				: means.isEmpty() ? null : means, ticked,
				uses != null ? uses.refused() : null), texts, held,
				connected);
	}

	// Not a local of the same name.
	private static boolean renamesParameter(@NonNull Knowledge known,
			@NonNull WordPlaces.Function in, @NonNull String word,
			@NonNull String file, @NonNull Set<WordPlaces.Place> ticked) {
		int declared = -1;
		for (Knowledge.Symbol symbol : known.symbols()) {
			if (symbol.from() == in.from() && symbol.to() == in.to()) {
				for (Knowledge.Symbol part : symbol.parts()) {
					declared = part.name().equals(word) ? part.start()
							: declared;
				}
			}
		}
		for (WordPlaces.Place place : ticked) {
			if (place.start() == declared && place.file().equals(file)) {
				return true;
			}
		}
		return false;
	}

	// What OneText tells of places of text, as a build tells it of its
	// files: a place of text is in no file.
	@NonNull
	static BuiltTrees.Uses told(@NonNull Text text,
			@NonNull OneText.Uses<OneText.Place> uses) {
		List<BuiltTrees.Definition> meanings = new ArrayList<>();
		for (OneText.Definition<OneText.Place> d : uses.meanings()) {
			meanings.add(d == null ? null : told(text, d));
		}
		OneText.Refusal<OneText.Place> refused = uses.refused();
		return new BuiltTrees.Uses(meanings, uses.renamed(), refused == null
				? null : new BuiltTrees.Refusal(refused.why(), null,
				text.lineOf(refused.at().start())), Set.of());
	}

	@NonNull
	static BuiltTrees.Definition told(@NonNull Text text,
			@NonNull OneText.Definition<OneText.Place> d) {
		List<BuiltTrees.Place> places = new ArrayList<>();
		for (OneText.Place place : d.places()) {
			int line = text.lineOf(place.start());
			int start = text.lineStart(line);
			String code = text.line(line).toString();
			// One that goes on behind a backslash, to its line's end.
			places.add(new BuiltTrees.Place(null, line, place.start() - start,
					Math.min(place.end() - start, code.length()), code));
		}
		return new BuiltTrees.Definition(places, d.why(), d.guess(),
				d.orLanguage());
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

	// The key back shows the sheet again, in a folder; another file is shown
	// over this one, with the list behind its arrow.
	private void go(@NonNull WordPlaces.Place place) {
		FileLinks links = host.links();
		UsesSheet was = sheet;
		String shown = links != null ? links.file().toString() : ONE;
		Runnable again = () -> {
			if (sheet == was) {
				back = this::find;
				shown(host.document());
			}
		};
		if (links != null && !place.file().equals(shown)) {
			host.look(place.file(), place.line() + 1, place.column(), null,
					new LookSheet.Origin(context().getString(R.string.uses),
							again));
		} else {
			host.jump(null, place.line() + 1, place.column(), again);
		}
	}

	private void used(@NonNull String name, @NonNull UsesSheet.Warn warn) {
		Found now = found;
		if (now == null) {
			return;
		}
		String shown = now.content().shown();
		Executor on = host.links() != null ? FINDER : host::onAnalysisThread;
		on.execute(() -> {
			String where = Room.orElse(() -> used(now, name, shown),
					tooLarge(shown));
			view.post(() -> warn.warn(where));
		});
	}

	@Nullable
	private String used(@NonNull Found now, @NonNull String name,
			@NonNull String shown) {
		WordPlaces.Place first = null;
		for (WordPlaces.Function in : now.functions() != null
				? now.functions() : Collections.<WordPlaces.Function>singletonList(null)) {
			WordPlaces.Place one = WordPlaces.firstInScope(
					places(now.texts(), name), shown, in, now.connected());
			first = first != null ? first : one;
		}
		Context context = context();
		return first == null
				? null
				: now.functions() != null
				? context.getString(R.string.name_used_function, name,
				first.line() + 1)
				: first.file().equals(shown)
				? context.getString(R.string.name_used_here, name,
				first.line() + 1)
				: context.getString(R.string.name_used_in, name,
				first.file(), first.line() + 1);
	}

	// Writes to in places of from, found in what is listed; then lists
	// the places of to, with what was left of from. Files not in memory
	// are loaded first; nothing changes when one cannot be, or when a
	// text is no longer the one its places were found in.
	private void apply(@NonNull String from, @NonNull String to,
			@NonNull Set<WordPlaces.Place> places) {
		FileLinks links = host.links();
		Found was = found;
		if (was == null || places.isEmpty()) {
			return;
		} else if (links == null) {
			renameOne(was, from, to, places);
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
			links.folderTexts(() -> true, folder -> write(links, was, from,
					to, places, paths, byFile, folder));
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
		Rename rename = new Rename(from, to, word, left);
		for (int i = 0; i < paths.size(); ++i) {
			write(documents.get(i), byFile.get(paths.get(i).toString()),
					from, to, rename);
			rename.changed.put(documents.get(i), paths.get(i));
		}
		// In front of the build that has the new name.
		links.nameChanged(paths, from, to);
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
		listRenamed(was, from, to, byFile.get(links.file().toString()));
	}

	// In one batch, which one Undo takes back, unless the text is no
	// longer the one the places were found in.
	private void renameOne(@NonNull Found was, @NonNull String from,
			@NonNull String to, @NonNull Set<WordPlaces.Place> places) {
		Document document = host.document();
		if (!unchanged(was.texts(), Map.of(ONE, document.text()))) {
			find();
			tell(context().getString(R.string.uses_changed));
			return;
		}
		List<WordPlaces.Place> shown = new ArrayList<>(places);
		write(document, shown, from, to, null);
		int state = document.state();
		// What was asked before, which the Undo lists again.
		String wasLeft = left;
		Set<String> wasIn = regions;
		int wasAt = at;
		int count = places.size();
		Message.hold(message(context().getResources().getQuantityString(
				R.plurals.uses_renamed, count, count))
				.setAction(R.string.undo, v -> {
			if (host.document() != document || document.state() != state) {
				tell(context().getString(R.string.rename_not_undone_code,
						from));
				return;
			}
			document.undo();
			tell(context().getString(R.string.rename_undone, from));
			host.run();
			if (sheet != null && sheet.isShowing()) {
				word = from;
				left = wasLeft;
				regions = wasIn;
				at = wasAt;
				find();
			}
		}));
		host.run();
		listRenamed(was, from, to, shown);
	}

	// Lists the places of to, which replaced from in shown, those of the
	// file shown, and what was left of from.
	private void listRenamed(@NonNull Found was, @NonNull String from,
			@NonNull String to, @Nullable List<WordPlaces.Place> shown) {
		// Where the name was asked moves with the places renamed before
		// it, and into the name it was in.
		if (at >= 0) {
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

	// From the last place on, so that the offsets before stay.
	static void write(@NonNull Document document,
			@NonNull List<WordPlaces.Place> places, @NonNull String from,
			@NonNull String to, @Nullable Document.Link link) {
		List<WordPlaces.Place> sorted = new ArrayList<>(places);
		Collections.sort(sorted, (a, b) -> Integer.compare(b.start(),
				a.start()));
		document.beginBatch();
		for (WordPlaces.Place place : sorted) {
			document.replace(place.start(), place.start() + from.length(),
					Text.of(to));
		}
		if (link != null) {
			document.link(link);
		}
		document.endBatch();
	}

	// In every one of documents, or in none when one has another step
	// after link: returns that one, else null.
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

	// All of rename, in the files around the file shown now, or nothing;
	// says which.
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
		links.nameChanged(rename.changed.values(), rename.to, rename.from);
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
		Message.hold(message(context().getResources().getQuantityString(broke
						? R.plurals.uses_renamed_broke
						: R.plurals.uses_renamed, count, count)).setAction(
				R.string.undo, v -> undo(rename)));
	}

	private void tell(@NonNull String message) {
		message(message).show();
	}

	// Over the sheet while it is shown, above its buttons.
	@NonNull
	private Snackbar message(@NonNull CharSequence text) {
		return sheet != null && sheet.isShowing()
				? Message.whole(Snackbar.make(sheet.getView(), text,
						Snackbar.LENGTH_LONG))
						.setAnchorView(sheet.getBar())
				: Message.make(view, text, Snackbar.LENGTH_LONG);
	}

	@NonNull
	private Context context() {
		return view.getContext();
	}
}
