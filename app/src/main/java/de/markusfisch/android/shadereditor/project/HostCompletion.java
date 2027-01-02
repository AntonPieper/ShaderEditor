package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslCompletion;
import de.markusfisch.android.shadereditor.syntax.ShaderStage;

/**
 * What the editor offers in the lines that name files to the host: the
 * files of a folder in the path of {@code #pragma se input "},
 * {@code #pragma se sound "},
 * {@code #include "}, {@code initial="}, {@code size="} and {@code where="}, then the
 * options the line can take and their values. Only the caret's line is read, and the
 * folder's names as a listing has them; no file is read. The keys and
 * values are those {@link HostDirective} reads.
 */
public final class HostCompletion {
	public enum Kind {
		// TURNS is the file behind turns=, LOOP one that takes turns.
		INPUT, INCLUDE, INITIAL, SOUND, LOOP, TURNS, SIZE, WHERE, WINDOW;

		// Whether what it names is a picture, or draws one.
		public boolean isPicture() {
			return this == INPUT || this == INITIAL;
		}
	}

	public record Entry(String name, boolean folder) {
	}

	// As far as they are listed.
	public interface Listing {
		// The root when null; null while not listed yet.
		List<Entry> list(ProjectPath folder);

		// The out variables of the pass in file, as far as they are read;
		// none while not.
		default List<String> outputs(ProjectPath file) {
			return List.of();
		}


		// Why the root is no project folder, or null.
		default String noProject() {
			return null;
		}
	}

	// Choosing it replaces start to end with text and puts the caret at
	// caret; offsets in the line.
	public record Choice(String word, int start, int end, String text,
			int caret) {
	}

	// typed: how many characters of each word are typed already.
	public record Offer(List<Choice> choices, int typed) {
		public Offer {
			choices = List.copyOf(choices);
		}

		public List<String> words() {
			List<String> words = new ArrayList<>(choices.size());
			for (Choice choice : choices) {
				words.add(choice.word());
			}
			return words;
		}

		// What the strip shows: the words, or the usual keys where there are
		// none, so that a line never leaves it empty.
		public List<String> stripWords() {
			return choices.isEmpty() ? GlslCompletion.KEYS : words();
		}

		public Choice choice(String word) {
			for (Choice choice : choices) {
				if (choice.word().equals(word)) {
					return choice;
				}
			}
			return null;
		}
	}

	// Without the quotes or angles; end is the closing one, or the end of
	// the line when there is none.
	public record Path(Kind kind, int start, int end, boolean closed) {
		public String text(String line) {
			return line.substring(start, end);
		}

		// Written <...>.
		boolean library(String line) {
			return line.charAt(start - 1) == '<';
		}
	}

	// The common ones first.
	static final List<String> INPUT_OPTIONS = List.of(
			"frame", "output", "filter", "wrap", "min", "mag", "mipmap",
			"as");
	static final List<String> PASS_OPTIONS = List.of(
			"scale", "size", "present", "fps", "steps", "levels", "order",
			HostDirective.WHERE_KEY, "world", HostDirective.WINDOW_KEY,
			"orientation");
	static final List<String> CONTROL_OPTIONS = List.of(
			"min", "max", "choices");
	private static final List<String> COMMANDS = List.of("input", "pass",
			"output", "loop", "control", "draw", "sound");
	// What a pass reads of itself, in most of them.
	private static final String BEFORE = HostDirective.SELF +
			" frame=previous";
	private static final List<String> TURNS = List.of("2", "4", "8", "16");
	private static final String INITIAL = "initial=\"";
	private static final String SIZE = "size=\"";
	private static final String WHERE = HostDirective.WHERE_KEY + "=\"";
	private static final String COUNT = HostDirective.TURNS_KEY + "=\"";
	private static final String WINDOW = HostDirective.WINDOW_KEY + "=\"";
	private static final String UP = "../";

	private static final Pattern PICTURE = Pattern.compile(
			"\\s*#\\s*pragma\\s+se\\s+(control|input)\\b.*");

	private HostCompletion() {
	}

	/**
	 * Whether line n is a control over an input or the input under one: a
	 * photo can take its picture's place, so neither takes what a photo has
	 * not.
	 */
	public static boolean isPicture(Text text, int n) {
		String command = command(text.line(n));
		int step = "control".equals(command) ? 1 : -1;
		if (command == null) {
			return false;
		}
		do {
			n += step;
		} while (n >= 0 && n < text.lineCount() &&
				text.line(n).matches("\\s*(//.*)?"));
		return n >= 0 && n < text.lineCount() &&
				(step > 0 ? "input" : "control").equals(command(text.line(n)));
	}

	private static String command(String line) {
		Matcher m = PICTURE.matcher(line);
		return m.matches() ? m.group(1) : null;
	}

	/**
	 * Null when the caret is not in a part of a host line this completes;
	 * an offer may then have no choices, as while the folder is not listed
	 * yet. drawn: the formats this device draws into; stage: what the
	 * file is written for, which has only its own commands; picture: see
	 * {@link #isPicture}.
	 */
	public static Offer offer(String line, int column, ProjectPath file,
			Listing listing, Set<HostDirective.Format> drawn,
			ShaderStage stage, boolean picture) {
		if (!owns(line, column, true)) {
			return null;
		}
		Tokens tokens = Tokens.of(line, column);
		Path path = tokens.path;
		if (path != null && path.start <= column && column <= path.end) {
			return files(line, column, path, file, listing);
		}
		Token at = tokens.at;
		if (!tokens.se || at.index == 0) {
			return words(tokens.startsSe() ? List.of("se") : List.of(), at,
					line, column, "", " ");
		}
		if (tokens.command == null) {
			List<String> commands = new ArrayList<>(COMMANDS);
			// Its own line, its outputs and a sound are a pass's, what is drawn
			// its vertex shader's; an include has inputs and controls.
			if (stage != ShaderStage.FRAGMENT) {
				commands.remove("pass");
				commands.remove("output");
				commands.remove("loop");
				commands.remove("sound");
			}
			if (stage != ShaderStage.VERTEX) {
				commands.remove("draw");
			}
			return words(commands, at, line, column, "", " ");
		}
		int equals = line.indexOf('=', at.start);
		if (equals >= 0 && equals < at.end && column > equals) {
			return values(line, column, at, equals, tokens, drawn, file,
					listing);
		}
		return options(line, column, at, tokens, picture);
	}

	/**
	 * Whether the strip at column belongs to this class, the one rule
	 * between the lines that name files and the language: in the path, among
	 * the options and their values after it, and at the command of a
	 * {@code #pragma se} line, the strip offers what {@link #offer} gives, or
	 * the file the path names, and no call is shown behind its keys.
	 * Anywhere else, after an {@code #include}'s path or in a comment too,
	 * the language completes. directive: the lexer read the line as a
	 * directive, which a line inside a block comment is not.
	 */
	public static boolean owns(String line, int column, boolean directive) {
		Tokens tokens = directive ? Tokens.of(line, column) : null;
		if (tokens == null) {
			return false;
		}
		Path path = tokens.path;
		if (path != null && path.start <= column && column <= path.end) {
			return true;
		} else if (tokens.include) {
			return false;
		}
		// Any other #pragma is left alone, and no word of the language
		// belongs in it.
		Token at = tokens.at;
		if (!tokens.se || at.index == 0) {
			return true;
		}
		return tokens.command == null ? at.index == 1 : at.index >= 2;
	}

	// Its quotes included; null when in none.
	public static Path pathAt(String line, int column) {
		Tokens tokens = Tokens.of(line, column);
		Path path = tokens != null ? tokens.path : null;
		return path != null && path.start <= column && column <= path.end
				? path
				: null;
	}

	// closed: whether the path has its closing quote or angle; else it is
	// still being typed.
	// text: an input that reads the file as text.
	public record Named(ProjectPath path, Kind kind, boolean closed,
			boolean text) {
		public Named(ProjectPath path, Kind kind, boolean closed) {
			this(path, kind, closed, false);
		}
	}

	// The lib/ a <...> of file looks in, by the build's own search of the
	// listings; null in no project, or while a folder is not listed.
	private static ProjectPath libraries(ProjectPath file, Listing listing) {
		boolean[] unlisted = {false};
		ProjectPath marker = ProjectManifest.marker(file, listing.noProject(),
				path -> {
					List<Entry> entries = listing.list(folderOf(path));
					unlisted[0] |= entries == null;
					return !unlisted[0] && lists(entries, path.getFileName());
				});
		return marker != null && !unlisted[0]
				? ProjectManifest.library(marker, ProjectPath.of("")) : null;
	}

	private static boolean lists(List<Entry> entries, String name) {
		for (int i = 0; entries != null && i < entries.size(); ++i) {
			Entry entry = entries.get(i);
			if (!entry.folder() && entry.name().equals(name)) {
				return true;
			}
		}
		return false;
	}

	// null for the root.
	private static ProjectPath folderOf(ProjectPath path) {
		String folder = path.getFolder();
		return folder.isEmpty() ? null : ProjectPath.of(folder);
	}

	// The file a path of file means, listed or not; null when none.
	private static ProjectPath target(String line, Path path,
			ProjectPath file, Listing listing) {
		if (!path.library(line)) {
			ProjectParseResult<ProjectPath> named =
					ProjectPath.resolve(file, path.text(line));
			return named.isSuccess() ? named.value() : null;
		}
		ProjectParseResult<ProjectPath> below =
				ProjectPath.parse(path.text(line));
		ProjectPath lib = below.isSuccess()
				? libraries(file, listing) : null;
		return lib != null
				? ProjectPath.of(lib + "" + below.value()) : null;
	}

	// The paths of an #include or host line, a comment behind them or not:
	// a loop names several.
	private static List<Path> pathsOf(String line) {
		List<Path> paths = new ArrayList<>();
		int quote = line.indexOf('"');
		int angle = line.indexOf('<');
		int open = angle >= 0 && (quote < 0 || angle < quote) ? angle : quote;
		while (open >= 0) {
			Path path = pathAt(line, open + 1);
			if (path == null) {
				break;
			}
			paths.add(path);
			open = line.indexOf('"', path.end + 1);
		}
		return paths;
	}

	// When its folder lists it as a file; null when it names none, or while
	// the folder is not listed.
	public static Named named(String line, int column, ProjectPath file,
			Listing listing) {
		Path path = pathAt(line, column);
		ProjectPath named = path != null
				? target(line, path, file, listing) : null;
		if (named == null || !lists(listing.list(folderOf(named)),
				named.getFileName())) {
			return null;
		}
		return new Named(named, path.kind(), path.closed(),
				readsText(line, column, path.kind(), named));
	}

	// Whether the line, its path at column, reads that file as text.
	private static boolean readsText(String line, int column, Kind kind,
			ProjectPath named) {
		if (kind != Kind.INPUT) {
			return false;
		}
		Tokens tokens = Tokens.of(line, column);
		return tokens.says("as", "text") ||
				ShaderLanguage.textByDefault(named.toString()) &&
				!tokens.says("as", "glsl");
	}

	// As named does for a caret in the path.
	public static Named namedOn(String line, ProjectPath file,
			Listing listing) {
		List<Path> paths = pathsOf(line);
		return !paths.isEmpty()
				? named(line, paths.get(0).start, file, listing) : null;
	}

	// near: a file of its folder to use instead, or null; use: the edit that
	// uses it. text: the line reads it as text.
	public record Missing(ProjectPath path, Kind kind, String near,
			Choice use, boolean text) {
		// A text file.
		public boolean creatable() {
			String name = path.getFileName();
			return FileKind.hint(name, null) != FileKind.PICTURE &&
					!ShaderLanguage.isSoundName(name);
		}
	}

	/**
	 * The file line names that message says is not there, with the nearest
	 * name in its folder; null when message says no such thing. While the
	 * folder is not listed, there is no near name.
	 */
	public static Missing missing(String line, ProjectPath file,
			String message, Listing listing) {
		if (!message.startsWith(CapturedFiles.NOT_FOUND)) {
			return null;
		}
		String named = message.substring(CapturedFiles.NOT_FOUND.length())
				.split(" \\((?:included from |the \\w+ is read |<\\.\\.\\.> )", 2)[0];
		ProjectParseResult<ProjectPath> path = ProjectPath.parse(named);
		Path at = null;
		for (Path each : pathsOf(line)) {
			at = at == null && path.isSuccess() && path.value().equals(
					target(line, each, file, listing)) ? each : at;
		}
		if (at == null) {
			return null;
		}
		List<Entry> entries = listing.list(folderOf(path.value()));
		String near = entries != null
				? nearest(path.value().getFileName(), at.kind, entries)
				: null;
		return new Missing(path.value(), at.kind, near, near != null
				? retarget(line, at, near)
				: null, readsText(line, at.start, at.kind, path.value()));
	}

	// The edit that makes a line of file, its path before from became to,
	// name the file it named, where both are now; null when it does already,
	// or names none in the project. from may be a folder: the files under it
	// went with it.
	public static Choice retarget(String line, ProjectPath file,
			ProjectPath from, ProjectPath to) {
		return retarget(line, file, from, to, null);
	}

	// named: the file a <...> line meant before; null leaves such a line.
	public static Choice retarget(String line, ProjectPath file,
			ProjectPath from, ProjectPath to, ProjectPath named) {
		return retarget(line, file, from, to, named, false);
	}

	// anew: the line's paths are not as the user wrote them, so one that
	// names its file by a longer way than needed is written again.
	public static Choice retarget(String line, ProjectPath file,
			ProjectPath from, ProjectPath to, ProjectPath named,
			boolean anew) {
		Choice all = null;
		for (Path at : pathsOf(line)) {
			Choice next = retarget(line, at, file, from, to, named, anew);
			if (all != null && next != null) {
				next = replace(all.start, next.end, all.text +
						line.substring(all.end, next.start) + next.text);
			}
			all = next != null ? next : all;
		}
		return all;
	}

	private static Choice retarget(String line, Path at, ProjectPath file,
			ProjectPath from, ProjectPath to, ProjectPath named,
			boolean anew) {
		boolean library = at.library(line);
		ProjectParseResult<ProjectPath> below = library
				? ProjectPath.parse(at.text(line))
				: ProjectPath.resolve(file, at.text(line));
		if (!below.isSuccess() || library && named == null) {
			return null;
		}
		Journal.Move move = new Journal.Move(from, to);
		ProjectPath in = move.moved(file);
		if (library) {
			return retargetLibrary(line, at, below.value(), named, move, in);
		}
		named = below.value();
		ProjectPath now = move.moved(named);
		if (now.equals(ProjectPath.resolve(in, at.text(line)).value()) &&
				(!anew || at.text(line).equals(in.relative(now)))) {
			return null;
		} else if (named.equals(from) &&
				from.getFolder().equals(to.getFolder())) {
			return retarget(line, at, to.getFileName());
		}
		return replace(at.start, at.end, in.relative(now));
	}

	// A <...> line keeps meaning what lib/ of its project has by that name;
	// where what it meant went elsewhere, a quoted path says where.
	private static Choice retargetLibrary(String line, Path at,
			ProjectPath below, ProjectPath named, Journal.Move move,
			ProjectPath in) {
		ProjectPath now = move.moved(named);
		String suffix = "lib/" + below;
		if (now.equals(named) || !named.toString().endsWith(suffix)) {
			return null;
		}
		// The folder of the project, moved along or not.
		String folder = named.toString().substring(0,
				named.toString().length() - suffix.length());
		String lib = (folder.isEmpty() ? "" : move.moved(ProjectPath.of(
				folder.substring(0, folder.length() - 1))) + "/") + "lib/";
		if (now.toString().startsWith(lib) &&
				now.toString().indexOf('>') < 0) {
			String path = now.toString().substring(lib.length());
			return path.equals(below.toString())
					? null : replace(at.start, at.end, path);
		}
		return replace(at.start - 1, at.closed ? at.end + 1 : at.end,
				"\"" + in.relative(now) + "\"");
	}

	private static Choice replace(int start, int end, String text) {
		return new Choice(text, start, end, text, start + text.length());
	}

	/**
	 * The entry nearest name, of the kind a line of kind names: one that
	 * differs only in case, else the only one that differs by one or two
	 * letters; null when none is that near.
	 */
	static String nearest(String name, Kind kind, List<Entry> entries) {
		boolean picture = FileKind.hint(name, null) == FileKind.PICTURE;
		String lower = name.toLowerCase(Locale.ROOT);
		String best = null;
		int distance = 3;
		boolean tie = false;
		for (Entry entry : entries) {
			String n = entry.name();
			if (entry.folder() || n.equals(name) || ProjectPath.isHidden(n) ||
					rank(kind, n) < 0 ||
					(FileKind.hint(n, null) == FileKind.PICTURE) != picture) {
				continue;
			}
			int d = distance(lower, n.toLowerCase(Locale.ROOT));
			if (d < distance) {
				best = n;
				distance = d;
				tie = false;
			} else if (d == distance) {
				tie = true;
			}
		}
		return best != null && (!tie || distance == 0) ? best : null;
	}

	// A swap of two neighbours counts one.
	public static int distance(String a, String b) {
		int[][] d = new int[a.length() + 1][b.length() + 1];
		for (int i = 0; i <= a.length(); ++i) {
			d[i][0] = i;
		}
		for (int j = 0; j <= b.length(); ++j) {
			d[0][j] = j;
		}
		for (int i = 1; i <= a.length(); ++i) {
			for (int j = 1; j <= b.length(); ++j) {
				int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
				d[i][j] = Math.min(Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1),
						d[i - 1][j - 1] + cost);
				if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) &&
						a.charAt(i - 2) == b.charAt(j - 1)) {
					d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
				}
			}
		}
		return d[a.length()][b.length()];
	}

	private static Choice retarget(String line, Path path, String name) {
		int start = path.start + path.text(line).lastIndexOf('/') + 1;
		return new Choice(name, start, path.end, name,
				start + name.length());
	}

	// The folder typed names up to its last slash: from file, or from lib
	// when it is not null. null for the root, file when it names none.
	static ProjectPath folderTyped(ProjectPath file, ProjectPath lib,
			String typed) {
		String folder = typed.substring(0, typed.lastIndexOf('/') + 1);
		ProjectParseResult<ProjectPath> named = lib == null
				? ProjectPath.resolve(file, folder + "_")
				: ProjectPath.parse(lib + "/" + folder + "_");
		return named.isSuccess() ? folderOf(named.value()) : file;
	}

	private static Offer files(String line, int column, Path path,
			ProjectPath file, Listing listing) {
		String typed = line.substring(path.start, column);
		int slash = typed.lastIndexOf('/');
		int nameStart = path.start + slash + 1;
		String name = typed.substring(slash + 1);
		boolean library = path.library(line);
		ProjectPath lib = library ? libraries(file, listing) : null;
		if (library && (lib == null || typed.contains(".."))) {
			return new Offer(List.of(), 0);
		}
		ProjectPath folder = folderTyped(file, lib, typed);
		List<Entry> entries = folder != file ? listing.list(folder) : null;
		if (entries == null) {
			return new Offer(List.of(), 0);
		}
		int segmentEnd = line.indexOf('/', column);
		segmentEnd = segmentEnd < 0 || segmentEnd > path.end
				? path.end
				: segmentEnd + 1;
		String lower = name.toLowerCase(Locale.ROOT);
		List<Choice> first = new ArrayList<>();
		List<Choice> then = new ArrayList<>();
		List<Choice> texts = new ArrayList<>();
		List<Choice> folders = new ArrayList<>();
		for (Entry entry : entries) {
			String n = entry.name();
			if (ProjectPath.isHidden(n) ||
					!n.toLowerCase(Locale.ROOT).startsWith(lower)) {
				continue;
			} else if (entry.folder()) {
				folders.add(new Choice(n + "/", nameStart, segmentEnd,
						n + "/", nameStart + n.length() + 1));
				continue;
			}
			int rank = rank(path.kind, n);
			// A name typed whole and closed has nothing left to complete; unclosed,
			// choosing it closes it.
			if (rank < 0 || (path.closed && n.equals(name))) {
				continue;
			}
			ProjectParseResult<ProjectPath> named = ProjectPath.parse(
					folder != null ? folder + "/" + n : n);
			if ((path.kind == Kind.INPUT || path.kind == Kind.LOOP ||
					path.kind == Kind.TURNS ||
					path.kind == Kind.SIZE || path.kind == Kind.WHERE ||
					path.kind == Kind.WINDOW) &&
					named.isSuccess() &&
					ShaderLanguage.passFile(named.value())
							.equals(ShaderLanguage.passFile(file))) {
				// A pass reads itself as self, its vertex shader too, and
				// has neither a size nor tiles of its own to take.
				continue;
			}
			// The options are offered after the closing quote.
			String text = n + (library ? ">" : "\"");
			(rank == 0 ? first : rank == 1 ? then : texts).add(new Choice(n, nameStart,
					path.closed ? path.end + 1 : path.end, text,
					nameStart + text.length()));
		}
		// Up, from where the file is, while only going up was typed.
		if (!library && folder != null && name.isEmpty() &&
				typed.replace(UP, "").isEmpty()) {
			folders.add(new Choice(UP, column, column, UP,
					column + UP.length()));
		}
		// The libraries before the files that lie loose in lib/.
		List<Choice> all = new ArrayList<>(library ? folders : first);
		all.addAll(library ? first : then);
		all.addAll(library ? then : folders);
		// Behind the other files.
		all.addAll(library ? all.size() : all.size() - folders.size(), texts);
		return new Offer(all, name.length());
	}

	// 0 for the files a line names first, 1 for others it can name, -1 for
	// files it cannot: a pass or an initial frame names shaders before
	// pictures, an include names text, .glsl first. 2 for the texts an
	// input reads, last.
	private static int rank(Kind kind, String name) {
		boolean picture = FileKind.hint(name, null) == FileKind.PICTURE;
		if (kind == Kind.INCLUDE) {
			return picture || ShaderLanguage.of(name) != ShaderLanguage.GLSL
					? -1
					: name.toLowerCase(Locale.ROOT).endsWith(
					ShaderLanguage.INCLUDE) ? 0 : 1;
		} else if (picture && (kind == Kind.SOUND ||
				kind == Kind.LOOP || kind == Kind.TURNS ||
				kind == Kind.SIZE || kind == Kind.WHERE ||
				kind == Kind.WINDOW)) {
			return -1;
		}
		return Naming.namesShader(name) ? 0 : picture ||
				kind == Kind.SOUND && ShaderLanguage.isSoundName(name) ? 1
				: kind == Kind.INPUT && ShaderLanguage.textByDefault(name)
				? 2 : -1;
	}

	private static Offer options(String line, int column, Token at,
			Tokens tokens, boolean picture) {
		if (tokens.command.equals("sound") ||
				picture && tokens.command.equals("control")) {
			return new Offer(List.of(), 0);
		}
		if (tokens.command.equals("loop")) {
			return at.index > 2 ? words(tokens.has(HostDirective.TURNS_KEY)
							? List.of() : List.of(COUNT), at, line, column,
					tokens.spaced ? " " : "", "")
					: words(TURNS, at, line, column, "", " \"");
		}
		if (tokens.command.equals("draw") && at.index == 2) {
			// What is drawn comes first.
			return words(names(HostDirective.Mode.values()), at, line,
					column, "", " ");
		}
		boolean input = tokens.command.equals("input");
		List<String> keys = new ArrayList<>();
		if (input && at.index > 2 && tokens.reads(ListWords.TOUCHES)) {
			if (!tokens.has("axes")) {
				keys.add("axes=");
			}
			return words(keys, at, line, column,
					tokens.spaced ? " " : "", "");
		}
		for (String key : input ? INPUT_OPTIONS
				: tokens.command.equals("control") ? CONTROL_OPTIONS
				: tokens.command.equals("draw") ? HostDirective.DRAW_KEYS
				: tokens.command.equals("output") ? HostDirective.OUTPUT_KEYS
				: PASS_OPTIONS) {
			if (fits(key, tokens) && !(picture && (key.equals("frame") ||
					key.equals("output") || key.equals("as")))) {
				// Beside a share, a size is the one of a file.
				keys.add(key + (key.equals("initial") || key.equals("choices")
						|| key.equals(HostDirective.WHERE_KEY) ||
						key.equals(HostDirective.WINDOW_KEY) ||
						key.equals("size") && tokens.has("scale")
						? "=\"" : "="));
			}
		}
		if (input && at.index == 2 && tokens.source == null) {
			keys.addAll(0, HostDirective.WORDS);
			keys.add(0, BEFORE);
			keys.add(ListWords.TOUCHES);
		}
		return words(keys, at, line, column, tokens.spaced ? " " : "", "");
	}

	// It is not there, nothing there excludes it, and it applies to what
	// the input reads.
	private static boolean fits(String key, Tokens tokens) {
		if (tokens.has(key)) {
			return false;
		}
		if (tokens.command.equals("control")) {
			return switch (key) {
				case "choices" -> !tokens.has("min") && !tokens.has("max");
				default -> !tokens.has("choices");
			};
		} else if (tokens.command.equals("pass")) {
			return switch (key) {
				case "scale" -> !tokens.has("size") ||
						tokens.path != null && tokens.path.kind == Kind.SIZE;
				case "order" -> tokens.has("levels");
				case "levels" -> !tokens.has(HostDirective.WHERE_KEY) &&
						!tokens.has("world");
				case HostDirective.WHERE_KEY, "world",
						HostDirective.WINDOW_KEY -> !tokens.has("levels");
				default -> true;
			};
		}
		String source = tokens.source;
		boolean picture = source != null &&
				FileKind.hint(source, null) == FileKind.PICTURE;
		// A text is read as it is: nothing but as= says more of it.
		if (tokens.command.equals("input") && !key.equals("as") && (source != null
				&& ShaderLanguage.textByDefault(source) &&
				!tokens.says("as", "glsl") || tokens.says("as", "text"))) {
			return false;
		}
		return switch (key) {
			case "filter" -> !tokens.has("min") && !tokens.has("mag");
			case "min", "mag" -> !tokens.has("filter");
			case "frame", "output", "as" -> source != null && !picture ||
					tokens.reads(HostDirective.SELF);
			case "mipmap" -> !tokens.reads(HostDirective.MICROPHONE) &&
					!tokens.reads(HostDirective.SOUND) &&
					!tokens.reads(HostDirective.PLAYBACK);
			default -> true;
		};
	}

	// What the file the line reads has to name with output=.
	private static List<String> outputsOf(String line, Tokens tokens,
			ProjectPath file, Listing listing) {
		ProjectParseResult<ProjectPath> read = tokens.path != null
				? ProjectPath.resolve(file, tokens.path.text(line)) : null;
		if (tokens.reads(HostDirective.SELF)) {
			return listing.outputs(ShaderLanguage.passFile(file));
		}
		return read != null && read.isSuccess()
				? listing.outputs(read.value()) : List.of();
	}

	private static Offer values(String line, int column, Token at,
			int equals, Tokens tokens, Set<HostDirective.Format> drawn,
			ProjectPath file, Listing listing) {
		String key = line.substring(at.start, equals);
		List<String> values = switch (key) {
			case "frame" -> names(HostDirective.Frame.values());
			// A control's min is a number.
			case "filter", "min", "mag", "present" ->
					tokens.command.equals("control")
							? null : names(HostDirective.Filter.values());
			case "orientation" -> names(HostDirective.Orientation.values());
			case "mipmap" -> names(HostDirective.Mipmap.values());
			case "wrap" -> names(HostDirective.Wrap.values());
			// As the passes sheet's Size line offers them; any value can be typed.
			case "scale" -> List.of("1", "0.5", "0.25", "0.125", "0.0625",
					"0.03125", "0.5x0.25");
			// Pixels are typed; the quote starts the name of a pass.
			case "size", HostDirective.WHERE_KEY,
					HostDirective.WINDOW_KEY, HostDirective.TURNS_KEY ->
					List.of("\"");
			case "world" -> List.of("16384x16384", "4096x4096");
			case "fps" -> List.of("60", "30", "20", "15", "5", "1");
			case "steps" -> List.of("32", "16", "8", "4", "2");
			case "levels" -> List.of("10", "8", "6", "4", "2");
			case "order" -> names(HostDirective.Order.values());
			case "keep" -> List.of("yes", "shared");
			// A pen's, and the touch's own.
			case "axes" -> List.of("pressure,tilt", "x,y");
			case "output" -> outputsOf(line, tokens, file, listing);
			case "as" -> names(HostDirective.As.values());
			case "blend" -> names(HostDirective.Blend.values());
			case "format" -> names(
					drawn.toArray(new HostDirective.Format[0]));
			default -> null;
		};
		boolean known = key.equals("axes") && tokens.reads(ListWords.TOUCHES) || (switch (tokens.command) {
			case "input" -> HostDirective.INPUT_KEYS;
			case "control" -> HostDirective.CONTROL_KEYS;
			case "draw" -> HostDirective.DRAW_KEYS;
			case "output" -> HostDirective.OUTPUT_KEYS;
			case "loop" -> List.of(HostDirective.TURNS_KEY);
			default -> HostDirective.PASS_KEYS;
		}).contains(key);
		if (values == null || !known) {
			return new Offer(List.of(), 0);
		}
		// wrap takes one value for each axis.
		int start = key.equals("wrap")
				? Math.max(equals, line.lastIndexOf(',', column - 1)) + 1
				: equals + 1;
		int end = key.equals("wrap") ? line.indexOf(',', column) : -1;
		end = end < 0 || end > at.end ? at.end : end;
		String typed = line.substring(start, column);
		List<Choice> choices = new ArrayList<>();
		for (String value : values) {
			if (value.startsWith(typed) && !value.equals(typed)) {
				choices.add(new Choice(value, start, end, value,
						start + value.length()));
			}
		}
		return new Offer(choices, typed.length());
	}

	private static Offer words(List<String> words, Token at, String line,
			int column, String lead, String after) {
		String typed = line.substring(at.start, column);
		int equals = line.indexOf('=', at.start);
		// What is typed of a key, its = included, is replaced whole.
		int end = equals >= 0 && equals < at.end ? equals + 1 : at.end;
		List<Choice> choices = new ArrayList<>();
		for (String word : words) {
			String shown = word.endsWith("\"")
					? word.substring(0, word.length() - 1)
					: word;
			if (word.startsWith(typed) && !shown.equals(typed)) {
				String text = lead + word + (end < line.length() ? "" : after);
				choices.add(new Choice(shown, at.start, end, text,
						at.start + text.length()));
			}
		}
		return new Offer(choices, typed.length());
	}

	private static <E extends Enum<E>> List<String> names(E[] values) {
		List<String> names = new ArrayList<>(values.length);
		for (E value : values) {
			names.add(value.name().toLowerCase(Locale.ROOT));
		}
		return names;
	}

	// index counts the words after the directive's name.
	private record Token(int index, int start, int end) {
	}

	// Read as HostDirective reads them: quoted text may contain spaces, a
	// // ends the line.
	private static final class Tokens {
		private final List<Token> words = new ArrayList<>();
		private final String line;
		private boolean include;
		// A #pragma whose first word is se.
		private boolean se;
		private String command;
		private Path path;
		// As written, or null.
		private String source;
		// The word the caret is in or after, or a new one between words.
		private Token at;
		// The caret is right behind the closing quote that ends the line:
		// the word it starts needs the space it lacks.
		private boolean spaced;

		private Tokens(String line) {
			this.line = line;
		}

		private static Tokens of(String line, int column) {
			int n = line.length();
			int i = skip(line, 0);
			if (i >= n || line.charAt(i) != '#') {
				return null;
			}
			i = skip(line, i + 1);
			int name = i;
			while (i < n && Character.isLetter(line.charAt(i))) {
				++i;
			}
			String directive = line.substring(name, i);
			Tokens tokens = new Tokens(line);
			if (directive.equals("include")) {
				tokens.include = true;
				i = skip(line, i);
				char open = i < n ? line.charAt(i) : 0;
				if (open == '"' || open == '<') {
					int close = line.indexOf(open == '<' ? '>' : '"', i + 1);
					tokens.path = new Path(Kind.INCLUDE, i + 1,
							close < 0 ? n : close, close >= 0);
				}
				return column > name + 7 ? tokens : null;
			} else if (!directive.equals("pragma") || column <= i) {
				return null;
			}
			return tokens.read(i, column) ? tokens : null;
		}

		// False when the caret is in a comment.
		private boolean read(int i, int column) {
			int n = line.length();
			for (int index = 0; ; ++index) {
				i = skip(line, i);
				if (line.startsWith("//", i) || line.startsWith("/*", i)) {
					n = i;
				}
				if (i >= n) {
					break;
				}
				int start = i;
				while (i < n && line.charAt(i) != ' ' &&
						line.charAt(i) != '\t') {
					if (line.charAt(i) == '"') {
						int close = line.indexOf('"', i + 1);
						if (close < 0 || path == null || column > i) {
							quoted(index, start, i, close);
						}
						if (close < 0) {
							i = line.length();
							break;
						}
						i = close;
					}
					++i;
				}
				Token token = new Token(index, start, i);
				words.add(token);
				if (start <= column && column <= i) {
					at = token;
				}
			}
			if (column > n) {
				return false;
			}
			se = !words.isEmpty() && word(0).equals("se");
			if (!se) {
				path = null;
				source = null;
			} else if (words.size() > 1 &&
					COMMANDS.contains(word(1)) &&
					(at == null || at.index > 1)) {
				command = word(1);
			}
			if (at != null && path != null && path.closed &&
					column == path.end + 1 && column == line.length() &&
					column == at.end) {
				spaced = true;
				at = new Token(at.index + 1, column, column);
			} else if (at == null) {
				int index = words.size();
				for (int w = 0; w < words.size(); ++w) {
					if (words.get(w).start > column) {
						index = w;
						break;
					}
				}
				at = new Token(index, column, column);
			}
			return true;
		}

		// Whether se may be what is typed here.
		private boolean startsSe() {
			return !se && at.index == 0 &&
					(words.isEmpty() || "se".startsWith(word(0)));
		}

		private void quoted(int index, int start, int quote, int close) {
			int end = close < 0 ? line.length() : close;
			if (index == 2 && quote == start && "input".equals(word(1))) {
				path = new Path(Kind.INPUT, quote + 1, end, close >= 0);
				source = line.substring(quote + 1, end);
			} else if (index == 2 && quote == start &&
					"sound".equals(word(1))) {
				path = new Path(Kind.SOUND, quote + 1, end, close >= 0);
			} else if (index > 2 && (quote == start ||
					line.startsWith(COUNT, start) &&
							quote == start + COUNT.length() - 1) &&
					"loop".equals(word(1))) {
				path = new Path(line.startsWith(COUNT, start)
						? Kind.TURNS : Kind.LOOP, quote + 1, end, close >= 0);
			} else if (index >= 2 && line.startsWith(INITIAL, start) &&
					quote == start + INITIAL.length() - 1) {
				path = new Path(Kind.INITIAL, quote + 1, end, close >= 0);
			} else if (index >= 2 && line.startsWith(SIZE, start) &&
					quote == start + SIZE.length() - 1 &&
					"pass".equals(word(1))) {
				path = new Path(Kind.SIZE, quote + 1, end, close >= 0);
			} else if (index >= 2 && line.startsWith(WHERE, start) &&
					quote == start + WHERE.length() - 1 &&
					"pass".equals(word(1))) {
				path = new Path(Kind.WHERE, quote + 1, end, close >= 0);
			} else if (index >= 2 && line.startsWith(WINDOW, start) &&
					quote == start + WINDOW.length() - 1 &&
					"pass".equals(word(1))) {
				path = new Path(Kind.WINDOW, quote + 1, end, close >= 0);
			}
		}

		private String word(int index) {
			Token token = words.get(index);
			return line.substring(token.start, token.end);
		}

		// Whether input reads this word, not a file.
		private boolean reads(String word) {
			return words.size() > 2 && word(2).equals(word);
		}

		// A word other than the caret's.
		private boolean says(String key, String value) {
			for (Token token : words) {
				if (token != at && token.index >= 2 &&
						line.substring(token.start, token.end)
								.equals(key + "=" + value)) {
					return true;
				}
			}
			return false;
		}

		private boolean has(String key) {
			for (Token token : words) {
				if (token != at && token.index >= 2 &&
						line.startsWith(key + "=", token.start)) {
					return true;
				}
			}
			return false;
		}

		private static int skip(String line, int i) {
			while (i < line.length() && (line.charAt(i) == ' ' ||
					line.charAt(i) == '\t')) {
				++i;
			}
			return i;
		}
	}
}
