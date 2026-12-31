package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.syntax.Syntax;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * What the shaders of a folder use of a library, and whether it still fits
 * once other files are in its place: each shader that reads the library is
 * put together with the files of now and with the new ones, and what a name
 * means in the one is looked for in the other. It says nothing of how the
 * shader will look, nor whether a driver takes the new files.
 */
public final class LibraryCalls {
	public enum Fate {
		GONE,
		/** Not seen by the shader any more, but another file has it. */
		MOVED,
		/** It takes or gives something else. */
		CHANGED,
		/** New, with the name of something of one's own, in the file to. */
		TWICE,
		/** Still there, but not surely to be used so. */
		UNKNOWN,
		/** Only a plain call or value, see plain and Code. */
		FITS
	}

	/**
	 * A name of the library, or a file of it that is included, with the
	 * lines, from 1, of each file that use it; to is where it is now, for
	 * MOVED and TWICE only.
	 */
	public record Call(String name, boolean function, Fate fate, String to,
			Map<ProjectPath, Set<Integer>> lines) {
	}

	/** unread: files that could not be looked at. */
	public record Calls(List<Call> calls, List<String> unread) {
	}

	static final Calls NONE = new Calls(List.of(), List.of());

	// A declaration, and the file and the line, from 1, it is in.
	private record Declared(ProjectPath file, int line,
			Knowledge.Symbol symbol) {
	}

	// What a name written at a place means; missing: the compiler sees no
	// declaration of it.
	private static final class Use {
		final List<Declared> declared = new ArrayList<>();
		boolean missing;
		// Not compiled, or it may be something else for a driver.
		boolean doubted;
		int start;
	}

	// A condition may ask for a name that is not there.
	private static final Pattern ASKS = Pattern.compile(
			"\\s*#\\s*(if|ifdef|ifndef|elif|undef)\\b.*");
	private static final Pattern EMPTY = Pattern.compile("\\(\\s*\\)");
	private static final Pattern GIVES = Pattern.compile("\\b(in)?out\\b");
	private static final Pattern SIZE = Pattern.compile("\\[([^\\]]*)\\]");
	// Types of the language: no library can make them others.
	private static final Pattern PLAIN = Pattern.compile(
			"float|u?int|bool|[biu]?vec[234]|mat[234](x[234])?|" +
					"[iu]?sampler(2D|3D|Cube|2DArray)|" +
					"sampler(2D|Cube|2DArray)Shadow|samplerExternalOES");
	private static final Pattern TOKEN = Pattern.compile("\\w+|[;{}()\\[]|" +
			"#[^\n]*+(?:(?<=\\\\)\n[^\n]*+)*+");

	private final OpenProject.FolderTexts folder;
	private final ProjectFiles files;
	private final Set<ProjectPath> old;
	// Files of written that have what the user wrote, too.
	private final Set<ProjectPath> merged;
	private final Map<ProjectPath, byte[]> written;
	private final Map<String, Call> found = new TreeMap<>();
	private final Set<String> unread = new TreeSet<>();
	// By folder, as storage may be slow to say.
	private final Map<String, Boolean> asides = new HashMap<>();
	// Every file a shader reads.
	private final Set<ProjectPath> included = new HashSet<>();
	// Read when first asked for: a file of the new ones by what it declares.
	private Map<String, ProjectPath> places;

	private LibraryCalls(OpenProject.FolderTexts folder, ProjectFiles files,
			Set<ProjectPath> old, Set<ProjectPath> merged,
			Map<ProjectPath, byte[]> written) {
		this.merged = merged;
		this.folder = folder;
		this.files = files;
		this.old = old;
		this.written = written;
	}

	/**
	 * The uses of the files old, which lie in target, by the others of
	 * folder once written is there, where null stands for a file that goes;
	 * merged are those of written in which the user's lines stay: what these
	 * miss then is told, by the lines they get.
	 * Those that do not fit come first. files reads what is no text of
	 * folder. It ends between two shaders, with null, once it is not
	 * wanted.
	 */
	static Calls of(OpenProject.FolderTexts folder, ProjectFiles files,
			ProjectPath target, Set<ProjectPath> old,
			Set<ProjectPath> merged, Map<ProjectPath, byte[]> written,
			Builtins builtins,
			OpenProject.Wanted wanted) {
		LibraryCalls calls = new LibraryCalls(folder, files, old, merged,
				written);
		calls.includes();
		if (!calls.shaders(builtins, wanted)) {
			return null;
		}
		calls.alone(target);
		for (String path : folder.unread()) {
			// A folder that was not listed may hold code.
			if (path.endsWith("/") || calls.mayCall(ProjectPath.of(path))) {
				calls.unread.add(path);
			}
		}
		Set<String> broken = new HashSet<>();
		List<Call> sorted = new ArrayList<>();
		for (Fate fate : Fate.values()) {
			for (Call call : calls.found.values()) {
				if (call.fate() == fate && (fate != Fate.FITS ||
						!broken.contains(call.name()))) {
					broken.add(call.name());
					sorted.add(call);
				}
			}
		}
		return new Calls(sorted, new ArrayList<>(calls.unread));
	}

	// By its name. One that is listed as nothing, as LICENSE, is code only
	// where another file includes it, or it includes one: its words are
	// no names else.
	private static boolean isCode(String path) {
		return ShaderLanguage.listed(path) == ShaderLanguage.GLSL ||
				ShaderLanguage.passOf(path) != null;
	}

	private boolean mayCall(ProjectPath file) {
		return isCode(file.toString()) || included.contains(file);
	}

	private boolean isTheirs(ProjectPath file) {
		return !old.contains(file) && !written.containsKey(file);
	}

	private void add(String name, boolean function, Fate fate, String to,
			ProjectPath file, int line) {
		String key = fate + " " + name + " " + to;
		Call call = found.get(key);
		if (call == null) {
			call = new Call(name, function, fate, to, new TreeMap<>((a, b) ->
					a.toString().compareTo(b.toString())));
			found.put(key, call);
		}
		Set<Integer> lines = call.lines().get(file);
		if (lines == null) {
			lines = new TreeSet<>();
			call.lines().put(file, lines);
		}
		lines.add(line);
	}

	// The lines that name a file that goes.
	private void includes() {
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			ProjectPath file = text.getKey();
			boolean names = false;
			for (ProjectPath named : folder.names().get(file)) {
				names |= goes(named);
			}
			if (!names || !isTheirs(file)) {
				continue;
			}
			for (EditorLanguage.Named named : EditorLanguage.namedAt(
					ShaderLanguage.of(file.toString()), file, text.getValue(),
					folder.files())) {
				if (goes(named.path())) {
					add(named.path().getFileName(), false, Fate.GONE, null,
							file, named.line());
				}
			}
		}
	}

	private boolean goes(ProjectPath file) {
		return written.containsKey(file) && written.get(file) == null;
	}

	private boolean shaders(Builtins builtins, OpenProject.Wanted wanted) {
		// Of what several shaders read, the bodies are left out once.
		Map<ProjectPath, ProjectFiles.Read> reads = new HashMap<>();
		ProjectFiles now = new FilesOver(folder.texts().keySet(), Set.of(),
				path -> {
					if (!reads.containsKey(path)) {
						reads.put(path, content(path,
								folder.texts().get(path).toString()));
					}
					return reads.get(path);
				}, files);
		Map<ProjectPath, ProjectFiles.Read> news = new HashMap<>();
		Set<ProjectPath> gone = new HashSet<>();
		for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
			String text = text(file);
			if (file.getValue() == null) {
				gone.add(file.getKey());
			} else {
				news.put(file.getKey(), text != null
						? content(file.getKey(), text)
						: new ProjectFiles.Content(file.getValue(), "new"));
			}
		}
		ProjectFiles after = new FilesOver(written.keySet(), gone, news::get,
				now);
		// A pass is compiled with the shader that names it; those that name
		// one another in a circle are left to the end.
		Set<ProjectPath> named = new HashSet<>();
		for (List<ProjectPath> names : folder.names().values()) {
			named.addAll(names);
		}
		List<ProjectPath> shaders = new ArrayList<>();
		for (int pass = 0; pass < 2; ++pass) {
			for (Map.Entry<ProjectPath, Text> text :
					folder.texts().entrySet()) {
				if (named.contains(text.getKey()) == (pass == 1) &&
						EditorLanguage.runnable(ShaderLanguage.of(
								text.getKey().toString()), text.getValue())) {
					shaders.add(text.getKey());
				}
			}
		}
		for (ProjectPath shader : shaders) {
			reach(shader, included);
		}
		Set<ProjectPath> compiled = new HashSet<>();
		for (ProjectPath shader : shaders) {
			Set<ProjectPath> read = new HashSet<>();
			reach(shader, read);
			if (compiled.contains(shader) || !isTheirs(shader) ||
					Collections.disjoint(read, old) ||
					Collections.disjoint(read, written.keySet())) {
				continue;
			} else if (!wanted.wanted()) {
				return false;
			}
			BuiltTrees was = trees(now, shader, builtins, null);
			BuiltTrees then = trees(after, shader, builtins, was);
			for (BuiltTrees.Program program : was.programs) {
				ProjectPath file = program.plan().file();
				if (compiled.add(file)) {
					compare(program, then, file);
				}
			}
		}
		return true;
	}

	// The text of a new shader file, or null.
	private static String text(Map.Entry<ProjectPath, byte[]> file) {
		return file.getValue() != null && ShaderLanguage.of(
				file.getKey().toString()) == ShaderLanguage.GLSL
				? SourceText.decode(file.getValue()) : null;
	}

	private static BuiltTrees trees(ProjectFiles files, ProjectPath shader,
			Builtins builtins, BuiltTrees before) {
		return BuiltTrees.of(Preparation.programs(files, shader,
				ProjectLimits.DEFAULT, builtins), before);
	}

	// Adds file and every file it names, directly or not.
	private void reach(ProjectPath file, Set<ProjectPath> reached) {
		List<ProjectPath> next = new ArrayList<>(List.of(file));
		while (!next.isEmpty()) {
			ProjectPath one = next.remove(next.size() - 1);
			List<ProjectPath> names = reached.add(one)
					? folder.names().get(one) : null;
			next.addAll(names != null ? names : List.of());
		}
	}

	private ProjectFiles.Content content(ProjectPath path, String text) {
		return new ProjectFiles.Content((isTheirs(path) ||
				merged.contains(path) ? text
				: withoutBodies(text)).getBytes(StandardCharsets.UTF_8), "now");
	}

	// What the functions of a library do says nothing of how they are used,
	// and is most of what every shader would read again; nor is a line of a
	// library told by its number. A body stays where a line of it is a
	// directive.
	private static String withoutBodies(String text) {
		List<String> code = new ArrayList<>(PreprocessorScan.scan(
				Arrays.asList(text.split("\r\n|\r|\n", -1)), null).code());
		int depth = 0;
		// The line a body starts in, or -1; and what the code before ends in.
		int body = -1;
		char last = 0;
		for (int i = 0; i < code.size(); ++i) {
			String line = code.get(i);
			if (line.trim().startsWith("#")) {
				if (depth > 0) {
					body = -1;
				}
				// The lines it goes on in are none of a body.
				while (line.endsWith("\\") && i + 1 < code.size()) {
					line = code.get(++i);
				}
				continue;
			}
			for (int k = 0; k < line.length(); ++k) {
				char c = line.charAt(k);
				if (c == '{' && depth++ == 0) {
					body = last == ')' ? i : -1;
				} else if (c == '}' && --depth == 0 && body >= 0) {
					for (int j = body + 1; j < i; ++j) {
						code.set(j, "");
					}
				}
				last = c > ' ' ? c : last;
			}
			if (depth < 0) {
				return text;
			}
		}
		if (depth != 0) {
			return text;
		}
		StringBuilder left = new StringBuilder();
		boolean goesOn = false;
		for (String line : code) {
			// An empty line may be what ends a macro.
			if (goesOn || !line.trim().isEmpty()) {
				left.append(line).append('\n');
			}
			goesOn = line.endsWith("\\");
		}
		return left.toString();
	}

	// Files that no shader includes, so that nothing says what a name in
	// them means: those that use one of the library's in its project, and
	// those that include it.
	private void alone(ProjectPath target) {
		Set<String> names = new HashSet<>();
		for (ProjectPath file : old) {
			Text text = folder.texts().get(file);
			names.addAll(text != null && mayCall(file)
					? outline(text.toString())
					: List.of());
		}
		ProjectPath manifest = LibraryUpdate.manifestOf(target);
		String project = (manifest != null ? manifest.getFolder()
				: target.toString()) + "/";
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			ProjectPath file = text.getKey();
			if (included.contains(file) || !isTheirs(file) ||
					ShaderLanguage.of(file.toString()) != ShaderLanguage.GLSL) {
				continue;
			}
			boolean uses = takesIn(file, new HashSet<>());
			for (String line : uses || !isCode(file.toString()) ||
					!(project.equals("/") ||
					file.toString().startsWith(project)) ? List.<String>of()
					: PreprocessorScan.scan(Arrays.asList(text.getValue()
							.toString().split("\n", -1)), null).code()) {
				uses |= !Collections.disjoint(names,
						Arrays.asList(line.split("\\W+")));
			}
			if (uses && !isAside(file)) {
				unread.add(file.toString());
			}
		}
	}

	// Whether file includes one of the library's, itself or by what it
	// includes. What it reads as a pass is judged by itself.
	private boolean takesIn(ProjectPath file, Set<ProjectPath> seen) {
		Text text = folder.texts().get(file);
		if (old.contains(file)) {
			return true;
		} else if (text == null || !seen.add(file)) {
			return false;
		}
		for (EditorLanguage.Named named : EditorLanguage.namedAt(
				ShaderLanguage.of(file.toString()), file, text,
				folder.files())) {
			if (named.include() && takesIn(named.path(), seen)) {
				return true;
			}
		}
		return false;
	}

	// Whether file lies in a folder that an update laid aside.
	private boolean isAside(ProjectPath file) {
		String in = file.getFolder();
		if (in.isEmpty()) {
			return false;
		}
		Boolean aside = asides.get(in);
		if (aside == null) {
			ProjectPath folder = ProjectPath.of(in);
			aside = files.exists(ProjectPath.of(in + "/" +
					LibraryUpdate.ASIDE)) || isAside(folder);
			asides.put(in, aside);
		}
		return aside;
	}

	// The names text declares outside of functions, of what may only be there
	// in GLSL ES 3.00 too.
	private static List<String> outline(String text) {
		List<String> names = new ArrayList<>();
		for (Knowledge.Symbol symbol : GlslKnowledge.outline(
				ShaderTree.readIn(text, 300), text, new int[0])) {
			names.add(symbol.name());
		}
		return names;
	}

	private void compare(BuiltTrees.Program now, BuiltTrees after,
			ProjectPath file) {
		BuiltTrees.Program then = null;
		for (BuiltTrees.Program program : after.programs) {
			then = program.plan().file().equals(file) ? program : then;
		}
		if (then == null || now.tree().large() || then.tree().large()) {
			unread.add(file.toString());
			return;
		}
		Map<Integer, Declared> declared = declared(now);
		Set<String> names = new TreeSet<>();
		for (Declared one : declared.values()) {
			if (old.contains(one.file())) {
				names.add(one.symbol().name());
			}
		}
		Map<Integer, Declared> news = declared(then);
		twice(declared, news);
		Map<BuiltTrees.Place, Use> uses = uses(now, names, declared);
		Map<BuiltTrees.Place, Use> later = uses(then, names, news);
		Set<String> missed = new HashSet<>();
		for (Map.Entry<BuiltTrees.Place, Use> use : uses.entrySet()) {
			if (use.getValue().missing) {
				missed.add(use.getKey().spelled());
			}
		}
		for (Map.Entry<BuiltTrees.Place, Use> use : later.entrySet()) {
			BuiltTrees.Place place = use.getKey();
			String name = place.spelled();
			if (merged.contains(place.file()) && use.getValue().missing &&
					!use.getValue().doubted &&
					use.getValue().declared.isEmpty() &&
					!missed.contains(name) &&
					!ASKS.matcher(place.code()).matches()) {
				add(name, place.code().substring(place.end()).trim()
						.startsWith("("), Fate.GONE, null, place.file(),
						place.line() + 1);
			}
		}
		doubled(now, then, declared, news);
		refused(then, names, declared, news, later);
		Code code = new Code(now, then, declared, news);
		for (Map.Entry<BuiltTrees.Place, Use> use : uses.entrySet()) {
			BuiltTrees.Place place = use.getKey();
			List<Declared> meant = new ArrayList<>();
			for (Declared one : use.getValue().declared) {
				if (old.contains(one.file())) {
					meant.add(one);
				}
			}
			if (meant.isEmpty() || merged.contains(place.file()) || ASKS.matcher(place.code()).matches()) {
				continue;
			}
			boolean called = place.code().substring(place.end()).trim()
					.startsWith("(");
			String name = place.spelled();
			Use at = later.get(place);
			boolean missing = at != null && at.missing &&
					at.declared.isEmpty();
			ProjectPath in = missing ? placeOf(name) : null;
			// Where it was, but as something that cannot be used so.
			boolean other = in != null && in.equals(meant.get(0).file());
			String to = in != null && !other ? in.getFileName() : null;
			Fate fate = other ? Fate.CHANGED : to != null ? Fate.MOVED
					: missing ? Fate.GONE : at == null ||
					at.declared.isEmpty() || at.missing && !use.getValue().missing
					? Fate.UNKNOWN : fate(meant, at.declared, called,
							use.getValue().start, code);
			add(name, called, fate, to, place.file(), place.line() + 1);
		}
	}

	// Two functions of one name and the same parameters that the merge made
	// of one that was: both are told.
	private void doubled(BuiltTrees.Program now, BuiltTrees.Program then,
			Map<Integer, Declared> before, Map<Integer, Declared> after) {
		Map<String, Set<String>> was = bodies(now, before);
		Map<String, Set<String>> is = bodies(then, after);
		for (Declared one : after.values()) {
			String form = form(one.symbol());
			Set<String> places = is.get(form);
			if (places != null && places.size() > 1 &&
					merged.contains(one.file()) &&
					(!was.containsKey(form) || was.get(form).size() < 2)) {
				for (Declared other : after.values()) {
					if (places.contains(other.file() + ":" + other.line())) {
						add(one.symbol().name(), true, Fate.TWICE,
								one.file().getFileName(), other.file(),
								other.line());
					}
				}
			}
		}
	}

	// What tells function from the others of its name.
	private static String form(Knowledge.Symbol function) {
		StringBuilder form = new StringBuilder(function.name());
		for (Knowledge.Symbol part : function.parts()) {
			form.append(' ').append(part.type()).append(sizes(part));
		}
		return form.toString();
	}

	// Where each form of a function of the library that has a body is.
	private Map<String, Set<String>> bodies(BuiltTrees.Program program,
			Map<Integer, Declared> declared) {
		Map<String, Set<String>> bodies = new HashMap<>();
		for (Declared one : declared.values()) {
			if (one.symbol().kind() == Knowledge.Kind.FUNCTION &&
					!isTheirs(one.file()) && program.compiled().text().charAt(
							one.symbol().to() - 1) == '}') {
				String form = form(one.symbol());
				Set<String> places = bodies.get(form);
				if (places == null) {
					places = new HashSet<>();
					bodies.put(form, places);
				}
				places.add(one.file() + ":" + one.line());
			}
		}
		return bodies;
	}

	// The calls in a merged file that a form of the function took before, and
	// none takes now. What could not be read as a call in either is not told.
	private void refused(BuiltTrees.Program then, Set<String> names,
			Map<Integer, Declared> before, Map<Integer, Declared> after,
			Map<BuiltTrees.Place, Use> uses) {
		String text = then.compiled().text();
		Syntax.Names parsed = null;
		for (Map.Entry<BuiltTrees.Place, Use> use : uses.entrySet()) {
			BuiltTrees.Place place = use.getKey();
			String name = place.spelled();
			String behind = place.code().substring(place.end()).trim();
			if (!merged.contains(place.file()) || use.getValue().doubted ||
					after.containsKey(use.getValue().start) ||
					!names.contains(name) || !behind.startsWith("(")) {
				continue;
			}
			List<Knowledge.Symbol> was = forms(name, before);
			List<Knowledge.Symbol> is = forms(name, after);
			if (was.isEmpty() || is.isEmpty()) {
				continue;
			}
			if (parsed == null) {
				parsed = GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE,
						then.compiled().version());
			}
			List<String> arguments = GlslSyntax.INSTANCE.argumentTypes(
					use.getValue().start, text.length(), parsed,
					Syntax.CURRENT, Knowledge.Scope.NONE);
			if ((!arguments.isEmpty() || EMPTY.matcher(behind).lookingAt()) &&
					takes(was, arguments, Map.of()) &&
					!takes(is, arguments, GlslSyntax.INSTANCE.typeAliases(
							parsed))) {
				add(name, true, Fate.CHANGED, null, place.file(),
						place.line() + 1);
			}
		}
	}

	// The functions called name, or none where it is anything else, too.
	private static List<Knowledge.Symbol> forms(String name,
			Map<Integer, Declared> declared) {
		List<Knowledge.Symbol> forms = new ArrayList<>();
		for (Declared one : declared.values()) {
			if (one.symbol().name().equals(name)) {
				if (one.symbol().kind() != Knowledge.Kind.FUNCTION) {
					return List.of();
				}
				forms.add(one.symbol());
			}
		}
		return forms;
	}

	// Types to compare: what a macro of one word stands for; of a size that
	// is a name the number is not known, and "[]" fits any; one capital
	// letter stands for any type in what is told of built-in functions.
	private static List<String> plainly(List<String> types,
			Map<String, String> aliases) {
		List<String> plain = new ArrayList<>();
		for (String type : types) {
			for (int i = 0; i < 4 && type != null &&
					aliases.containsKey(type); ++i) {
				type = aliases.get(type);
			}
			plain.add(type == null ? null : type.replaceAll(
					"\\[(?!\\d+\\]).*\\]", "[]").replaceAll(
					"^[A-Z]$", "$0_"));
		}
		return plain;
	}

	private static boolean takes(List<Knowledge.Symbol> forms,
			List<String> arguments, Map<String, String> aliases) {
		for (Knowledge.Symbol form : forms) {
			if (form.parts().size() == arguments.size() &&
					GlslSyntax.accepts(plainly(types(form), aliases),
							plainly(arguments, Map.of()))) {
				return true;
			}
		}
		return false;
	}

	// What is new in the library and has the name of something of one's own,
	// which a new macro replaces and anything else stands beside.
	private void twice(Map<Integer, Declared> before,
			Map<Integer, Declared> after) {
		Map<String, List<Declared>> now = byName(before);
		for (Map.Entry<String, List<Declared>> named :
				byName(after).entrySet()) {
			for (Declared its : named.getValue()) {
				List<Declared> was = now.get(named.getKey());
				if (isTheirs(its.file()) || was == null &&
						named.getValue().size() < 2 ||
						was != null && clash(its, was, false) != null) {
					continue;
				}
				Declared own = clash(its, named.getValue(), true);
				if (own == null && was != null &&
						its.symbol().kind() == Knowledge.Kind.MACRO) {
					own = clash(its, was, true);
					// One's own #define may ask first whether there is one.
					own = own != null && own.symbol().kind() ==
							Knowledge.Kind.MACRO ? null : own;
				}
				if (own != null) {
					add(named.getKey(), own.symbol().kind() ==
									Knowledge.Kind.FUNCTION, Fate.TWICE,
							its.file().getFileName(), own.file(), own.line());
				}
			}
		}
	}

	private static Map<String, List<Declared>> byName(
			Map<Integer, Declared> declared) {
		Map<String, List<Declared>> named = new HashMap<>();
		for (Declared one : declared.values()) {
			if (one.symbol().kind() != Knowledge.Kind.FIELD) {
				List<Declared> of = named.get(one.symbol().name());
				if (of == null) {
					of = new ArrayList<>();
					named.put(one.symbol().name(), of);
				}
				of.add(one);
			}
		}
		return named;
	}

	// What of all, one's own or the library's, cannot stand beside its, or
	// null: only functions can, with other parameters.
	private Declared clash(Declared its, List<Declared> all, boolean own) {
		for (Declared one : all) {
			if (isTheirs(one.file()) == own && (its.symbol().kind() !=
					Knowledge.Kind.FUNCTION || one.symbol().kind() !=
					Knowledge.Kind.FUNCTION || types(its.symbol()).equals(
							types(one.symbol())))) {
				return one;
			}
		}
		return null;
	}

	// What it declares outside of functions, and the fields of its structs,
	// by where the name is.
	private static Map<Integer, Declared> declared(
			BuiltTrees.Program program) {
		Map<Integer, Declared> declared = new HashMap<>();
		for (Map.Entry<BuiltTrees.Place, Knowledge.Symbol> one :
				program.declared().entrySet()) {
			ProjectPath file = one.getKey().file();
			int line = one.getKey().line() + 1;
			declared.put(one.getValue().start(),
					new Declared(file, line, one.getValue()));
			for (Knowledge.Symbol part : one.getValue().parts()) {
				if (part.kind() == Knowledge.Kind.FIELD) {
					declared.put(part.start(), new Declared(file, line, part));
				}
			}
		}
		return declared;
	}

	private Map<BuiltTrees.Place, Use> uses(BuiltTrees.Program program,
			Set<String> names, Map<Integer, Declared> declared) {
		Map<BuiltTrees.Place, Use> uses = new LinkedHashMap<>();
		for (ShaderTree.Reference one : program.tree().references(names)) {
			BuiltTrees.Place place = one.meaning() == null ? null
					: program.place(one.start(), one.end());
			if (place == null || !isTheirs(place.file()) &&
					!merged.contains(place.file())) {
				continue;
			}
			Use use = uses.get(place);
			if (use == null) {
				use = new Use();
				use.start = one.start();
				uses.put(place, use);
			}
			ShaderTree.Meaning.Kind kind = one.meaning().kind();
			use.missing |= kind == ShaderTree.Meaning.Kind.NOT_DECLARED;
			use.doubted |= one.meaning().guess() ||
					one.meaning().orLanguage() ||
					kind != ShaderTree.Meaning.Kind.DECLARED &&
							kind != ShaderTree.Meaning.Kind.NOT_DECLARED;
			Declared meant = kind == ShaderTree.Meaning.Kind.DECLARED ||
					kind == ShaderTree.Meaning.Kind.MACRO
					? declared.get(one.meaning().start()) : null;
			if (meant != null && !use.declared.contains(meant)) {
				use.declared.add(meant);
			}
		}
		return uses;
	}

	// What the code around a name says of its use: in the statements of
	// calls no macro is named, in those of values, moreover, nothing that
	// needs a number the compiler knows. bodies: the functions that have one
	// afterwards.
	private static final class Code {
		final Set<String> macros = new HashSet<>();
		final Set<String> bodies = new HashSet<>();
		final BitSet calls = new BitSet();
		final BitSet values = new BitSet();
		final CompiledSource now;
		// Read when first asked for.
		Syntax.Names names;

		Code(BuiltTrees.Program now, BuiltTrees.Program then,
				Map<Integer, Declared> declared, Map<Integer, Declared> news) {
			this.now = now.compiled();
			List<Declared> all = new ArrayList<>(declared.values());
			all.addAll(news.values());
			for (Declared one : all) {
				if (one.symbol().kind() == Knowledge.Kind.MACRO) {
					macros.add(one.symbol().name());
				}
			}
			for (Declared one : news.values()) {
				if (one.symbol().kind() == Knowledge.Kind.FUNCTION &&
						then.compiled().text().charAt(one.symbol().to() - 1) ==
								'}') {
					bodies.add(one.symbol().name() + types(one.symbol()));
				}
			}
			BitSet directives = new BitSet();
			int from = 0, brackets = 0, braces = 0;
			boolean macro = false, number = false;
			Matcher token = TOKEN.matcher(PreprocessorScan.code(
					now.compiled().text()));
			while (token.find()) {
				String is = token.group();
				int at = token.start();
				braces += is.equals("{") ? 1 : is.equals("}") ? -1 : 0;
				brackets += is.equals("(") ? 1 : is.equals(")") ? -1 : 0;
				if (is.startsWith("#")) {
					directives.set(at, token.end());
				} else if (";{}".contains(is) && brackets <= 0 ||
						is.equals("}") && braces <= 0) {
					// A bracket may be open where the rest of a body was left out.
					calls.set(from, at, !macro);
					values.set(from, at, !macro && !number);
					from = at;
					brackets = 0;
					macro = number = false;
				}
				macro |= macros.contains(is);
				number |= is.equals("[") || is.equals("const") ||
						is.equals("case");
			}
			calls.andNot(directives);
			values.andNot(directives);
		}
	}

	// The tree tells the forms of a function by how many arguments a call
	// has. Where it may mean several, and one of them is not there as it was,
	// the types of the arguments may say that it means that one.
	private static Fate fate(List<Declared> meant, List<Declared> now,
			boolean called, int start, Code code) {
		Fate worst = Fate.FITS;
		List<Knowledge.Symbol> changed = new ArrayList<>();
		for (Declared was : meant) {
			Fate best = Fate.CHANGED;
			for (Declared one : now) {
				Fate fate = fate(was.symbol(), one.symbol(), called, start, code);
				best = fate.compareTo(best) > 0 ? fate : best;
			}
			worst = best.compareTo(worst) < 0 ? best : worst;
			if (best == Fate.CHANGED) {
				changed.add(was.symbol());
			}
		}
		if (meant.size() < 2 || worst != Fate.CHANGED) {
			return worst;
		}
		String text = code.now.text();
		if (code.names == null) {
			code.names = GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE,
					code.now.version());
		}
		List<String> arguments = GlslSyntax.INSTANCE.argumentTypes(start,
				text.length(), code.names, Syntax.CURRENT, Knowledge.Scope.NONE);
		for (Knowledge.Symbol one : changed) {
			if (one.parts().size() == arguments.size() &&
					!arguments.contains(null) &&
					GlslSyntax.accepts(types(one), arguments)) {
				return Fate.CHANGED;
			}
		}
		return Fate.UNKNOWN;
	}

	// Whether is can be used as was, at start.
	private static Fate fate(Knowledge.Symbol was, Knowledge.Symbol is,
			boolean called, int start, Code code) {
		if (was.kind() == Knowledge.Kind.MACRO ||
				is.kind() == Knowledge.Kind.MACRO) {
			// One without parameters may stand for a function's name.
			return was.parts().size() != is.parts().size() && !(called &&
					is.detail().matches("(?s).*\\s[A-Za-z_]\\w*\\s*") &&
					is.parts().isEmpty()) ? Fate.CHANGED : Fate.UNKNOWN;
		} else if (was.kind() == Knowledge.Kind.TYPE ||
				is.kind() == Knowledge.Kind.TYPE) {
			// Its fields are looked at where they are used.
			return was.kind() != is.kind() || called &&
					!forms(was).equals(forms(is)) ? Fate.CHANGED : Fate.UNKNOWN;
		}
		boolean function = was.kind() == Knowledge.Kind.FUNCTION;
		if (function != (is.kind() == Knowledge.Kind.FUNCTION) ||
				!Objects.equals(was.type(), is.type()) ||
				!sizes(was).equals(sizes(is)) ||
				function && !forms(was).equals(forms(is))) {
			return Fate.CHANGED;
		}
		return called == function && was.kind() == is.kind() &&
				!is.detail().endsWith("…") && Collections.disjoint(code.macros,
						Arrays.asList(is.detail().split("\\W+"))) &&
				(function ? code.calls.get(start) && code.bodies.contains(
						is.name() + types(is)) && plain(is.parts()) &&
						(is.type().equals("void") || plain(List.of(is))) &&
						qualifiers(was).equals(qualifiers(is))
						: is.kind() == Knowledge.Kind.CONSTANT &&
						code.values.get(start) && plain(List.of(is)))
				? Fate.FITS : Fate.UNKNOWN;
	}

	// Whether they are numbers, vectors, matrices and samplers, and no array.
	private static boolean plain(List<Knowledge.Symbol> symbols) {
		for (Knowledge.Symbol one : symbols) {
			if (one.type() == null || !PLAIN.matcher(one.type()).matches()) {
				return false;
			}
		}
		return true;
	}

	private static List<String> sizes(Knowledge.Symbol symbol) {
		List<String> sizes = new ArrayList<>();
		Matcher size = SIZE.matcher(symbol.detail().split("=", 2)[0]);
		while (size.find()) {
			sizes.add(size.group(1).trim());
		}
		return sizes;
	}

	// The words before the type of each parameter.
	private static List<String> qualifiers(Knowledge.Symbol function) {
		List<String> qualifiers = new ArrayList<>();
		for (Knowledge.Symbol part : function.parts()) {
			qualifiers.add(part.detail().split("\\b" + part.type() + "\\b", 2)[0]
					.replaceAll("\\bin\\b", "").trim());
		}
		return qualifiers;
	}

	private static List<String> types(Knowledge.Symbol function) {
		List<String> types = new ArrayList<>();
		for (Knowledge.Symbol part : function.parts()) {
			types.add(part.type());
		}
		return types;
	}

	// The types of its parts, their sizes, and which are out.
	private static List<String> forms(Knowledge.Symbol symbol) {
		List<String> forms = types(symbol);
		for (Knowledge.Symbol part : symbol.parts()) {
			forms.add(sizes(part) + (part.kind() == Knowledge.Kind.PARAMETER &&
					GIVES.matcher(part.detail()).find() ? " out" : ""));
		}
		return forms;
	}

	// The new file that declares name, or null.
	private ProjectPath placeOf(String name) {
		if (places == null) {
			places = new HashMap<>();
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				String text = text(file);
				if (text == null) {
					continue;
				}
				for (String one : outline(text)) {
					places.put(one, file.getKey());
				}
			}
		}
		return places.get(name);
	}
}
