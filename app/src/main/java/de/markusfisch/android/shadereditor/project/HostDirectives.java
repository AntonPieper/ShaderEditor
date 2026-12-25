package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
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
 * @param ask         the pass that says what a tap asks for, or null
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
		Reference ask,
		List<Reference> references,
		HostDirective.Loop loop,
		HostDirective.Draw draw,
		List<ProjectDiagnostic> diagnostics) {
	/** A path named on a 1-based line of file. */
	public record Reference(ProjectPath path, ProjectPath file, int line) {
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
	private static final Set<String> PRECISIONS = Set.of(
			"lowp", "mediump", "highp");
	private static final Pattern TOKEN = Pattern.compile(
			"[A-Za-z_][A-Za-z0-9_]*|\\S");
	private static final String SHAPE =
			"write it as: uniform sampler2D name;";
	/** How what a rule writes is read, as messages show it. */
	static final String BLOCK = "uniform Now { Hero hero; };";

	public HostDirectives {
		lines = List.copyOf(lines);
		inputs = List.copyOf(inputs);
		controls = List.copyOf(controls);
		references = List.copyOf(references);
		outputs = List.copyOf(outputs);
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
				parser.target, parser.outputs, parser.sound, parser.ask,
				parser.references, parser.loop, parser.draw, diagnostics);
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

	private static final class Parser {
		private final List<SourceAssembly.Line> source;
		private final Builtins builtins;
		private final List<String> lines;
		private final List<Input> inputs = new ArrayList<>();
		private final Map<Control.Key, Control> controls =
				new LinkedHashMap<>();
		private final List<Reference> references = new ArrayList<>();
		private final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		private int found;
		private Target target;
		private int targetLine;
		private final List<OutputLine> outputs = new ArrayList<>();
		private Reference sound;
		private Reference ask;
		private HostDirective.Loop loop;
		private HostDirective.Draw draw;
		private int drawLine;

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
					error(at, "#pragma se cannot be continued with \\, " +
							"write the host directive on one line");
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
				// Both stand at a declaration, wherever that is.
				boolean attached = control || output;
				if (here.blockComment()) {
					error(at, "Block comments are not allowed on a line " +
							"with a host directive, use a trailing // comment");
				} else if (at.includedFrom() != null && !attached) {
					error(at, "Host directives are not allowed in included " +
							"files (included from " + at.includedFrom() +
							"), write them in the shader that includes " +
							"this file and pass samplers as parameters");
				} else if (directive.depth() > (attached &&
						at.includedFrom() != null && here.guarded() ? 1 : 0) &&
						!(output && above(line) > 0)) {
					error(at, "Host directives are not allowed inside " +
							"#if, #ifdef or #ifndef, move it outside the " +
							"conditional block" + (control ? " (a control " +
							"may stand in the guard of an included file)"
							: output ? " or right above its out variable"
							: ""));
				} else if (apply(parsed, line, at)) {
					continue;
				}
				for (ProjectPath path : parsed.paths()) {
					references.add(new Reference(path, at.file(), at.line()));
				}
			}
			checkCharacters();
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
								String.format(Locale.ROOT,
										"Character %s (U+%04X) outside a " +
												"comment is " + (tail > -1 &&
												c >= tail
												? "left out, so that the " +
														"line goes on behind " +
														"its backslash: "
												: "read as a space: ") +
												"shader compilers read only " +
												"ASCII code; replace it",
										new String(Character.toChars(
												character)), character),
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
					error(at, "Only one #pragma se pass per file, merge " +
							"it into the one on line " + targetLine);
					return false;
				}
				targetLine = at.line();
				target = directive.target();
			} else if (directive.command() == HostDirective.Command.DRAW) {
				if (drawLine > 0) {
					error(at, "Only one #pragma se draw per file, merge it " +
							"into the one on line " + drawLine);
					return false;
				}
				drawLine = at.line();
				draw = directive.draw();
			}
			diagnostics.addAll(directive.diagnostics());
			if (directive.command() == HostDirective.Command.SOUND) {
				if (sound != null) {
					error(at, "Only one #pragma se sound, remove this one " +
							"or the one on line " + sound.line());
				} else if (directive.diagnostics().isEmpty()) {
					sound = new Reference(directive.paths().get(0), at.file(),
							at.line());
					return true;
				}
				return false;
			}
			if (directive.command() == HostDirective.Command.ASK) {
				if (ask != null) {
					error(at, "Only one #pragma se ask, remove this one " +
							"or the one on line " + ask.line());
				} else if (directive.diagnostics().isEmpty()) {
					ask = new Reference(directive.paths().get(0), at.file(),
							at.line());
					return true;
				}
				return false;
			}
			if (directive.loop() != null) {
				if (loop != null) {
					error(at, "Only one #pragma se loop per file, a file is " +
							"in one loop; merge it into the one on line " +
							loop.line());
				} else {
					loop = directive.loop();
				}
				return true;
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
					ControlDeclaration.SHAPE, true);
			if (text != null && found == 0) {
				error(at, "#pragma se control needs a declaration on the " +
						"next line, " + ControlDeclaration.SHAPE);
			}
			int next = found;
			Control control = null;
			if (next > 0 && text != null) {
				SourceAssembly.Line declaration = source.get(next - 1);
				control = ControlDeclaration.read(pragma, at,
						declaration.code(), declaration.at(), diagnostics);
			}
			Control seen = control != null ? controls.get(control.key()) : null;
			if (seen != null && seen.line() != control.line()) {
				error(source.get(next - 1).at(), control.constant() + " is " +
						"declared as a control on line " + seen.line() +
						" of the same file already");
				return false;
			} else if (control != null && seen == null) {
				controls.put(control.key(), control);
			}
			return control != null;
		}

		private boolean input(Input parsed, boolean valid, int line,
				SourceLocation at) {
			String text = attach(line, at, "input", SHAPE, false);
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
			if (type.isEmpty()) {
				return values(parsed, name, at);
			}
			if (parsed.wrapS() != null && type.equals("samplerCube")) {
				error(at, "wrap= does not apply to samplerCube, remove it");
			}
			// Whether the file is a picture or a pass narrows this once
			// it is read.
			if (source != null && type.equals("samplerExternalOES")) {
				error(at, "A file is read as sampler2D, samplerCube or, " +
						"a pass of whole numbers, usampler2D, not " + type);
			}
			boolean self = HostDirective.SELF.equals(word);
			if (self ? !type.equals("sampler2D") && !type.equals("usampler2D")
					: word != null && !type.equals("sampler2D")) {
				error(at, (self ? "A pass" : "The " + word) + " is read as " +
						"sampler2D, not " + type + ", write: uniform highp " +
						"sampler2D " + name + ";");
			}
			TextureKind texture = SAMPLER_TYPES.get(type);
			TextureKind sampler = builtins.samplers().get(name);
			if (word != null) {
				if (sampler != null && !(self &&
						sampler == TextureKind.FLAT)) {
					error(at, name + " is an engine sampler, rename the " +
							"uniform to bind " + (self ? word : "the " + word));
				}
			} else if (source == null && sampler != null &&
					sampler != texture && !(sampler == TextureKind.FLAT &&
					texture == TextureKind.WHOLE)) {
				// Whether backbuffer holds whole numbers is known with
				// the pass's target.
				String builtin = keyword(sampler);
				error(at, name + " is an engine sampler of type " + builtin +
						", declare it as uniform " + builtin + " " + name);
			} else if (source == null && sampler == null) {
				error(at, "Say what " + name + " reads: a file, #pragma se " +
						"input \"assets/" + name + ".png\", or this pass, " +
						"#pragma se input self frame=previous");
			} else if (source != null && sampler != null) {
				error(at, name + " is an engine sampler, rename the " +
						"uniform to bind " + source);
			}
			if (diagnostics.size() > errors) {
				return false;
			}
			inputs.add(new Input(parsed.file(), parsed.line(), name, texture,
					source, word, source == null && word == null &&
					sampler == TextureKind.FLAT ? HostDirective.Frame.PREVIOUS
					: parsed.frame(), parsed.min(), parsed.mag(),
					parsed.mipmap(), parsed.wrapS(), parsed.wrapT(),
					parsed.output()));
			return true;
		}

		// name is that of the struct in a block.
		private boolean values(Input parsed, String name, SourceLocation at) {
			String word = parsed.word();
			if (word != null && !HostDirective.SELF.equals(word)) {
				error(at, "The " + word + " is read as sampler2D, " + SHAPE);
			} else if (word == null && parsed.source() == null) {
				error(at, "Say which rule file writes " + name + ": " +
						"#pragma se input \"hero.vert\"");
			} else if (parsed.min() != null || parsed.mag() != null ||
					parsed.mipmap() != null || parsed.wrapS() != null ||
					parsed.wrapT() != null || parsed.output() != null) {
				error(at, "What a rule file writes is read as it is, only " +
						"frame=previous applies to it; remove the rest");
			} else if (builtins.names().contains(name)) {
				error(at, name + " is a uniform of the engine, give the " +
						"values another name");
			} else {
				inputs.add(new Input(parsed.file(), parsed.line(), name,
						TextureKind.VALUES, parsed.source(), word,
						parsed.frame(), null, null, null, null, null, null));
				return true;
			}
			return false;
		}

		// The code that follows the pragma of command, where only comments
		// and blank lines may stand between: up to the ';' of an input's
		// declaration, or the first line of code when single. Null after
		// an error; "" when nothing follows. found is where it starts.
		private String attach(int line, SourceLocation at, String command,
				String shape, boolean single) {
			StringBuilder text = new StringBuilder();
			found = 0;
			for (int l = line + 1; l <= source.size(); ++l) {
				SourceAssembly.Line next = source.get(l - 1);
				SourceLocation here = next.at();
				if (here.isGenerated()) {
					continue;
				} else if (next.boundary()) {
					error(at, "The declaration after #pragma se " + command +
							" must follow it in the same file, with no " +
							"#include in between, " + shape);
					return null;
				}
				PreprocessorScan.Directive directive = next.directive();
				if (directive != null) {
					boolean same = directive.kind() ==
							PreprocessorScan.Kind.PRAGMA &&
							directive.argument().matches("se\\s+" + command +
									"\\b.*");
					error(at, same
							? "Only one #pragma se " + command + " may " +
							"annotate a declaration, remove one of them"
							: "Only comments may separate #pragma se " +
							command + " from its declaration, found #" +
							directive.name() + " on line " + here.line());
					return null;
				}
				String code = next.code();
				found = single && !code.isBlank() && found == 0 ? l : found;
				text.append(code).append('\n');
				// A block goes on to its closing brace.
				if (single ? found > 0 : text.indexOf("{") > -1
						? text.indexOf("}") > -1
						: code.indexOf(';') > -1) {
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
			tokens.addAll(Collections.nCopies(8, ""));
			int i = 0;
			String first = tokens.get(0);
			if (first.isEmpty()) {
				error(at, "#pragma se input needs a declaration on the " +
						"next line, " + SHAPE);
				return null;
			} else if (first.equals("layout")) {
				error(at, "Layout qualifiers are not supported on an " +
						"input declaration, " + SHAPE);
				return null;
			} else if (!first.equals("uniform")) {
				error(at, "#pragma se input must be followed by a direct " +
						"uniform declaration, not '" + first + "'; " +
						"macro-generated declarations are not supported, " +
						SHAPE);
				return null;
			}
			if (PRECISIONS.contains(tokens.get(++i))) {
				++i;
			}
			String type = tokens.get(i++);
			if (tokens.get(i).equals("{")) {
				// uniform Now { Hero hero; };
				if (tokens.get(i + 3).equals(";") &&
						tokens.get(i + 4).equals("}") &&
						tokens.get(i + 5).equals(";")) {
					return new Declaration("", tokens.get(i + 2));
				}
				error(at, "A block that is an input holds what one rule " +
						"file writes and nothing else, write it as: " + BLOCK);
				return null;
			}
			if (type.equals("struct")) {
				error(at, "Struct uniforms cannot be inputs, " + SHAPE);
				return null;
			} else if (!SAMPLER_TYPES.containsKey(type)) {
				error(at, "An input needs a sampler2D or samplerCube " +
						"uniform, not '" + type + "', " + SHAPE);
				return null;
			}
			String name = tokens.get(i++);
			String end = tokens.get(i);
			if (!Character.isJavaIdentifierStart(
					name.isEmpty() ? ' ' : name.charAt(0))) {
				error(at, "Expected a uniform name after " + type + ", " +
						SHAPE);
			} else if (end.equals("[")) {
				error(at, "Array uniforms cannot be inputs, declare one " +
						"uniform per input, " + SHAPE);
			} else if (end.equals(",")) {
				error(at, "An input annotates exactly one uniform, split " +
						"the comma-separated declaration, " + SHAPE);
			} else if (!end.equals(";")) {
				error(at, "Expected ';' after uniform " + name + ", " +
						SHAPE);
			} else {
				return new Declaration(type, name);
			}
			return null;
		}

		private void error(SourceLocation at, String message) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR, message, at.file(),
					at.line()));
		}
	}
}
