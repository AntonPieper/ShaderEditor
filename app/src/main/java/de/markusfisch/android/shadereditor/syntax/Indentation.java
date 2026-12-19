package de.markusfisch.android.shadereditor.syntax;

// A line starting with lineComment (null for none) continues it; a line ending
// in one of levelAfter adds a level; opening and closing open and close one
// wherever they are. blocks are pairs of characters, each an opener and its
// closer: a closer typed first in its line takes the indent of the line its
// opener stands in; none for a language that has no such blocks.
public record Indentation(String lineComment, String levelAfter,
		String opening, String closing, String blocks) {
	public static final Indentation C = new Indentation("//", "{+-*/%^=",
			"(", ")", "{}");
}
