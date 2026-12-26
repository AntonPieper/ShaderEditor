package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;
import de.markusfisch.android.shadereditor.syntax.GlslKnowledge;
import de.markusfisch.android.shadereditor.syntax.Knowledge;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Two functions of one name and the same parameters (SPEC 8.1): every
// driver words it differently and names the second only, so both places
// are said, where an error is on a line that defines one again.
final class EqualNames {
	private EqualNames() {
	}

	// log of the compiled source, such errors told of both places.
	@NonNull
	static List<ProjectDiagnostic> tell(@NonNull List<ProjectDiagnostic> log,
			@NonNull String source, @Nullable SourceMap map) {
		if (map == null) {
			return log;
		}
		List<Knowledge.Symbol> functions = new ArrayList<>();
		for (Knowledge.Symbol symbol : GlslKnowledge.outline(
				ShaderTree.read(source), source, new int[0])) {
			// A prototype is no definition.
			if (symbol.kind() == Knowledge.Kind.FUNCTION &&
					source.charAt(symbol.to() - 1) == '}') {
				functions.add(symbol);
			}
		}
		for (int i = 0; i < log.size(); ++i) {
			log.set(i, told(log.get(i), source, map, functions));
		}
		return log;
	}

	private static ProjectDiagnostic told(ProjectDiagnostic error,
			String source, SourceMap map, List<Knowledge.Symbol> functions) {
		// The line of the compiled text.
		int line = DriverLog.parse(error.raw(), null).get(0).line();
		for (int i = 0; i < functions.size(); ++i) {
			Knowledge.Symbol second = functions.get(i);
			// Drivers name the line of the name or of the brace.
			if (line < line(source, second.start()) ||
					line > line(source, source.indexOf('{', second.start())) ||
					Word.find(error.message(), second.name(), 0) < 0) {
				continue;
			}
			for (Knowledge.Symbol first : functions.subList(0, i)) {
				if (first.name().equals(second.name()) &&
						types(first).equals(types(second))) {
					SourceLocation a = map.locate(line(source, first.start()));
					SourceLocation b = map.locate(line(source,
							second.start()));
					boolean once = !a.toString().equals(b.toString());
					Said said = Said.of(Said.Kind.IS_TWICE, second.name(),
							once ? a.toString() : from(a),
							once ? b.toString() : from(b));
					return new ProjectDiagnostic(error.severity(),
							said.english(), error.file(), error.line(),
							error.raw(), said);
				}
			}
		}
		return error;
	}

	// A file included twice: the line that included it tells them apart.
	private static Said from(SourceLocation at) {
		return Said.of(Said.Kind.INCLUDED_FROM, at.toString(),
				String.valueOf(at.includedFrom()));
	}

	private static List<String> types(Knowledge.Symbol function) {
		List<String> types = new ArrayList<>();
		for (Knowledge.Symbol parameter : function.parts()) {
			types.add(parameter.type());
		}
		return types;
	}

	private static int line(String source, int offset) {
		int line = 1;
		for (int i = 0; i < offset; ++i) {
			line += source.charAt(i) == '\n' ? 1 : 0;
		}
		return line;
	}
}
