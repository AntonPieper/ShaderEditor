package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The line of words above the pictures of Examples and Community, and in
 * the empty search: which words stand in it, and in which order. A word is
 * a level of the path, "Examples/#water/#night", as a folder is, so that
 * Back takes one away. Nobody keeps a list: those that stand beside the
 * most other words come first, the author's before what the code says.
 */
public final class WordLine {
	/** The key of the row of the words; no file name holds its first one. */
	public static final String KEY = "\u0000words";
	/** How many words a line holds. */
	static final int MOST = 20;
	/** And the empty search, where there is room: each is a view. */
	static final int SEARCHED = 40;
	/** With so many shaders or fewer all are seen: no line. */
	static final int SEEN = 9;
	// What one shader counts for, however many it says.
	private static final int SAID = 32;
	// The libraries of the app, which the code includes: names that say
	// nothing of what a shader shows.
	private static final Set<String> NEVER = new HashSet<>(Arrays.asList(
			"noise", "color", "pack", "sdf", "digits", "text"));

	private WordLine() {
	}

	/** Whether below, what a path has under its place, is one of words. */
	public static boolean isLevel(String below) {
		return below.startsWith(String.valueOf(Tags.SIGN));
	}

	/** The words that below narrows by. */
	public static List<String> chosen(String below) {
		List<String> chosen = new ArrayList<>();
		if (isLevel(below)) {
			for (String part : below.split("/")) {
				if (isLevel(part)) {
					chosen.add(part.substring(1));
				}
			}
		}
		return chosen;
	}

	/** The part of a path that stands for word. */
	public static String segment(String word) {
		return Tags.SIGN + word;
	}

	/** Whether a shader with the words said has all of chosen. */
	public static boolean has(Set<String> said, List<String> chosen) {
		Set<String> plain = new HashSet<>();
		for (String word : said) {
			plain.add(Tags.plain(word));
		}
		for (String word : chosen) {
			if (!plain.contains(Tags.plain(word))) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The words that narrow these shaders, by what each says, further: not
	 * one that only one of them says, or every one, and none at all over
	 * {@link #SEEN} or fewer.
	 */
	public static List<String> line(Collection<Set<String>> shaders,
			List<String> chosen) {
		return line(shaders, chosen, MOST);
	}

	// The same, at most most words.
	static List<String> line(Collection<Set<String>> shaders,
			List<String> chosen, int most) {
		if (shaders.size() <= SEEN) {
			return Collections.emptyList();
		}
		// By the plain form of each word, as it is written first.
		Map<String, Word> words = new LinkedHashMap<>();
		for (Set<String> said : shaders) {
			Map<String, Word> here = new LinkedHashMap<>();
			for (String written : said) {
				String plain = Tags.plain(written);
				if (NEVER.contains(plain) || here.containsKey(plain)) {
					continue;
				}
				Word word = words.get(plain);
				if (word == null) {
					word = new Word(written, plain);
					words.put(plain, word);
				}
				here.put(plain, word);
				if (here.size() == SAID) {
					break;
				}
			}
			for (Map.Entry<String, Word> one : here.entrySet()) {
				++one.getValue().count;
				for (Map.Entry<String, Word> other : here.entrySet()) {
					if (other != one &&
							!Tags.isRead(other.getValue().written)) {
						one.getValue().beside.add(other.getKey());
					}
				}
			}
		}
		for (String word : chosen) {
			words.remove(Tags.plain(word));
		}
		List<Word> top = new ArrayList<>();
		for (Word word : words.values()) {
			if (word.count > 1 && word.count < shaders.size()) {
				top.add(word);
			}
		}
		Collections.sort(top, (a, b) -> {
			int order = Boolean.compare(Tags.isRead(a.written),
					Tags.isRead(b.written));
			if (order == 0) {
				order = Integer.compare(b.beside.size(), a.beside.size());
			}
			if (order == 0) {
				order = Integer.compare(b.count, a.count);
			}
			return order != 0 ? order : a.plain.compareTo(b.plain);
		});
		List<String> line = new ArrayList<>();
		for (Word word : top.subList(0, Math.min(most, top.size()))) {
			line.add(word.written);
		}
		return line;
	}

	/**
	 * The row of the words, or null without one: each a row called as the
	 * reader of language sees it, which leads into the level below from of
	 * that word, or nowhere where from is null, as in the search.
	 */
	public static Row row(List<String> words, int language, Level from) {
		if (words.isEmpty()) {
			return null;
		}
		List<Row> chips = new ArrayList<>();
		for (String word : words) {
			chips.add(new Row(KEY + word, Row.Kind.FOLDER,
					picture(null), TagWords.name(word, language), word, 0,
					from != null ? from.enter(segment(word)) : null,
					EnumSet.noneOf(Row.Mark.class),
					EnumSet.noneOf(Row.Action.class)));
		}
		return new Row(KEY, Row.Kind.OTHER, picture(new Row.Inside(false,
				true, null, chips)), "", null, 0, null,
				EnumSet.noneOf(Row.Mark.class),
				EnumSet.noneOf(Row.Action.class));
	}

	/** The section that shows row. */
	public static Listing.Section section(Row row) {
		return Listing.Section.listed(null, List.of(row));
	}

	/** Whether row is the row of the words. */
	public static boolean isLine(Row row) {
		return KEY.equals(row.key());
	}

	/** Whether row is one word of that row. */
	public static boolean isWord(Row row) {
		return row.key().startsWith(KEY) && row.key().length() > KEY.length();
	}

	private static Row.Picture picture(Row.Inside inside) {
		return new Row.Picture(Row.Picture.Icon.FILE, null, 0, false, false,
				false, Row.Picture.Spoken.FOLDER, null, inside);
	}

	private static final class Word {
		private final String written;
		private final String plain;
		private final Set<String> beside = new HashSet<>();
		private int count;

		private Word(String written, String plain) {
			this.written = written;
			this.plain = plain;
		}
	}
}
