package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The comments of a GLSL text and where they stand, for the rule of which
 * of them a declaration has ({@link GlslKnowledge}) and which stand free.
 * A "#pragma se control" or "input" line does not part a comment from the
 * declaration below it.
 */
final class CommentScan {
	private static final Pattern DIRECTIVE = Pattern.compile(
			"#[ \\t]*(\\w*)([ \\t]+se[ \\t]+(?:control|input)\\b)?");
	// What a comment directly above belongs to is every code but a
	// directive that declares no name, and a precision.
	private static final Pattern DEFINE = Pattern.compile(
			"#[ \\t]*define\\b");
	private static final Pattern PRECISION = Pattern.compile("precision\\b");

	static final class Comment {
		final int start;
		final int end;
		private final int line;
		// In how many braces and parentheses it starts.
		private final int depth;
		// Whether no code stands before it on its line.
		private final boolean alone;

		private Comment(int start, int end, int line, int depth,
				boolean alone) {
			this.start = start;
			this.end = end;
			this.line = line;
			this.depth = depth;
			this.alone = alone;
		}
	}

	// A line that is skipped: up to behind its line break, and where the
	// code before it ends.
	private record Skipped(int end, int before) {
	}

	private final String text;
	final List<Comment> comments = new ArrayList<>();
	private final TreeMap<Integer, Skipped> skipped = new TreeMap<>();

	CommentScan(String text) {
		this.text = text;
		int length = text.length();
		Deque<Integer> arms = new ArrayDeque<>();
		int depth = 0;
		int line = 0;
		int code = 0;
		boolean onLine = false;
		boolean directive = false;
		boolean skip = false;
		for (int i = 0; i < length; ) {
			char c = text.charAt(i);
			char next = i + 1 < length ? text.charAt(i + 1) : 0;
			if (c == '\n') {
				if (directive && !continued(i)) {
					directive = skip = false;
				}
				onLine = false;
				++line;
				++i;
			} else if (c == '/' && (next == '/' || next == '*')) {
				int end = next == '/' ? lineEnd(i) : blockEnd(i);
				comments.add(new Comment(i, end, line, depth, !onLine));
				for (; i < end; ++i) {
					if (text.charAt(i) == '\n') {
						onLine = false;
						++line;
					}
				}
			} else if (c <= ' ' || c == '\\' && (next == '\n' || next == '\r') ||
					c == '\uFEFF') {
				++i;
			} else {
				if (c == '#' && !onLine && !directive) {
					directive = true;
					Matcher m = DIRECTIVE.matcher(text).region(i, length);
					String name = m.lookingAt() ? m.group(1) : "";
					if (name.startsWith("if")) {
						arms.push(depth);
					} else if ((name.equals("else") || name.equals("elif")) &&
							!arms.isEmpty()) {
						depth = arms.peek();
					} else if (name.equals("endif") && !arms.isEmpty()) {
						arms.pop();
					} else if (name.equals("pragma") && m.group(2) != null) {
						skip = true;
						int end = text.indexOf('\n', i);
						skipped.put(text.lastIndexOf('\n', i) + 1, new Skipped(
								end < 0 ? length : end + 1, code));
					}
				} else if (c == '"' && directive) {
					// A path may hold what looks like a comment.
					int close = i + 1;
					while (close < length && text.charAt(close) != '"' &&
							text.charAt(close) != '\n') {
						++close;
					}
					i = close < length && text.charAt(close) == '"' ? close : i;
				} else if (!directive) {
					if ("{([".indexOf(c) > -1) {
						++depth;
					} else if ("})]".indexOf(c) > -1 && depth > 0) {
						--depth;
					}
				}
				onLine = true;
				++i;
				code = skip ? code : i;
			}
		}
	}

	/** The text with the skipped lines blank, its places unmoved. */
	String masked() {
		if (skipped.isEmpty()) {
			return text;
		}
		char[] chars = text.toCharArray();
		for (Map.Entry<Integer, Skipped> line : skipped.entrySet()) {
			Arrays.fill(chars, line.getKey(), line.getValue().end(), ' ');
		}
		return new String(chars);
	}

	/**
	 * Where the code before gap ends: gap itself but behind a skipped
	 * line, the end of the code before those.
	 */
	int before(int gap) {
		Map.Entry<Integer, Skipped> line = skipped.lowerEntry(gap);
		return line != null && gap <= line.getValue().end()
				? line.getValue().before() : gap;
	}

	/**
	 * Where each doc comment that stands free starts and ends: at file
	 * level, with no code before it on its line and no declaration it
	 * belongs to. Lines of three slashes one below the other are one.
	 * None of a line of off.
	 */
	List<int[]> free(BitSet off) {
		List<int[]> found = new ArrayList<>();
		Boolean[] answers = new Boolean[comments.size() + 1];
		for (int k = 0; k < comments.size(); ++k) {
			Comment c = comments.get(k);
			if (!c.alone || c.depth > 0 || off.get(c.line) || !isDoc(c) ||
					!isLine(c) && !isClosed(c)) {
				continue;
			}
			int end = c.end;
			while (isLine(c) && k + 1 < comments.size() &&
					goesOn(end, comments.get(k + 1))) {
				end = comments.get(++k).end;
			}
			if (standsFree(end, k + 1, answers) && !DocComment.words(
					text.substring(c.start, end)).isEmpty()) {
				found.add(new int[]{c.start, end});
			}
		}
		return found;
	}

	private boolean isDoc(Comment c) {
		return DocComment.is(text, c.start, c.end);
	}

	// Whether a block has its end: one that is being typed has the code
	// below in it.
	private boolean isClosed(Comment c) {
		return c.end - c.start > 3 && text.startsWith("*/", c.end - 2);
	}

	private boolean isLine(Comment c) {
		return text.charAt(c.start + 1) == '/';
	}

	// Whether next is a line of slashes right below the one that ends.
	private boolean goesOn(int end, Comment next) {
		String between = text.substring(end, next.start);
		return next.alone && isLine(next) && isDoc(next) &&
				between.trim().isEmpty() &&
				between.indexOf('\n') == between.lastIndexOf('\n');
	}

	// Whether no declaration stands below a comment that ends at i, comment
	// next the one behind it: what GlslKnowledge reads upward. What follows
	// a comment on the way is the same from wherever one came, so answers
	// keeps it: no comment is walked over twice.
	private boolean standsFree(int i, int next, Boolean[] answers) {
		int first = next;
		int breaks = 0;
		boolean free = true;
		while (i < text.length()) {
			char c = text.charAt(i);
			Skipped line;
			if (c == '\n') {
				if (++breaks == 2) {
					break;
				}
				++i;
			} else if (c <= ' ') {
				++i;
			} else if (next < comments.size() &&
					comments.get(next).start == i) {
				if (answers[next] != null) {
					free = answers[next];
					break;
				}
				i = comments.get(next++).end;
				breaks = 0;
			} else if (c == '#' && (line = skippedAt(i)) != null) {
				i = line.end();
				breaks = 1;
				while (next < comments.size() && comments.get(next).start < i) {
					++next;
				}
			} else {
				free = c == '#'
						? !DEFINE.matcher(text).region(i, text.length())
								.lookingAt()
						: PRECISION.matcher(text).region(i, text.length())
								.lookingAt();
				break;
			}
		}
		Arrays.fill(answers, first, next, free);
		return free;
	}

	private Skipped skippedAt(int i) {
		Map.Entry<Integer, Skipped> line = skipped.floorEntry(i);
		return line != null && i < line.getValue().end()
				? line.getValue() : null;
	}

	// Whether a backslash continues the line that ends at i.
	private boolean continued(int i) {
		int last = i - 1;
		if (last >= 0 && text.charAt(last) == '\r') {
			--last;
		}
		return last >= 0 && text.charAt(last) == '\\';
	}

	// Where the comment of two slashes at i ends.
	private int lineEnd(int i) {
		int end = text.indexOf('\n', i);
		while (end > -1 && continued(end)) {
			end = text.indexOf('\n', end + 1);
		}
		end = end < 0 ? text.length() : end;
		return text.charAt(end - 1) == '\r' ? end - 1 : end;
	}

	private int blockEnd(int i) {
		int close = text.indexOf("*/", i + 2);
		return close < 0 ? text.length() : close + 2;
	}
}
