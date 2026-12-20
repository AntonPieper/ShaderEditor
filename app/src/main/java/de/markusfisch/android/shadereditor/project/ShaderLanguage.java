package de.markusfisch.android.shadereditor.project;

import java.util.Locale;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * What a text file is written in, from its name: the one place where a
 * file name's ending has meaning. An unlisted name is GLSL. Other shading
 * languages are listed as not run, so a file so named never means GLSL,
 * and a version that runs one adds it without changing what a project of
 * today means. The pass graph, preparation and an open project know no
 * shading language themselves; they ask here.
 */
public enum ShaderLanguage {
	GLSL(null),
	/** A shading language this version does not run. */
	UNSUPPORTED(null),
	JSON("JSON"),
	MARKDOWN("Markdown");

	private record Row(String ending, ShaderLanguage language) {
	}

	// Endings compare without regard to case.
	private static final Row[] TABLE = {
			new Row(".frag", GLSL),
			new Row(".glsl", GLSL),
			new Row(".fs", GLSL),
			new Row(".fsh", GLSL),
			new Row(".wgsl", UNSUPPORTED),
			new Row(".agsl", UNSUPPORTED),
			new Row(".sksl", UNSUPPORTED),
			new Row(".hlsl", UNSUPPORTED),
			new Row(".slang", UNSUPPORTED),
			new Row(".json", JSON),
			new Row(".md", MARKDOWN),
			new Row(".markdown", MARKDOWN),
	};

	/** The ending a new shader that runs or is a pass is named with. */
	public static final String PASS = ".frag";
	/** The ending code that is meant to be included is named with. */
	public static final String INCLUDE = ".glsl";

	// The name of a language that is no shader, or null.
	private final String noun;

	ShaderLanguage(String noun) {
		this.noun = noun;
	}

	public static ShaderLanguage of(String name) {
		ShaderLanguage listed = listed(name);
		return listed != null ? listed : GLSL;
	}

	// For the user; null when this version runs the language.
	String refusal(ProjectPath file) {
		if (this == GLSL) {
			return null;
		} else if (noun != null) {
			return file + " is named as " + noun + ", which is not a " +
					"shader; rename it if it is GLSL";
		}
		return file + " is named as a shader in another language than " +
				"GLSL, which ShaderEditor does not run; rename it if it " +
				"is GLSL";
	}

	public boolean runs() {
		return this == GLSL;
	}

	// Only for a language that runs.
	PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins) {
		if (this != GLSL) {
			throw new IllegalStateException(refusal(file));
		}
		return Glsl.pass(files, file, limits, builtins);
	}

	/** Return what a file must define to run, as a message names it. */
	String entryPoint() {
		return Glsl.ENTRY_POINT;
	}

	// The compiled line that declares a uniform the code uses, or 0.
	int lineOfUsed(PassSource source, String uniform) {
		return Glsl.lineOfUsed(source.code(), uniform);
	}

	// As a message quotes it.
	String declaration(TextureKind kind, String name) {
		return Glsl.declaration(kind, name);
	}

	/** Return the type of that declaration alone. */
	String type(TextureKind kind) {
		return HostDirectives.keyword(kind);
	}

	// null when the table lists none: such a name is usually a shader's,
	// which an icon or an offer to open a file may go by.
	public static ShaderLanguage listed(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		for (Row row : TABLE) {
			if (lower.endsWith(row.ending())) {
				return row.language();
			}
		}
		return null;
	}
}
