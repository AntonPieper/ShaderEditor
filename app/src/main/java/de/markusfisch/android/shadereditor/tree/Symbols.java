package de.markusfisch.android.shadereditor.tree;

import java.util.Arrays;

/**
 * Every spelling of a token as a number, so the layers above the lexer
 * compare ints and keep no String per token. The words of the language
 * come first, with the same numbers in every table ({@link Words}). A
 * table belongs to the trees of one text, only grows, and is used by
 * one thread at a time.
 */
final class Symbols {
	private String[] names = new String[512];
	// Open addressing; -1 where nothing is.
	private int[] slots = new int[1024];
	private int count;
	private int characters;

	Symbols() {
		Arrays.fill(slots, -1);
		for (String word : Words.all()) {
			of(word, 0, word.length());
		}
	}

	int of(String text, int start, int end) {
		// String.hashCode of the spelling, without making the String.
		int hash = 0;
		for (int i = start; i < end; ++i) {
			hash = hash * 31 + text.charAt(i);
		}
		int mask = slots.length - 1;
		int slot = (hash ^ (hash >>> 15)) & mask;
		for (int id; (id = slots[slot]) >= 0; slot = (slot + 1) & mask) {
			if (spells(names[id], text, start, end)) {
				return id;
			}
		}
		if (count == names.length) {
			names = Arrays.copyOf(names, count * 2);
		}
		names[count] = text.substring(start, end);
		characters += end - start;
		slots[slot] = count;
		if (++count * 2 > slots.length) {
			grow();
		}
		return count - 1;
	}

	String name(int symbol) {
		return names[symbol];
	}

	// How many characters the spellings hold: a table never forgets one,
	// so who keeps it over many edits starts anew when this outgrows the text.
	int characters() {
		return characters;
	}

	private static boolean spells(String name, String text, int start,
			int end) {
		return name.length() == end - start && text.startsWith(name, start);
	}

	private void grow() {
		slots = new int[slots.length * 2];
		Arrays.fill(slots, -1);
		int mask = slots.length - 1;
		for (int id = 0; id < count; ++id) {
			int hash = names[id].hashCode();
			int slot = (hash ^ (hash >>> 15)) & mask;
			while (slots[slot] >= 0) {
				slot = (slot + 1) & mask;
			}
			slots[slot] = id;
		}
	}
}
