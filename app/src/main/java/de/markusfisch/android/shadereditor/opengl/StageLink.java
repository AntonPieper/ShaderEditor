package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Where what the driver says of the two shaders of a pass that each
// compiled and do not link belongs, in its own words: a link log's line
// numbers name no file. At the declarations of the first in, out or
// uniform it names, as the syntax tree of each file finds them where
// they are compiled; else in the vertex shader when it names that one.
final class StageLink {
	private static final Pattern QUALIFIED = Pattern.compile(
			"\\b(?:in|out|uniform)\\b");
	private static final Pattern WORD = Pattern.compile("\\w+");
	private static final Pattern VERTEX = Pattern.compile(
			"(?i)\\bvertex\\b");
	// In front of a message, it says how bad it is and names nothing.
	private static final Pattern SEVERITY = Pattern.compile(
			"(?i)^\\W*(?:error|warning)\\b");

	private record Declaration(SourceMap map, int line) {
	}

	private StageLink() {
	}

	@NonNull
	static List<ProjectDiagnostic> place(@NonNull PlanSource source,
			@NonNull ProjectPath vertexFile,
			@NonNull List<ProjectDiagnostic> log) {
		var declared = new HashMap<String, List<Declaration>>();
		declare(declared, source.code(), source.sourceMap());
		var vertexMap = source.vertexSourceMap();
		if (vertexMap != null) {
			declare(declared, source.vertexCode(), vertexMap);
		}
		var placed = new ArrayList<ProjectDiagnostic>();
		for (var said : log) {
			var at = named(declared, said.message());
			if (at != null) {
				for (var declaration : at) {
					SourceLocation location = declaration.map.locate(
							declaration.line);
					placed.add(new ProjectDiagnostic(said.severity(),
							said.message(), location != null
							? location.file() : null, location != null
							? location.line() : 0));
				}
			} else {
				placed.add(new ProjectDiagnostic(said.severity(),
						said.message(), VERTEX.matcher(said.message())
						.find() ? vertexFile : null, 0));
			}
		}
		return placed;
	}

	// The declarations of the first word of message that is a declared
	// name, or null; the words of a stage are none, nor is a severity.
	private static List<Declaration> named(
			@NonNull Map<String, List<Declaration>> declared,
			@NonNull String message) {
		for (Matcher m = WORD.matcher(SEVERITY.matcher(message)
				.replaceFirst("")); m.find(); ) {
			String word = m.group();
			if (!word.equalsIgnoreCase("vertex") &&
					!word.equalsIgnoreCase("fragment") &&
					declared.containsKey(word)) {
				return declared.get(word);
			}
		}
		return null;
	}

	// The in, out and uniform variables code declares where it is
	// compiled, at the line their declaration starts.
	private static void declare(
			@NonNull Map<String, List<Declaration>> declared,
			@NonNull String code, @NonNull SourceMap map) {
		var breaks = new ArrayList<Integer>();
		for (int i = code.indexOf('\n'); i >= 0;
				i = code.indexOf('\n', i + 1)) {
			breaks.add(i);
		}
		ShaderTree.read(code).declarations(new ShaderTree.Declarations() {
			private String name;
			private int at;

			@Override
			public void declare(String name, int at, int from, int to,
					boolean function, String type) {
				this.name = function || at < 0 ? null : name;
				this.at = at;
			}

			// A parameter is written without a semicolon.
			@Override
			public void written(int gap, int from, int start, int end,
					int to) {
				String told = name;
				name = null;
				if (told == null || from > at || !code.substring(from, to)
						.trim().endsWith(";") || !QUALIFIED.matcher(
						code.substring(from, at)).find()) {
					return;
				}
				if (!declared.containsKey(told)) {
					declared.put(told, new ArrayList<>());
				}
				// A declaration starts at no line break, so it is not found
				// but told where it would stand: behind those before it.
				declared.get(told).add(new Declaration(map,
						-Collections.binarySearch(breaks, from)));
			}
		});
	}
}
