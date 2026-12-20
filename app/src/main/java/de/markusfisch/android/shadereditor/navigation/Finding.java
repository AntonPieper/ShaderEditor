package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;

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
	 * "%1$d of %2$d", in like "in %s".
	 */
	public record Words(String mine, String explore, String more,
			String shownOf, String in) {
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
	 * first.
	 */
	public record Root(String id, String key, Set<String> unsaved,
			Set<String> outside, Set<String> passes, String wallpaper,
			Pictures pictures, boolean explore, boolean near) {
	}

	/**
	 * What query finds: how much, the first rows of it in sections, and
	 * the row of the only file or folder whose path is the query, or
	 * null.
	 */
	public record Result(String query, int count,
			List<Listing.Section> sections, Row exact) {
	}

	// An entry of a root.
	private record Found(Root root, OpenProject.Item item, String path) {
		boolean main() {
			return !item.folder() && path.indexOf('/') > 0 &&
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
			Found entry = new Found(root, item, item.path().toString());
			found.add(entry);
			if (entry.main()) {
				projects.add(root.key() + entry.shown());
			}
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
	 *
	 * @param shown how many rows are made; one more offers the rest
	 */
	public Result find(String query, int shown) {
		List<String> typed = words(query);
		String exactly = query.endsWith("/")
				? query.substring(0, query.length() - 1)
				: query;
		List<Found> exact = new ArrayList<>();
		List<Match> mine = new ArrayList<>();
		List<Match> explore = new ArrayList<>();
		for (Found entry : found) {
			if (entry.path.equals(exactly)) {
				exact.add(entry);
			}
			Match match = entry.item.folder() &&
					projects.contains(entry.root.key() + entry.path)
					? null
					: match(entry, typed);
			if (match != null) {
				(entry.root.explore() ? explore : mine).add(match);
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
		Map<String, byte[]> before = pictures;
		pictures = new HashMap<>();
		List<Listing.Section> sections = new ArrayList<>();
		int left = shown;
		for (int i = 0; i < 2; ++i) {
			List<Row> rows = new ArrayList<>();
			for (Match match : (i == 0 ? mine : explore).subList(0,
					Math.min(left, (i == 0 ? mine : explore).size()))) {
				rows.add(row(match.found, before, typed));
			}
			left -= rows.size();
			if (!rows.isEmpty()) {
				sections.add(new Listing.Section(
						i == 0 ? words.mine() : words.explore(), rows));
			}
		}
		int count = mine.size() + explore.size();
		if (count > shown) {
			sections.get(sections.size() - 1).rows().add(Reading.more(
					words.more(), words.shownOf(), shown, count));
		}
		return new Result(query, count, sections, exact.size() == 1
				? row(exact.get(0), before, typed)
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
		List<int[]> all = new ArrayList<>();
		for (String word : words(query)) {
			for (int at = indexOf(text, word, 0); at > -1;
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

	private Match match(Found entry, List<String> typed) {
		String shown = entry.shown();
		String name = shown.substring(shown.lastIndexOf('/') + 1);
		String said = says.get(entry.root.key() + shown);
		int tier = 3;
		for (String word : typed) {
			int at = indexOf(name, word, 0);
			int best = at == 0 ? 0
					: at > 0 ? 1
					: indexOf(entry.path, word, 0) > -1 ? 2
					: said != null && indexOf(said, word, 0) > -1 ? 3
					: -1;
			if (best < 0) {
				return null;
			}
			tier = Math.min(tier, best);
		}
		int depth = 0;
		for (int i = shown.indexOf('/'); i > -1; i = shown.indexOf('/', i + 1)) {
			++depth;
		}
		return new Match(entry, tier, depth);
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
	private Row row(Found entry, Map<String, byte[]> before,
			List<String> typed) {
		Root root = entry.root;
		String key = root.key() + entry.path;
		byte[] picture = before.containsKey(key)
				? before.get(key)
				: root.pictures().of(entry.item);
		pictures.put(key, picture);
		Row row = FolderListing.dressed(Reading.row(
				Item.Place.file(root.id(), entry.path).level(),
				new Reading.Entry(entry.item.path().getFileName(),
						entry.item.folder(), entry.item.modified(),
						entry.item.size())), picture,
				root.passes().contains(entry.path),
				entry.path.equals(root.wallpaper()), null);
		row = FileMarks.outside(FileMarks.unsaved(List.of(row),
				root.unsaved()), root.outside()).get(0);
		String shown = entry.shown();
		int slash = shown.lastIndexOf('/');
		String said = says.get(root.key() + shown);
		boolean sentence = false;
		for (String word : typed) {
			sentence |= said != null && indexOf(said, word, 0) > -1;
		}
		String why = sentence
				? said
				: slash > 0
				? String.format(words.in(), shown.substring(0, slash))
				: null;
		return new Row(key, row.kind(), why == null
				? row.picture()
				: row.picture().with(why, row.picture().inside()),
				shown.substring(slash + 1), why, row.changed(), row.enters(),
				row.marks(), EnumSet.noneOf(Row.Action.class));
	}
}
