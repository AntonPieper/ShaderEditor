package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.PassOutputs;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Program;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceMap;

// The rule files of a plan while its programs are made. A rule is a vertex
// shader that is run with nothing drawn, and transform feedback keeps the
// struct it writes, as uvec4s, in a buffer its readers have as a uniform
// block. Its author writes neither: a driver takes no nested struct there,
// and reads a block of anything but vec4s up to ten times slower. So the
// declarations are replaced where they stand, the author's main() is
// renamed, and one behind the text unpacks, calls it and packs. A rule is
// first compiled without all that, which tells its struct (Values) and
// every error of its author.
final class Rules {
	// Every name made here begins so.
	static final String PREFIX = "se_";
	private static final String MAIN = PREFIX + "main";
	private static final String VALUE = PREFIX + "value";
	private static final String WORDS = PREFIX + "words";
	private static final String CAUGHT = PREFIX + "out";
	// What every device lets a vertex shader hand on: 60 numbers. A struct
	// of more is caught from several points, each running the rule.
	static final int CAUGHT_AT_ONCE = 15;
	// The uniform block every device has room for, in uvec4s.
	static final int MAX_VECTORS = 1024;

	// What a pass is made of: its program as its author wrote it and as the
	// driver gets it, what a rule writes, null for any other pass, and how
	// many blocks it reads.
	record Made(@NonNull Program written, @NonNull Program program,
			@Nullable Values values, int blocks) {
		int vectors() {
			return values != null ? values.vectors() : 0;
		}

		@NonNull
		List<String> caught() {
			var names = new ArrayList<String>();
			for (int i = 0; i < Math.min(vectors(), CAUGHT_AT_ONCE); ++i) {
				names.add(CAUGHT + i);
			}
			return names;
		}
	}

	private record Shape(@Nullable Values values,
			@NonNull List<ProjectDiagnostic> errors) {
	}

	@NonNull
	private final GlDevice device;
	@NonNull
	private final RenderPlan plan;
	private final int language;
	@NonNull
	private final List<Tuning> tunings;
	// What draws already: a rule an edit left as it was writes the same.
	@NonNull
	private final List<PlanPass> before;
	// By the index of the pass.
	private final Map<Integer, Shape> shapes = new HashMap<>();

	Rules(@NonNull GlDevice device, @NonNull RenderPlan plan, int language,
			@NonNull List<Tuning> tunings,
			@NonNull List<PlanPass> before) {
		this.device = device;
		this.plan = plan;
		this.language = language;
		this.tunings = tunings;
		this.before = before;
	}

	// How many uvec4s are caught at once, and from how many points.
	static int points(int vectors) {
		return (vectors + CAUGHT_AT_ONCE - 1) / CAUGHT_AT_ONCE;
	}

	@NonNull
	static String block(int index) {
		return PREFIX + "block" + index;
	}

	// The inputs of pass that are blocks, by their index.
	@NonNull
	private static List<RenderPlan.Input> blocks(
			@NonNull RenderPlan.Pass pass) {
		var blocks = new ArrayList<RenderPlan.Input>();
		for (var input : pass.inputs()) {
			if (input.texture() == TextureKind.VALUES) {
				blocks.add(input);
			}
		}
		return blocks;
	}

	// Any thread with the context. Null when a rule is wrong; its errors are
	// added when index is that rule.
	@Nullable
	Made make(int index, @NonNull List<ProjectDiagnostic> errors) {
		var pass = plan.passes().get(index);
		var program = plan.programs().get(pass.program());
		var blocks = blocks(pass);
		if (blocks.isEmpty() && !program.isRule()) {
			return new Made(program, program, null, 0);
		}
		Values own = null;
		if (program.isRule()) {
			var shape = shape(index);
			errors.addAll(shape.errors);
			own = shape.values;
			if (own == null) {
				return null;
			}
		}
		var read = new ArrayList<Values>();
		for (var block : blocks) {
			var values = shape(block.source().pass()).values;
			if (values == null) {
				return null;
			}
			read.add(values);
		}
		var vertex = program.vertex();
		if (vertex != null) {
			var text = new Text(vertex.lines(), vertex.sourceMap());
			text.wrap(vertex.head(), blocks, read, own != null
					? program.outputs().get(0) : null, own);
			vertex = new RenderPlan.Vertex(vertex.file(), text.lines,
					text.map, vertex.head(), vertex.lacks());
		}
		var text = new Text(program.lines(), program.sourceMap());
		text.wrap(program.head(), blocks, read, null, null);
		return new Made(program, new Program(program.file(), text.lines, text.map,
				program.head(), program.lacks(), program.outputs(), vertex),
				own, blocks.size());
	}

	@NonNull
	private Shape shape(int index) {
		var shape = shapes.get(index);
		if (shape == null) {
			var errors = new ArrayList<ProjectDiagnostic>();
			var values = known(plan.programs().get(
					plan.passes().get(index).program()));
			shape = new Shape(values != null ? values
					: compile(plan.passes().get(index), errors), errors);
			shapes.put(index, shape);
		}
		return shape;
	}

	@Nullable
	private Values known(@NonNull Program rule) {
		for (var pass : before) {
			if (pass.made.values != null &&
					PlanPass.sameText(pass.made.written, rule)) {
				return pass.made.values;
			}
		}
		return null;
	}

	// The rule as its author wrote it: what it writes is a variable, and
	// beside it stands a block of the same struct, whose members a driver
	// lists whether they are read or not.
	@Nullable
	private Values compile(@NonNull RenderPlan.Pass pass,
			@NonNull List<ProjectDiagnostic> errors) {
		var program = plan.programs().get(pass.program());
		var vertex = program.vertex();
		var output = program.outputs().get(0);
		var text = new Text(vertex.lines(), vertex.sourceMap());
		for (var block : blocks(pass)) {
			text.replace(blockOf(block.uniform()), "$1 " + block.uniform() +
					";");
		}
		text.replace(outOf(output), output.type() + " " + output.name() +
				"; layout(std140) uniform " + PREFIX + "shape { " +
				output.type() + " " + VALUE + "; };");
		var plain = new Program(program.file(), program.lines(),
				program.sourceMap(), program.head(), program.lacks(),
				program.outputs(), new RenderPlan.Vertex(vertex.file(),
				text.lines, text.map, vertex.head(), vertex.lacks()));
		var source = PlanSource.of(plain, language, tunings, errors);
		var made = source != null ? PlanPass.create(device, source,
				new Made(program, plain, null, 0), errors) : null;
		if (made == null) {
			return null;
		}
		var members = new ArrayList<GlUniform>();
		for (var uniform : made.getUniforms().entrySet()) {
			// An array is there by its name too.
			if (uniform.getKey().startsWith(VALUE) &&
					uniform.getKey().equals(uniform.getValue().name())) {
				members.add(uniform.getValue());
			}
		}
		device.deleteProgram(made);
		SourceLocation at = vertex.sourceMap().locate(output.line());
		try {
			var values = Values.of(members, VALUE);
			if (values.vectors() > 0 && values.vectors() <= MAX_VECTORS) {
				return values;
			}
			errors.add(error(at, values.vectors() == 0
					? "This device does not say what " + output.type() +
					" holds"
					: output.type() + " holds " + 16 * values.vectors() +
					" bytes, and a rule file writes at most " +
					16 * MAX_VECTORS + "; draw what is more into a picture"));
		} catch (IllegalArgumentException e) {
			errors.add(error(at, e.getMessage() + " in " + output.type() +
					" is of a type a rule file cannot write"));
		}
		return null;
	}

	// The errors of a program made here as its author is told them. One in
	// a line made here only follows from another; alone it means that the
	// struct of the reader is another than that of the rule.
	@NonNull
	static List<ProjectDiagnostic> told(@NonNull Made made,
			@NonNull List<ProjectDiagnostic> log, @NonNull ProjectPath file) {
		boolean located = false;
		for (var said : log) {
			located |= said.file() != null;
		}
		var told = new ArrayList<ProjectDiagnostic>();
		for (var said : log) {
			if (said.file() != null) {
				told.add(new ProjectDiagnostic(said.severity(),
						said.message().replace(MAIN, "main"), said.file(),
						said.line()));
			} else if (!located && made.values == null) {
				return List.of(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, "A struct read " +
						"here is another than the one the rule file writes; " +
						"declare it once, in a file both include", file, 0));
			} else if (!located) {
				told.add(said);
			}
		}
		return told;
	}

	@NonNull
	private static ProjectDiagnostic error(@NonNull SourceLocation at,
			@NonNull String message) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, at.file(), at.line());
	}

	@NonNull
	private static Pattern blockOf(@NonNull String name) {
		return Pattern.compile("\\buniform\\s+\\w+\\s*\\{\\s*(\\w+)\\s+" +
				name + "\\s*;\\s*\\}\\s*;");
	}

	@NonNull
	private static Pattern outOf(@NonNull PassOutputs.Output output) {
		return Pattern.compile("\\b(?:flat\\s+)?out\\s+" +
				"(?:(?:highp|mediump|lowp)\\s+)?" + output.type() + "\\s+" +
				output.name() + "\\s*;");
	}

	// A text in which declarations are replaced where they stand, so that
	// every line of the author keeps its place.
	private static final class Text {
		private final List<String> lines;
		private SourceMap map;

		private Text(@NonNull List<String> lines, @NonNull SourceMap map) {
			this.lines = new ArrayList<>(lines);
			this.map = map;
		}

		// Whether pattern was there, outside of comments.
		private boolean replace(@NonNull Pattern pattern,
				@NonNull String replacement) {
			var code = PreprocessorScan.scan(lines, null).code();
			var text = String.join("\n", code);
			var match = pattern.matcher(text);
			if (!match.find()) {
				return false;
			}
			int first = 0;
			for (int i = 0; i < match.start(); ++i) {
				first += text.charAt(i) == '\n' ? 1 : 0;
			}
			int last = first;
			for (int i = match.start(); i < match.end(); ++i) {
				last += text.charAt(i) == '\n' ? 1 : 0;
			}
			int from = text.lastIndexOf('\n', match.start() - 1) + 1;
			int to = text.indexOf('\n', match.end());
			String whole = match.groupCount() > 0
					? replacement.replace("$1", match.group(1)) : replacement;
			lines.set(first, text.substring(from, match.start()) + whole +
					text.substring(match.end(), to < 0 ? text.length() : to));
			for (int i = first + 1; i <= last; ++i) {
				lines.set(i, "");
			}
			return true;
		}

		private void wrap(int head, @NonNull List<RenderPlan.Input> blocks,
				@NonNull List<Values> read,
				@Nullable PassOutputs.Output output, @Nullable Values own) {
			var before = new ArrayList<String>();
			for (int i = 0; i < blocks.size(); ++i) {
				String name = blocks.get(i).uniform();
				// Of a pass with a vertex shader one of both may read it.
				if (replace(blockOf(name), "layout(std140) uniform " +
						block(i) + " { highp uvec4 " + WORDS + i + "[" +
						read.get(i).vectors() + "]; }; $1 " + name + ";")) {
					before.addAll(read.get(i).unpack(name, WORDS + i));
				}
			}
			if (output != null && own != null) {
				var caught = new StringBuilder(output.type() + " " +
						output.name() + ";");
				for (int i = 0; i < Math.min(own.vectors(), CAUGHT_AT_ONCE);
						++i) {
					caught.append(" flat out highp uvec4 ").append(CAUGHT)
							.append(i).append(';');
				}
				replace(outOf(output), caught.toString());
				before.addAll(own.clear(output.name()));
			}
			if (before.isEmpty()) {
				return;
			}
			var tail = new ArrayList<String>();
			tail.add("#undef main");
			tail.add("void main() {");
			tail.addAll(before);
			tail.add(MAIN + "();");
			if (output != null && own != null) {
				for (int i = 0; i < own.vectors(); ++i) {
					int point = i / CAUGHT_AT_ONCE;
					if (i % CAUGHT_AT_ONCE == 0) {
						tail.add((i > 0 ? "} else " : "") +
								"if (gl_VertexID == " + point + ") {");
					}
					tail.add(CAUGHT + i % CAUGHT_AT_ONCE + " = " +
							own.pack(output.name(), i) + ";");
				}
				tail.add("}");
				tail.add("gl_Position = vec4(0.0);");
				tail.add("gl_PointSize = 1.0;");
			}
			tail.add("}");
			map = map.insertGenerated(lines.size(), tail.size());
			lines.addAll(tail);
			map = map.insertGenerated(head, 1);
			lines.add(head, "#define main " + MAIN);
		}
	}
}
