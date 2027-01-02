package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostDirective.Input;
import de.markusfisch.android.shadereditor.project.HostDirective.Target;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * The host directives of one assembled pass file. Their lines are blanked
 * in lines so the compiler never sees them while line numbers and the
 * source map stay valid. A null option was not written.
 *
 * @param inputs      attached to their declarations, in order
 * @param controls    the controls of the file and its includes, in the
 *                    order of the text, each identity once
 * @param sound       the shader whose pixels are the sound, or null
 * @param references  paths that invalid directives name: not in inputs
 *                    nor the target, and still files the build depends on
 * @param loop        the files it takes turns with, or null
 * @param draw        what a vertex shader draws, null when it says nothing
 * @param diagnostics assembly diagnostics followed by directive ones
 */
public record HostDirectives(
		List<String> lines,
		SourceMap sourceMap,
		List<Input> inputs,
		List<Control> controls,
		Target target,
		List<OutputLine> outputs,
		Reference sound,
		List<Reference> references,
		HostDirective.Loop loop,
		HostDirective.Draw draw,
		List<HostDirective.Ask> asks,
		List<ProjectDiagnostic> diagnostics) {
	// as= outside a quoted path, which the first alternative steps over.
	private static final Pattern SAYS_AS = Pattern.compile(
			"\\G(?:\"[^\"]*\"|[^\"])*?\\sas=");

	/** A path named on a 1-based line of file. */
	public record Reference(ProjectPath path, ProjectPath file, int line,
			boolean saysAs) {
		public Reference(ProjectPath path, ProjectPath file, int line) {
			this(path, file, line, false);
		}
	}

	/**
	 * A #pragma se output and the line of the text it stands above, from
	 * 1, where only comments and blank lines are between; 0 for none.
	 */
	public record OutputLine(HostDirective.Output said, int above) {
	}

	// The GLSL types an input can be declared with.
	private static final Map<String, TextureKind> SAMPLER_TYPES = Map.of(
			"sampler2D", TextureKind.FLAT,
			"usampler2D", TextureKind.WHOLE,
			"samplerCube", TextureKind.CUBE,
			"samplerExternalOES", TextureKind.EXTERNAL);
	// What GLSL reads as whitespace besides the space and line ends.
	private static final String WHITESPACE = "\t\u000b\f\r";
	// A declaration of uniforms: its type, an array's size at the type, and
	// the names.
	private static final Pattern UNIFORMS = Pattern.compile(
			"(?<![\\w.])uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?(\\w+)" +
					"\\s*(\\[[^\\]]*\\])?\\s*([^;{}]*);");
	// Those among them that say what they read, without a line.
	private static final Pattern NAMED = Pattern.compile("\\b(" +
			String.join("|", ListWords.LISTS) + "|" +
			String.join("|", ListWords.SAMPLES) +
			")\\b\\s*(\\[[^\\]]*\\])?\\s*(?=,|$)");
	private static final Pattern ASKING = Pattern.compile(
			"\\s*uniform\\s+(?:(?:lowp|mediump|highp)\\s+)?vec4\\s+" +
					"(\\w+)\\s*(\\[[^\\]]*\\])?\\s*;");
	private static final Set<String> PRECISIONS = Set.of(
			"lowp", "mediump", "highp");
	private static final Pattern TOKEN = Pattern.compile(
			"[A-Za-z_][A-Za-z0-9_]*|\\S");
	public HostDirectives {
		lines = List.copyOf(lines);
		inputs = List.copyOf(inputs);
		controls = List.copyOf(controls);
		references = List.copyOf(references);
		outputs = List.copyOf(outputs);
		asks = List.copyOf(asks);
		diagnostics = List.copyOf(diagnostics);
	}

	public static HostDirectives parse(
			SourceAssembly assembly,
			Builtins builtins) {
		Parser parser = new Parser(assembly, builtins);
		parser.run();
		List<ProjectDiagnostic> diagnostics =
				new ArrayList<>(assembly.diagnostics());
		diagnostics.addAll(parser.diagnostics);
		return new HostDirectives(parser.lines, assembly.sourceMap(),
				parser.inputs, new ArrayList<>(parser.controls.values()),
				parser.target, parser.outputs, parser.sound,
				parser.references, parser.loop, parser.draw, parser.asks,
				diagnostics);
	}

	public String text() {
		return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
	}

	static String keyword(TextureKind kind) {
		for (Map.Entry<String, TextureKind> type : SAMPLER_TYPES.entrySet()) {
			if (type.getValue() == kind) {
				return type.getKey();
			}
		}
		throw new IllegalArgumentException(String.valueOf(kind));
	}

	private record Declaration(String type, String name) {
	}

	private record Pictured(HostDirective.ControlLine said,
			SourceLocation at) {
	}

	private static final class Parser {
		private final List<SourceAssembly.Line> source;
		private final Builtins builtins;
		private final List<String> lines;
		private final List<Input> inputs = new ArrayList<>();
		private final Map<Control.Key, Control> controls =
				new LinkedHashMap<>();
		// The lines of inputs that a control stands over, each with what it
		// says and where.
		private final Map<Integer, Pictured> pictured = new HashMap<>();
		private final List<Reference> references = new ArrayList<>();
		private final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		private int found;
		private Target target;
		private int targetLine;
		private final List<OutputLine> outputs = new ArrayList<>();
		private Reference sound;
		private HostDirective.Loop loop;
		private HostDirective.Draw draw;
		private int drawLine;
		private final List<HostDirective.Ask> asks = new ArrayList<>();

		private Parser(SourceAssembly assembly, Builtins builtins) {
			source = assembly.source();
			this.builtins = builtins;
			lines = new ArrayList<>(assembly.lines());
		}

		private void run() {
			for (int line = 1; line <= source.size(); ++line) {
				SourceAssembly.Line here = source.get(line - 1);
				PreprocessorScan.Directive directive = here.directive();
				SourceLocation at = here.at();
				if (directive == null ||
						directive.kind() != PreprocessorScan.Kind.PRAGMA) {
					continue;
				}
				String argument = directive.argument();
				ProjectDiagnostic misspelled = HostDirective.checkSpelling(
						argument, at);
				if (misspelled != null) {
					diagnostics.add(misspelled);
					continue;
				} else if (argument.endsWith("\\") &&
						HostDirective.readsAsHost(continued(line))) {
					error(at, Said.Kind.NO_CONTINUATION);
					continue;
				} else if (!HostDirective.isHostPragma(argument)) {
					continue;
				}
				lines.set(line - 1, "");
				HostDirective parsed = HostDirective.parse(argument, at);
				boolean control = parsed.command() ==
						HostDirective.Command.CONTROL;
				boolean output = parsed.command() ==
						HostDirective.Command.OUTPUT;
				// Each stands at a declaration, wherever that is: an
				// included file may bring what it reads, a library its pass,
				// inside its include guard too.
				boolean attached = control || output || parsed.command() ==
						HostDirective.Command.INPUT;
				if (here.blockComment()) {
					error(at, Said.Kind.NO_BLOCK_COMMENT);
				} else if (at.includedFrom() != null && !attached) {
					error(at, Said.Kind.NOT_IN_INCLUDE,
							at.includedFrom().toString());
				} else if (directive.depth() > (attached &&
						at.includedFrom() != null && here.guarded() ? 1 : 0) &&
						!(output && above(line) > 0)) {
					error(at, Said.Kind.NOT_IN_CONDITIONAL,
							output ? Said.of(Said.Kind.OR_ABOVE_OUT)
							: control || attached && at.includedFrom() != null
							? Said.of(Said.Kind.OR_GUARD)
							: Said.reason(""));
				} else if (apply(parsed, line, at)) {
					continue;
				}
				for (ProjectPath path : parsed.paths()) {
					references.add(new Reference(path, at.file(), at.line(),
							SAYS_AS.matcher(argument).find()));
				}
			}
			named();
			checkCharacters();
		}

		// The lists and samples that uniforms ask for by their names. Those a
		// line stands above are the line's. The table takes them by what GL
		// says of the program, so one that is compiled out reads nothing.
		private void named() {
			StringBuilder code = new StringBuilder();
			List<Integer> starts = new ArrayList<>();
			// How deep in conditions each line is, but in an include guard.
			List<Integer> depths = new ArrayList<>();
			int depth = 0;
			for (int i = 0; i < source.size(); ++i) {
				SourceAssembly.Line here = source.get(i);
				starts.add(code.length());
				PreprocessorScan.Directive directive = here.directive();
				if (directive != null) {
					// A directive's depth is that of its own line.
					depth = switch (directive.kind()) {
						case IF, IFDEF, IFNDEF -> directive.depth() + 1;
						case ENDIF -> directive.depth() - 1;
						default -> directive.depth();
					};
				}
				depths.add(depth - (here.guarded() ? 1 : 0));
				code.append(directive != null || here.at().isGenerated()
						? "" : here.code()).append('\n');
			}
			// Where a list is declared first, by its line and its rows.
			Map<String, int[]> first = new HashMap<>();
			Matcher uniform = UNIFORMS.matcher(code);
			while (uniform.find()) {
				Matcher names = NAMED.matcher(uniform.group(3));
				while (names.find()) {
					int i = Collections.binarySearch(starts,
							uniform.start(3) + names.start());
					named(uniform.group(1), names.group(1),
							names.group(2) != null ? names.group(2)
									: uniform.group(2),
							i < 0 ? -i - 2 : i, depths, first);
				}
			}
		}

		// One of another type is no list and no samples: that it reads zero
		// is a warning once GL says it is read, as for every builtin.
		private void named(String type, String name, String brackets,
				int i, List<Integer> depths, Map<String, int[]> first) {
			SourceLocation at = source.get(i).at();
			if (isInput(name)) {
				// A line says what it reads.
				return;
			} else if (ListWords.SAMPLES.contains(name)) {
				if (type.equals("sampler2D") && brackets == null) {
					samples(name, at);
				}
				return;
			} else if (!type.equals("vec4") || brackets == null) {
				return;
			}
			int rows = rows(brackets);
			int[] before = first.get(name);
			if (before == null) {
				first.put(name, new int[]{i, rows});
			} else if (depths.get(i) <= 0 && depths.get(before[0]) <= 0 &&
					rows > 0 && before[1] > 0 && rows != before[1]) {
				// No condition keeps them apart.
				SourceLocation other = source.get(before[0]).at();
				error(at, Said.Kind.LIST_SIZES, name, rows, before[1],
						other.file(), other.line());
			}
			int same = 0;
			while (same < asks.size() &&
					!asks.get(same).uniform().equals(name)) {
				++same;
			}
			if (same == asks.size()) {
				asks.add(new HostDirective.Ask(at.file(), at.line(), name,
						0, 1, name, rows));
			} else if (asks.get(same).rows() != rows) {
				var was = asks.get(same);
				asks.set(same, new HostDirective.Ask(was.file(), was.line(),
						was.what(), was.a(), was.b(), name, -1));
			}
		}

		private boolean isInput(String name) {
			for (Input input : inputs) {
				if (input.uniform().equals(name)) {
					return true;
				}
			}
			return false;
		}

		// The microphone, the playback or the sound, by the uniform's name.
		private void samples(String word, SourceLocation at) {
			inputs.add(new Input(at.file(), at.line(), word, TextureKind.FLAT,
					null, word, null, null, null, null, null, null, null,
					null));
		}

		// Shader compilers read ASCII, and some crash on other characters,
		// so the engine hands them a space for each. In a comment or a
		// consumed directive, such as a path, that changes nothing; in
		// code the author is told, and the stored text stays as it is.
		private void checkCharacters() {
			for (int i = 0; i < source.size(); ++i) {
				String raw = source.get(i).raw();
				String code = source.get(i).code();
				int tail = SourceText.afterContinuation(raw, code);
				// What the line leaves out behind its backslash, also
				// where the rest of a pragma is blank.
				code = tail < 0 ? code
						: code.substring(0, tail) + raw.substring(tail);
				for (int c = 0; !lines.get(i).isEmpty() && c < code.length(); ) {
					int character = code.codePointAt(c);
					if (character > 0x7e || (character < 0x20 &&
							WHITESPACE.indexOf(character) < 0)) {
						diagnostics.add(new ProjectDiagnostic(
								ProjectDiagnostic.Severity.WARNING,
								Said.of(tail > -1 && c >= tail
										? Said.Kind.NOT_ASCII_JOINED
										: Said.Kind.NOT_ASCII,
										new String(Character.toChars(
												character)),
										String.format(Locale.ROOT, "%04X",
												character)),
								source.get(i).at().file(),
								source.get(i).at().line()));
						break;
					}
					c += Character.charCount(character);
				}
			}
		}

		// The pragma text that backslashes at line ends join to a line,
		// as written: the code of a pragma but se is blank.
		private String continued(int line) {
			StringBuilder text = new StringBuilder();
			String part = source.get(line - 1).directive().argument();
			while (part.endsWith("\\")) {
				text.append(part, 0, part.length() - 1);
				if (line >= source.size() || source.get(line).boundary()) {
					return text.toString().strip();
				}
				part = source.get(line++).raw();
			}
			return text.append(part).toString().strip();
		}

		// Return whether the directive became an input or the pass's.
		private boolean apply(HostDirective directive, int line,
				SourceLocation at) {
			if (directive.command() == HostDirective.Command.PASS) {
				if (targetLine > 0) {
					error(at, Said.Kind.ONE_PASS_LINE,
							targetLine);
					return false;
				}
				targetLine = at.line();
				target = directive.target();
			} else if (directive.command() == HostDirective.Command.DRAW) {
				if (drawLine > 0) {
					error(at, Said.Kind.ONE_DRAW_LINE,
							drawLine);
					return false;
				}
				drawLine = at.line();
				draw = directive.draw();
			}
			diagnostics.addAll(directive.diagnostics());
			if (directive.command() == HostDirective.Command.SOUND) {
				if (sound != null) {
					error(at, Said.Kind.ONE_SOUND_LINE,
							sound.line());
				} else if (directive.diagnostics().isEmpty()) {
					sound = new Reference(directive.paths().get(0), at.file(),
							at.line());
					return true;
				}
				return false;
			}
			if (directive.loop() != null) {
				if (loop != null) {
					error(at, Said.Kind.ONE_LOOP_LINE,
							loop.line());
				} else {
					loop = directive.loop();
				}
				return true;
			}
			if (directive.ask() != null) {
				return ask(directive.ask(), line, at);
			}
			if (directive.command() == HostDirective.Command.INPUT &&
					directive.input() != null) {
				return input(directive.input(),
						directive.diagnostics().isEmpty(), line, at);
			}
			if (directive.output() != null) {
				outputs.add(new OutputLine(directive.output(), above(line)));
				return true;
			}
			if (directive.command() == HostDirective.Command.CONTROL) {
				return directive.diagnostics().isEmpty() &&
						control(directive.control(), line, at);
			}
			return directive.target() != null || directive.draw() != null;
		}

		// The next line of code after an output's own, 0 where something
		// else comes first; another se output is told by who joins them.
		private int above(int line) {
			for (int l = line + 1; l <= source.size(); ++l) {
				SourceAssembly.Line next = source.get(l - 1);
				PreprocessorScan.Directive directive = next.directive();
				if (next.at().isGenerated()) {
					continue;
				} else if (next.boundary() || directive != null &&
						!directive.argument().matches("se\\s+output\\b.*")) {
					return 0;
				} else if (directive == null && !next.code().isBlank()) {
					return l;
				}
			}
			return 0;
		}

		// The declaration under the pragma is read; false after an error.
		private boolean control(HostDirective.ControlLine pragma, int line,
				SourceLocation at) {
			String text = attach(line, at, "control",
					Said.of(Said.Kind.WRITE_AS_CONST), true);
			if (text != null && found == 0) {
				error(at, Said.Kind.CONTROL_NEEDS);
			}
			int next = found;
			if (next > 0 && source.get(next - 1).directive() != null) {
				pictured.put(next, new Pictured(pragma, at));
				return true;
			}
			Control control = null;
			if (next > 0 && text != null) {
				SourceAssembly.Line declaration = source.get(next - 1);
				control = ControlDeclaration.read(pragma, at,
						declaration.code(), declaration.at(), diagnostics);
			}
			return control != null && add(control, source.get(next - 1).at());
		}

		private boolean add(Control control, SourceLocation at) {
			Control seen = controls.get(control.key());
			if (seen != null && seen.line() != control.line()) {
				error(at, Said.Kind.CONTROL_AGAIN, control.constant(),
						seen.line());
				return false;
			} else if (seen == null) {
				controls.put(control.key(), control);
			}
			return true;
		}

		// The control over the input at line, if one is: its picture, in
		// place of which somebody else's can stand.
		private boolean picture(Input input, int line, SourceLocation at) {
			Pictured over = pictured.get(line);
			if (over == null) {
				return true;
			}
			Control control = ControlDeclaration.picture(over.said(), over.at(),
					input, source.get(line - 1).raw(), diagnostics);
			return control != null && add(control, at);
		}

		// The list or the newest reading that the uniform under the line asks
		// for.
		private boolean ask(HostDirective.Ask ask, int line,
				SourceLocation at) {
			if (pictured.containsKey(line)) {
				error(pictured.get(line).at(), Said.Kind.CONTROL_PICTURE);
				return false;
			}
			String text = attach(line, at, "input",
					Said.of(Said.Kind.WRITE_AS_VEC4), false);
			if (text == null) {
				return false;
			}
			Matcher uniform = ASKING.matcher(text);
			if (!uniform.lookingAt() || uniform.group(2) == null) {
				error(at, Said.Kind.ASKS_VEC4, ask.what(), text.strip());
				return false;
			}
			var asked = new HostDirective.Ask(ask.file(), ask.line(),
					ask.what(), ask.a(), ask.b(), uniform.group(1),
					rows(uniform.group(2)));
			for (String name : new String[]{asked.uniform(), asked.count()}) {
				if (builtins.names().contains(name)) {
					error(at, Said.Kind.BUILTIN_NAME, name);
					return false;
				}
			}
			// Of a file included twice, once.
			if (!asks.contains(asked)) {
				asks.add(asked);
			}
			return true;
		}

		// Of [32]; 0 without it.
		private static int rows(String brackets) {
			if (brackets == null) {
				return 0;
			}
			String size = brackets.substring(1, brackets.length() - 1).strip();
			return size.matches("[1-9]\\d{0,4}") ? Integer.parseInt(size) : -1;
		}

		private boolean input(Input parsed, boolean valid, int line,
				SourceLocation at) {
			String text = attach(line, at, "input",
					Said.of(Said.Kind.WRITE_AS_UNIFORM), false);
			Declaration declaration = text != null ? declaration(text, at)
					: null;
			if (declaration == null || !valid) {
				return false;
			}
			int errors = diagnostics.size();
			String type = declaration.type;
			String name = declaration.name;
			ProjectPath source = parsed.source();
			String word = parsed.word();
			if (parsed.wrapS() != null && type.equals("samplerCube")) {
				error(at, Said.Kind.NO_WRAP_CUBE);
			}
			// Whether the file is a picture or a pass narrows this once
			// it is read.
			if (source != null && type.equals("samplerExternalOES")) {
				error(at, Said.Kind.FILE_SAMPLER,
							type);
			}
			boolean self = HostDirective.SELF.equals(word);
			if (self ? !type.equals("sampler2D") && !type.equals("usampler2D")
					: word != null && !type.equals("sampler2D")) {
				if (self) {
					error(at, Said.Kind.PASS_SAMPLER, type, name);
				} else {
					error(at, Said.Kind.WORD_SAMPLER, word, type, name);
				}
			}
			TextureKind texture = SAMPLER_TYPES.get(type);
			TextureKind sampler = builtins.samplers().get(name);
			if (word != null) {
				if (sampler != null && !(self &&
						sampler == TextureKind.FLAT)) {
					error(at, self ? Said.Kind.ENGINE_SELF
							: Said.Kind.ENGINE_WORD, name, word);
				}
			} else if (source == null && sampler != null &&
					sampler != texture && !(sampler == TextureKind.FLAT &&
					texture == TextureKind.WHOLE)) {
				// Whether backbuffer holds whole numbers is known with
				// the pass's target.
				String builtin = keyword(sampler);
				error(at, Said.Kind.ENGINE_TYPE,
							name, builtin);
			} else if (source == null && sampler == null) {
				error(at, Said.Kind.SAY_SOURCE,
							name);
			} else if (source != null && sampler != null) {
				error(at, Said.Kind.ENGINE_SELF,
							name, source.toString());
			}
			if (diagnostics.size() > errors) {
				return false;
			}
			// A file included twice says its line once.
			for (Input other : inputs) {
				if (other.line() == parsed.line() &&
						other.file().equals(parsed.file()) &&
						other.uniform().equals(name)) {
					return true;
				}
			}
			Input input = new Input(parsed.file(), parsed.line(), name, texture,
					source, word, source == null && word == null &&
					sampler == TextureKind.FLAT ? HostDirective.Frame.PREVIOUS
					: parsed.frame(), parsed.min(), parsed.mag(),
					parsed.mipmap(), parsed.wrapS(), parsed.wrapT(),
					parsed.output(), parsed.as());
			inputs.add(input);
			return picture(input, line, at);
		}

		// The code that follows the pragma of command, where only comments
		// and blank lines may stand between: up to the ';' of an input's
		// declaration, or the first line of code when single. Null after
		// an error; "" when nothing follows. found is where it starts, for
		// a control also the line of an input.
		private String attach(int line, SourceLocation at, String command,
				Said shape, boolean single) {
			StringBuilder text = new StringBuilder();
			found = 0;
			for (int l = line + 1; l <= source.size(); ++l) {
				SourceAssembly.Line next = source.get(l - 1);
				SourceLocation here = next.at();
				if (here.isGenerated()) {
					continue;
				} else if (next.boundary()) {
					error(at, Said.Kind.NOT_ADJACENT,
							command, shape);
					return null;
				}
				PreprocessorScan.Directive directive = next.directive();
				if (directive != null) {
					boolean pragma = directive.kind() ==
							PreprocessorScan.Kind.PRAGMA;
					if (single && pragma && directive.argument().matches(
							"se\\s+input\\b.*")) {
						found = l;
						return "";
					}
					boolean same = pragma && directive.argument().matches("se\\s+" + command +
									"\\b.*");
					if (same) {
						error(at, Said.Kind.ONLY_ONE_ANNOTATION, command);
					} else {
						error(at, Said.Kind.ONLY_COMMENTS, command,
								directive.name(), here.line());
					}
					return null;
				}
				String code = next.code();
				found = single && !code.isBlank() && found == 0 ? l : found;
				text.append(code).append('\n');
				if (single ? found > 0 : code.indexOf(';') > -1 ||
						code.indexOf('{') > -1) {
					break;
				}
			}
			return text.toString();
		}

		private Declaration declaration(String text, SourceLocation at) {
			List<String> tokens = new ArrayList<>();
			for (Matcher m = TOKEN.matcher(text); m.find(); ) {
				tokens.add(m.group());
			}
			tokens.addAll(Collections.nCopies(4, ""));
			int i = 0;
			String first = tokens.get(0);
			if (first.isEmpty()) {
				error(at, Said.Kind.INPUT_NEXT_LINE);
				return null;
			} else if (first.equals("layout")) {
				error(at, Said.Kind.NO_LAYOUT);
				return null;
			} else if (!first.equals("uniform")) {
				error(at, Said.Kind.NOT_A_UNIFORM,
							first);
				return null;
			}
			if (PRECISIONS.contains(tokens.get(++i))) {
				++i;
			}
			String type = tokens.get(i++);
			if (type.equals("struct")) {
				error(at, Said.Kind.NO_STRUCT);
				return null;
			} else if (!SAMPLER_TYPES.containsKey(type)) {
				error(at, Said.Kind.NEEDS_SAMPLER,
							type);
				return null;
			}
			String name = tokens.get(i++);
			String end = tokens.get(i);
			if (!Character.isJavaIdentifierStart(
					name.isEmpty() ? ' ' : name.charAt(0))) {
				error(at, Said.Kind.EXPECTED_NAME,
							type);
			} else if (end.equals("[")) {
				error(at, Said.Kind.NO_ARRAY);
			} else if (end.equals(",")) {
				error(at, Said.Kind.ONE_UNIFORM);
			} else if (!end.equals(";")) {
				error(at, Said.Kind.EXPECTED_SEMICOLON,
							name);
			} else {
				return new Declaration(type, name);
			}
			return null;
		}

		private void error(SourceLocation at, Said.Kind kind,
				Object... values) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, Said.of(kind, values),
					at.file(), at.line()));
		}
	}
}
