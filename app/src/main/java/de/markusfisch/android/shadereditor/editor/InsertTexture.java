package de.markusfisch.android.shadereditor.editor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.opengl.ExrFile;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.FileRole;
import de.markusfisch.android.shadereditor.project.HalfUpdate;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ListWords;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.SourceLocation;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.tree.RawLine;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * The two lines that make an image a texture of a shader (UX 4): the
 * directive that reads it, with its path from the shader's folder,
 * and a sampler of a name the shader does not use yet, from the
 * image's name. They are added only to a shader that runs and can be
 * changed, and that does not read the image yet.
 */
public final class InsertTexture {
	/** The lines to add, and the name of the sampler they declare. */
	public record Lines(String statement, String name) {
		/** The same for an image that starts with head, null unknown. */
		public Lines reading(byte[] head) {
			return head != null && FileKind.EXR.equals(FileKind.picture(head))
					? new Lines(exact(statement, ExrFile.isWhole(head)), name)
					: this;
		}
	}

	/**
	 * The statement of an image of exact numbers: without highp GLSL makes
	 * the sampler lowp.
	 */
	public static String exact(String statement, boolean whole) {
		return statement.replace("\nuniform sampler2D ",
				"\nuniform highp " + (whole ? "usampler2D " : "sampler2D "));
	}

	/**
	 * The file in the editor, as Add to shader asks: its path from
	 * the root, its text, its language, whether its text defines what
	 * it starts at as its project knows (null while that is not
	 * known), and whether the running shader includes it. Whether its
	 * folder can be changed is not asked: lines added there stay in
	 * memory as typed ones do.
	 */
	public record Target(ProjectPath path, Text text,
			ShaderLanguage language, Boolean runs, boolean included) {
		public static Target of(OpenProject project, ProjectPath path,
				String text) {
			return of(project, path, Text.of(text));
		}

		/** The file at path of project, whose text is text now. */
		public static Target of(OpenProject project, ProjectPath path,
				Text text) {
			OpenProject.Runs runs = project.runs(path);
			// Included by what runs: never the target.
			boolean included = false;
			for (OpenProject.Used use : project.used()) {
				included |= use.path().equals(path) && use.role() != null &&
						use.role().kind() == FileRole.Kind.INCLUDE;
			}
			return new Target(path, text, project.language(path),
					runs == OpenProject.Runs.UNKNOWN
							? null
							: runs == OpenProject.Runs.YES,
					included);
		}

		/** Where the paths in its text start. */
		public ProjectPath place() {
			return HalfUpdate.place(path);
		}

		/**
		 * Whether it can read a texture: a GLSL file that runs, and no
		 * include. While it is not known whether it runs, its name
		 * decides.
		 */
		public boolean isShader() {
			return language == ShaderLanguage.GLSL && !included &&
					!Boolean.FALSE.equals(runs) &&
					(runs != null || !path.getFileName()
							.toLowerCase(Locale.ROOT)
							.endsWith(ShaderLanguage.INCLUDE));
		}
	}

	// Words a sampler cannot be named, besides what the text uses: the
	// keywords and reserved words of GLSL ES 1.00 and 3.00, and the
	// functions that read a texture.
	private static final Set<String> RESERVED = Set.of(
			"attribute", "const", "uniform", "varying", "break", "continue",
			"do", "for", "while", "if", "else", "in", "out", "inout", "float",
			"int", "void", "bool", "true", "false", "lowp", "mediump", "highp",
			"precision", "invariant", "discard", "return", "mat2", "mat3",
			"mat4", "vec2", "vec3", "vec4", "ivec2", "ivec3", "ivec4", "bvec2",
			"bvec3", "bvec4", "sampler2D", "samplerCube", "struct", "asm",
			"class", "union", "enum", "typedef", "template", "this", "packed",
			"goto", "switch", "default", "inline", "noinline", "volatile",
			"public", "static", "extern", "external", "interface", "flat",
			"long", "short", "double", "half", "fixed", "unsigned", "superp",
			"input", "output", "hvec2", "hvec3", "hvec4", "dvec2", "dvec3",
			"dvec4", "fvec2", "fvec3", "fvec4", "sampler1D", "sampler3D",
			"sampler1DShadow", "sampler2DShadow", "sampler2DRect",
			"sampler3DRect", "sampler2DRectShadow", "sizeof", "cast",
			"namespace", "using", "layout", "centroid", "smooth", "case",
			"uint", "uvec2", "uvec3", "uvec4", "mat2x2", "mat2x3", "mat2x4",
			"mat3x2", "mat3x3", "mat3x4", "mat4x2", "mat4x3", "mat4x4",
			"samplerCubeShadow", "sampler2DArray", "sampler2DArrayShadow",
			"isampler2D", "isampler3D", "isamplerCube", "isampler2DArray",
			"usampler2D", "usampler3D", "usamplerCube", "usampler2DArray",
			"coherent", "restrict", "readonly", "writeonly", "resource",
			"atomic_uint", "noperspective", "patch", "sample", "subroutine",
			"common", "partition", "active", "filter", "image1D", "image2D",
			"image3D", "imageCube", "iimage1D", "iimage2D", "iimage3D",
			"iimageCube", "uimage1D", "uimage2D", "uimage3D", "uimageCube",
			"image1DArray", "image2DArray", "iimage1DArray", "iimage2DArray",
			"uimage1DArray", "uimage2DArray", "imageBuffer", "iimageBuffer",
			"uimageBuffer", "sampler1DArray", "sampler1DArrayShadow",
			"isampler1D", "isampler1DArray", "usampler1D", "usampler1DArray",
			"isampler2DRect", "usampler2DRect", "samplerBuffer",
			"isamplerBuffer", "usamplerBuffer", "sampler2DMS", "isampler2DMS",
			"usampler2DMS", "sampler2DMSArray", "isampler2DMSArray",
			"usampler2DMSArray", "texture", "texture2D", "texture2DProj",
			"texture2DLod", "textureCube", "textureLod", "textureSize",
			"texelFetch", "main");

	/** Whether Add to shader is offered, and else why not. */
	public enum Offer {
		/** The two lines can be added to the file in the editor. */
		OFFERED,
		/** Nothing of the image's folder is in the editor. */
		NO_SHADER_HERE,
		/**
		 * The file in the editor is of the folder but no shader: no
		 * GLSL, no file that runs, or one the running shader includes.
		 */
		NOT_A_SHADER,
		/** The shader in the editor reads the image already. */
		READS_ALREADY,
		/**
		 * The editor shows another file than when the offer was made,
		 * as after an import that opened its shader.
		 */
		ANOTHER_FILE
	}

	private InsertTexture() {
	}

	/**
	 * Whether the two lines that read image, a path from the root, may
	 * be added to target, the file in the editor, null for none or a
	 * file of another folder: only to a GLSL file that runs, as a
	 * directive may stand only there (SPEC 2.1, 3.1), no JSON, no
	 * Markdown, never an include, also one that defines main, when the
	 * running shader includes it; only where it can be changed; and
	 * not where the file reads the image already. Where its project
	 * does not know yet whether it runs, its name decides.
	 */
	public static Offer offer(Target target, ProjectPath image) {
		if (target == null) {
			return Offer.NO_SHADER_HERE;
		} else if (!target.isShader()) {
			return Offer.NOT_A_SHADER;
		} else if (inputs(
				target.text(), target.place()).contains(image)) {
			return Offer.READS_ALREADY;
		}
		return Offer.OFFERED;
	}

	/**
	 * Whether the lines offered for opened may be added when Insert is
	 * pressed, to now, the file in the editor then: only to the same
	 * file, and only where the rule still offers them, for its text now.
	 */
	public static Offer atInsert(Target opened, Target now,
			ProjectPath image) {
		if (opened == null || now == null ||
				!opened.path().equals(now.path())) {
			return Offer.ANOTHER_FILE;
		}
		return offer(now, image);
	}

	/**
	 * Whether statement goes in as it is, as it reads a word; else the
	 * files of the app it reads are written beside the file first.
	 */
	public static boolean readsAWord(String statement) {
		Read read = firstRead(statement, ProjectPath.parse("a").value());
		return read != null && read.word() != null;
	}

	/**
	 * The line of text, of the file at edited, whose
	 * {@code #pragma se input} reads what the one statement starts with
	 * does, the same file or word, whatever its options; 0 for none.
	 */
	public static int readAlready(String statement, String text,
			ProjectPath edited) {
		Read asked = firstRead(statement, edited);
		if (asked == null) {
			return 0;
		}
		for (Read read : reads(text, edited)) {
			if (read.sameSource(asked)) {
				return read.line();
			}
		}
		return 0;
	}

	private static final Pattern NAMED = Pattern.compile(
			"\\buniform\\s+(?:(?:lowp|mediump|highp)\\s+)?sampler2D\\s+(" +
					String.join("|", ListWords.SAMPLES) + ")\\s*;");

	// A #pragma se input outside comments: its line and what it reads.
	private record Read(int line, ProjectPath path, String word) {
		boolean sameSource(Read other) {
			return path != null ? path.equals(other.path)
					: word != null && word.equals(other.word);
		}
	}

	private static Read firstRead(String statement, ProjectPath edited) {
		List<Read> reads = reads(statement, edited);
		return reads.isEmpty() ? null : reads.get(0);
	}

	private static List<Read> reads(String text, ProjectPath edited) {
		List<Read> reads = new ArrayList<>();
		PreprocessorScan scan = PreprocessorScan.scan(
				SourceText.lines(text), edited);
		for (PreprocessorScan.Directive pragma : scan.directives()) {
			String argument = pragma.argument();
			if (pragma.kind() != PreprocessorScan.Kind.PRAGMA ||
					!HostDirective.isHostPragma(argument)) {
				continue;
			}
			HostDirective.Input input = HostDirective.parse(argument,
					new SourceLocation(edited, pragma.line(), null)).input();
			if (input != null && (input.source() != null ||
					input.word() != null)) {
				reads.add(new Read(pragma.line(), input.source(),
						input.word()));
			}
		}
		// A uniform of an engine's name reads it without a line.
		for (int i = 0; i < scan.code().size(); ++i) {
			Matcher named = NAMED.matcher(scan.code().get(i));
			if (named.find()) {
				reads.add(new Read(i + 1, null, named.group(1)));
			}
		}
		return reads;
	}

	/**
	 * Whether text, of the file at edited, reads image, both paths from
	 * the root, with a {@code #pragma se input} outside comments.
	 */
	public static boolean reads(String text, ProjectPath edited,
			ProjectPath image) {
		return inputs(text, edited, false).contains(image);
	}

	/**
	 * The files text, of the file at edited, reads, as paths from the
	 * root; sameFrame leaves out those read with frame=previous.
	 */
	public static Set<ProjectPath> inputs(String text, ProjectPath edited,
			boolean sameFrame) {
		return inputs(SourceText.lines(text), edited, sameFrame);
	}

	// Without a string of the whole text, as the main thread asks.
	public static Set<ProjectPath> inputs(Text text, ProjectPath edited) {
		List<String> lines = new ArrayList<>(text.lineCount());
		for (int i = 0; i < text.lineCount(); ++i) {
			lines.add(text.line(i));
		}
		return inputs(lines, edited, false);
	}

	private static Set<ProjectPath> inputs(List<String> lines,
			ProjectPath edited, boolean sameFrame) {
		Set<ProjectPath> inputs = new LinkedHashSet<>();
		for (PreprocessorScan.Directive pragma : PreprocessorScan.scan(
				lines, edited).directives()) {
			String argument = pragma.argument();
			if (pragma.kind() != PreprocessorScan.Kind.PRAGMA ||
					!HostDirective.isHostPragma(argument)) {
				continue;
			}
			HostDirective directive = HostDirective.parse(argument,
					new SourceLocation(edited, pragma.line(), null));
			if (directive.command() == HostDirective.Command.INPUT &&
					!directive.paths().isEmpty() && !(sameFrame &&
					directive.input() != null && (directive.input().frame() ==
					HostDirective.Frame.PREVIOUS ||
					// A text is read, not drawn.
					directive.input().readsText()))) {
				inputs.addAll(directive.paths());
			} else if (sameFrame && directive.target() != null &&
					directive.target().tiles() != null) {
				// Drawn before it as well.
				inputs.add(directive.target().tiles());
			}
		}
		return inputs;
	}

	/**
	 * The lines that make image, a path from the project's root, a
	 * texture of the file at edited, also from the root, whose text is
	 * text.
	 */
	public static Lines of(String text, String edited, String image) {
		return of(text, edited, image, false);
	}

	/**
	 * As above; previous reads the last frame of image, a shader, as that
	 * of the shader itself always is.
	 */
	public static Lines of(String text, String edited, String image,
			boolean previous) {
		String name = name(text, image);
		boolean self = ShaderLanguage.passFile(ProjectPath.of(image)).equals(
				ShaderLanguage.passFile(ProjectPath.of(edited)));
		return new Lines("#pragma se input " + (self ? HostDirective.SELF
				: "\"" + relative(edited, image) + "\"") +
				(previous || self ? " frame=previous" : "") +
				"\nuniform sampler2D " + name + ";", name);
	}

	/** As above for an image that is the strip of a cubemap (SPEC 4). */
	public static Lines ofCube(String text, String edited, String image) {
		Lines flat = of(text, edited, image);
		return new Lines(flat.statement().replace("\nuniform sampler2D ",
				"\nuniform samplerCube "), flat.name());
	}

	/**
	 * The lines that read image as name, which {@link #isFree} allows, with
	 * options in the directive; cube as {@link #ofCube}.
	 */
	public static Lines of(String edited, String image, boolean cube,
			String name, String options) {
		return new Lines("#pragma se input \"" + relative(edited, image) +
				"\"" + (options.isEmpty() ? "" : " " + options) +
				"\nuniform " + (cube ? "samplerCube " : "sampler2D ") + name +
				";", name);
	}

	/**
	 * Whether a sampler of text can be called name, a word of GLSL: it is
	 * not used, or used and waiting for this.
	 */
	public static boolean isFree(String text, String name) {
		return !used(text, name) || waits(text, name);
	}

	/**
	 * statement, directive lines then a declaration of a copy of the
	 * app, with the sampler named as {@link #name} says for text, the
	 * file as it is: the directive and the type are kept. Not changed
	 * where it has no such declaration.
	 */
	public static Lines named(String statement, String text) {
		Matcher path = Pattern.compile("\"([^\"\n]*)\"").matcher(statement);
		Matcher declaration = Pattern.compile(
				"(uniform\\s+(?:\\w+\\s+)?sampler(?:2D|Cube)\\s+)(\\w+)(\\s*;[^\\n]*)$")
				.matcher(statement);
		if (!declaration.find()) {
			return new Lines(statement, "");
		}
		// A name the text reads and declares nowhere is waiting for this.
		// Without a path, as for the microphone, the name asked is the
		// stem.
		String name = waits(text, declaration.group(2))
				? declaration.group(2)
				: name(text, path.find() ? path.group(1) : declaration.group(2));
		return new Lines(statement.substring(0, declaration.start()) +
				declaration.group(1) + name + declaration.group(3), name);
	}

	// Whether text reads name as a variable and nothing in it declares
	// it. What it calls may be a function of a file it includes.
	private static boolean waits(String text, String name) {
		if (!used(text, name)) {
			return false;
		}
		boolean read = false;
		for (ShaderTree.Reference at : ShaderTree.read(text)
				.references(name)) {
			if (at.meaning() == null || at.meaning().kind() !=
					ShaderTree.Meaning.Kind.NOT_DECLARED ||
					text.substring(at.end()).stripLeading()
							.startsWith("(")) {
				return false;
			}
			read = true;
		}
		return read;
	}

	/** The path of to as the file at from refers to it. */
	public static String relative(String from, String to) {
		List<String> base = new ArrayList<>(List.of(from.split("/")));
		base.remove(base.size() - 1);
		List<String> target = new ArrayList<>(List.of(to.split("/")));
		int same = 0;
		while (same < base.size() && same < target.size() - 1 &&
				base.get(same).equals(target.get(same))) {
			++same;
		}
		List<String> parts = new ArrayList<>(Collections.nCopies(
				base.size() - same, ".."));
		parts.addAll(target.subList(same, target.size()));
		return String.join("/", parts);
	}

	/**
	 * A sampler name from the image's file name that text does not use
	 * as a word yet: its letters, digits and underscores, starting
	 * with a letter, then 2, 3 and on where it is taken.
	 */
	public static String name(String text, String image) {
		String file = image.substring(image.lastIndexOf('/') + 1);
		int dot = file.lastIndexOf('.');
		String stem = dot > 0 ? file.substring(0, dot) : file;
		StringBuilder name = new StringBuilder();
		boolean upper = false;
		for (int i = 0; i < stem.length(); ++i) {
			char c = stem.charAt(i);
			if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
					(c >= '0' && c <= '9')) {
				name.append(upper && name.length() > 0
						? Character.toUpperCase(c)
						: c);
				upper = false;
			} else {
				// paper-grain.png is paperGrain.
				upper = true;
			}
		}
		if (name.length() == 0 || Character.isDigit(name.charAt(0))) {
			name.insert(0, "image");
		}
		name.setCharAt(0, Character.toLowerCase(name.charAt(0)));
		String base = name.toString();
		String candidate = base;
		for (int n = 2; used(text, candidate); ++n) {
			candidate = base + n;
		}
		return candidate;
	}

	// A word in a comment or the quoted path of a directive
	// is no use of a name.
	private static boolean used(String text, String name) {
		if (RESERVED.contains(name) ||
				name.toLowerCase(Locale.ROOT).startsWith("gl_")) {
			return true;
		}
		RawLine raw = new RawLine();
		int state = 0;
		for (String line : text.split("\n", -1)) {
			line = line.replace('\r', ' ');
			state = raw.read(line, state);
			for (int t = 0; t < raw.size(); ++t) {
				int kind = raw.kind(t);
				if (kind != RawLine.COMMENT && kind != RawLine.PATH &&
						raw.end(t) - raw.start(t) == name.length() &&
						line.startsWith(name, raw.start(t))) {
					return true;
				}
			}
		}
		return false;
	}
}
