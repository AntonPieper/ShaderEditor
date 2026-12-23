package de.markusfisch.android.shadereditor.project;

import java.util.List;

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
 * @param sound      the shader whose pixels are its sound, or null
 * @param references paths that invalid directives name: not in inputs
 *                   nor the target, and still files the build depends on
 * @param unread     the first file named that cannot be read, or null
 * @param entryPoint whether the code has what could be an entry point;
 *                   the compiler judges whether it is one
 * @param shaderToyLine the line, from 1, of the file itself that defines
 *                   mainImage as Shadertoy's form does, 0 if none
 * @param outputs    its out variables, which an input reads by name;
 *                   none of a vertex shader
 * @param outputFormats what the text says of the formats of single ones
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
		HostDirectives.Reference sound,
		List<HostDirectives.Reference> references,
		List<ProjectDiagnostic> diagnostics,
		ProjectPath unread,
		boolean entryPoint,
		int shaderToyLine,
		List<PassOutputs.Output> outputs,
		List<HostDirectives.OutputFormat> outputFormats,
		HostDirective.Draw draw) {
	PassSource {
		lines = List.copyOf(lines);
		code = List.copyOf(code);
		inputs = List.copyOf(inputs);
		controls = List.copyOf(controls);
		references = List.copyOf(references);
		diagnostics = List.copyOf(diagnostics);
		outputs = List.copyOf(outputs);
		outputFormats = List.copyOf(outputFormats);
	}
}
