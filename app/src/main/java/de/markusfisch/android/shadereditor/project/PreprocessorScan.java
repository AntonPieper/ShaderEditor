package de.markusfisch.android.shadereditor.project;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

import de.markusfisch.android.shadereditor.tree.RawLine;

/**
 * The preprocessor structure of GLSL text, one physical line at a time.
 * Text inside comments is ignored: {@code code} holds the lines with
 * every comment replaced by spaces. Conditions are not evaluated and
 * macros are not expanded. {@code openComments} tells for every line
 * whether a block comment is still open at its end.
 *
 * Comments and directive lines are those of the tree's lexer
 * ({@link RawLine}), so the build reads a file as the editor does, and
 * as Mesa does for every file: a backslash at the end of a line joins
 * the next line to it, where a "#" starts no directive; a block comment
 * that spans lines does not end a directive; and no comment starts in
 * the rest of a #pragma (but #pragma se) or an #error. GLSL ES 1.00 has
 * no line continuation, but a file says which version it is only on its
 * #version line, after the first comment may already have been read.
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
	 * A directive on a 1-based line. {@code name} is the directive name
	 * as written, {@code argument} the rest of the line without comments,
	 * {@code end} the line it ends on, past every line that a comment or
	 * a continuation joins to it, and {@code depth} the number of
	 * conditional blocks around the line.
	 */
	public record Directive(
			Kind kind,
			String name,
			String argument,
			int line,
			int end,
			int depth) {
	}

	/**
	 * Scan the lines of one file; diagnostics name file, which may be
	 * null for text that is not a single file.
	 */
	public static PreprocessorScan scan(List<String> lines, ProjectPath file) {
		return scan(lines, file, true);
	}

	// Without fast, the lexer reads every line.
	static PreprocessorScan scan(List<String> lines, ProjectPath file,
			boolean fast) {
		Lexed lexed = new Lexed(lines, fast);
		List<Directive> directives = new ArrayList<>();
		List<Integer> depths = new ArrayList<>(lines.size());
		List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		Deque<Integer> open = new ArrayDeque<>();
		for (int i = 0; i < lines.size(); ++i) {
			int hash = lexed.hashes[i];
			Directive directive = hash < 0
					? null
					: parse(lexed.code.get(i).substring(hash + 1), i + 1,
							lexed.end(i + 1), open.size());
			depths.add(directive != null ? directive.depth : open.size());
			if (directive == null) {
				continue;
			}
			switch (directive.kind) {
				case IF, IFDEF, IFNDEF -> open.push(i + 1);
				case ELIF, ELSE, ENDIF -> {
					if (open.isEmpty()) {
						diagnostics.add(error("#" + directive.name +
								" without #if in this file", file, i + 1));
					} else if (directive.kind == Kind.ENDIF) {
						open.pop();
					}
				}
				default -> {
				}
			}
			directives.add(directive);
		}
		// First, since a comment left open can hide an #endif.
		if (lexed.unclosed > 0) {
			diagnostics.add(error("Block comment is not closed in this file",
					file, lexed.unclosed));
		}
		for (int line : open) {
			diagnostics.add(error("Conditional is not closed by #endif " +
					"in this file", file, line));
		}
		return new PreprocessorScan(List.copyOf(lexed.code),
				List.copyOf(directives), List.copyOf(depths),
				List.copyOf(lexed.openComments), List.copyOf(diagnostics));
	}

	/** Number of conditional blocks around a 1-based line. */
	public int depthAt(int line) {
		return depths.get(line - 1);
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
		private final int[] hashes;
		// The state each line ends in: 0 when the next one is on its own.
		private final int[] states;
		private int unclosed;

		private Lexed(List<String> lines, boolean fast) {
			int n = lines.size();
			code = new ArrayList<>(n);
			openComments = new ArrayList<>(n);
			hashes = new int[n];
			states = new int[n];
			RawLine raw = RAW.get();
			int state = 0;
			int opened = 0;
			for (int i = 0; i < n; ++i) {
				String line = lines.get(i).replace('\r', ' ');
				int from = state;
				hashes[i] = -1;
				if (fast && from == 0 && line.indexOf('/') < 0 &&
						line.indexOf('#') < 0 && line.indexOf('\\') < 0) {
					// No comment, directive or continuation starts here.
					code.add(line);
					openComments.add(false);
					continue;
				}
				state = states[i] = raw.read(line, from);
				boolean half = (from & RawLine.HALF) != 0;
				char[] chars = null;
				int cut = line.length();
				for (int t = 0; t < raw.size(); ++t) {
					int start = raw.start(t);
					if (raw.kind(t) != RawLine.COMMENT) {
						if (raw.place(t) == 1) {
							hashes[i] = start;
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
						opened = half && start == 0 ? i : i + 1;
					}
				}
				code.add(chars == null ? line.substring(0, cut)
						: new String(chars, 0, cut));
				openComments.add((state & RawLine.BLOCK_COMMENT) != 0);
			}
			unclosed = (state & RawLine.BLOCK_COMMENT) != 0 ? opened : 0;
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
			String message,
			ProjectPath file,
			int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line);
	}
}
