package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectManifest;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.Shot;

/**
 * What a search has collected from the places it looks through, and what
 * of it the words of a query find: each word by itself, in any order,
 * ignoring case, in the path of a file or folder (its name, and the
 * folders above it), in the tags of a shader ({@link Tags}) and, for an
 * example of Explore, in the sentence its subject's README says of it, in
 * the reader's language and in English. A
 * word that starts with # is looked for in the tags only. Nothing is read
 * here but the pictures of the rows shown. Used by one thread at a
 * time.
 */
public final class Finding {
	/**
	 * What the results say, in the user's language; shownOf is like
	 * "%1$d of %2$d", in like "in %s", copies says that a library is in
	 * so many other shaders, differ in how many of them it is different.
	 */
	public record Words(String mine, String examples, String community,
			String more,
			String shownOf, String in, Counted copies,
			Counted differ, String code) {
	}

	/** Says count of something. */
	public interface Counted {
		String say(int count);
	}

	/** Reads the picture of a file, or of what a folder shows, or null. */
	public interface Pictures {
		Shot of(OpenProject.Item item);
	}

	/**
	 * A place that is searched, the folder opened before with id; what
	 * the rows' keys start with before the path from its root, as the
	 * keys of {@link Item.Place#of} do; and what is known of its files,
	 * by their paths. It is Explore's, which stands under its own
	 * heading, or not; here is the path of the folder shown, where that
	 * is in this place, which comes first then, or null; project says that its top can be a project's folder.
	 */
	public record Root(String id, String key, Set<String> unsaved,
			Set<String> outside, Set<String> passes, String wallpaper,
			Pictures pictures, boolean explore, String here,
			boolean project) {
		boolean near() {
			return here != null;
		}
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
	// project is the folder whose main shader it is, or null.
	private record Found(Root root, OpenProject.Item item, String path,
			Row other, String project) {
		// As it stands: a folder's main shader is the folder, as a shader.
		String shown() {
			return project != null ? project : path;
		}

		// What is known of it is kept by: two shaders of one author can
		// have one name, and so one path.
		String key() {
			return root.key() + (other != null ? OTHER + other.key()
					: shown());
		}
	}

	// The tags of one file of a root.
	private record Filed(Root root, String path, Set<String> words) {
	}

	// tier: 0 a name that begins with a word, 1 holds it, 2 a folder or
	// the file's name holds it, 3 the sentence or a tag does; by the best
	// word.
	private record Match(Found found, int tier, int depth) {
	}

	// What the keys of a line for copies, and of the row for more of them,
	// start with; no path does.
	private static final String LINE = "\0lib/";
	private static final String MORE = "\0more";
	// And the places of the shaders of somebody else.
	private static final String OTHER = "\0other/";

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
	// The folders that have a main shader: each is that one, shown by it.
	private final Set<String> projects = new HashSet<>();
	// What the manifest of a folder names, and by that the folder, by root
	// and path.
	private final Map<String, String> named = new HashMap<>();
	private final Map<String, String> naming = new HashMap<>();
	// The folders that are libraries, by root and path.
	private final Set<String> libraries = new HashSet<>();
	// The folders that are projects, whose lib/ holds copies of libraries.
	private final Set<String> holders = new HashSet<>();
	// What the README of a subject says of an entry, by root and path.
	private final Map<String, String> says = new HashMap<>();
	// The same in English, searched and never shown.
	private final Map<String, String> also = new HashMap<>();
	// What a folder is called other than it is named, by root and path.
	private final Map<String, String> called = new HashMap<>();
	// The tags of the files, and by root and path those of each shader:
	// of a project, those of all its files. So many of the files are in
	// it, for so many projects; made anew when there are more of these.
	private final List<Filed> filed = new ArrayList<>();
	private final Map<String, Set<String>> tags = new HashMap<>();
	private int joined;
	private int joinedFor;
	// And those of the shaders of somebody else, by their key, which are
	// given with them.
	private final Map<String, Set<String>> theirs = new HashMap<>();
	// Which of the names of a tag is the reader's (TagWords.language).
	private int language;
	// What the tags that the words asked last match are called, by the
	// word as typed; the whole query too, for "ray marching".
	private final Map<String, Map<String, String>> matched = new HashMap<>();
	private String asked = "";
	// Of the rows shown last, null for those without one.
	private Map<String, Shot> pictures = new HashMap<>();
	// What stood last for the query: for the same words what stands keeps
	// its place, and what is new comes below it.
	private List<Found> order = List.of();
	private String ordered = "";
	// In which batch under its heading each row shown last came, by key().
	private Map<String, Integer> batches = Map.of();
	private boolean held;
	// The files whose text holds the query.
	private List<CodeSearch.Hit> code = List.of();
	// How many of their rows stood when each row found by name came, by
	// key(), and how many stand: that row stays below those.
	private final Map<String, Integer> codeAbove = new HashMap<>();
	private int codeStands;
	// And of each library the copy that showed, and where its files stood,
	// and the shaders of somebody else, which can be taken anew.
	private Map<String, Copy> nearest = new HashMap<>();
	private Map<String, Integer> stood = new HashMap<>();

	public Finding(Words words) {
		this.words = words;
	}

	/**
	 * Takes the items of a folder of root, before those of the folders in
	 * it, and what the valid manifests among them name, from the root, by
	 * the folders they are in.
	 */
	public void add(Root root, List<OpenProject.Item> items,
			Map<String, ProjectPath> entries) {
		for (Map.Entry<String, ProjectPath> entry : entries.entrySet()) {
			String main = root.key() + entry.getValue();
			named.put(root.key() + entry.getKey(), main);
			// The outermost of several shows it.
			String other = naming.get(main);
			if (other == null || other.length() > entry.getKey().length()) {
				naming.put(main, entry.getKey());
			}
		}
		for (OpenProject.Item item : items) {
			String path = item.path().toString();
			String project = item.folder() ? null : project(root, path);
			Found entry = new Found(root, item, path, null, project);
			found.add(entry);
			if (project != null) {
				projects.add(root.key() + project);
			}
			String name = item.path().getFileName();
			String in = item.path().getFolder();
			if (!item.folder() && (root.project() || !in.isEmpty()) &&
					(Contents.isMain(name) ||
							name.equals(ProjectManifest.FILE.toString()))) {
				holders.add(root.key() + in);
			}
			if (!item.folder() && Contents.namesLibrary(entry.path)) {
				libraries.add(root.key() + entry.path.substring(0,
						entry.path.lastIndexOf('/')));
			}
		}
	}

	// The folder whose main shader the file at path of root is, or null.
	private String project(Root root, String path) {
		String folder = path.substring(0, Math.max(0, path.lastIndexOf('/')));
		String naming = this.naming.get(root.key() + path);
		return naming != null
				? naming
				: !folder.isEmpty() && Contents.isMain(path) &&
						!named.containsKey(root.key() + folder)
				? folder
				: null;
	}

	/**
	 * Takes a shader of somebody else, listed with those of root as row:
	 * who made it, what they say of it, and its tags.
	 */
	public void add(Root root, Row row, String author, String said,
			Collection<String> words) {
		Found entry = new Found(root, null, author + "/" + row.name(), row,
				null);
		found.add(entry);
		if (!said.isEmpty()) {
			says.put(entry.key(), said);
		}
		if (!words.isEmpty()) {
			theirs.put(entry.key(), new LinkedHashSet<>(words));
		}
	}

	/** Forgets the shaders of somebody else beside root, to take them anew. */
	public void forgetOthers(Root root) {
		List<Found> kept = new ArrayList<>(found.size());
		for (Found entry : found) {
			if (entry.other == null || !entry.root.key().equals(root.key())) {
				kept.add(entry);
			} else {
				says.remove(entry.key());
				theirs.remove(entry.key());
			}
		}
		found.clear();
		found.addAll(kept);
	}

	/**
	 * Takes what folders of root are called, by their paths.
	 */
	public void call(Root root, Map<String, String> names) {
		for (Map.Entry<String, String> name : names.entrySet()) {
			called.put(root.key() + name.getKey(), name.getValue());
		}
	}

	/** Takes what {@link Tags} says of files of root, by their paths. */
	public void tag(Root root, Map<String, Set<String>> files) {
		for (Map.Entry<String, Set<String>> file : files.entrySet()) {
			filed.add(new Filed(root, file.getKey(), file.getValue()));
		}
	}

	/**
	 * Takes whether what is of Explore is not found yet, as more of mine is
	 * to come above it.
	 */
	public void hold(boolean held) {
		this.held = held;
	}

	/** Takes the files whose text holds the words asked next. */
	public void code(List<CodeSearch.Hit> hits) {
		code = hits;
	}

	/**
	 * The words of all that was found, for the empty search. Those of
	 * stood, shown before, keep their place, as more is still read.
	 */
	public List<String> words(List<String> stood) {
		tagged();
		WordLine line = new WordLine(Collections.<String>emptyList());
		for (Set<String> said : tags.values()) {
			line.add("", said);
		}
		for (Found entry : found) {
			if (entry.other != null) {
				Set<String> said = theirs.get(entry.key());
				line.add(entry.path.substring(0, entry.path.indexOf('/')),
						said != null ? said : Collections.<String>emptySet());
			}
		}
		return line.words(WordLine.SEARCHED, stood);
	}

	/** Takes which of the names of a tag the reader sees. */
	public void speak(int language) {
		this.language = language;
	}

	/** Takes what is said of entries of root, by their paths. */
	public void say(Root root, Map<String, String> sentences) {
		for (Map.Entry<String, String> sentence : sentences.entrySet()) {
			says.put(root.key() + sentence.getKey(), sentence.getValue());
		}
	}

	/** Takes what finds entries of root as well, by their paths. */
	public void also(Root root, Map<String, String> sentences) {
		for (Map.Entry<String, String> sentence : sentences.entrySet()) {
			also.put(root.key() + sentence.getKey(), sentence.getValue());
		}
	}

	/**
	 * The shaders, files and folders the words of query find, under the
	 * headings My shaders and Explore, those of the place shown first,
	 * then a name that begins with a word, one that holds it, a folder,
	 * a sentence; then the nearest, then by path. For the words asked
	 * before, what stood stays where it stood and what is new comes below,
	 * under its heading once more where another one stands between.
	 * Of a library that several shaders have a copy of, the nearest copy
	 * stands there, and one line under it for all the others.
	 *
	 * @param shown how many rows are made; one more offers the rest
	 * @param open  how many rows are shown under each line that is open, by
	 *              its key; they do not count as shown
	 */
	public Result find(String query, int shown,
			Map<String, Integer> open) {
		List<String> typed = words(query);
		asked = query;
		tagged();
		match(typed);
		String exactly = query.endsWith("/")
				? query.substring(0, query.length() - 1)
				: query;
		List<Found> exact = new ArrayList<>();
		List<Match> mine = new ArrayList<>();
		List<Match> all = new ArrayList<>();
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
				one.main = folder.equals(entry.project)
						? entry
						: one.main;
				String name = folder.substring(folder.lastIndexOf('/') + 1);
				String path = entry.path + called(entry.root, folder);
				for (int i = 0; i < one.best.length; ++i) {
					one.best[i] = Math.min(one.best[i], tier(id, name, path,
							says.get(id), typed.get(i)));
				}
				continue;
			}
			Match match = entry.other == null && entry.item.folder() &&
					projects.contains(entry.root.key() + entry.path)
					? null
					: match(entry, typed);
			if (match != null) {
				(entry.root.explore() ? all : mine).add(match);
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
				all.add(new Match(one.main, tier, depth(one.main.shown())));
			}
		}
		if (held) {
			all.clear();
		}
		Map<Found, Integer> was = new IdentityHashMap<>();
		if (query.equals(ordered)) {
			for (Found entry : order) {
				was.put(entry, was.size());
			}
		}
		if (was.isEmpty()) {
			nearest = new HashMap<>();
			stood = new HashMap<>();
			batches = Map.of();
		}
		if (!query.equals(ordered)) {
			codeAbove.clear();
			codeStands = 0;
		}
		Map<Found, Copy> copies = new IdentityHashMap<>();
		Map<String, Copied> copied = copied(mine, copies);
		all.addAll(mine);
		sort(all, was, copies);
		order = new ArrayList<>();
		stood = new HashMap<>();
		for (Match match : all) {
			Copy copy = copies.get(match.found);
			if (copy != null && isNearest(copy)) {
				stood.put(copy.library + copy.rest, order.size());
			} else if (match.found.other != null) {
				stood.put(match.found.key(), order.size());
			}
			order.add(match.found);
		}
		ordered = query;
		int count = all.size();
		all = folded(all, copies, copied, open.keySet());
		Map<String, Shot> before = pictures;
		pictures = new HashMap<>();
		int above = 0;
		for (Match match : all) {
			String key = match.found.key();
			Integer had = codeAbove.get(key);
			// A line for copies comes under its copy, wherever that stands.
			above = had != null ? had
					: match.found.path.startsWith(LINE) ? above : codeStands;
			codeAbove.put(key, above);
		}
		List<Listing.Section> sections = sections(all, shown, copied, open,
				before);
		int listed = all.size() + code.size();
		if (listed > shown) {
			sections.get(sections.size() - 1).rows().add(Reading.more("",
					words.more(), words.shownOf(), shown, listed));
		}
		return new Result(query, count + code.size(), sections,
				exact.size() == 1
				? row(exact.get(0), before)
				: null);
	}

	// The rows of matches, a heading over each run of one place. A tile that
	// comes when a row stands is of another batch, as it would go before it.
	// The files whose text holds the query stand under all found by name by
	// then; at most shown rows of both.
	private List<Listing.Section> sections(List<Match> all, int shown,
			Map<String, Copied> copied, Map<String, Integer> open,
			Map<String, Shot> before) {
		List<Match> matches = all.subList(0, Math.min(shown, all.size()));
		int coded = 0;
		int stands = matches.size();
		while (stands > 0 && !batches.containsKey(
				matches.get(stands - 1).found.key())) {
			--stands;
		}
		Map<String, Integer> now = new HashMap<>();
		List<Listing.Section> sections = new ArrayList<>();
		List<Row> rows = null;
		int place = -1;
		int batch = 0;
		boolean rowStands = false;
		for (int i = 0; i < matches.size(); ++i) {
			Found entry = matches.get(i).found;
			int above = Math.min(codeAbove.get(entry.key()), shown - i);
			if (above > coded) {
				sections.add(code(coded, above, before));
				coded = above;
				// What follows says its heading once more.
				place = -1;
				rows = null;
			}
			if (i + coded >= shown) {
				break;
			}
			Row row = row(entry, before);
			String heading = null;
			if (place(entry) != place) {
				place = place(entry);
				heading = List.of(words.mine(), words.examples(),
						words.community()).get(place);
				rows = null;
				batch = 0;
				rowStands = false;
			}
			Integer had = batches.get(entry.key());
			int in = had != null
					? had
					: i >= stands && rowStands && Tiles.is(row)
					? batch + 1
					: batch;
			if (in != batch) {
				batch = in;
				rows = null;
				rowStands = false;
			}
			rowStands |= had != null && !Tiles.is(row);
			now.put(entry.key(), batch);
			if (rows == null) {
				rows = new ArrayList<>();
				sections.add(section(heading, rows, false, batch));
			}
			rows.add(row);
			Integer under = open.get(entry.path);
			if (under != null) {
				// Rows in pictures too, or its shaders would leave it.
				sections.add(section(null, under(copied.get(
						entry.path.substring(LINE.length())), entry.path,
						under, before), true, batch));
				rows = null;
			}
		}
		batches = now;
		int end = Math.min(code.size(),
				coded + Math.max(0, shown - all.size() - coded));
		if (end > coded) {
			sections.add(code(coded, end, before));
			coded = end;
		}
		codeStands = coded;
		return sections;
	}

	private Listing.Section code(int from, int to, Map<String, Shot> before) {
		List<Row> rows = new ArrayList<>();
		for (CodeSearch.Hit hit : code.subList(from, to)) {
			rows.add(row(hit, before));
		}
		return section(words.code(), rows, true, 0);
	}

	private static Listing.Section section(String heading, List<Row> rows,
			boolean listed, int batch) {
		return new Listing.Section(heading, -1, false, listed, rows, null,
				batch);
	}

	// Mine, the examples or Community, in the order they stand in.
	private static int place(Found entry) {
		return !entry.root.explore() ? 0 : entry.other == null ? 1 : 2;
	}

	/** The line that the row with key shows more under, or null. */
	public static String line(String key) {
		return key.startsWith(MORE) ? key.substring(MORE.length()) : null;
	}

	/** The words of query, which are looked for each by itself. */
	public static List<String> words(String query) {
		List<String> words = new ArrayList<>();
		// By any blank, as the wide one of a Chinese keyboard, which trim()
		// leaves and Android's \s knows, but not Java's.
		for (int i = 0, from = 0; i <= query.length(); ++i) {
			if (i == query.length() || isBlank(query.charAt(i))) {
				if (i > from) {
					words.add(query.substring(from, i));
				}
				from = i + 1;
			}
		}
		return words;
	}

	private static boolean isBlank(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c);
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

	/** The places of text that hold query as a whole, ignoring case. */
	public static List<int[]> whole(String text, String query) {
		List<int[]> marks = new ArrayList<>();
		for (int at = indexOf(text, query, 0); at > -1;
				at = indexOf(text, query, at + query.length())) {
			marks.add(new int[]{at, at + query.length()});
		}
		return marks;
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
	// sentence or a tag does, or NONE.
	private static final int NONE = 9;

	private int tier(String key, String name, String path, String said,
			String word) {
		if (word.charAt(0) != Tags.SIGN) {
			int at = indexOf(name, word, 0);
			if (at > -1) {
				return Math.min(at, 1);
			} else if (indexOf(path, word, 0) > -1) {
				return 2;
			} else if (said != null && indexOf(said, word, 0) > -1 ||
					also.containsKey(key) &&
							indexOf(also.get(key), word, 0) > -1) {
				return 3;
			}
		}
		return !tagsOf(key, word).isEmpty() || !tagsOf(key, asked).isEmpty()
				? 3 : NONE;
	}

	// The names of the tags of the shader with key that word matches.
	private List<String> tagsOf(String key, String word) {
		Set<String> has = tags.containsKey(key)
				? tags.get(key) : theirs.get(key);
		Map<String, String> matches = matched.get(word);
		if (has == null || matches == null) {
			return List.of();
		}
		List<String> names = new ArrayList<>();
		for (String tag : has) {
			String name = matches.get(tag);
			if (name != null) {
				names.add(name);
			}
		}
		return names;
	}

	private void tagged() {
		if (joinedFor != projects.size()) {
			joinedFor = projects.size();
			joined = 0;
			tags.clear();
		}
		for (; joined < filed.size(); ++joined) {
			Filed file = filed.get(joined);
			String root = file.root.key();
			boolean part = false;
			// Every project it is in, as one can be in another.
			for (int end = file.path.lastIndexOf('/'); end > 0;
					end = file.path.lastIndexOf('/', end - 1)) {
				String project = root + file.path.substring(0, end);
				if (projects.contains(project)) {
					join(project, file.words);
					part = true;
				}
			}
			if (!part) {
				join(root + file.path, file.words);
			}
		}
	}

	// Most have one set, which many share.
	private void join(String key, Set<String> words) {
		Set<String> had = tags.get(key);
		if (had == null) {
			tags.put(key, words);
		} else if (!had.containsAll(words)) {
			Set<String> all = new LinkedHashSet<>(had);
			all.addAll(words);
			tags.put(key, all);
		}
	}

	// Finds which of the tags there are each of typed matches, and all of
	// them together: a word of two characters or more begins a name of
	// one, or any that starts with # or is a sign of a language that needs
	// no more, as 水.
	private void match(List<String> typed) {
		matched.clear();
		Set<String> all = new HashSet<>();
		for (Set<String> words : tags.values()) {
			all.addAll(words);
		}
		for (Set<String> words : theirs.values()) {
			all.addAll(words);
		}
		List<String> wanted = new ArrayList<>(typed);
		if (typed.size() > 1) {
			wanted.add(asked);
		}
		for (String word : wanted) {
			String plain = Tags.plain(word);
			// A # alone stands for any tag, on the way to one.
			boolean any = plain.isEmpty()
					? word.length() == 1 && word.charAt(0) == Tags.SIGN
					: word.charAt(0) == Tags.SIGN || plain.length() > 1 ||
							plain.charAt(0) >= 0x2e80;
			Map<String, String> names = new HashMap<>();
			for (String tag : all) {
				String name = any
						? TagWords.match(tag, plain, language) : null;
				if (name != null) {
					names.put(tag, name);
				}
			}
			matched.put(word, names);
		}
	}

	// The tags the entry with key was found by, then said, if any.
	private String because(String key, String said) {
		Set<String> names = new LinkedHashSet<>();
		for (String word : words(asked)) {
			List<String> found = tagsOf(key, word);
			if (!found.isEmpty()) {
				names.add(found.get(0));
			}
		}
		if (names.isEmpty()) {
			List<String> found = tagsOf(key, asked);
			names.addAll(found.subList(0, Math.min(1, found.size())));
		}
		if (names.isEmpty()) {
			return said;
		}
		StringBuilder why = new StringBuilder();
		for (String name : names) {
			why.append(why.length() > 0 ? " " : "").append(Tags.SIGN)
					.append(name);
		}
		return said != null ? why.append(" \u00b7 ").append(said).toString()
				: why.toString();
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
		String key = entry.key();
		String said = says.get(key);
		String own = called.get(key);
		String path = entry.path + called(entry.root, shown);
		int tier = 3;
		for (String word : typed) {
			int best = tier(key, name, path, said, word);
			if (own != null && word.charAt(0) != Tags.SIGN) {
				best = Math.min(best, tier(null, own, "", null, word));
			}
			if (best == NONE) {
				return null;
			}
			tier = Math.min(tier, best);
		}
		return new Match(entry, tier, depth(shown));
	}

	// What the folders of path, and it, are called, each after a slash.
	private String called(Root root, String path) {
		StringBuilder names = new StringBuilder();
		for (int end = called.isEmpty() ? -1 : path.length(); end > 0;
				end = path.lastIndexOf('/', end - 1)) {
			String name = called.get(root.key() + path.substring(0, end));
			if (name != null) {
				names.append('/').append(name);
			}
		}
		return names.toString();
	}

	// The names of path, those of folders called something else with both.
	private String both(Root root, String path) {
		StringBuilder names = new StringBuilder();
		for (int from = 0; from <= path.length(); ) {
			int end = path.indexOf('/', from);
			end = end < 0 ? path.length() : end;
			String name = called.get(root.key() + path.substring(0, end));
			names.append(from > 0 ? "/" : "").append(both(name,
					path.substring(from, end)));
			from = end + 1;
		}
		return names.toString();
	}

	/**
	 * The name of a folder that is called something else, or null, than
	 * its file: what is shown, and the file's where they differ.
	 */
	public static String both(String called, String file) {
		return called == null || called.equals(file)
				? file
				: called + " (" + file + ")";
	}

	// The folder of the example the entry of an Explore root is part of,
	// a folder two levels down with a main shader: that is the shader, and
	// whatever of it matches is it, once. Or null.
	private String example(Found entry) {
		int a = entry.path.indexOf('/');
		int b = a < 0 ? -1 : entry.path.indexOf('/', a + 1);
		String folder = b < 0 ? null : entry.path.substring(0, b);
		return folder != null && projects.contains(entry.root.key() + folder)
				? folder
				: null;
	}

	// Where an entry is in a copy of a library, which is named in lower
	// case: in which project, and how far that is from the folder shown,
	// less than 0 for one that is around it.
	private record Copy(String project, String library, String rest,
			int away) {
	}

	// What is found of a library: the copy that shows, and the others.
	private static final class Copied {
		private Copy nearest;
		private boolean lined;
		private final List<Match> others = new ArrayList<>();
		private final Set<String> shaders = new HashSet<>();
		// Of each project, where it has several copies.
		private final Map<String, Set<String>> files = new HashMap<>();
	}

	// The copy that entry is, or is a file of, or null.
	private Copy copy(Found entry) {
		if (entry.other != null) {
			return null;
		}
		Root root = entry.root;
		String path = "/" + entry.path + (entry.item.folder() ? "/" : "");
		for (int lib = path.indexOf("/lib/"); lib > -1;
				lib = path.indexOf("/lib/", lib + 1)) {
			int name = lib + "/lib/".length();
			int end = path.indexOf('/', name);
			String project = path.substring(Math.min(1, lib), lib);
			if (end > -1 && holders.contains(root.key() + project)) {
				int away = project.isEmpty() ? 0 : 1 + depth(project);
				return new Copy(root.key() + project,
						path.substring(name, end).toLowerCase(Locale.ROOT),
						path.substring(end), root.here() != null &&
						(project.isEmpty() || (root.here() + "/").startsWith(
								project + "/")) ? -1 - away : away);
			}
		}
		return null;
	}

	// The libraries that matches are of, by name, each with its nearest
	// copy: that of the project the drawer is in, else the one that stood,
	// else the one with the shortest path, then by path.
	private Map<String, Copied> copied(List<Match> matches,
			Map<Found, Copy> copies) {
		Map<String, Copied> libraries = new HashMap<>();
		for (Match match : matches) {
			Copy copy = copy(match.found);
			if (copy == null) {
				continue;
			}
			copies.put(match.found, copy);
			Copy stood = nearest.get(copy.library);
			Copied one = libraries.get(copy.library);
			if (one == null) {
				one = new Copied();
				one.nearest = stood != null ? stood : copy;
				libraries.put(copy.library, one);
			}
			int order = Integer.compare(copy.away, one.nearest.away);
			if (order == 0) {
				order = String.CASE_INSENSITIVE_ORDER.compare(copy.project,
						one.nearest.project);
			}
			if (order < 0 && (stood == null || copy.away < 0)) {
				one.nearest = copy;
			}
		}
		nearest = new HashMap<>();
		for (Copied one : libraries.values()) {
			nearest.put(one.nearest.library, one.nearest);
		}
		return libraries;
	}

	// What matches of the nearest copy of each library, and where that
	// ends a line for its other copies.
	private List<Match> folded(List<Match> matches, Map<Found, Copy> copies,
			Map<String, Copied> libraries, Set<String> open) {
		List<Match> kept = new ArrayList<>();
		for (Match match : matches) {
			Copy copy = copies.get(match.found);
			if (copy == null || isNearest(copy)) {
				kept.add(match);
			} else {
				Copied one = libraries.get(copy.library);
				one.others.add(match);
				one.shaders.add(copy.project);
			}
		}
		list(libraries);
		List<Match> rows = new ArrayList<>();
		for (int i = 0; i < kept.size(); ++i) {
			Found entry = kept.get(i).found;
			Copy copy = copies.get(entry);
			Copy next = i + 1 < kept.size()
					? copies.get(kept.get(i + 1).found) : null;
			rows.add(kept.get(i));
			if (copy == null || next != null &&
					next.library.equals(copy.library)) {
				continue;
			}
			Copied one = libraries.get(copy.library);
			if (!one.lined && !one.others.isEmpty()) {
				one.lined = true;
				rows.add(new Match(line(one, entry.root, open), 0, 0));
			}
		}
		return rows;
	}

	private Found line(Copied one, Root root, Set<String> open) {
		int differ = 0;
		for (String shader : one.shaders) {
			differ += Objects.equals(one.files.get(shader),
					one.files.get(one.nearest.project)) ? 0 : 1;
		}
		String key = LINE + one.nearest.library;
		return new Found(root, null, key, new Row(key, Row.Kind.MORE,
				Row.Picture.of(open.contains(key)
						? Row.Picture.Icon.OPENED
						: Row.Picture.Icon.CLOSED),
				words.copies().say(one.shaders.size()),
				differ > 0 ? words.differ().say(differ) : null, 0, null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class)), null);
	}

	// The files of each copy with their sizes, as they were listed: no
	// file is read, so that another text of the same length does not tell.
	private void list(Map<String, Copied> libraries) {
		if (libraries.isEmpty()) {
			return;
		}
		for (Found entry : found) {
			Copy copy = entry.root.explore() || entry.item.folder()
					? null : copy(entry);
			Copied one = copy != null ? libraries.get(copy.library) : null;
			if (one != null && !one.others.isEmpty()) {
				Set<String> files = one.files.get(copy.project);
				if (files == null) {
					files = new HashSet<>();
					one.files.put(copy.project, files);
				}
				files.add(copy.rest + "\0" + entry.item.size());
			}
		}
	}

	// The first of the other copies, and a row for more of them.
	private List<Row> under(Copied one, String key, int shown,
			Map<String, Shot> before) {
		List<Row> rows = new ArrayList<>();
		int all = one.others.size();
		for (Match match : one.others.subList(0, Math.min(shown, all))) {
			rows.add(row(match.found, before));
		}
		if (all > shown) {
			rows.add(Reading.more(MORE + key, words.more(), words.shownOf(),
					shown, all));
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
	private void sort(List<Match> matches, Map<Found, Integer> was,
			Map<Found, Copy> copies) {
		Collections.sort(matches, BY_RANK);
		Collections.sort(matches, (a, b) -> Integer.compare(place(a.found),
				place(b.found)));
		if (!was.isEmpty()) {
			Collections.sort(matches, (a, b) -> Integer.compare(
					rank(was, a, copies), rank(was, b, copies)));
		}
	}

	// A copy that shows from now on stands where the one before it stood.
	private int rank(Map<Found, Integer> was, Match match,
			Map<Found, Copy> copies) {
		Integer at = was.get(match.found);
		Copy copy = copies.get(match.found);
		if (at == null && copy != null && isNearest(copy)) {
			at = stood.get(copy.library + copy.rest);
		} else if (at == null && match.found.other != null) {
			at = stood.get(match.found.key());
		}
		return at != null ? at : Integer.MAX_VALUE;
	}

	private boolean isNearest(Copy copy) {
		return nearest.get(copy.library).project.equals(copy.project);
	}

	// Its file as found by name, with the line that holds the query under
	// its name; a file that is not a folder's main shader is named by its
	// path, which says whose it is.
	private Row row(CodeSearch.Hit hit, Map<String, Shot> before) {
		Root root = hit.root();
		String path = hit.item().path().toString();
		Found entry = new Found(root, hit.item(), path, null,
				project(root, path));
		Row row = row(entry, before);
		String line = hit.more() > 0
				? hit.text() + "  +" + hit.more() : hit.text();
		return new Row(CodeSearch.key(row.key(), hit), row.kind(),
				row.picture().with(null, row.picture().inside()),
				entry.project != null ? row.name() : path, line,
				row.changed(), null, row.marks(), row.actions(), Row.CODE);
	}

	// As its own folder lists it, named as it stands with the folder it
	// is in, or what its subject says of it, as its second line; no menu.
	private Row row(Found entry, Map<String, Shot> before) {
		Root root = entry.root;
		if (entry.other != null) {
			Row other = entry.other;
			String why = because(entry.key(), says.get(entry.key()));
			return why == null ? other : other.with(
					other.picture().with(why, null), why);
		}
		String key = root.key() + entry.path;
		Shot picture = before.containsKey(key)
				? before.get(key)
				: root.pictures().of(entry.item);
		pictures.put(key, picture);
		Row listed = Reading.row(
				Item.Place.file(root.id(), entry.path).level(),
				new Reading.Entry(entry.item.path().getFileName(),
						entry.item.folder(), entry.item.modified(),
						entry.item.size()));
		// A folder's main shader is the folder as a shader, named without
		// an ending, which says nothing of what it is.
		// One the editor cannot open stays what it was said to be.
		if (entry.project != null && listed.kind() == Row.Kind.TEXT) {
			listed = new Row(listed.key(), Row.Kind.SHADER, listed.picture(),
					listed.name(), listed.detail(), listed.changed(),
					listed.enters(), listed.marks(), listed.actions());
		}
		Row row = FolderListing.dressed(listed, picture,
				root.passes().contains(entry.path), null);
		if (entry.path.equals(root.wallpaper())) {
			row = row.marked(Row.Mark.WALLPAPER);
		}
		row = FileMarks.outside(FileMarks.unsaved(List.of(row),
				root.unsaved()), root.outside()).get(0);
		Row.Picture face = entry.item.folder() && libraries.contains(key)
				? row.picture().ofLibrary()
				: row.picture();
		String shown = entry.shown();
		int slash = shown.lastIndexOf('/');
		String said = says.get(root.key() + shown);
		String place = said != null
				? said
				: slash > 0
				? String.format(words.in(), both(root,
						shown.substring(0, slash)))
				: null;
		String why = because(root.key() + shown, place);
		// Where the words are marked from: past "in", which was not asked.
		boolean tagged = why != null && !why.equals(place);
		return new Row(key, row.kind(), why == null
				? face
				: said != null
				? face.says(why)
				: face.with(why, face.inside()),
				both(called.get(root.key() + shown),
						shown.substring(slash + 1)), why, row.changed(),
				row.enters(),
				// An example of Explore has its menu About here too.
				row.marks(), root.explore() &&
						Others.example(entry.path) != null
						? EnumSet.of(Row.Action.ABOUT)
						: EnumSet.noneOf(Row.Action.class),
				!tagged && said == null && why != null ? Math.max(1,
						words.in().indexOf("%s")) : 0);
	}
}
