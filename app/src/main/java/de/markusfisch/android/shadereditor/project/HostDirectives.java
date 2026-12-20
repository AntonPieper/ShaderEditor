package de.markusfisch.android.shadereditor.project;

import java.util.ArrayList;
import java.util.Collections;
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
 * @param sound       the shader whose pixels are the sound, or null
 * @param inputs      attached to their declarations, in order
 * @param references  paths that invalid directives name: not in inputs
 *                    nor the target, and still files the build depends on
 * @param diagnostics assembly diagnostics followed by directive ones
 */
public record HostDirectives(
		List<String> lines,
		SourceMap sourceMap,
		List<Input> inputs,
		Target target,
		Reference sound,
		List<Reference> references,
		List<ProjectDiagnostic> diagnostics) {
	/** A path named on a 1-based line of file. */
	public record Reference(ProjectPath path, ProjectPath file, int line) {
	}

	// The GLSL types an input can be declared with.
	private static final Map<String, TextureKind> SAMPLER_TYPES = Map.of(
			"sampler2D", TextureKind.FLAT,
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

	public HostDirectives {
		lines = List.copyOf(lines);
		inputs = List.copyOf(inputs);
		references = List.copyOf(references);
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
				parser.inputs, parser.target, parser.sound,
				parser.references, diagnostics);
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
		private final List<Reference> references = new ArrayList<>();
		private final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		private Target target;
		private int targetLine;
		private Reference sound;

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
				if (here.blockComment()) {
					error(at, "Block comments are not allowed on a line " +
							"with a host directive, use a trailing // comment");
				} else if (at.includedFrom() != null) {
					error(at, "Host directives are not allowed in included " +
							"files (included from " + at.includedFrom() +
							"), write them in the shader that includes " +
							"this file and pass samplers as parameters");
				} else if (directive.depth() > 0) {
					error(at, "Host directives are not allowed inside " +
							"#if, #ifdef or #ifndef, move it outside the " +
							"conditional block");
				} else if (apply(parsed, line, at)) {
					continue;
				}
				if (parsed.path() != null) {
					references.add(new Reference(parsed.path(), at.file(),
							at.line()));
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

		// Return whether the directive became an input or the target.
		private boolean apply(HostDirective directive, int line,
				SourceLocation at) {
			if (directive.command() == HostDirective.Command.TARGET) {
				if (targetLine > 0) {
					error(at, "Only one #pragma se target per file, merge " +
							"it into the one on line " + targetLine);
					return false;
				}
				targetLine = at.line();
				target = directive.target();
			}
			diagnostics.addAll(directive.diagnostics());
			if (directive.command() == HostDirective.Command.SOUND) {
				if (sound != null) {
					error(at, "Only one #pragma se sound, remove this one " +
							"or the one on line " + sound.line());
				} else if (directive.diagnostics().isEmpty()) {
					sound = new Reference(directive.path(), at.file(),
							at.line());
					return true;
				}
				return false;
			}
			if (directive.command() == HostDirective.Command.INPUT &&
					directive.input() != null) {
				return input(directive.input(),
						directive.diagnostics().isEmpty(), line, at);
			}
			return directive.target() != null;
		}

		private boolean input(Input parsed, boolean valid, int line,
				SourceLocation at) {
			Declaration declaration = attach(line, at);
			if (declaration == null || !valid) {
				return false;
			}
			int errors = diagnostics.size();
			String type = declaration.type;
			String name = declaration.name;
			ProjectPath source = parsed.source();
			String word = parsed.word();
			if (parsed.wrapS() != null && type.equals("samplerCube")) {
				error(at, "wrap= does not apply to samplerCube, remove it");
			}
			// Whether the file is a picture or a pass narrows this once
			// it is read.
			if (source != null && !type.equals("sampler2D") &&
					!type.equals("samplerCube")) {
				error(at, "A file is read as sampler2D or samplerCube, " +
						"not " + type);
			}
			if (word != null && !type.equals("sampler2D")) {
				error(at, "The " + word + " is read as sampler2D, not " +
						type + ", write: uniform highp sampler2D " + name +
						";");
			}
			TextureKind texture = SAMPLER_TYPES.get(type);
			TextureKind sampler = builtins.samplers().get(name);
			if (word != null) {
				if (builtins.names().contains(name)) {
					error(at, name + " is reserved for a builtin uniform, " +
							"rename the uniform to bind the " + word);
				}
			} else if (source == null && sampler != null && sampler != texture) {
				String builtin = keyword(sampler);
				error(at, name + " is an engine sampler of type " + builtin +
						", declare it as uniform " + builtin + " " + name);
			} else if (source == null && sampler == null) {
				error(at, name + " is not an engine sampler, add a path " +
						"such as #pragma se input \"assets/" + name +
						".png\"");
			} else if (source != null && builtins.names().contains(name)) {
				error(at, name + " is reserved for a builtin uniform, " +
						"rename the uniform to bind " + source);
			}
			if (diagnostics.size() > errors) {
				return false;
			}
			inputs.add(new Input(parsed.file(), parsed.line(), name, texture,
					source, word, parsed.frame(), parsed.min(), parsed.mag(),
					parsed.mipmap(), parsed.wrapS(), parsed.wrapT()));
			return true;
		}

		private Declaration attach(int line, SourceLocation at) {
			StringBuilder text = new StringBuilder();
			for (int l = line + 1; l <= source.size(); ++l) {
				SourceAssembly.Line next = source.get(l - 1);
				SourceLocation here = next.at();
				if (here.isGenerated()) {
					continue;
				} else if (next.boundary()) {
					error(at, "The declaration after #pragma se input must " +
							"follow it in the same file, with no #include " +
							"in between, " + SHAPE);
					return null;
				}
				PreprocessorScan.Directive directive = next.directive();
				if (directive != null) {
					boolean input = directive.kind() ==
							PreprocessorScan.Kind.PRAGMA &&
							directive.argument().matches("se\\s+input\\b.*");
					error(at, input
							? "Only one #pragma se input may annotate a " +
									"declaration, remove one of them"
							: "Only comments may separate #pragma se input " +
									"from its declaration, found #" +
									directive.name() + " on line " +
									here.line());
					return null;
				}
				String code = next.code();
				text.append(code).append('\n');
				if (code.indexOf(';') > -1 || code.indexOf('{') > -1) {
					break;
				}
			}
			return declaration(text.toString(), at);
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
