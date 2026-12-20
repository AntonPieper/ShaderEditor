package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.AddUniform;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Which file beside another declares a name that one uses and nothing
// declares. Each is read once, and again with another text in the editor.
final class BesideFiles {
	private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
	// What no included file may have.
	private static final Pattern ENTRY = Pattern.compile(
			"^\\s*#\\s*(version|pragma\\s+se)\\b", Pattern.MULTILINE);

	// of: the text in the editor, or null; named: the files it names.
	private record Read(Text of, Set<String> names, List<ProjectPath> named) {
	}

	private final Map<ProjectPath, Read> read = new HashMap<>();

	// By line of path, from 0; null after reading one file, to be asked again,
	// so that what else waits for the worker goes first.
	Map<Integer, AddUniform.Include> includes(ProjectStore files,
			Map<ProjectPath, Text> texts, BuiltTrees trees, ProjectPath path,
			Set<Integer> lines) {
		Set<ProjectPath> compiled = new HashSet<>();
		List<BuiltTrees.Program> programs = new ArrayList<>();
		for (BuiltTrees.Program program : trees.programs) {
			Set<ProjectPath> of = new HashSet<>();
			for (SourceLocation at : program.plan().sourceMap().lines()) {
				of.add(at.file());
			}
			if (of.contains(path)) {
				programs.add(program);
				compiled.addAll(of);
				if (program.plan().lacks() != null) {
					// What cannot be read may declare it.
					return Map.of();
				}
			}
		}
		ProjectPath folder = ProjectPath.parse(path.getFolder()).value();
		Map<Integer, AddUniform.Include> found = new HashMap<>();
		for (int line : lines) {
			for (String name : undeclared(programs, path, line,
					null).keySet()) {
				ProjectPath from = null;
				for (int rank = 0; rank < 2 && from == null; ++rank) {
					for (OpenProject.Item item : OpenProject.list(files,
							folder).items()) {
						ProjectPath file = item.path();
						if (item.folder() || file.equals(path) ||
								ProjectPath.isHidden(file.getFileName()) ||
								HostCompletion.rank(HostCompletion.Kind.INCLUDE,
										file.getFileName()) != rank) {
							continue;
						}
						Read known = read.get(file);
						if (known == null || known.of != texts.get(file)) {
							read.put(file, read(files, file, texts.get(file)));
							return null;
						} else if (known.names.contains(name)) {
							// Which of several is meant, nothing tells.
							from = from == null ? file : path;
						}
					}
				}
				AddUniform.Include include = from == null ||
						twice(compiled, from) ? null : AddUniform.include(
						texts.get(path).toString(), path.relative(from),
						Collections.min(undeclared(programs, path, -1,
								read.get(from).names).values()));
				if (include != null) {
					found.put(line, include);
					break;
				}
			}
		}
		return found;
	}

	private static Read read(ProjectStore files, ProjectPath file, Text of) {
		Set<String> names = new HashSet<>();
		String text = files.read(file) instanceof ProjectFiles.Content content
				? SourceText.decode(content.bytes()) : null;
		ShaderTree tree = ShaderTree.read(text != null ? text : "");
		if (text != null && !tree.definesMain() && !tree.definesMainImage() &&
				!ENTRY.matcher(text).find()) {
			for (Knowledge.Symbol symbol :
					GlslKnowledge.of(tree, text).symbols()) {
				if (symbol.kind() != Knowledge.Kind.VARIABLE &&
						symbol.kind() != Knowledge.Kind.UNIFORM) {
					names.add(symbol.name());
				}
			}
		}
		return new Read(of, names, text == null ? List.of() : EditorLanguage
				.named(ShaderLanguage.GLSL, file, Text.of(text)));
	}

	// Whether file brings one that is compiled already, as path is.
	private boolean twice(Set<ProjectPath> compiled, ProjectPath file) {
		Set<ProjectPath> seen = new HashSet<>();
		List<ProjectPath> brought = new ArrayList<>(List.of(file));
		for (int i = 0; i < brought.size(); ++i) {
			Read known = read.get(brought.get(i));
			if (compiled.contains(brought.get(i))) {
				return true;
			} else if (known != null && seen.add(brought.get(i))) {
				brought.addAll(known.named);
			}
		}
		return false;
	}

	// The names nothing declares on line of path, or on any for -1, each with
	// the first line it is used on; only those of among, if not null.
	private static Map<String, Integer> undeclared(
			List<BuiltTrees.Program> programs, ProjectPath path, int line,
			Set<String> among) {
		Map<String, Integer> names = new LinkedHashMap<>();
		for (BuiltTrees.Program program : programs) {
			List<SourceLocation> at = program.compiled().sourceMap().lines();
			Matcher name = NAME.matcher(program.compiled().text());
			for (int n = 0; n < at.size(); ++n) {
				int on = at.get(n).line() - 1;
				if (!path.equals(at.get(n).file()) ||
						(line >= 0 && line != on)) {
					continue;
				}
				name.region(program.lineStarts()[n],
						program.lineStarts()[n + 1]);
				while (name.find()) {
					String word = name.group();
					Integer first = names.get(word);
					if ((first == null || first > on) &&
							(among == null || among.contains(word)) &&
							program.tree().isUndeclared(name.start())) {
						names.put(word, on);
					}
				}
			}
		}
		return names;
	}
}
