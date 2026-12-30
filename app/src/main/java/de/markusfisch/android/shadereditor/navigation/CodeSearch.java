package de.markusfisch.android.shadereditor.navigation;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectFiles;

/**
 * What a search finds in the text of shader files, one file at a time:
 * the query as a whole, ignoring case. A copy of a library in a
 * {@code lib/<name>/} is left out where a file of the same text, path in
 * the library and name of it was found before, so the files read first
 * are to be one's own. Keeps no text. One thread at a time.
 */
public final class CodeSearch {
	/** A shorter query finds too much in any code to say anything. */
	public static final int FROM = 3;
	/** So many files are kept: each row is some 300 bytes. */
	public static final int MOST = 1000;

	// Before the match and from it on, what is shown of its line: two lines
	// of a row on a narrow screen, with how many more.
	private static final int BEFORE = 16;
	private static final int AFTER = 36;

	/**
	 * A file that holds the query: the first line that does, from 1, the
	 * column of the match in it, from 0, what is shown of that line, how
	 * many more lines hold it and the match as the file writes it.
	 */
	public record Hit(Finding.Root root, OpenProject.Item item, int line,
			int column, String text, int more, String word) {
	}

	private final String[] forms;
	private final Set<String> seen = new HashSet<>();

	public CodeSearch(String query) {
		// A file written with accents apart is searched as such too.
		String apart = Normalizer.normalize(query, Normalizer.Form.NFD);
		forms = apart.equals(query)
				? new String[]{query} : new String[]{query, apart};
	}

	/**
	 * Whether the text of files is searched for query: from three letters,
	 * and from one Chinese sign, which says as much as a word.
	 */
	public static boolean searches(String query) {
		return !query.isEmpty() &&
				(query.codePointCount(0, query.length()) >= FROM ||
						Character.isIdeographic(query.codePointAt(0)));
	}

	/** Whether the file at path is a copy in a library. */
	public static boolean isCopy(String path) {
		return libraryAt(path) > -1;
	}

	// Where the name of the library starts in path, after lib/, or -1.
	private static int libraryAt(String path) {
		int at = path.startsWith("lib/") ? 0 : path.indexOf("/lib/") + 1;
		return (at > 0 || path.startsWith("lib/")) &&
				path.indexOf('/', at + 4) > -1 ? at + 4 : -1;
	}

	/** The hit of the file of root at item with those bytes, or null. */
	public Hit read(Finding.Root root, OpenProject.Item item, byte[] bytes) {
		String text = new String(bytes, StandardCharsets.UTF_8);
		// Not a text, whatever it is named.
		if (text.indexOf('\0') > -1) {
			return null;
		}
		// Lines as the editor counts them.
		if (text.indexOf('\r') > -1) {
			text = text.replace("\r\n", "\n").replace('\r', '\n');
		}
		// Where each form stands next, so that none is looked for twice.
		int[] next = new int[forms.length];
		Arrays.fill(next, -2);
		int form = next(text, 0, next);
		if (form < 0 || copied(item.path().toString(), bytes)) {
			return null;
		}
		int at = next[form];
		int start = text.lastIndexOf('\n', at) + 1;
		int line = 1;
		for (int i = text.indexOf('\n'); i > -1 && i < start;
				i = text.indexOf('\n', i + 1)) {
			++line;
		}
		int end = end(text, at);
		int more = 0;
		for (int from = end, found = next(text, from, next); found > -1;
				found = next(text, from, next)) {
			from = end(text, next[found]);
			++more;
		}
		return new Hit(root, item, line, at - start,
				cut(text, start, at, end), more,
				text.substring(at, at + forms[form].length()));
	}

	// Where the line at at ends, past its line break.
	private static int end(String text, int at) {
		int end = text.indexOf('\n', at);
		return end < 0 ? text.length() : end + 1;
	}

	// The form that stands first at or after from, or -1; next holds where
	// each stands, -1 for nowhere.
	private int next(String text, int from, int[] next) {
		int first = -1;
		for (int i = 0; i < forms.length; ++i) {
			if (next[i] != -1 && next[i] < from) {
				next[i] = Finding.indexOf(text, forms[i], from);
			}
			if (next[i] > -1 && (first < 0 || next[i] < next[first])) {
				first = i;
			}
		}
		return first;
	}

	// The line from start to end, cut so that the match at at is seen.
	private String cut(String text, int start, int at, int end) {
		if (text.charAt(end - 1) == '\n') {
			--end;
		}
		int from = start;
		while (from < at && Character.isWhitespace(text.charAt(from))) {
			++from;
		}
		boolean before = at - from > BEFORE;
		if (before) {
			from = at - BEFORE;
			from += Character.isLowSurrogate(text.charAt(from)) ? 1 : 0;
		}
		int to = Math.min(end, at + Math.max(AFTER, forms[0].length()));
		if (to < end && Character.isHighSurrogate(text.charAt(to - 1))) {
			--to;
		}
		return (before ? "\u2026" : "") +
				text.substring(from, to).replace('\t', ' ') +
				(to < end ? "\u2026" : "");
	}

	// Whether it is a copy of what was found before; else it is noted.
	private boolean copied(String path, byte[] bytes) {
		MessageDigest digest = ProjectFiles.sha256();
		String text = new BigInteger(1, digest.digest(bytes))
				.toString(16) + "/";
		String lower = path.toLowerCase(Locale.ROOT);
		int library = libraryAt(path);
		if (library > -1) {
			return !seen.add(text + lower.substring(library));
		}
		// One's own file is never left out, and stands for the copies of a
		// library of any of the folders it is in.
		for (int i = 0; i > -1; i = lower.indexOf('/', i) + 1) {
			seen.add(text + lower.substring(i));
			if (lower.indexOf('/', i) < 0) {
				break;
			}
		}
		return false;
	}

	/** The key of the row of hit, which the row's file has key. */
	static String key(String key, Hit hit) {
		// No path holds it, and no other key: those begin with \0 at most.
		return key + '\1' + hit.line() + '\1' + hit.column() + '\1' +
				hit.more() + '\1' + hit.word();
	}

	/** Where a row of a hit leads, and what its line says. */
	public record Place(String key, int line, int column, int more,
			String word) {
	}

	/** Where the row with key leads, or null for no row of a hit. */
	public static Place place(String key) {
		String[] parts = key.split("\1", -1);
		return parts.length == 5
				? new Place(parts[0], Integer.parseInt(parts[1]),
						Integer.parseInt(parts[2]),
						Integer.parseInt(parts[3]), parts[4])
				: null;
	}

	/** The key of the file that the row with key stands for. */
	public static String file(String key) {
		Place place = place(key);
		return place != null ? place.key() : key;
	}
}
