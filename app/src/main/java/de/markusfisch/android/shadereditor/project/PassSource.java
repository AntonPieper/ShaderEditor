package de.markusfisch.android.shadereditor.project;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import de.markusfisch.android.shadereditor.project.HostDirective.Input;
import de.markusfisch.android.shadereditor.project.HostDirective.Target;

/**
 * A pass file as its language read it. Whatever the language, this is all
 * the pass graph learns of the text.
 *
 * @param lines      the lines the compiler gets, includes expanded and
 *                   host directives blanked
 * @param code       the lines without their comments
 * @param head       how many lines must stay first, as in
 *                   {@link RenderPlan.Program}
 * @param controls   what the author lets others turn, in order
 * @param target     null when there is none
 * @param said       what a line says of its outputs, by location
 * @param sound      the shader whose pixels are its sound, or null
 * @param ask        the pass that says what a tap asks for, or null
 * @param references paths that invalid directives name: not in inputs
 *                   nor the target, and still files the build depends on
 * @param unread     the first file named that cannot be read, or null
 * @param entryPoint whether the code has what could be an entry point;
 *                   the compiler judges whether it is one
 * @param shaderToyLine the line, from 1, of the file itself that defines
 *                   mainImage as Shadertoy's form does, 0 if none
 * @param outputs    its out variables, which an input reads by name;
 *                   none of a vertex shader
 * @param loop       the files it takes turns with, or null
 * @param draw       what a vertex shader draws, or null
 */
record PassSource(
		List<String> lines,
		List<String> code,
		SourceMap sourceMap,
		int head,
		List<Input> inputs,
		List<Control> controls,
		Target target,
		Map<Integer, HostDirective.Output> said,
		HostDirectives.Reference sound,
		HostDirectives.Reference ask,
		List<HostDirectives.Reference> references,
		List<ProjectDiagnostic> diagnostics,
		ProjectPath unread,
		boolean entryPoint,
		int shaderToyLine,
		List<PassOutputs.Output> outputs,
		HostDirective.Loop loop,
		HostDirective.Draw draw) {
	PassSource {
		lines = List.copyOf(lines);
		code = List.copyOf(code);
		inputs = List.copyOf(inputs);
		controls = List.copyOf(controls);
		references = List.copyOf(references);
		diagnostics = List.copyOf(diagnostics);
		outputs = List.copyOf(outputs);
		said = Collections.unmodifiableMap(new TreeMap<>(said));
	}

	/** Whether an out variable is a struct, as only a rule file has. */
	boolean writesStruct() {
		for (PassOutputs.Output output : outputs) {
			if (output.isStruct()) {
				return true;
			}
		}
		return false;
	}

	/** What the target holds at location; gl_FragColor is at 0. */
	HostDirective.Format format(int location) {
		HostDirective.Output own = said.get(location);
		return PassOutputs.format(outputs, location, own != null &&
				own.format() != null ? own.format()
				: HostDirective.Format.RGBA8);
	}
}
