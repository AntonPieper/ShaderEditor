package de.markusfisch.android.shadereditor.navigation;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The line of words above the pictures of Examples and Community, and in
 * the empty search: which words stand in it, and in which order. A word is
 * a level of the path, "Examples/#water/#night", as a folder is, so that
 * Back takes one away. Nobody keeps a list: those that stand beside the
 * most other words come first, the author's before what the code says, and
 * those that several people say before those of one, who could else fill
 * the line alone. A name of {@link TagWords} is one word in any language.
 * One stands for one level: it takes what is listed there, and is asked
 * for its words then. All of Community goes through it on the main thread,
 * so each spelling is looked at once.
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
	// The word of the examples to begin with, and then of those one can
	// change without writing code.
	private static final List<String> FIRST =
			Arrays.asList("start", "controls");
	// What one shader counts for, however many it says.
	private static final int SAID = 32;
	// Only so many, of the most shaders, are ranked: what they stand beside
	// is kept for each.
	private static final int RANKED = 512;
	/**
	 * The libraries of the app, which the code includes: names that say
	 * nothing of what a shader shows. Glow and touch do.
	 */
	static final Set<String> NEVER = new HashSet<>(Arrays.asList(
			"noise", "color", "pack", "sdf", "digits", "text", "march",
			"drag", "fft", "spectrum", "sense", "was", "look"));

	private final Map<String, Word> bySpelling = new HashMap<>();
	private final Map<String, Word> byPlain = new HashMap<>();
	private final Set<Word> chosen = new HashSet<>();
	// The words of each shader taken.
	private final List<List<Word>> shaders = new ArrayList<>();

	/** The line of the level that chosen narrows to. */
	public WordLine(List<String> chosen) {
		for (String word : chosen) {
			this.chosen.add(word(word));
		}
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

	private Word word(String written) {
		Word word = bySpelling.get(written);
		if (word == null) {
			String kept = TagWords.of(written);
			String plain = Tags.plain(kept);
			word = byPlain.get(plain);
			if (word == null) {
				word = new Word(kept, plain, byPlain.size());
				byPlain.put(plain, word);
			}
			bySpelling.put(written, word);
		}
		return word;
	}

	/** Whether a shader with the words said has all that are chosen. */
	public boolean has(Collection<String> said) {
		if (chosen.isEmpty()) {
			return true;
		}
		Set<Word> had = new HashSet<>();
		for (String written : said) {
			Word word = word(written);
			if (chosen.contains(word)) {
				had.add(word);
			}
		}
		return had.size() == chosen.size();
	}

	/** Takes a shader that is listed: who made it, and what it says. */
	public void add(String author, Collection<String> said) {
		Set<Word> here = new LinkedHashSet<>();
		for (String written : said) {
			// A level's name ends at a slash.
			if (written.indexOf('/') >= 0) {
				continue;
			}
			Word word = word(written);
			if (!NEVER.contains(word.plain) && here.add(word)) {
				++word.count;
				if (word.author == null) {
					word.author = author;
				} else if (!word.author.equals(author)) {
					word.shared = true;
				}
				if (here.size() == SAID) {
					break;
				}
			}
		}
		shaders.add(new ArrayList<>(here));
	}

	/**
	 * The words that narrow the shaders taken further: not one that only
	 * one of them says, or every one, and none at all over {@link #SEEN}
	 * or fewer.
	 */
	public List<String> words() {
		return words(MOST, Collections.<String>emptyList());
	}

	/**
	 * The same, with where to begin and then what can be adjusted before
	 * all others: for the examples.
	 */
	public List<String> wordsFromStart() {
		return words(MOST, FIRST);
	}

	/**
	 * The same, at most most words. Those of stood, shown before, keep
	 * their place, and what is new comes behind them.
	 */
	List<String> words(int most, List<String> stood) {
		if (shaders.size() <= SEEN) {
			return Collections.emptyList();
		}
		List<Word> top = new ArrayList<>();
		for (Word word : byPlain.values()) {
			if (word.count > 1 && word.count < shaders.size() &&
					!chosen.contains(word)) {
				top.add(word);
			}
		}
		if (top.size() > RANKED) {
			Collections.sort(top, (a, b) -> a.count != b.count
					? Integer.compare(b.count, a.count)
					: a.plain.compareTo(b.plain));
			top = new ArrayList<>(top.subList(0, RANKED));
		}
		for (Word word : top) {
			word.beside = new BitSet(byPlain.size());
		}
		for (List<Word> here : shaders) {
			for (Word one : here) {
				for (Word other : one.beside != null ? here
						: Collections.<Word>emptyList()) {
					if (other != one && !other.read) {
						one.beside.set(other.number);
					}
				}
			}
		}
		for (Word word : top) {
			word.rank = word.beside.cardinality();
			word.beside = null;
		}
		Collections.sort(top, (a, b) -> {
			int order = Boolean.compare(a.read, b.read);
			if (order == 0) {
				order = Boolean.compare(b.shared, a.shared);
			}
			if (order == 0) {
				order = Integer.compare(b.rank, a.rank);
			}
			if (order == 0) {
				order = Integer.compare(b.count, a.count);
			}
			return order != 0 ? order : a.plain.compareTo(b.plain);
		});
		Set<Word> line = new LinkedHashSet<>();
		for (String word : stood) {
			line.add(word(word));
		}
		line.retainAll(new HashSet<>(top));
		for (Word word : top) {
			if (line.size() >= most) {
				break;
			}
			line.add(word);
		}
		List<String> words = new ArrayList<>();
		for (Word word : line) {
			words.add(word.kept);
		}
		return words;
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
		private final String kept;
		private final String plain;
		private final int number;
		// Whether the code says it.
		private final boolean read;
		private int count;
		private String author;
		// Whether more than one author says it.
		private boolean shared;
		private BitSet beside;
		private int rank;

		private Word(String kept, String plain, int number) {
			this.kept = kept;
			this.plain = plain;
			this.number = number;
			read = Tags.isRead(kept);
		}
	}
}
