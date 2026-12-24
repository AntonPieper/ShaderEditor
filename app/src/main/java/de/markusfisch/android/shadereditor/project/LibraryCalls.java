package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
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
		FITS
	}

	/**
	 * A name of the library, or a file of it that is included, with the
	 * lines, from 1, of each file that use it; to is where it is now, for
	 * MOVED only.
	 */
	public record Call(String name, boolean function, Fate fate, String to,
			Map<ProjectPath, Set<Integer>> lines) {
	}

	/** unread: files that could not be looked at. */
	public record Calls(List<Call> calls, List<String> unread) {
	}

	// A declaration and the file it is in.
	private record Declared(ProjectPath file, Knowledge.Symbol symbol) {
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

	private final OpenProject.FolderTexts folder;
	private final Set<ProjectPath> old;
	private final Map<ProjectPath, byte[]> written;
	private final Map<String, Call> found = new LinkedHashMap<>();
	private final Set<String> unread = new TreeSet<>();
	// Read when first asked for: a file of the new ones by what it declares.
	private Map<String, ProjectPath> places;

	private LibraryCalls(OpenProject.FolderTexts folder, Set<ProjectPath> old,
			Map<ProjectPath, byte[]> written) {
		this.folder = folder;
		this.old = old;
		this.written = written;
	}

	/**
	 * The uses of the files old by the others of folder once written is
	 * there, where null stands for a file that goes. Those that do not fit
	 * come first.
	 */
	static Calls of(OpenProject.FolderTexts folder, Set<ProjectPath> old,
			Map<ProjectPath, byte[]> written, Builtins builtins) {
		LibraryCalls calls = new LibraryCalls(folder, old, written);
		calls.includes();
		calls.shaders(builtins);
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

	private void shaders(Builtins builtins) {
		ProjectFiles after = new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				byte[] bytes = written.get(path);
				return bytes != null ? new Content(bytes, "new")
						: goes(path) ? null : folder.files().read(path);
			}

			@Override
			public String noProject() {
				return folder.files().noProject();
			}

			@Override
			public boolean exists(ProjectPath path) {
				return written.containsKey(path) ? !goes(path)
						: folder.files().exists(path);
			}
		};
		// A pass is compiled with the shader that names it; those that name
		// one another in a circle are left to the end.
		Set<ProjectPath> named = new HashSet<>();
		for (List<ProjectPath> names : folder.names().values()) {
			named.addAll(names);
		}
		List<ProjectPath> shaders = new ArrayList<>();
		for (int pass = 0; pass < 2; ++pass) {
			for (ProjectPath path : folder.texts().keySet()) {
				if (named.contains(path) == (pass == 1)) {
					shaders.add(path);
				}
			}
		}
		Set<ProjectPath> compiled = new HashSet<>();
		for (ProjectPath shader : shaders) {
			if (compiled.contains(shader) || !isTheirs(shader) ||
					!OpenProject.reaches(folder.names(), shader, old) ||
					!EditorLanguage.runnable(ShaderLanguage.of(
							shader.toString()), folder.texts().get(shader))) {
				continue;
			}
			BuiltTrees now = trees(folder.files(), shader, builtins);
			BuiltTrees then = trees(after, shader, builtins);
			for (BuiltTrees.Program program : now.programs) {
				ProjectPath file = program.plan().file();
				if (compiled.add(file)) {
					compare(program, then, file);
				}
			}
		}
	}

	private static BuiltTrees trees(ProjectFiles files, ProjectPath shader,
			Builtins builtins) {
		return BuiltTrees.of(Preparation.programs(files, shader,
				ProjectLimits.DEFAULT, builtins), null);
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
		Map<BuiltTrees.Place, Use> uses = uses(now, names, declared);
		Map<BuiltTrees.Place, Use> later = uses(then, names, declared(then));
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
					: missing ? Fate.GONE : at == null || at.declared.isEmpty() ||
					fits(meant, at.declared, called, now,
							use.getValue().start, types)
					? Fate.FITS : Fate.CHANGED;
			add(name, called, fate, to, place.file(), place.line() + 1);
		}
	}

	// What it declares outside of functions, and the fields of its structs,
	// by where the name is.
	private static Map<Integer, Declared> declared(
			BuiltTrees.Program program) {
		Map<Integer, Declared> declared = new HashMap<>();
		for (Map.Entry<BuiltTrees.Place, Knowledge.Symbol> one :
				program.declared().entrySet()) {
			ProjectPath file = one.getKey().file();
			declared.put(one.getValue().start(),
					new Declared(file, one.getValue()));
			for (Knowledge.Symbol part : one.getValue().parts()) {
				if (part.kind() == Knowledge.Kind.FIELD) {
					declared.put(part.start(), new Declared(file, part));
				}
			}
		}
		return declared;
	}

	private Map<BuiltTrees.Place, Use> uses(BuiltTrees.Program program,
			Set<String> names, Map<Integer, Declared> declared) {
		Map<BuiltTrees.Place, Use> uses = new LinkedHashMap<>();
		for (String name : names) {
			for (ShaderTree.Reference one : program.tree().references(name)) {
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
		}
		return uses;
	}

	// The tree tells the forms of a function by how many arguments a call
	// has. Where one of them is not there as it was, the types of the
	// arguments say whether the call means that one.
	private static boolean fits(List<Declared> meant, List<Declared> now,
			boolean called, BuiltTrees.Program program, int start,
			Syntax.Names[] types) {
		List<String> arguments = null;
		for (Declared was : meant) {
			boolean same = false;
			for (Declared one : now) {
				same |= same(was.symbol(), one.symbol(), called);
			}
			if (same) {
				continue;
			} else if (!called ||
					was.symbol().kind() != Knowledge.Kind.FUNCTION) {
				return false;
			}
			if (arguments == null) {
				String text = program.compiled().text();
				if (types[0] == null) {
					types[0] = GlslSyntax.INSTANCE.names(text,
							Syntax.Names.NONE, program.compiled().version());
				}
				arguments = GlslSyntax.INSTANCE.argumentTypes(start,
						text.length(), types[0], Syntax.CURRENT,
						Knowledge.Scope.NONE);
			}
			if (!takes(was.symbol(), arguments)) {
				continue;
			}
			// Another form may take them, where all their types are known.
			for (Declared one : now) {
				same |= !arguments.contains(null) &&
						one.symbol().kind() == Knowledge.Kind.FUNCTION &&
						Objects.equals(one.symbol().type(),
								was.symbol().type()) &&
						givesAs(one.symbol(), was.symbol()) &&
						takes(one.symbol(), arguments);
			}
			if (!same) {
				return false;
			}
		}
		return true;
	}

	private static boolean takes(Knowledge.Symbol function,
			List<String> arguments) {
		List<String> parameters = new ArrayList<>();
		for (Knowledge.Symbol part : function.parts()) {
			parameters.add(part.type());
		}
		return parameters.size() == arguments.size() &&
				GlslSyntax.accepts(parameters, arguments);
	}

	private static boolean same(Knowledge.Symbol was, Knowledge.Symbol is,
			boolean called) {
		if (was.kind() == Knowledge.Kind.MACRO ||
				is.kind() == Knowledge.Kind.MACRO) {
			// One without parameters may stand for a function's name.
			return !called || was.parts().isEmpty() ||
					is.parts().isEmpty() ||
					was.parts().size() == is.parts().size();
		} else if (was.kind() == Knowledge.Kind.TYPE) {
			// Its fields are looked at where they are used.
			return is.kind() == Knowledge.Kind.TYPE && (!called ||
					parts(was).equals(parts(is)));
		}
		boolean function = was.kind() == Knowledge.Kind.FUNCTION;
		return function == (is.kind() == Knowledge.Kind.FUNCTION) &&
				is.kind() != Knowledge.Kind.TYPE &&
				Objects.equals(was.type(), is.type()) &&
				(!function || parts(was).equals(parts(is)));
	}

	private static List<String> parts(Knowledge.Symbol symbol) {
		List<String> parts = new ArrayList<>();
		for (Knowledge.Symbol part : symbol.parts()) {
			parts.add(part.type() + (gives(part) ? " out" : ""));
		}
		return parts;
	}

	private static boolean gives(Knowledge.Symbol part) {
		return part.kind() == Knowledge.Kind.PARAMETER &&
				GIVES.matcher(part.detail()).find();
	}

	// Whether the same parameters of both are out.
	private static boolean givesAs(Knowledge.Symbol a, Knowledge.Symbol b) {
		boolean same = a.parts().size() == b.parts().size();
		for (int i = 0; same && i < a.parts().size(); ++i) {
			same = gives(a.parts().get(i)) == gives(b.parts().get(i));
		}
		return same;
	}

	// The new file that declares name, or null.
	private ProjectPath placeOf(String name) {
		if (places == null) {
			places = new HashMap<>();
			for (Map.Entry<ProjectPath, byte[]> file : written.entrySet()) {
				String text = file.getValue() != null &&
						ShaderLanguage.of(file.getKey().toString()) ==
								ShaderLanguage.GLSL
						? SourceText.decode(file.getValue()) : null;
				if (text == null) {
					continue;
				}
				for (Knowledge.Symbol symbol : GlslKnowledge.outline(
						ShaderTree.read(text), text, new int[0])) {
					places.put(symbol.name(), file.getKey());
				}
			}
		}
		return places.get(name);
	}
}
