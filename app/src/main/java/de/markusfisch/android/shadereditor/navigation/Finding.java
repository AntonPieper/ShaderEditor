package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;

/**
 * What a search has collected from the places it looks through, and what
 * of it the words of a query find: each word by itself, in any order,
 * ignoring case, in the path of a file or folder (its name, and the
 * folders above it) and, for an example of Explore, in the sentence its
 * subject's README says of it. Nothing is read here but the pictures of
 * the rows shown. Used by one thread at a time.
 */
public final class Finding {
	/**
	 * What the results say, in the user's language; shownOf is like
	 * "%1$d of %2$d", in like "in %s", copies like "Also in 9 other
	 * shaders".
	 */
	public record Words(String mine, String examples, String community,
			String more,
			String shownOf, String in, Copies copies) {
	}

	/** Says that a library is in so many other shaders. */
	public interface Copies {
		String in(int shaders);
	}

	/** Reads the picture of a file, or of what a folder shows, or null. */
	public interface Pictures {
		byte[] of(OpenProject.Item item);
	}

	/**
	 * A place that is searched, the folder opened before with id; what
	 * the rows' keys start with before the path from its root, as the
	 * keys of {@link Item.Place#of} do; and what is known of its files,
	 * by their paths. It is Explore's, which stands under its own
	 * heading, or not; near says that it is the place shown, which comes
	 * first; project that its top can be a project's folder.
	 */
	public record Root(String id, String key, Set<String> unsaved,
			Set<String> outside, Set<String> passes, String wallpaper,
			Pictures pictures, boolean explore, boolean near,
			boolean project) {
	}

	/**
	 * What query finds: how much, with the copies that one line stands
	 * for, the first rows of it in sections, and
	 * the row of the only file or folder whose path is the query, or
	 * null.
	 */
	public record Result(String query, int count,
			List<Listing.Section> sections, Row exact) {
	}

	// An entry of a root: a file or folder of it, or other, the row of a
	// shader of somebody else, whose path is who made it and its name.
	private record Found(Root root, OpenProject.Item item, String path,
			Row other) {
		boolean main() {
			return other == null && !item.folder() && path.indexOf('/') > 0 &&
					Order.isMain(path.substring(path.lastIndexOf('/') + 1));
		}

		// As it stands: a folder's main.frag is the folder, as a shader.
		String shown() {
			return main() ? path.substring(0, path.lastIndexOf('/')) : path;
		}
	}

	// tier: 0 a name that begins with a word, 1 holds it, 2 a folder or
	// the file's name holds it, 3 the sentence does; by the best word.
	private record Match(Found found, int tier, int depth) {
	}

	private static final Comparator<Match> BY_RANK = (a, b) -> {
		int order = Boolean.compare(b.found.root.near(), a.found.root.near());
		if (order == 0) {
			order = Integer.compare(a.tier, b.tier);
		}
		if (order == 0) {
			order = Integer.compare(a.depth, b.depth);
		}
		String x = a.found.shown();
		String y = b.found.shown();
		if (order == 0) {
			order = String.CASE_INSENSITIVE_ORDER.compare(x, y);
		}
		return order != 0 ? order : x.compareTo(y);
	};

	private final Words words;
	private final List<Found> found = new ArrayList<>();
	// The folders that have a main.frag: each is one shader, shown by it.
	private final Set<String> projects = new HashSet<>();
	// The folders that are libraries, by root and path.
	private final Set<String> libraries = new HashSet<>();
	// The folders that are projects, whose lib/ holds copies of libraries.
	private final Set<String> holders = new HashSet<>();
	// What the README of a subject says of an entry, by root and path.
	private final Map<String, String> says = new HashMap<>();
	// Of the rows shown last, null for those without one.
	private Map<String, byte[]> pictures = new HashMap<>();
	// What stood last for the query: for the same words what stands keeps
	// its place, and what is new comes below it.
	private List<Found> order = List.of();
	private String ordered = "";

	public Finding(Words words) {
		this.words = words;
	}

	/** Takes the items of one folder of root. */
	public void add(Root root, List<OpenProject.Item> items) {
		for (OpenProject.Item item : items) {
			Found entry = new Found(root, item, item.path().toString(),
					null);
			found.add(entry);
			if (entry.main()) {
				projects.add(root.key() + entry.shown());
			}
			String name = item.path().getFileName();
			String in = item.path().getFolder();
			if (!item.folder() && (root.project() || !in.isEmpty()) &&
					(Order.isMain(name) ||
							name.equals(ProjectManifest.FILE.toString()))) {
				holders.add(root.key() + in);
			}
			if (!item.folder() && Contents.namesLibrary(entry.path)) {
				libraries.add(root.key() + entry.path.substring(0,
						entry.path.lastIndexOf('/')));
			}
		}
	}

	/**
	 * Takes a shader of somebody else, listed with those of root as row:
	 * who made it, and what they say of it.
	 */
	public void add(Root root, Row row, String author, String said) {
		String path = author + "/" + row.name();
		found.add(new Found(root, null, path, row));
		if (!said.isEmpty()) {
			says.put(root.key() + path, said);
		}
	}

	/** Takes what is said of entries of root, by their paths. */
	public void say(Root root, Map<String, String> sentences) {
		for (Map.Entry<String, String> sentence : sentences.entrySet()) {
			says.put(root.key() + sentence.getKey(), sentence.getValue());
		}
	}

	/**
	 * The shaders, files and folders the words of query find, under the
	 * headings My shaders and Explore, those of the place shown first,
	 * then a name that begins with a word, one that holds it, a folder,
	 * a sentence; then the nearest, then by path. For the words asked
	 * before, what stood stays where it stood and what is new comes below.
	 * Of a library that several shaders have a copy of, the first copy
	 * stands there, and one line under it for all the others.
	 *
	 * @param shown how many rows are made; one more offers the rest
	 * @param open  the keys of the lines whose copies are shown
	 */
	public Result find(String query, int shown, Set<String> open) {
		List<String> typed = words(query);
		String exactly = query.endsWith("/")
				? query.substring(0, query.length() - 1)
				: query;
		List<Found> exact = new ArrayList<>();
		List<Match> mine = new ArrayList<>();
		List<Match> explore = new ArrayList<>();
		Map<String, Example> examples = new HashMap<>();
		// The examples' folder can be read as the place shown too, before
		// it is known to be theirs: it is theirs alone.
		Set<String> explores = new HashSet<>();
		for (Found entry : found) {
			if (entry.root.explore()) {
				explores.add(entry.root.id());
			}
		}
		for (Found entry : found) {
			if (!entry.root.explore() && explores.contains(entry.root.id())) {
				continue;
			}
			if (entry.path.equals(exactly)) {
				exact.add(entry);
			}
			String folder = entry.root.explore() && entry.other == null
					? example(entry)
					: null;
			if (folder != null) {
				String id = entry.root.key() + folder;
				Example one = examples.get(id);
				if (one == null) {
					one = new Example(typed.size());
					examples.put(id, one);
				}
				one.main = entry.path.equals(folder + "/main.frag")
						? entry
						: one.main;
				String name = folder.substring(folder.lastIndexOf('/') + 1);
				for (int i = 0; i < one.best.length; ++i) {
					one.best[i] = Math.min(one.best[i], tier(name, entry.path,
							says.get(id), typed.get(i)));
				}
				continue;
			}
			Match match = entry.other == null && entry.item.folder() &&
					projects.contains(entry.root.key() + entry.path)
					? null
					: match(entry, typed);
			if (match != null) {
				(entry.root.explore() ? explore : mine).add(match);
			}
		}
		for (Example one : examples.values()) {
			int tier = NONE;
			int worst = 0;
			for (int best : one.best) {
				tier = Math.min(tier, best);
				worst = Math.max(worst, best);
			}
			if (one.main != null && worst != NONE) {
				explore.add(new Match(one.main, tier, depth(one.main.shown())));
			}
		}
		Map<Found, Integer> was = new IdentityHashMap<>();
		if (query.equals(ordered)) {
			for (Found entry : order) {
				was.put(entry, was.size());
			}
		}
		sort(mine, was);
		sort(explore, was);
		order = new ArrayList<>();
		for (List<Match> matches : List.of(mine, explore)) {
			for (Match match : matches) {
				order.add(match.found);
			}
		}
		ordered = query;
		int count = mine.size() + explore.size();
		mine = folded(mine, open);
		Map<String, byte[]> before = pictures;
		pictures = new HashMap<>();
		List<Listing.Section> sections = new ArrayList<>();
		int left = shown;
		List<Match> shipped = new ArrayList<>();
		List<Match> community = new ArrayList<>();
		for (Match match : explore) {
			(match.found.other != null ? community : shipped).add(match);
		}
		List<List<Match>> places = List.of(mine, shipped, community);
		List<String> headings = List.of(words.mine(), words.examples(),
				words.community());
		for (int i = 0; i < places.size(); ++i) {
			List<Row> rows = new ArrayList<>();
			for (Match match : places.get(i).subList(0,
					Math.min(left, places.get(i).size()))) {
				rows.add(row(match.found, before));
			}
			left -= rows.size();
			if (!rows.isEmpty()) {
				sections.add(new Listing.Section(headings.get(i), rows));
			}
		}
		int all = mine.size() + explore.size();
		if (all > shown) {
			sections.get(sections.size() - 1).rows().add(Reading.more(
					words.more(), words.shownOf(), shown, all));
		}
		return new Result(query, count, sections, exact.size() == 1
				? row(exact.get(0), before)
				: null);
	}

	/** The words of query, which are looked for each by itself. */
	public static List<String> words(String query) {
		String trimmed = query.trim();
		return trimmed.isEmpty()
				? List.of()
				: List.of(trimmed.split("\\s+"));
	}

	/**
	 * Where path holds query, ignoring case, or -1: the last place, as a
	 * name says more than the folders it is in.
	 */
	public static int at(String path, String query) {
		int at = path.length() - query.length();
		while (at > -1 && !path.regionMatches(true, at, query, 0,
				query.length())) {
			--at;
		}
		return Math.max(-1, at);
	}

	/**
	 * Where text holds word at or after from, ignoring case, or -1.
	 */
	static int indexOf(String text, String word, int from) {
		for (int at = from; at + word.length() <= text.length(); ++at) {
			if (text.regionMatches(true, at, word, 0, word.length())) {
				return at;
			}
		}
		return -1;
	}

	/**
	 * What of text the words of query were found in, as from and to, in
	 * order, words that overlap or touch made one.
	 */
	public static List<int[]> marks(String text, String query) {
		return marks(text, query, 0);
	}

	/** As above, but only in text from index start on. */
	public static List<int[]> marks(String text, String query, int start) {
		List<int[]> all = new ArrayList<>();
		for (String word : words(query)) {
			for (int at = indexOf(text, word, start); at > -1;
					at = indexOf(text, word, at + word.length())) {
				all.add(new int[]{at, at + word.length()});
			}
		}
		Collections.sort(all, (a, b) -> Integer.compare(a[0], b[0]));
		List<int[]> marks = new ArrayList<>();
		for (int[] mark : all) {
			int[] last = marks.isEmpty() ? null : marks.get(marks.size() - 1);
			if (last != null && mark[0] <= last[1]) {
				last[1] = Math.max(last[1], mark[1]);
			} else {
				marks.add(mark);
			}
		}
		return marks;
	}

	// 0 a name that begins with word, 1 holds it, 2 the path does, 3 the
	// sentence does, or NONE.
	private static final int NONE = 9;

	private static int tier(String name, String path, String said,
			String word) {
		int at = indexOf(name, word, 0);
		return at == 0 ? 0
				: at > 0 ? 1
				: indexOf(path, word, 0) > -1 ? 2
				: said != null && indexOf(said, word, 0) > -1 ? 3
				: NONE;
	}

	private static int depth(String shown) {
		int depth = 0;
		for (int i = shown.indexOf('/'); i > -1; i = shown.indexOf('/', i + 1)) {
			++depth;
		}
		return depth;
	}

	private Match match(Found entry, List<String> typed) {
		String shown = entry.shown();
		String name = shown.substring(shown.lastIndexOf('/') + 1);
		String said = says.get(entry.root.key() + shown);
		int tier = 3;
		for (String word : typed) {
			int best = tier(name, entry.path, said, word);
			if (best == NONE) {
				return null;
			}
			tier = Math.min(tier, best);
		}
		return new Match(entry, tier, depth(shown));
	}

	// The folder of the example the entry of an Explore root is part of,
	// a folder two levels down with a main.frag: that is the shader, and
	// whatever of it matches is it, once. Or null.
	private String example(Found entry) {
		int a = entry.path.indexOf('/');
		int b = a < 0 ? -1 : entry.path.indexOf('/', a + 1);
		String folder = b < 0 ? null : entry.path.substring(0, b);
		return folder != null && projects.contains(entry.root.key() + folder)
				? folder
				: null;
	}

	// A library in the lib/ of a project, by its name in lower case.
	private record Copy(String project, String library) {
	}

	// The copy that entry is, or is a file of, or null.
	private Copy copy(Found entry) {
		if (entry.other != null) {
			return null;
		}
		String path = "/" + entry.path + (entry.item.folder() ? "/" : "");
		for (int lib = path.indexOf("/lib/"); lib > -1;
				lib = path.indexOf("/lib/", lib + 1)) {
			int name = lib + "/lib/".length();
			int end = path.indexOf('/', name);
			String project = entry.root.key() +
					path.substring(Math.min(1, lib), lib);
			if (end > -1 && holders.contains(project)) {
				return new Copy(project, path.substring(name, end)
						.toLowerCase(Locale.ROOT));
			}
		}
		return null;
	}

	// What matches of the first copy of each library, and under it a line
	// for its other copies, which follow where that is open.
	private List<Match> folded(List<Match> matches, Set<String> open) {
		Map<String, String> first = new HashMap<>();
		Map<String, Integer> under = new HashMap<>();
		Map<String, List<Match>> others = new HashMap<>();
		Map<String, Set<String>> shaders = new HashMap<>();
		List<Match> rows = new ArrayList<>();
		for (Match match : matches) {
			Copy copy = copy(match.found);
			if (copy == null) {
				rows.add(match);
				continue;
			}
			String library = copy.library();
			String nearest = first.get(library);
			if (nearest == null || nearest.equals(copy.project())) {
				first.put(library, copy.project());
				// As long as they stand together.
				if (nearest == null || under.get(library) == rows.size()) {
					under.put(library, rows.size() + 1);
				}
				rows.add(match);
				continue;
			}
			if (!others.containsKey(library)) {
				others.put(library, new ArrayList<>());
				shaders.put(library, new HashSet<>());
			}
			others.get(library).add(match);
			shaders.get(library).add(copy.project());
		}
		List<String> lines = new ArrayList<>(others.keySet());
		// From the end, where nothing above moves.
		Collections.sort(lines, (a, b) -> under.get(b) - under.get(a));
		for (String library : lines) {
			int at = under.get(library);
			// No path has it for its key.
			String key = "\0lib/" + library;
			boolean opened = open.contains(key);
			if (opened) {
				rows.addAll(at, others.get(library));
			}
			Row line = new Row(key, Row.Kind.MORE, Row.Picture.of(opened
					? Row.Picture.Icon.OPENED
					: Row.Picture.Icon.CLOSED),
					words.copies().in(shaders.get(library).size()), null, 0,
					null, EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class));
			Root root = rows.get(at - 1).found.root;
			rows.add(at, new Match(new Found(root, null, key, line), 0, 0));
		}
		return rows;
	}

	// What the entries of one example, each word by itself, are found by.
	private static final class Example {
		private Found main;
		private final int[] best;

		private Example(int words) {
			best = new int[words];
			Arrays.fill(best, NONE);
		}
	}

	// Ranked; where more comes in, what was shown stays as it stood.
	private static void sort(List<Match> matches, Map<Found, Integer> was) {
		Collections.sort(matches, BY_RANK);
		if (!was.isEmpty()) {
			Collections.sort(matches, (a, b) -> Integer.compare(
					rank(was, a), rank(was, b)));
		}
	}

	private static int rank(Map<Found, Integer> was, Match match) {
		Integer at = was.get(match.found);
		return at != null ? at : Integer.MAX_VALUE;
	}

	// As its own folder lists it, named as it stands with the folder it
	// is in, or what its subject says of it, as its second line; no menu.
	private Row row(Found entry, Map<String, byte[]> before) {
		Root root = entry.root;
		if (entry.other != null) {
			Row other = entry.other;
			String said = says.get(root.key() + entry.path);
			return said == null ? other : new Row(other.key(), other.kind(),
					other.picture().with(said, null), other.name(), said, 0,
					null, other.marks(), other.actions());
		}
		String key = root.key() + entry.path;
		byte[] picture = before.containsKey(key)
				? before.get(key)
				: root.pictures().of(entry.item);
		pictures.put(key, picture);
		Row listed = Reading.row(
				Item.Place.file(root.id(), entry.path).level(),
				new Reading.Entry(entry.item.path().getFileName(),
						entry.item.folder(), entry.item.modified(),
						entry.item.size()));
		// A folder's main.frag is the folder as a shader, named without
		// an ending, which says nothing of what it is.
		// One the editor cannot open stays what it was said to be.
		if (entry.main() && listed.kind() == Row.Kind.TEXT) {
			listed = new Row(listed.key(), Row.Kind.SHADER, listed.picture(),
					listed.name(), listed.detail(), listed.changed(),
					listed.enters(), listed.marks(), listed.actions());
		}
		Row row = FolderListing.dressed(listed, picture,
				root.passes().contains(entry.path),
				entry.path.equals(root.wallpaper()), null);
		row = FileMarks.outside(FileMarks.unsaved(List.of(row),
				root.unsaved()), root.outside()).get(0);
		Row.Picture face = entry.item.folder() && libraries.contains(key)
				? row.picture().ofLibrary()
				: row.picture();
		String shown = entry.shown();
		int slash = shown.lastIndexOf('/');
		String said = says.get(root.key() + shown);
		String why = said != null
				? said
				: slash > 0
				? String.format(words.in(), shown.substring(0, slash))
				: null;
		return new Row(key, row.kind(), why == null
				? face
				: face.with(why, face.inside()),
				shown.substring(slash + 1), why, row.changed(), row.enters(),
				// An example of Explore has its menu About here too.
				row.marks(), root.explore() &&
						Others.example(entry.path) != null
						? EnumSet.of(Row.Action.ABOUT)
						: EnumSet.noneOf(Row.Action.class),
				said == null && why != null ? Math.max(1,
						words.in().indexOf("%s")) : 0);
	}
}
