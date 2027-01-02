package de.markusfisch.android.shadereditor.project;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * The preprocessor structure of GLSL text, one physical line at a time.
 * Conditions are not evaluated and macros not expanded. code holds the
 * lines with every comment replaced by spaces; openComments tells for each
 * line whether a block comment is still open at its end.
 *
 * Comments and directive lines are those of the tree's lexer
 * ({@link RawLine}), so the build reads a file as the editor does: a
 * backslash at the end of a line joins the next one, where a "#" starts
 * no directive; a block comment across lines does not end a directive.
 * GLSL ES 1.00 has no line continuation, but a file says its version only
 * on its #version line, after the first comment may have been read. The
 * rest of a #pragma (but #pragma se) or an #error is no code: code has
 * spaces there, and keeps its backslashes.
 */
public record PreprocessorScan(
		List<String> code,
		List<Directive> directives,
		List<Integer> depths,
		List<Boolean> openComments,
		List<ProjectDiagnostic> diagnostics) {
	public enum Kind {
		INCLUDE,
		VERSION,
		EXTENSION,
		PRAGMA,
		IF,
		IFDEF,
		IFNDEF,
		ELIF,
		ELSE,
		ENDIF,
		OTHER
	}

	/**
	 * A directive on a line from 1. argument is the rest of the line
	 * without comments; end the line it ends on, past every line a comment
	 * or a continuation joins to it; depth the number of conditional
	 * blocks around it.
	 */
	public record Directive(
			Kind kind,
			String name,
			String argument,
			int line,
			int end,
			int depth) {
	}

	// file names the diagnostics; null for text that is not one file.
	public static PreprocessorScan scan(List<String> lines, ProjectPath file) {
		return scan(lines, file, true);
	}

	// Without fast, the lexer reads every line.
	static PreprocessorScan scan(List<String> lines, ProjectPath file,
			boolean fast) {
		Room room = new Room();
		Lexed lexed = new Lexed(lines, fast, room);
		List<Directive> directives = new ArrayList<>();
		List<Integer> depths = new ArrayList<>(lines.size());
		List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		Deque<Integer> open = new ArrayDeque<>();
		for (int i = 0; i < lines.size(); ++i) {
			String text = lexed.directives[i];
			Directive directive = text == null
					? null
					: parse(text, i + 1, lexed.end(i + 1), open.size());
			depths.add(directive != null ? directive.depth : open.size());
			if (directive == null) {
				continue;
			}
			switch (directive.kind) {
				case IF, IFDEF, IFNDEF -> open.push(i + 1);
				case ELIF, ELSE, ENDIF -> {
					if (open.isEmpty()) {
						diagnostics.add(error(Said.of(Said.Kind.IF_MISSING,
							directive.name), file, i + 1));
					} else if (directive.kind == Kind.ENDIF) {
						open.pop();
					}
				}
				default -> {
				}
			}
			room.take(256);
			directives.add(directive);
		}
		// First, since a comment left open can hide an #endif.
		if (lexed.unclosed > 0) {
			diagnostics.add(error(Said.of(Said.Kind.COMMENT_UNCLOSED),
					file, lexed.unclosed));
		}
		for (int line : open) {
			diagnostics.add(error(Said.of(Said.Kind.CONDITIONAL_UNCLOSED),
					file, line));
		}
		room.take(16 * lines.size());
		return new PreprocessorScan(List.copyOf(lexed.code),
				List.copyOf(directives), List.copyOf(depths),
				List.copyOf(lexed.openComments), List.copyOf(diagnostics));
	}

	// text as code reads it, at the same offsets: what is no code
	// blanked, its line ends kept.
	public static String code(String text) {
		String[] lines = text.split("\n", -1);
		List<String> code = scan(Arrays.asList(lines), null).code();
		StringBuilder blanked = new StringBuilder(text.length());
		for (int i = 0; i < lines.length; ++i) {
			blanked.append(i > 0 ? "\n" : "").append(code.get(i));
			// A comment at the end of a line is cut from it.
			for (int c = code.get(i).length(); c < lines[i].length(); ++c) {
				blanked.append(' ');
			}
		}
		return blanked.toString();
	}

	/** Number of conditional blocks around a 1-based line. */
	public int depthAt(int line) {
		return depths.get(line - 1);
	}

	// #ifndef NAME, #define NAME, and the #endif that closes the first
	// is the last directive: all of the file is inside one block.
	public boolean isGuarded() {
		int n = directives.size();
		if (n < 3 || directives.get(0).kind() != Kind.IFNDEF ||
				!directives.get(1).name().equals("define") ||
				directives.get(n - 1).kind() != Kind.ENDIF ||
				!directives.get(1).argument().split("\\s+")[0].equals(
						directives.get(0).argument())) {
			return false;
		}
		for (int i = 0; i < n; ++i) {
			if ((directives.get(i).depth() == 0) != (i == 0 ||
					i == n - 1)) {
				return false;
			}
		}
		return true;
	}

	// The 1-based line after head and the last #extension, or after the
	// #endif that closes the outermost conditional around it, so the
	// declaration is never left out; at the end of that directive, past a
	// comment or a backslash continuation from it, so it is not swallowed.
	public int behindExtensions(int head) {
		int after = head;
		for (int i = 0; i < directives.size(); ++i) {
			var directive = directives.get(i);
			if (directive.kind() != Kind.EXTENSION) {
				continue;
			}
			int line = directive.end();
			if (directive.depth() > 0) {
				for (int j = i + 1; j < directives.size(); ++j) {
					var closing = directives.get(j);
					if (closing.kind() == Kind.ENDIF &&
							closing.depth() == 0) {
						line = closing.end();
						break;
					}
				}
			}
			after = Math.max(after, line);
		}
		return after;
	}

	// The text after a "#" that starts a directive.
	private static Directive parse(String text, int line, int last,
			int open) {
		text = text.stripLeading();
		int end = 0;
		while (end < text.length() &&
				Character.isJavaIdentifierPart(text.charAt(end))) {
			++end;
		}
		if (end == 0) {
			return null;
		}
		String name = text.substring(0, end);
		Kind kind = switch (name) {
			case "include" -> Kind.INCLUDE;
			case "version" -> Kind.VERSION;
			case "extension" -> Kind.EXTENSION;
			case "pragma" -> Kind.PRAGMA;
			case "if" -> Kind.IF;
			case "ifdef" -> Kind.IFDEF;
			case "ifndef" -> Kind.IFNDEF;
			case "elif" -> Kind.ELIF;
			case "else" -> Kind.ELSE;
			case "endif" -> Kind.ENDIF;
			default -> Kind.OTHER;
		};
		boolean closes = kind == Kind.ELIF || kind == Kind.ELSE ||
				kind == Kind.ENDIF;
		return new Directive(kind, name, text.substring(end).strip(), line,
				last, closes && open > 0 ? open - 1 : open);
	}

	// Comments and directive starts of the lines, as the tree's lexer
	// reads them. A "\r" inside a line is whitespace, not a line end.
	private static final class Lexed {
		// A new lexer costs its table of words. The state a line starts
		// in is passed to it, so a text read before leaves nothing else.
		private static final ThreadLocal<RawLine> RAW = new ThreadLocal<>() {
			@Override
			protected RawLine initialValue() {
				return new RawLine();
			}
		};
		private final List<String> code;
		private final List<Boolean> openComments;
		// The text behind the "#" that starts a directive, or null.
		private final String[] directives;
		// The state each line ends in: 0 when the next one is on its own.
		private final int[] states;
		private int unclosed;

		private Lexed(List<String> lines, boolean fast, Room room) {
			int n = lines.size();
			room.take(24 * n);
			code = new ArrayList<>(n);
			openComments = new ArrayList<>(n);
			directives = new String[n];
			states = new int[n];
			RawLine raw = RAW.get();
			int state = 0;
			int opened = 0;
			// The last line with a token, which a "/" may end.
			int tokenLine = 0;
			// 1 behind "# pragma", 2 in a rest that is no code: behind
			// "# error", or behind a pragma's first word but "se".
			int pragma = 0;
			int tokens = 0;
			for (int i = 0; i < n; ++i) {
				String line = lines.get(i).replace('\r', ' ');
				room.take(4 * line.length() + 64);
				int from = state;
				if (fast && from == 0 && line.indexOf('/') < 0 &&
						line.indexOf('#') < 0 && line.indexOf('\\') < 0) {
					// No comment, directive or continuation starts here.
					code.add(line);
					openComments.add(false);
					continue;
				}
				state = states[i] = raw.read(line, from);
				tokens = Math.max(tokens, raw.size());
				boolean half = (from & RawLine.HALF) != 0;
				if ((from & RawLine.DIRECTIVE) == 0) {
					pragma = 0;
				}
				char[] chars = null;
				int cut = line.length();
				int hash = -1;
				int blank = pragma == 2 ? 0 : cut;
				for (int t = 0; t < raw.size(); ++t) {
					int start = raw.start(t);
					if (raw.kind(t) != RawLine.COMMENT) {
						int place = raw.place(t);
						if (place == 1) {
							hash = start;
						} else if (place == 2) {
							pragma = is(line, raw, t, "pragma") ? 1
									: is(line, raw, t, "error") ? 2 : 0;
							blank = pragma == 2 ? raw.end(t) : cut;
						} else if (place == 3 && pragma == 1) {
							pragma = is(line, raw, t, "se") ? 0 : 2;
							blank = pragma == 2 ? start : cut;
						}
						continue;
					}
					// At 0 a comment may go on from the line before, or
					// start at the "/" that ends it.
					char marker = start > 0 ? line.charAt(start + 1)
							: (from & RawLine.BLOCK_COMMENT) != 0 ? '*'
							: (from & RawLine.LINE_COMMENT) != 0 ? '/'
							: line.charAt(half ? 0 : 1);
					if (marker == '/') {
						cut = Math.min(cut, start);
						continue;
					} else if (chars == null) {
						chars = line.toCharArray();
					}
					Arrays.fill(chars, start, raw.end(t), ' ');
					if (start > 0 || (from & RawLine.BLOCK_COMMENT) == 0) {
						opened = half && start == 0 ? tokenLine : i + 1;
					}
				}
				tokenLine = raw.size() > 0 ? i + 1 : tokenLine;
				String text = chars == null ? line.substring(0, cut)
						: new String(chars, 0, cut);
				directives[i] = hash < 0 ? null : text.substring(hash + 1);
				if (blank < cut) {
					chars = text.toCharArray();
					for (int c = blank; c < cut; ++c) {
						chars[c] = chars[c] == '\\' ? '\\' : ' ';
					}
					text = new String(chars);
				}
				code.add(text);
				openComments.add((state & RawLine.BLOCK_COMMENT) != 0);
			}
			unclosed = (state & RawLine.BLOCK_COMMENT) != 0 ? opened : 0;
			if (tokens > 1 << 13) {
				// Its arrays grew to the tokens of the longest line, 14
				// bytes each, and would stay so: up to 112 KiB is kept.
				RAW.remove();
			}
		}

		private static boolean is(String line, RawLine raw, int t,
				String word) {
			return raw.end(t) - raw.start(t) == word.length() &&
					line.startsWith(word, raw.start(t));
		}

		// The 1-based last line of what starts on line: it goes on while
		// a line ends in a comment or a continuation.
		private int end(int line) {
			while (line < states.length && states[line - 1] != 0) {
				++line;
			}
			return line;
		}
	}

	private static ProjectDiagnostic error(
			Said message,
			ProjectPath file,
			int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line);
	}
}
