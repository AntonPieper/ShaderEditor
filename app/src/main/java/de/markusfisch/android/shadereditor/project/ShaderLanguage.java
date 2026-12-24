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
	/**
	 * The ending of the vertex shader of a pass beside it: X.vert of
	 * X.frag.
	 */
	public static final String VERTEX = ".vert";
	/**
	 * X.vert of the pass X.frag, by the name alone, whether it is there
	 * or not; null for a name that is not a pass's. The two endings are
	 * spelled so, in small letters: any other file belongs to no pass.
	 */
	public static String vertexOf(String pass) {
		return pass.endsWith(PASS)
				? pass.substring(0, pass.length() - PASS.length()) + VERTEX
				: null;
	}

	/** X.frag of the vertex shader X.vert, by the name alone; else null. */
	public static String passOf(String vertex) {
		return vertex.endsWith(VERTEX)
				? vertex.substring(0, vertex.length() - VERTEX.length()) + PASS
				: null;
	}

	/**
	 * The other of X.frag and X.vert, which belong together by their name,
	 * whether it is there or not; null for any other file.
	 */
	public static ProjectPath besideOf(ProjectPath file) {
		String name = file.toString();
		String other = vertexOf(name) != null ? vertexOf(name) : passOf(name);
		return other != null ? ProjectPath.parse(other).value() : null;
	}

	/**
	 * The file that stands for file among the passes: for the vertex
	 * shader X.vert X.frag, whether it is there or not; else itself.
	 */
	public static ProjectPath passFile(ProjectPath file) {
		String pass = passOf(file.toString());
		return pass != null ? ProjectPath.parse(pass).value() : file;
	}

	/** The ending code that is meant to be included is named with. */
	public static final String INCLUDE = ".glsl";

	/**
	 * Whether a text in it can change the picture, which then stands
	 * behind it; any other text stands on an opaque ground.
	 */
	public boolean changesPicture() {
		return this == GLSL || this == JSON;
	}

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
		return pass(files, file, limits, builtins, false);
	}

	// vertex for the vertex shader of a pass.
	PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins, boolean vertex) {
		if (this != GLSL) {
			throw new IllegalStateException(refusal(file));
		}
		return Glsl.pass(files, file, limits, builtins, vertex);
	}

	/** Return what a file must define to run, as a message names it. */
	String entryPoint() {
		return Glsl.ENTRY_POINT;
	}

	// A host directive of command, as a message quotes it.
	String directive(String command) {
		return Glsl.directive(command);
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
