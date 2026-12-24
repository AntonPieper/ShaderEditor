package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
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
		/** Still there, but nothing says whether it can be used so. */
		UNKNOWN,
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
		int start;
	}

	// A condition may ask for a name that is not there.
	private static final Pattern ASKS = Pattern.compile(
			"\\s*#\\s*(if|ifdef|ifndef|elif|undef)\\b.*");
	private static final Pattern GIVES = Pattern.compile("\\b(in)?out\\b");
	private static final Pattern SIZE = Pattern.compile("\\[([^\\]]*)\\]");
	// Words before a variable that do not say how it can be used.
	private static final Pattern PRECISION = Pattern.compile(
			"\\b(highp|mediump|lowp|precise|invariant) ");

	private final OpenProject.FolderTexts folder;
	private final ProjectFiles files;
	private final Set<ProjectPath> old;
	private final Map<ProjectPath, byte[]> written;
	private final Map<String, Call> found = new TreeMap<>();
	private final Set<String> unread = new TreeSet<>();
	// Every file a shader reads.
	private final Set<ProjectPath> included = new HashSet<>();
	// Read when first asked for: a file of the new ones by what it declares.
	private Map<String, ProjectPath> places;

	private LibraryCalls(OpenProject.FolderTexts folder, ProjectFiles files,
			Set<ProjectPath> old, Map<ProjectPath, byte[]> written) {
		this.folder = folder;
		this.files = files;
		this.old = old;
		this.written = written;
	}

	/**
	 * The uses of the files old, which lie in target, by the others of
	 * folder once written is there, where null stands for a file that goes.
	 * Those that do not fit come first. files reads what is no text of
	 * folder. It ends between two shaders, with null, once it is not
	 * wanted.
	 */
	static Calls of(OpenProject.FolderTexts folder, ProjectFiles files,
			ProjectPath target, Set<ProjectPath> old,
			Map<ProjectPath, byte[]> written, Builtins builtins,
			OpenProject.Wanted wanted) {
		LibraryCalls calls = new LibraryCalls(folder, files, old, written);
		calls.includes();
		if (!calls.shaders(builtins, wanted)) {
			return null;
		}
		calls.alone(target);
		for (String path : folder.unread()) {
			if (ShaderLanguage.of(path) == ShaderLanguage.GLSL) {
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
					Collections.disjoint(read, old)) {
				continue;
			} else if (!wanted.wanted()) {
				return false;
			}
			BuiltTrees was = trees(now, shader, builtins, null);
			BuiltTrees then = Collections.disjoint(read, written.keySet())
					? was : trees(after, shader, builtins, was);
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
		return new ProjectFiles.Content((isTheirs(path) ? text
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
			names.addAll(text != null ? outline(text.toString())
					: List.of());
		}
		ProjectPath manifest = LibraryUpdate.manifestOf(target);
		String project = (manifest != null ? manifest.getFolder()
				: target.toString()) + "/";
		for (Map.Entry<ProjectPath, Text> text : folder.texts().entrySet()) {
			ProjectPath file = text.getKey();
			Set<ProjectPath> read = new HashSet<>();
			if (included.contains(file) || !isTheirs(file) ||
					ShaderLanguage.of(file.toString()) != ShaderLanguage.GLSL) {
				continue;
			}
			reach(file, read);
			boolean uses = !Collections.disjoint(read, old);
			for (String line : uses || !(project.equals("/") ||
					file.toString().startsWith(project)) ? List.<String>of()
					: PreprocessorScan.scan(Arrays.asList(text.getValue()
							.toString().split("\n", -1)), null).code()) {
				uses |= !Collections.disjoint(names,
						Arrays.asList(line.split("\\W+")));
			}
			if (uses) {
				unread.add(file.toString());
			}
		}
	}

	// The names text declares outside of functions.
	private static List<String> outline(String text) {
		List<String> names = new ArrayList<>();
		for (Knowledge.Symbol symbol : GlslKnowledge.outline(
				ShaderTree.read(text), text, new int[0])) {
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
		Map<Integer, Declared> news = then == now ? declared : declared(then);
		if (then != now) {
			twice(declared, news);
		}
		Map<BuiltTrees.Place, Use> uses = uses(now, names, declared);
		Map<BuiltTrees.Place, Use> later = then == now ? uses
				: uses(then, names, news);
		Syntax.Names[] types = {null};
		for (Map.Entry<BuiltTrees.Place, Use> use : uses.entrySet()) {
			BuiltTrees.Place place = use.getKey();
			List<Declared> meant = new ArrayList<>();
			for (Declared one : use.getValue().declared) {
				if (old.contains(one.file())) {
					meant.add(one);
				}
			}
			if (meant.isEmpty() || ASKS.matcher(place.code()).matches()) {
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
					? Fate.UNKNOWN : fate(meant, at.declared, called, now,
							use.getValue().start, types);
			add(name, called, fate, to, place.file(), place.line() + 1);
		}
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
			if (place == null || !isTheirs(place.file())) {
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
			Declared meant = kind == ShaderTree.Meaning.Kind.DECLARED ||
					kind == ShaderTree.Meaning.Kind.MACRO
					? declared.get(one.meaning().start()) : null;
			if (meant != null && !use.declared.contains(meant)) {
				use.declared.add(meant);
			}
		}
		return uses;
	}

	// The tree tells the forms of a function by how many arguments a call
	// has. Where it may mean several, and one of them is not there as it was,
	// the types of the arguments say whether it means that one.
	private static Fate fate(List<Declared> meant, List<Declared> now,
			boolean called, BuiltTrees.Program program, int start,
			Syntax.Names[] types) {
		Fate worst = Fate.FITS;
		List<Knowledge.Symbol> other = new ArrayList<>();
		for (Declared was : meant) {
			Fate best = Fate.CHANGED;
			for (Declared one : now) {
				Fate fate = fate(was.symbol(), one.symbol(), called);
				best = fate.compareTo(best) > 0 ? fate : best;
			}
			worst = best.compareTo(worst) < 0 ? best : worst;
			if (best != Fate.FITS) {
				other.add(was.symbol());
			}
		}
		if (meant.size() < 2 || worst != Fate.CHANGED) {
			return worst;
		}
		String text = program.compiled().text();
		if (types[0] == null) {
			types[0] = GlslSyntax.INSTANCE.names(text, Syntax.Names.NONE,
					program.compiled().version());
		}
		List<String> arguments = GlslSyntax.INSTANCE.argumentTypes(start,
				text.length(), types[0], Syntax.CURRENT, Knowledge.Scope.NONE);
		boolean takes = false;
		for (Declared one : meant) {
			boolean its = one.symbol().parts().size() == arguments.size() &&
					GlslSyntax.accepts(types(one.symbol()), arguments);
			if (its && other.contains(one.symbol())) {
				return arguments.contains(null) ? Fate.UNKNOWN : Fate.CHANGED;
			}
			takes |= its;
		}
		return takes ? Fate.FITS : Fate.UNKNOWN;
	}

	// Whether is can be used as was; FITS only where that is known.
	private static Fate fate(Knowledge.Symbol was, Knowledge.Symbol is,
			boolean called) {
		if (was.kind() == Knowledge.Kind.MACRO ||
				is.kind() == Knowledge.Kind.MACRO) {
			boolean both = was.kind() == is.kind();
			String text = text(is);
			// One without parameters may stand for a function's name.
			return was.parts().size() != is.parts().size() && !(called &&
					text.matches(".*[A-Za-z_]\\w*") && is.parts().isEmpty())
					? Fate.CHANGED : both && text.equals(text(was)) &&
					!text.endsWith("…") ? Fate.FITS : Fate.UNKNOWN;
		} else if (was.kind() == Knowledge.Kind.TYPE ||
				is.kind() == Knowledge.Kind.TYPE) {
			// Its fields are looked at where they are used.
			return was.kind() != is.kind() || called &&
					!forms(was).equals(forms(is)) ? Fate.CHANGED : Fate.FITS;
		}
		boolean function = was.kind() == Knowledge.Kind.FUNCTION;
		if (function != (is.kind() == Knowledge.Kind.FUNCTION) ||
				!Objects.equals(was.type(), is.type()) ||
				!sizes(was).equals(sizes(is)) ||
				function && !forms(was).equals(forms(is))) {
			return Fate.CHANGED;
		}
		for (String size : sizes(is)) {
			if (!size.isEmpty() && !size.matches("\\d+")) {
				return Fate.UNKNOWN;
			}
		}
		// Of a constant one cannot write to, and others are no size.
		return is.detail().endsWith("…") || !function &&
				!qualifiers(was).equals(qualifiers(is))
				? Fate.UNKNOWN : Fate.FITS;
	}

	// The text of a macro, with any number for its numbers: another one of
	// the same form is as good.
	private static String text(Knowledge.Symbol macro) {
		return macro.detail().replaceFirst("^\\s*#\\s*define\\s+\\w+", "")
				.trim().replaceAll("\\b\\d+", "0");
	}

	private static List<String> sizes(Knowledge.Symbol symbol) {
		List<String> sizes = new ArrayList<>();
		Matcher size = SIZE.matcher(symbol.detail().split("=", 2)[0]);
		while (size.find()) {
			sizes.add(size.group(1).trim());
		}
		return sizes;
	}

	// The words before the type of a variable.
	private static String qualifiers(Knowledge.Symbol variable) {
		String[] words = PRECISION.matcher(variable.detail().split("[=;\\[]",
				2)[0]).replaceAll("").trim().split("\\s+");
		return String.join(" ", Arrays.asList(words).subList(0,
				Math.max(0, words.length - 2)));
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
