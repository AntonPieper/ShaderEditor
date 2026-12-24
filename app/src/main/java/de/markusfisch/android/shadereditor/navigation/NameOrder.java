package de.markusfisch.android.shadereditor.navigation;

import java.text.CollationKey;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import de.markusfisch.android.shadereditor.project.Naming;

/**
 * The order of names from A to Z, as the user's language has it, a number
 * in a name by its value: "Aurora 2" before "Aurora 10". Its keys cost
 * more than comparing them, so each name gets one: sort off the main
 * thread.
 */
public final class NameOrder {
	// Longer numbers than this are compared as they are written.
	private static final int DIGITS = 12;

	/** The name of one of the things ordered. */
	public interface Of<T> {
		String name(T one);
	}

	private record Keyed<T>(CollationKey key, String name, T one) {
	}

	private NameOrder() {
	}

	/** Returns all from A to Z by the names shown of them. */
	public static <T> List<T> sort(List<T> all, Of<T> of) {
		Collator collator = Collator.getInstance();
		List<Keyed<T>> keyed = new ArrayList<>(all.size());
		for (T one : all) {
			String name = of.name(one);
			keyed.add(new Keyed<>(collator.getCollationKey(padded(
					Naming.shown(name))), name, one));
		}
		Collections.sort(keyed, (a, b) -> {
			int order = a.key.compareTo(b.key);
			return order != 0 ? order : a.name.compareTo(b.name);
		});
		List<T> sorted = new ArrayList<>(all.size());
		for (Keyed<T> one : keyed) {
			sorted.add(one.one);
		}
		return sorted;
	}

	/**
	 * Puts row, a folder from elsewhere, where it stands among rows, those
	 * of a level, unless that is past the page they show.
	 */
	static void insert(List<Row> rows, Row row) {
		int from = 0;
		int to = 0;
		while (to < rows.size() && rows.get(to).group() != Row.Group.FILE) {
			++to;
		}
		int end = to;
		while (from < to) {
			int middle = (from + to) / 2;
			if (compare(rows.get(middle).name(), row.name()) > 0) {
				to = middle;
			} else {
				from = middle + 1;
			}
		}
		if (from < end || end == rows.size() ||
				rows.get(end).kind() != Row.Kind.MORE) {
			rows.add(from, row);
		}
	}

	private static int compare(String a, String b) {
		int order = Collator.getInstance().compare(padded(Naming.shown(a)),
				padded(Naming.shown(b)));
		return order != 0 ? order : a.compareTo(b);
	}

	// With zeros before each number, so that all are as long.
	private static String padded(String name) {
		StringBuilder padded = new StringBuilder();
		int length = name.length();
		for (int i = 0; i < length; ) {
			int end = i;
			while (end < length && Character.isDigit(name.charAt(end))) {
				++end;
			}
			for (int zeros = end > i ? DIGITS - (end - i) : 0; zeros > 0;
					--zeros) {
				padded.append('0');
			}
			end = Math.max(end, i + 1);
			padded.append(name, i, end);
			i = end;
		}
		return padded.toString();
	}
}
