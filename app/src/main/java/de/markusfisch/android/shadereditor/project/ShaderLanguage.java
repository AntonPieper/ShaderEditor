package de.markusfisch.android.shadereditor.project;

import java.util.Locale;

import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * What a text file is written in, from its name: the one place where a
 * file name's ending has meaning. An unlisted name is GLSL. The place
 * that names a file says what it is, and the ending is only what an
 * input takes it as that does not say. Other shading languages are
 * listed as not run, so a file so named does not mean GLSL unless an
 * input says so, and a version that runs one adds it without changing
 * what a project of today means. The pass graph, preparation and an open
 * project know no shading language themselves; they ask here.
 */
public enum ShaderLanguage {
	GLSL,
	/** A shading language this version does not run. */
	UNSUPPORTED,
	JSON,
	MARKDOWN,
	/** Words only: no name is in the table as it, see {@link #shown}. */
	TEXT;

	/** What a tap on a file of the list does with it. */
	public enum TapRule {
		RUNS,
		OPENS,
		/** Runs where its text defines what a shader starts at. */
		BY_MAIN
	}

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

	// The endings a file is read as text by, where its input does not
	// say what it is.
	private static final String[] TEXTS = {
			".txt", ".md", ".markdown", ".json", ".csv"};

	// The endings a tap runs whatever is in the file.
	private static final String[] PASSES = {".frag", ".fs", ".fsh"};

	/**
	 * What the editor takes a file as that nothing else was said of: its
	 * ending's language, plain words for the text endings, else GLSL.
	 */
	public static ShaderLanguage shown(String name) {
		ShaderLanguage listed = listed(name);
		return listed != null ? listed : textByDefault(name) ? TEXT : GLSL;
	}

	public static TapRule tapRule(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		for (String ending : PASSES) {
			if (lower.endsWith(ending)) {
				return TapRule.RUNS;
			}
		}
		return shown(name) == GLSL ? TapRule.BY_MAIN : TapRule.OPENS;
	}

	public static ShaderLanguage of(String name) {
		ShaderLanguage listed = listed(name);
		return listed != null ? listed : GLSL;
	}

	// Names no table lists that are not a shader's, whatever else is: a
	// licence, a sound and a picture.
	static boolean holdsNoShader(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return lower.equals("license") || isSoundName(name) ||
				FileKind.hint(name, null) == FileKind.PICTURE;
	}

	// Whether a file of this name is meant as a sound; what it is, its bytes
	// say.
	public static boolean isSoundName(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		return lower.endsWith(".wav") || lower.endsWith(".mp3") ||
				lower.endsWith(".ogg") || lower.endsWith(".m4a") ||
				lower.endsWith(".flac") || lower.endsWith(".opus") ||
				lower.endsWith(".oga") || lower.endsWith(".aac");
	}

	// Whether an input without as= reads the file as text; every other
	// place that names a file takes GLSL.
	static boolean textByDefault(String name) {
		String lower = name.toLowerCase(Locale.ROOT);
		for (String ending : TEXTS) {
			if (lower.endsWith(ending)) {
				return true;
			}
		}
		return false;
	}

	// Why a place that runs or draws file refuses it, for the user; null
	// for a name that is no other shading language's.
	Said refusal(ProjectPath file) {
		return this == UNSUPPORTED
				? Said.of(Said.Kind.OTHER_LANGUAGE, file.toString()) : null;
	}

	public boolean runs() {
		return this == GLSL;
	}

	PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins) {
		return pass(files, file, limits, builtins, false);
	}

	// vertex for the vertex shader of a pass.
	PassSource pass(ProjectFiles files, ProjectPath file,
			ProjectLimits limits, Builtins builtins, boolean vertex) {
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
		return Glsl.declaration(kind, name, false);
	}

	// Of a picture that holds exact numbers in format.
	String declaration(HostDirective.Format format, String name) {
		return Glsl.declaration(format.whole ? TextureKind.WHOLE
				: TextureKind.FLAT, name, true);
	}

	// Whether the version of pass has samplers of whole numbers.
	boolean readsWholeNumbers(PassSource pass) {
		return Glsl.readsWholeNumbers(pass);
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
