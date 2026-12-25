package de.markusfisch.android.shadereditor.syntax;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What the syntax tree tells of one version of a GLSL text. What an arm
 * that is off declares or includes, the compiler does not see, and
 * neither does this. Immutable.
 */
public final class GlslKnowledge implements Knowledge {
	// The most characters of a detail and of a comment.
	private static final int MAX_DETAIL = 240;
	private static final int MAX_DOCUMENTATION = 1000;
	// Used for every declaration: compiled once.
	private static final Pattern NO_WORD = Pattern.compile("[^A-Za-z0-9_]+");
	private static final Pattern COMMENT_START = Pattern.compile(
			"^(//|/\\*)?[*/!]*");
	private static final Pattern COMMENT_END = Pattern.compile("(\\*/|\\\\)$");

	private final ShaderTree tree;
	private final String text;
	private final List<Symbol> symbols;
	private final List<Symbol> links;
	// Every declaration the tree tells, also of a local, a parameter or
	// a field, by where its name is written; and where the compiler sees
	// it from and up to, from and to alike for a field.
	private final int[] ats;
	private final Symbol[] declared;
	private final int[] seen;
	// The same by name, so a word not written where it is asked about
	// costs no walk over the whole text.
	private final Map<String, List<Integer>> declaredByName = new HashMap<>();
	private final Map<String, List<Symbol>> symbolsByName = new HashMap<>();
	private final List<Symbol> macros = new ArrayList<>();

	private GlslKnowledge(ShaderTree tree, String text, Reader reader) {
		this.tree = tree;
		this.text = text;
		List<Symbol> symbols = new ArrayList<>();
		List<Symbol> all = new ArrayList<>();
		for (Draft draft : reader.drafts) {
			Symbol symbol = draft.symbol();
			all.add(symbol);
			if (draft.outline) {
				symbols.add(symbol);
			}
			for (Symbol part : symbol.kind() == Kind.MACRO
					? Collections.<Symbol>emptyList() : symbol.parts()) {
				all.add(part);
			}
		}
		// A macro is told before the declarations of its piece.
		Collections.sort(symbols, (a, b) -> Integer.compare(a.from(), b.from()));
		this.symbols = Collections.unmodifiableList(symbols);
		for (Symbol symbol : symbols) {
			named(symbolsByName, symbol.name()).add(symbol);
			if (symbol.kind() == Kind.MACRO) {
				macros.add(symbol);
			}
		}
		this.links = Collections.unmodifiableList(reader.links);
		Collections.sort(all, (a, b) -> Integer.compare(a.start(), b.start()));
		ats = new int[all.size()];
		declared = all.toArray(new Symbol[0]);
		seen = new int[2 * ats.length];
		for (int i = 0; i < ats.length; ++i) {
			named(declaredByName, declared[i].name()).add(i);
			ats[i] = declared[i].start();
			int[] range = reader.seen.get(ats[i]);
			seen[2 * i] = range != null ? range[0] : 0;
			seen[2 * i + 1] = range != null ? range[1] : 0;
		}
		// Not needed any more, and the most heap is needed next.
		reader.drafts.clear();
		reader.seen.clear();
		// What names mean is read when first asked for: here, off the
		// main thread.
		for (Symbol symbol : symbols) {
			if (symbol.kind() != Kind.MACRO) {
				tree.meanings(symbol.start());
				break;
			}
		}
	}

	// Reads all of the tree: not on the main thread.
	public static GlslKnowledge of(ShaderTree tree, String text) {
		// A tree too large to read says nothing of the text.
		String read = tree.large() ? "" : text;
		Reader reader = new Reader(read, new int[0]);
		tree.declarations(reader);
		return new GlslKnowledge(tree, read, reader);
	}

	/** The words of a comment, cut where a line may break if too long. */
	public static String whole(String text) {
		if (text.length() <= MAX_DOCUMENTATION) {
			return text;
		}
		String most = text.substring(0, MAX_DOCUMENTATION + 1);
		BreakIterator breaks = BreakIterator.getLineInstance(Locale.ROOT);
		breaks.setText(most);
		int end = breaks.preceding(MAX_DOCUMENTATION);
		if (end < MAX_DOCUMENTATION / 2) {
			// One endless word: between two characters.
			breaks = BreakIterator.getCharacterInstance(Locale.ROOT);
			breaks.setText(most);
			end = breaks.preceding(MAX_DOCUMENTATION);
		}
		return most.substring(0, end).trim() + "…";
	}

	/**
	 * Where each doc comment that describes the file starts and ends, in
	 * the order of the text: those that stand free, so that no declaration
	 * has them. Read by the rule of a declaration's comment.
	 */
	public static List<int[]> descriptions(ShaderTree tree, String text) {
		return new CommentScan(text).free(tree.offLines());
	}

	// The symbols alone, of a text put together of parts that start at
	// parts: a comment of one part belongs to no declaration of the next.
	public static List<Symbol> outline(ShaderTree tree, CharSequence text,
			int[] parts) {
		Reader reader = new Reader(text.toString(), parts);
		tree.declarations(reader);
		List<Symbol> symbols = new ArrayList<>();
		for (Draft draft : reader.drafts) {
			if (draft.outline) {
				symbols.add(draft.symbol());
			}
		}
		Collections.sort(symbols, (a, b) -> Integer.compare(a.from(), b.from()));
		return symbols;
	}

	public static GlslKnowledge of(CharSequence text) {
		String s = text.toString();
		return of(ShaderTree.read(s), s);
	}

	@Override
	public List<Symbol> symbols() {
		return symbols;
	}

	/**
	 * A function answers with every form, those the tree says it may mean
	 * first. Where word is not written at offset as code (in a comment),
	 * the declaration of it the compiler sees there that was read last;
	 * where it sees none, the first outside of functions.
	 */
	@Override
	public List<Symbol> at(int offset, CharSequence word) {
		String name = word.toString();
		List<ShaderTree.Meaning> meanings = offset < 0 ||
				!name.equals(nameAt(text, offset)) ? Collections.emptyList()
				: tree.meanings(offset);
		List<Symbol> meant = new ArrayList<>();
		boolean compiled = false;
		for (ShaderTree.Meaning meaning : meanings) {
			compiled |= meaning.kind() != ShaderTree.Meaning.Kind.NOT_COMPILED;
			int i = meaning.kind() == ShaderTree.Meaning.Kind.DECLARED ||
					meaning.kind() == ShaderTree.Meaning.Kind.MACRO
					? Arrays.binarySearch(ats, meaning.start()) : -1;
			// A name in a macro's text means once per invocation.
			if (i >= 0 && !meant.contains(declared[i])) {
				meant.add(declared[i]);
			}
		}
		for (Symbol symbol : meant.isEmpty() ? macros
				: Collections.<Symbol>emptyList()) {
			if (symbol.from() <= offset &&
					offset < symbol.to()) {
				for (Symbol part : symbol.parts()) {
					if (part.name().equals(name)) {
						return Collections.singletonList(part);
					}
				}
			}
		}
		if (meant.isEmpty() && !compiled) {
			int best = -1;
			for (int i : offset < 0 ? Collections.<Integer>emptyList()
					: get(declaredByName, name)) {
				if (seen[2 * i] <= offset && offset < seen[2 * i + 1] &&
						(best < 0 || seen[2 * i] >= seen[2 * best])) {
					best = i;
				}
			}
			List<Symbol> outside = get(symbolsByName, name);
			if (best < 0 && !outside.isEmpty()) {
				meant.add(outside.get(0));
			}
			if (best >= 0) {
				meant.add(declared[best]);
			}
		}
		return meant.isEmpty() ? Collections.emptyList()
				: meant.get(0).kind() == Kind.FUNCTION ? forms(meant)
				: Collections.singletonList(meant.get(0));
	}

	@Override
	public List<Symbol> links() {
		return links;
	}

	// The forms of the function meant, those the tree says a call may
	// mean first, then the others in the order of the text.
	private List<Symbol> forms(List<Symbol> meant) {
		List<Symbol> forms = new ArrayList<>(meant);
		for (Symbol symbol : get(symbolsByName, meant.get(0).name())) {
			if (symbol.kind() == Kind.FUNCTION && !meant.contains(symbol)) {
				forms.add(symbol);
			}
		}
		return forms;
	}

	private static <T> List<T> named(Map<String, List<T>> map, String name) {
		List<T> list = map.get(name);
		if (list == null) {
			list = new ArrayList<>();
			map.put(name, list);
		}
		return list;
	}

	private static <T> List<T> get(Map<String, List<T>> map, String name) {
		List<T> list = map.get(name);
		return list != null ? list : Collections.<T>emptyList();
	}

	// GlslSyntax.field, of this text.
	List<Symbol> field(int offset, String word, GlslTyper typer) {
		boolean member = false;
		for (ShaderTree.Meaning meaning : offset < 0 ||
				!word.equals(nameAt(text, offset))
				? Collections.<ShaderTree.Meaning>emptyList()
				: tree.meanings(offset)) {
			member |= meaning.kind() == ShaderTree.Meaning.Kind.UNKNOWN_TYPE;
		}
		if (!member) {
			return null;
		}
		int before = Math.min(offset, text.length());
		while (before > 0 && isNameChar(text.charAt(before - 1))) {
			--before;
		}
		while (before > 0 && Character.isWhitespace(text.charAt(before - 1))) {
			--before;
		}
		// A comment may stand between the "." and the name.
		return before == 0 || text.charAt(before - 1) != '.'
				? Collections.emptyList()
				: typer.field(tree.valueBefore(before - 1), word);
	}

	// The name written around offset, or right before it.
	private static String nameAt(String text, int offset) {
		int start = Math.min(offset, text.length());
		while (start > 0 && isNameChar(text.charAt(start - 1))) {
			--start;
		}
		int end = start;
		while (end < text.length() && isNameChar(text.charAt(end))) {
			++end;
		}
		return text.substring(start, end);
	}

	private static boolean isNameChar(char c) {
		return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
				(c >= '0' && c <= '9') || c == '_';
	}

	// A symbol while what the tree tells after it may still add to it.
	private static final class Draft {
		String name;
		Kind kind;
		String detail;
		String documentation;
		int start;
		int from;
		int to;
		final List<Symbol> parts = new ArrayList<>();
		String type;
		// Whether it is a declaration outside of functions.
		boolean outline;

		Symbol symbol() {
			return new Symbol(name, kind, detail, documentation, null, start,
					start + name.length(), from, to, parts.isEmpty()
					? Collections.emptyList()
					: Collections.unmodifiableList(parts), type);
		}
	}

	// The tree tells declarations in the order of the text but for macros,
	// which a piece tells first.
	private static final class Reader implements ShaderTree.Declarations {
		final String text;
		// Where the lines a comment may go over are blank in text; null
		// with no "pragma".
		private final CommentScan scan;
		final int[] parts;
		final List<Draft> drafts = new ArrayList<>();
		final List<Symbol> links = new ArrayList<>();
		// Where the compiler sees each declaration from and up to, by
		// where its name is written.
		final java.util.Map<Integer, int[]> seen = new java.util.HashMap<>();
		// The declaration told last, until where it is written is told.
		private Draft told;
		private boolean field;
		private boolean parameter;
		// Whether a declaration was told since the last field.
		private boolean fresh;
		// The function whose parameters are told, the struct or the
		// block whose fields are, and the fields of that block.
		private Draft head;
		private int headEnd;
		private Draft struct;
		private String block;
		private List<Draft> blockFields = new ArrayList<>();
		// The statement told last, and where its first declarator starts.
		private int statement = -1;
		private int declarator;

		Reader(String text, int[] parts) {
			scan = text.contains("pragma") ? new CommentScan(text) : null;
			this.text = scan == null ? text : scan.masked();
			this.parts = parts;
		}

		@Override
		public void declare(String name, int at, int from, int to,
				boolean function, String type) {
			told = null;
			if (at < 0) {
				// A field of a block without an instance is a variable,
				// of a uniform block, the only one GLSL ES 3.00 has.
				for (Draft draft : type != null ? blockFields
						: Collections.<Draft>emptyList()) {
					if (draft.name.equals(name)) {
						draft.kind = Kind.UNIFORM;
						draft.outline = to == Integer.MAX_VALUE;
						drafts.add(draft);
					}
				}
				return;
			}
			seen.put(at, new int[]{from, to});
			fresh = true;
			told = new Draft();
			told.name = name;
			told.start = at;
			told.type = type;
			told.outline = to == Integer.MAX_VALUE;
			field = false;
			parameter = !function && head != null;
			if (function) {
				told.kind = Kind.FUNCTION;
				head = told;
			} else if (type == null) {
				told.kind = Kind.TYPE;
				struct = told;
				block = null;
			}
		}

		@Override
		public void parameters(int count) {
			// A parameter without a name is one all the same: each stands
			// between the commas of the head's parentheses, in its order.
			List<Symbol> parts = new ArrayList<>();
			int named = 0;
			for (int i = head == null || head.parts.size() == count ? headEnd
					: head.start, from = i, depth = 0; i < headEnd; ++i) {
				char c = text.charAt(i);
				int skip = c == '/' && i + 1 < headEnd ? comment(i, headEnd) : i;
				if (skip > i) {
					i = skip - 1;
				} else if (c == '(' && ++depth == 1) {
					from = i + 1;
				} else if ((c == ',' && depth == 1) || (c == ')' && --depth == 0)) {
					parts.add(named < head.parts.size() && head.parts.get(named).start() < i
							? head.parts.get(named++) : unnamed(from, i));
					from = i + 1;
					i = depth == 0 ? headEnd : i;
				}
			}
			if (parts.size() == count && head != null && named == head.parts.size()) {
				head.parts.clear();
				head.parts.addAll(parts);
			}
			for (int i = head == null ? count : head.parts.size(); i < count; ++i) {
				head.parts.add(unnamed(head.to, head.to));
			}
			head = null;
		}

		// A parameter without a name written from from to to, of the
		// type written there.
		private Symbol unnamed(int from, int to) {
			String detail = text(from, to);
			String bare = detail.replaceFirst("\\[.*", "");
			String type = bare.substring(bare.lastIndexOf(' ') + 1);
			return new Symbol("", Kind.PARAMETER, limit(detail), null, null,
					from, from, from, to, Collections.emptyList(), type.isEmpty() ? null
					: type + (bare.length() < detail.length() ? "[]" : ""));
		}

		@Override
		public void field(String owner, String name, int at, String type) {
			told = new Draft();
			told.name = name;
			told.start = at;
			told.type = type;
			told.kind = Kind.FIELD;
			field = true;
			parameter = false;
			if (struct == null || !struct.name.equals(owner)) {
				struct = null;
				if (fresh || !java.util.Objects.equals(owner, block)) {
					block = owner;
					blockFields = new ArrayList<>();
				}
			}
			fresh = false;
		}

		@Override
		public void written(int gap, int from, int start, int end, int to) {
			Draft draft = told;
			told = null;
			if (draft == null) {
				return;
			}
			draft.from = from;
			draft.to = to;
			if (draft.kind == Kind.TYPE && start == draft.start) {
				// Not a struct but an instance of one without a name,
				// whose fields were told before.
				draft.kind = null;
				for (Draft field : blockFields) {
					draft.parts.add(field.symbol());
				}
			}
			if (draft.kind == Kind.FUNCTION) {
				headEnd = end;
				String head = text(from, end);
				draft.detail = limit(head.endsWith(";")
						? head.substring(0, head.length() - 1).trim() : head);
			} else if (draft.kind == Kind.TYPE) {
				draft.detail = limit(text(from, draft.start + draft.name.length()));
			} else if (parameter) {
				draft.kind = Kind.PARAMETER;
				draft.detail = limit(text(start, end));
				draft.from = start;
				draft.to = end;
				head.parts.add(draft.symbol());
				return;
			} else if (start == from && draft.type != null) {
				// The instance of a block: what stands before its first
				// brace names the block and qualifies it.
				String block = text(from, to).split("\\{", 2)[0].trim();
				draft.detail = limit(block + " " + draft.name);
				draft.kind = kind(block);
				for (Draft field : blockFields) {
					draft.parts.add(field.symbol());
				}
			} else if (!draft.outline && !field && draft.type != null) {
				// A local: its type and its name.
				draft.detail = draft.type + " " + draft.name;
				draft.kind = kind(text(from, start));
			} else {
				if (from != statement) {
					statement = from;
					declarator = start;
				} else {
					draft.from = draft.start;
				}
				draft.detail = limit(text(from, declarator) + " " +
						text(start, end));
				draft.kind = field ? Kind.FIELD : kind(text(from, declarator));
				draft.to = end;
			}
			if (field) {
				if (struct != null) {
					struct.parts.add(draft.symbol());
				} else {
					blockFields.add(draft);
				}
				return;
			}
			if (draft.outline) {
				draft.documentation = documentation(gap, from, to);
			}
			drafts.add(draft);
		}

		@Override
		public void defined(String name, int at, int gap, int from, int to,
				int[] parameters) {
			Draft macro = new Draft();
			macro.name = name;
			macro.kind = Kind.MACRO;
			macro.start = at;
			macro.from = from;
			macro.to = to;
			macro.detail = limit(text(from, to));
			macro.outline = true;
			for (int start : parameters) {
				String parameter = start < 0 ? "" : nameAt(text, start);
				int end = start + parameter.length();
				if (!parameter.isEmpty()) {
					macro.parts.add(new Symbol(parameter, Kind.PARAMETER, parameter,
							null, null, start, end, start, end,
							Collections.emptyList(), null));
				}
			}
			macro.documentation = documentation(gap, from, to);
			drafts.add(macro);
		}

		@Override
		public void included(int start, int end) {
			char close = text.charAt(start) == '<' ? '>' : '"';
			int to = end > start + 1 && text.charAt(end - 1) == close ? end - 1 : end;
			if (to > start + 1) {
				links.add(new Symbol(text.substring(start + 1, to), Kind.INCLUDE,
						"#include", null, null, start + 1, to, start, end,
						Collections.emptyList(), null));
			}
		}

		// What the qualifiers in head make of a variable.
		private static Kind kind(String head) {
			List<String> words = Arrays.asList(NO_WORD.split(head));
			return words.contains("uniform") ? Kind.UNIFORM
					: words.contains("const") ? Kind.CONSTANT : Kind.VARIABLE;
		}

		// The code from from to to as one line: white space, comments
		// and line continuations are one space each.
		private String text(int from, int to) {
			StringBuilder sb = new StringBuilder();
			for (int i = Math.max(0, from), end = Math.min(to, text.length()); i < end; ++i) {
				char c = text.charAt(i);
				int skip = c == '/' && i + 1 < end ? comment(i, end) : i;
				if (skip > i || c <= ' ' || (c == '\\' && i + 1 < end &&
						(text.charAt(i + 1) == '\n' || text.charAt(i + 1) == '\r'))) {
					i = Math.max(i, skip - 1);
					if (sb.length() > 0 && sb.charAt(sb.length() - 1) != ' ') {
						sb.append(' ');
					}
				} else {
					sb.append(c);
				}
			}
			return sb.toString().trim();
		}

		// Where the comment that starts at i ends, before end; i if none
		// starts there.
		private int comment(int i, int end) {
			char next = text.charAt(i + 1);
			if (next == '/') {
				int line = i;
				while (line < end && text.charAt(line) != '\n' && text.charAt(line) != '\r') {
					++line;
				}
				return line;
			} else if (next == '*') {
				int close = text.indexOf("*/", i + 2);
				return close < 0 || close + 2 > end ? end : close + 2;
			}
			return i;
		}

		// The comments on the lines right above the declaration, up to an
		// empty line, over "#pragma se control" and "input" lines; else one
		// behind it on the line it ends in.
		private String documentation(int gap, int from, int to) {
			// Where the line before the declaration ends; further up where
			// lines are skipped.
			int last = gap;
			gap = scan == null ? gap : scan.before(gap);
			// Where its first line starts, and the first line of the gap
			// that has nothing of the code before.
			// Read no further than the gap: many declarations may share a
			// line.
			int line = from;
			while (line > gap && text.charAt(line - 1) != '\n') {
				--line;
			}
			int top = gap;
			while (gap > 0 && top <= line && text.charAt(top++) != '\n') {
				// Up to behind the line break.
			}
			int part = Arrays.binarySearch(parts, line);
			part = part >= 0 ? part : -part - 2;
			top = Math.max(top, part >= 0 ? parts[part] : 0);
			StringBuilder sb = new StringBuilder();
			// Whether the comments above stand over a skipped line: they may
			// be of the file, so one behind the declaration wins.
			boolean over = false;
			if (top <= line && text.substring(line, from).trim().isEmpty()) {
				List<int[]> comments = new ArrayList<>();
				for (int i = gap; i < line; ++i) {
					int end = text.charAt(i) == '/' && i + 1 < line ? comment(i, line) : i;
					if (end > i) {
						comments.add(new int[]{i, end});
						i = end - 1;
					}
				}
				int first = comments.size();
				for (int below = line; first > 0 && comments.get(first - 1)[0] >= top &&
						text.substring(comments.get(first - 1)[1], below)
								.split("\n", -1).length < 3; --first) {
					below = comments.get(first - 1)[0];
				}
				comments = comments.subList(first, comments.size());
				over = gap < last && !comments.isEmpty() &&
						comments.get(comments.size() - 1)[1] <= last;
				for (int[] c : comments) {
					if (DocComment.is(text, c[0], c[1])) {
						sb.append(DocComment.words(text.substring(
								comments.get(0)[0],
								comments.get(comments.size() - 1)[1])));
						comments = Collections.emptyList();
						break;
					}
				}
				for (int[] c : comments) {
					append(sb, c[0], c[1]);
				}
			}
			if (sb.length() == 0 || over) {
				StringBuilder behind = behind(to);
				sb = behind.length() > 0 ? behind : sb;
			}
			return sb.length() > 0 ? whole(sb.toString()) : null;
		}

		// The words of the comment behind a declaration that ends at to.
		private StringBuilder behind(int to) {
			StringBuilder sb = new StringBuilder();
			int i = to;
			while (i < text.length() &&
					(text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
				++i;
			}
			int end = text.startsWith("/", i) && i + 1 < text.length()
					? comment(i, text.length()) : i;
			int eol = i;
			while (eol < end && text.charAt(eol) != '\n') {
				++eol;
			}
			if (DocComment.is(text, i, eol)) {
				sb.append(DocComment.words(text.substring(i, eol)));
			} else {
				append(sb, i, eol);
			}
			return sb;
		}

		// Appends the text of the comment from from to to without its
		// marks, a line at a time; lines are joined by a space.
		private void append(StringBuilder out, int from, int to) {
			for (String line : text.substring(from, to).split("\n")) {
				// Without "//", "/*", "/**", "///", "//!", the "*" that
				// leads a line, and the "*/" or "\\" that ends it.
				line = COMMENT_START.matcher(line.trim()).replaceFirst("");
				line = COMMENT_END.matcher(line).replaceFirst("").trim();
				if (!line.isEmpty() && out.length() <= MAX_DOCUMENTATION) {
					// One more says that it is too long.
					out.append(out.length() > 0 ? " " : "").append(line, 0,
							Math.min(line.length(), MAX_DOCUMENTATION + 1));
				}
			}
		}

		private static String limit(String text) {
			return text.length() <= MAX_DETAIL ? text
					: text.substring(0, MAX_DETAIL - 1) + "…";
		}
	}
}
