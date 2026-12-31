package de.markusfisch.android.shadereditor.project;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One #pragma se input, se pass or se sound line parsed into values.
 * Only the directive's own text is checked here; a null option was not written.
 *
 * @param command null when it could not be read
 * @param input   the input options when the line could be read, also when
 *                diagnostics report a problem with them
 * @param control the control line when it could be read, also when
 *                diagnostics report a problem with it
 * @param target  null unless valid
 * @param output  null unless valid
 * @param draw    null unless valid
 * @param path    the file the line names as a source, initial, size, where or sound,
 *                also when other parts are invalid; null when it names
 *                none or the path itself is invalid
 */
public record HostDirective(
		Command command,
		Input input,
		ControlLine control,
		Target target,
		Output output,
		Loop loop,
		Draw draw,
		Ask ask,
		List<ProjectPath> paths,
		List<ProjectDiagnostic> diagnostics) {
	public static final String MICROPHONE = "rawMicrophone";
	public static final String SOUND = "rawSound";
	public static final String PLAYBACK = "rawPlayback";
	static final String WHERE_KEY = "where";
	static final String WINDOW_KEY = "window";
	static final String TURNS_KEY = "turns";
	/** The uniform in which a pass reads what where= names. */
	public static final String TILES = "se_tiles";
	// The sources a word names.
	/** The pass itself: what its own runs drew. */
	public static final String SELF = "self";
	static final List<String> WORDS = List.of(SELF, MICROPHONE, SOUND,
			PLAYBACK);
	/** What axes= can name of a touch, by Android's own names. */
	public static final List<String> AXES = List.of("x", "y", "pressure",
			"size", "touch_major", "touch_minor", "tool_major",
			"tool_minor", "orientation", "tilt", "distance");
	public enum Command {INPUT, PASS, OUTPUT, LOOP, CONTROL, DRAW, SOUND}
	public enum Frame {CURRENT, PREVIOUS}
	/** What an input says its file is, where its ending does not do. */
	public enum As {GLSL, TEXT}
	public enum Filter {NEAREST, LINEAR}
	// Which way up the screen is held while the picture is alone on it.
	public enum Orientation {PORTRAIT, LANDSCAPE}
	public enum Mipmap {NONE, NEAREST, LINEAR}
	// In which order a pass draws the levels of its target: from the whole
	// target to the smallest, or back up.
	public enum Order {DOWN, UP}
	public enum Wrap {CLAMP, REPEAT, MIRROR}
	// How what a vertex shader draws meets what is drawn already: summed,
	// or covering it by its alpha.
	public enum Blend {ADD, MIX}

	/**
	 * What GL makes of the vertices of a draw, by its own names. corners:
	 * the vertices of one of them; a strip or fan shares some, a loop
	 * closes: of n vertices, (n - shared) / step, none under corners.
	 */
	public enum Mode {
		POINTS(1, 0, 1),
		LINES(2, 0, 2),
		LINE_STRIP(2, 1, 1),
		LINE_LOOP(2, 0, 1),
		TRIANGLES(3, 0, 3),
		TRIANGLE_STRIP(3, 2, 1),
		TRIANGLE_FAN(3, 2, 1);

		public final int corners;
		private final int shared;
		private final int step;

		Mode(int corners, int shared, int step) {
			this.corners = corners;
			this.shared = shared;
			this.step = step;
		}

		/** How many points, lines or triangles GL makes of vertices. */
		public int primitives(int vertices) {
			return vertices < corners ? 0 : (vertices - shared) / step;
		}
	}
	// What a target holds, GL's own names: how many numbers a pixel has,
	// how many bits each and whether they are whole numbers, which the type
	// of the out variable gives, no word, and a usampler2D reads. A one or
	// two channel target reads as GL says, (r, 0, 0, 1) and (r, g, 0, 1).
	public enum Format {
		R8(1, 8), RG8(2, 8), RGBA8(4, 8),
		R16F(1, 16), RG16F(2, 16), RGBA16F(4, 16),
		R32F(1, 32), RG32F(2, 32), RGBA32F(4, 32),
		R32UI(1), RG32UI(2), RGBA32UI(4);

		public final int channels;
		public final int bits;
		public final boolean whole;

		Format(int channels, int bits) {
			this.channels = channels;
			this.bits = bits;
			whole = false;
		}

		// Whole numbers.
		Format(int channels) {
			this.channels = channels;
			bits = 32;
			whole = true;
		}

		public boolean isFloat() {
			return bits > 8 && !whole;
		}
	}
	// One picture, one of whole numbers, the six faces of a cube, or one
	// the platform owns, such as a camera frame.
	public enum TextureKind {FLAT, WHOLE, CUBE, EXTERNAL}

	/**
	 * uniform and texture are null until the input is attached to its
	 * declaration; a null source and word mean an engine sampler. word is
	 * what the engine makes the texture of, written without quotes (a name
	 * in quotes is a file): one of WORDS. filter= sets min and mag, a single
	 * wrap= value both axes. output is the name of the out variable of a
	 * pass that it reads. line is 0 for one that no line says: a uniform
	 * backbuffer reads the pass itself, previous, at location 0.
	 */
	public record Input(
			ProjectPath file,
			int line,
			String uniform,
			TextureKind texture,
			ProjectPath source,
			String word,
			Frame frame,
			Filter min,
			Filter mag,
			Mipmap mipmap,
			Wrap wrapS,
			Wrap wrapT,
			String output,
			As as) {
		public Input(ProjectPath file, int line, String uniform,
				TextureKind texture, ProjectPath source, Frame frame,
				Filter min, Filter mag, Mipmap mipmap, Wrap wrapS,
				Wrap wrapT) {
			this(file, line, uniform, texture, source, null, frame, min,
					mag, mipmap, wrapS, wrapT, null, null);
		}

		/** What a uniform backbuffer in file reads without a line. */
		static Input backbuffer(ProjectPath file) {
			return new Input(file, 0, "backbuffer", null, null,
					Frame.PREVIOUS, null, null, null, null, null);
		}

		// self as=text reads the text of the file the line is in, as its
		// name in quotes would; else this.
		Input ofText() {
			return as == As.TEXT && SELF.equals(word)
					? new Input(file, line, uniform, texture, file, null, frame,
					min, mag, mipmap, wrapS, wrapT, output, as)
					: this;
		}

		/** Whether it reads a file as text, by as= or the file's name. */
		public boolean readsText() {
			return as == As.TEXT || as == null && source != null &&
					ShaderLanguage.textByDefault(source.toString());
		}

		/**
		 * Whether only the uniform's name says it: no line, and line is its
		 * declaration's.
		 */
		public boolean byName() {
			return uniform != null && uniform.equals(word) && min == null &&
					mag == null && wrapS == null;
		}

		/** Whether it reads the pass it is in. */
		boolean isSelf() {
			return SELF.equals(word) || (source == null && word == null &&
					"backbuffer".equals(uniform));
		}
	}

	/**
	 * What one output of a pass holds, null for eight bits a channel, the
	 * file its history starts as, null for black, and whether what it held
	 * last is what it starts as the next time.
	 */
	public record Output(
			ProjectPath file,
			int line,
			Format format,
			ProjectPath initial,
			boolean keep,
			boolean shared) {
		boolean says(Output other) {
			return format == other.format && keep == other.keep &&
					shared == other.shared &&
					Objects.equals(initial, other.initial);
		}
	}

	/**
	 * width and height are set together by size=, or of, the pass whose
	 * size it takes, scale a share of that; fps is the most often
	 * it is drawn a second, steps how many times it runs when it is,
	 * levels how many mip levels of it are drawn, in order. tiles is the
	 * pass that says where it is drawn at all, null for everywhere.
	 * world is the larger picture it is a part of, or null, and window the
	 * pass that says which part.
	 */
	public record Target(
			ProjectPath file,
			int line,
			RenderPlan.Scale scale,
			Integer width,
			Integer height,
			Filter present,
			Integer fps,
			Integer steps,
			Integer levels,
			Order order,
			Orientation orientation,
			ProjectPath of,
			ProjectPath tiles,
			RenderPlan.Size world,
			ProjectPath window) {
		public Target(ProjectPath file, int line, RenderPlan.Scale scale,
				Integer width,
				Integer height, Filter present, Integer fps, Integer steps,
				Integer levels, Order order, Orientation orientation) {
			this(file, line, scale, width, height, present, fps, steps, levels,
					order, orientation, null, null, null, null);
		}
	}

	/**
	 * What a vertex shader draws: vertices as mode, all of them copies
	 * times, and how they blend.
	 */
	public record Draw(
			ProjectPath file,
			int line,
			Mode mode,
			int vertices,
			int copies,
			Blend blend) {
	}

	/**
	 * What a control line says of itself; a null part was not written
	 * (SPEC 3.3). choices are trimmed and apart; name has 1 to
	 * {@link Control#MAX_NAME} characters.
	 */
	public record ControlLine(
			ProjectPath file,
			int line,
			String name,
			Double min,
			Double max,
			List<String> choices) {
	}

	/**
	 * A list of the touches or of a sensor, which a uniform vec4 asks for:
	 * by its name alone, or, for two values of a touch, by a line. a and b
	 * are the values of a touch that stand in x and y, as indices of AXES.
	 *
	 * @param what    a word of ListWords.LISTS
	 * @param uniform the name in the declaration, null until it is read
	 * @param rows    of its array: how many, or -1 where that is no plain
	 *                number
	 */
	public record Ask(ProjectPath file, int line, String what, int a, int b,
			String uniform, int rows) {
		public boolean isTouches() {
			return what.equals(ListWords.TOUCHES);
		}

		/** The uniform that says how many rows there are. */
		public String count() {
			return ListWords.countOf(uniform);
		}
	}

	/**
	 * The file the line is in and files draw in turns, turns times, or as
	 * often as the pass count says, null for none, and at most that.
	 */
	public record Loop(ProjectPath file, int line, int turns,
			List<ProjectPath> files, ProjectPath count) {
		public Loop {
			files = List.copyOf(files);
		}
	}

	// The option keys of each command; HostCompletion offers them.
	static final List<String> INPUT_KEYS = List.of(
			"frame", "filter", "min", "mag", "mipmap", "wrap", "output",
			"as");
	static final List<String> PASS_KEYS = List.of(
			"scale", "size", "present", "fps", "steps", "levels", "order",
			WHERE_KEY, "world", WINDOW_KEY, "orientation");
	static final List<String> OUTPUT_KEYS = List.of("format", "initial", "keep");
	static final List<String> CONTROL_KEYS = List.of(
			"min", "max", "choices");
	static final List<String> DRAW_KEYS = List.of(
			"vertices", "copies", "blend");
	// Of se draw, kept for a later version.
	private static final List<String> LATER_DRAW_KEYS = List.of(
			"model", "fit");
	/** Most vertices the passes of a build draw in a frame, copies too. */
	public static final int MAX_VERTICES = 1000000;
	public static final int MAX_FPS = 240;
	/** Most runs of one pass in a frame, and of all passes of a build. */
	public static final int MAX_STEPS = 64;
	// Of a world, a side: a page beyond its end is still a whole number.
	public static final int MAX_WORLD = 1 << 30;
	public static final int MAX_RUNS = 1024;
	/** More than the largest texture of any device has. */
	private static final int MAX_LEVELS = 16;
	private static final Pattern MISSPELLED = Pattern.compile(
			"se(\\.|::|_)(input|pass|output|loop|control|draw|sound)\\b.*",
			Pattern.DOTALL);
	// se input, pass, output, loop, control, draw or sound behind other
	// text: the compiler would ignore the line.
	private static final Pattern MISPLACED = Pattern.compile(
			"\\bse(\\s+|\\.|::|_)(input|pass|output|loop|control|draw|sound)\\b");
	private static final Pattern DECIMAL = Pattern.compile(
			"[0-9]+(\\.[0-9]*)?|\\.[0-9]+");
	// What lines named before these words.
	private static final Map<String, String> OLD_WORDS = Map.of(
			"touches", ListWords.TOUCHES, "microphone", MICROPHONE,
			"playback", PLAYBACK, "sound", SOUND);
	// How sensors were named before, by the type Android gives them.
	private static final String ANDROID_SENSOR = "android.sensor.";
	private static final Pattern WHOLE = Pattern.compile("[0-9]+");
	private static final Pattern NAME = Pattern.compile("[A-Za-z_]\\w*");
	private static final Pattern SIZE = Pattern.compile(
			"([0-9]+)x([0-9]+)");

	public HostDirective {
		paths = List.copyOf(paths);
		diagnostics = List.copyOf(diagnostics);
	}

	// A word, not a path that was left without its quotes: a letter,
	// then letters and digits.
	private static boolean isName(String token) {
		if (token.isEmpty()) {
			return false;
		}
		for (int i = 0; i < token.length(); ++i) {
			char c = token.charAt(i);
			boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
			if (!letter && (i == 0 || !Word.isDigit(c))) {
				return false;
			}
		}
		return true;
	}

	// argument is comment-free. A pragma such as sequence is not in the se
	// namespace.
	public static boolean isHostPragma(String argument) {
		return argument.split("\\s+", 2)[0].equals("se");
	}

	// Also one spelled like se_input or behind other text, which is an
	// error.
	public static boolean readsAsHost(String argument) {
		return isHostPragma(argument) ||
				MISSPELLED.matcher(argument).matches() ||
				MISPLACED.matcher(argument).find();
	}

	// For se.input, se::input or se_input, or a host directive behind
	// other text; else null.
	public static ProjectDiagnostic checkSpelling(
			String argument,
			SourceLocation at) {
		Matcher misspelled = MISSPELLED.matcher(argument);
		if (misspelled.matches()) {
			return error(at, Said.of(Said.Kind.SPELLING,
					misspelled.group(1) + misspelled.group(2),
					misspelled.group(2)));
		}
		Matcher misplaced = MISPLACED.matcher(argument);
		return !isHostPragma(argument) && misplaced.find()
				? error(at, Said.of(Said.Kind.BEFORE_SE,
				misplaced.group(2)))
				: null;
	}

	// text: what follows #pragma, its comments cut as PreprocessorScan
	// cuts them.
	public static HostDirective parse(String text, SourceLocation at) {
		Reader reader = new Reader(at);
		Command command = reader.parse(text);
		return new HostDirective(command, reader.input, reader.control,
				reader.target, reader.output, reader.loop, reader.draw,
				reader.ask, reader.named, reader.diagnostics);
	}

	// Whether the command of the line and its keys are ones this version
	// knows; another could name a file.
	static boolean knows(String text, SourceLocation at) {
		Reader reader = new Reader(at);
		return reader.parse(text) != null && !reader.foreign;
	}

	private static ProjectDiagnostic error(SourceLocation at, Said said) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				said, at.file(), at.line());
	}

	private static final class Reader {
		private final SourceLocation at;
		private final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		private Input input;
		private ControlLine control;
		private Target target;
		private Output output;
		private Draw draw;
		private Loop loop;
		private Ask ask;
		// A key that this version does not know.
		private boolean foreign;
		private final List<ProjectPath> named = new ArrayList<>();

		private Reader(SourceLocation at) {
			this.at = at;
		}

		private Command parse(String text) {
			List<String> tokens = tokenize(text);
			if (tokens == null) {
				return null;
			} else if (tokens.size() < 2) {
				error(Said.Kind.NO_COMMAND);
				return null;
			}
			Command command = switch (tokens.get(1)) {
				case "input" -> Command.INPUT;
				case "pass" -> Command.PASS;
				case "output" -> Command.OUTPUT;
				case "loop" -> Command.LOOP;
				case "control" -> Command.CONTROL;
				case "draw" -> Command.DRAW;
				case "sound" -> Command.SOUND;
				default -> null;
			};
			if (command == Command.INPUT) {
				input(tokens);
			} else if (command == Command.PASS) {
				pass(tokens);
			} else if (command == Command.OUTPUT) {
				output(tokens);
			} else if (command == Command.LOOP) {
				loop(tokens);
			} else if (command == Command.CONTROL) {
				control(tokens);
			} else if (command == Command.DRAW) {
				draw(tokens);
			} else if (command == Command.SOUND) {
				sound(tokens);
			} else if (tokens.get(1).equals("ask")) {
				// The app asks no pass any more: the line is left alone.
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING,
						Said.of(Said.Kind.ASK_GONE), at.file(), at.line()));
			} else if (tokens.get(1).equals("target")) {
				formerPass(tokens);
			} else {
				error(Said.Kind.UNKNOWN_COMMAND,
					tokens.get(1));
			}
			return command;
		}

		private List<String> tokenize(String text) {
			int i = 0;
			List<String> tokens = new ArrayList<>();
			for (int n = text.length(); ; ) {
				while (i < n && (text.charAt(i) == ' ' ||
						text.charAt(i) == '\t')) {
					++i;
				}
				int start = i;
				for (; i < n && text.charAt(i) != ' ' &&
						text.charAt(i) != '\t'; ++i) {
					if (text.charAt(i) == '"') {
						int close = text.indexOf('"', i + 1);
						if (close < 0) {
							error(Said.Kind.PATH_UNCLOSED);
							return null;
						}
						i = close;
					}
				}
				if (i > start) {
					tokens.add(text.substring(start, i));
				}
				if (i >= n) {
					return tokens;
				}
			}
		}

		private void input(List<String> tokens) {
			int errors = diagnostics.size();
			int first = 2;
			ProjectPath source = null;
			String word = null;
			String written = tokens.size() > 2 ? tokens.get(2) : "";
			String now = OLD_WORDS.get(written);
			if (now != null) {
				error(Said.Kind.OLD_WORD, written, now, now.equals(
						ListWords.TOUCHES) ? "uniform vec4 " + now + "[32]"
						: "uniform highp sampler2D " + now);
				return;
			} else if (ListWords.SENSORS.contains(written) ||
					written.startsWith(ANDROID_SENSOR)) {
				error(Said.Kind.SENSOR_LINE, written,
						String.join(", ", ListWords.SENSORS));
				return;
			} else if (written.equals(ListWords.TOUCHES)) {
				list(tokens);
				return;
			} else if (tokens.size() > 2 && tokens.get(2).startsWith("\"")) {
				source = path(tokens.get(2));
				name(source);
				++first;
			} else if (tokens.size() > 2 && isName(tokens.get(2))) {
				word = tokens.get(2);
				++first;
				if (!WORDS.contains(word)) {
					error(Said.Kind.UNKNOWN_SOURCE, word, SELF,
							MICROPHONE, SOUND, PLAYBACK, ListWords.TOUCHES);
					return;
				} else if (tokens.size() == 3 && !word.equals(SELF)) {
					error(Said.Kind.SAMPLES_LINE, word);
					return;
				}
			}
			Map<String, String> options = options(tokens, first, INPUT_KEYS,
					"input");
			if (diagnostics.size() > errors) {
				return;
			}
			// Whatever its value: the samples are one row in this frame.
			for (String key : new String[]{"frame", "mipmap"}) {
				if (word != null && !word.equals(SELF) &&
						options.containsKey(key)) {
					error(Said.Kind.ONE_ROW,
					key, word);
					return;
				}
			}
			Frame frame = choice(options, "frame", Frame.values());
			Filter filter = choice(options, "filter", Filter.values());
			Filter min = choice(options, "min", Filter.values());
			Filter mag = choice(options, "mag", Filter.values());
			Mipmap mipmap = choice(options, "mipmap", Mipmap.values());
			Wrap[] wrap = wrap(options.get("wrap"));
			if (filter != null && (min != null || mag != null)) {
				error(Said.Kind.FILTER_BOTH);
			} else if (filter != null) {
				min = filter;
				mag = filter;
			}
			if (source == null && word == null && options.isEmpty()) {
				error(Said.Kind.INPUT_NEEDS);
			}
			// What a path names, a picture or a pass, is known once the
			// file is read; only an engine sampler is known here.
			if (frame != null && source == null && word == null) {
				error(Said.Kind.FRAME_NEEDS_PASS);
			}
			String output = options.get("output");
			if (output != null && source == null && !SELF.equals(word)) {
				error(Said.Kind.OUTPUT_ONLY_PASS);
			} else if (output != null && !NAME.matcher(output).matches()) {
				error(Said.Kind.BAD_OUTPUT,
					output);
				output = null;
			}
			String said = options.get("as");
			As as = said != null ? find(said, As.values()) : null;
			if (said != null && as == null) {
				error(Said.Kind.AS_VALUES);
			} else if (said != null && word != null && !SELF.equals(word)) {
				error(Said.Kind.AS_WORD,
					word);
			} else if (said != null && source == null && word == null) {
				error(Said.Kind.AS_NEEDS_FILE);
			}
			input = new Input(at.file(), at.line(), null, null, source, word,
					frame, min, mag, mipmap,
					wrap != null ? wrap[0] : null,
					wrap != null ? wrap[1] : null, output, as);
		}

		// The touches or a sensor, which no file or texture stands for.
		private void list(List<String> tokens) {
			int errors = diagnostics.size();
			Map<String, String> options = options(tokens, 3, List.of("axes"),
					"input");
			if (diagnostics.size() > errors) {
				return;
			} else if (options.isEmpty()) {
				error(Said.Kind.TOUCHES_LINE);
				return;
			}
			String said = options.get("axes");
			String[] axes = said.split(",", -1);
			int a = axes.length == 2 ? AXES.indexOf(axes[0]) : -1;
			int b = axes.length == 2 ? AXES.indexOf(axes[1]) : -1;
			if (a < 0 || b < 0) {
				error(Said.Kind.AXES, said, String.join(", ", AXES));
				return;
			}
			ask = new Ask(at.file(), at.line(), ListWords.TOUCHES, a, b, null,
					0);
		}

		private void pass(List<String> tokens) {
			for (String token : tokens.subList(2, tokens.size())) {
				String key = token.split("=", 2)[0];
				if (OUTPUT_KEYS.contains(key)) {
					error(Said.Kind.BELONGS_TO_OUTPUT,
					key, token);
					return;
				}
			}
			int errors = diagnostics.size();
			Map<String, String> options = options(tokens, 2, PASS_KEYS,
					"pass");
			if (diagnostics.size() > errors) {
				return;
			} else if (options.isEmpty()) {
				error(Said.Kind.PASS_NEEDS);
				return;
			}
			String written = options.get("size");
			boolean named = written != null && written.startsWith("\"");
			if (written != null && !named && options.containsKey("scale")) {
				error(Said.Kind.SCALE_AND_SIZE);
				return;
			}
			ProjectPath of = named ? path(written) : null;
			name(of);
			RenderPlan.Scale scale = scale(options.get("scale"));
			int[] size = named ? null : size("size", written);
			Filter present = choice(options, "present", Filter.values());
			Integer fps = whole(options, "fps", MAX_FPS, 30);
			Integer steps = whole(options, "steps", MAX_STEPS, 8);
			Integer levels = whole(options, "levels", MAX_LEVELS, 7);
			Order order = choice(options, "order", Order.values());
			if (order != null && !options.containsKey("levels")) {
				error(Said.Kind.ORDER_NEEDS_LEVELS);
			}
			String busy = options.get(WHERE_KEY);
			ProjectPath tiles = busy != null ? path(busy) : null;
			name(tiles);
			if (tiles != null && levels != null && levels > 1) {
				error(Said.Kind.WHERE_OR_LEVELS);
			}
			Orientation orientation = choice(options, "orientation",
					Orientation.values());
			int[] world = size("world", options.get("world"));
			String corner = options.get(WINDOW_KEY);
			ProjectPath window = corner != null ? path(corner) : null;
			name(window);
			if (options.containsKey("world") != (corner != null)) {
				error(Said.Kind.WORLD_AND_WINDOW);
			} else if (world != null &&
					Math.max(world[0], world[1]) > MAX_WORLD) {
				error(Said.Kind.WORLD_LARGE, options.get("world"), MAX_WORLD);
			} else if (world != null && levels != null && levels > 1) {
				error(Said.Kind.WORLD_LEVELS);
			}
			if (diagnostics.size() == errors) {
				target = new Target(at.file(), at.line(), scale,
						size != null ? size[0] : null,
						size != null ? size[1] : null,
						present, fps, steps, levels, order, orientation, of,
						tiles, world != null
								? new RenderPlan.Size(world[0], world[1])
								: null, window);
			}
		}

		// Its line was named after the target, and its outputs' was in it.
		// The file it names is followed until the line is written anew.
		private void formerPass(List<String> tokens) {
			name(initial(tokens));
			StringBuilder pass = new StringBuilder();
			StringBuilder output = new StringBuilder();
			for (String token : tokens.subList(2, tokens.size())) {
				(OUTPUT_KEYS.contains(token.split("=", 2)[0]) ? output : pass)
						.append(' ').append(token);
			}
			if (output.length() == 0) {
				error(Said.Kind.TARGET_GONE, "#pragma se pass" + pass);
			} else if (pass.length() == 0) {
				error(Said.Kind.TARGET_GONE_OUTPUT, output.toString());
			} else {
				error(Said.Kind.TARGET_GONE_BOTH, pass.toString(),
						output.toString());
			}
		}

		private void output(List<String> tokens) {
			name(initial(tokens));
			int errors = diagnostics.size();
			Map<String, String> options = options(tokens, 2, OUTPUT_KEYS,
					"output");
			if (options.isEmpty() && diagnostics.size() == errors) {
				error(Said.Kind.OUTPUT_NEEDS);
			}
			Format format = format(options);
			String initial = options.get("initial");
			ProjectPath path = initial != null ? path(initial) : null;
			String keep = options.get("keep");
			if (keep != null && !keep.equals("yes") && !keep.equals("shared")) {
				error(Said.Kind.BAD_KEEP, keep);
			}
			if (diagnostics.size() == errors) {
				output = new Output(at.file(), at.line(), format, path,
						keep != null, "shared".equals(keep));
			}
		}

		private void name(ProjectPath path) {
			if (path != null) {
				named.add(path);
			}
		}

		// #pragma se loop TURNS [turns="count.frag"] "b.frag" ["c.frag" ...]
		private void loop(List<String> tokens) {
			String turns = tokens.size() > 2 ? tokens.get(2) : "";
			if (!WHOLE.matcher(turns).matches()) {
				error(Said.Kind.LOOP_NEEDS);
				return;
			}
			List<String> counts = new ArrayList<>();
			List<String> others = new ArrayList<>();
			for (String token : tokens.subList(3, tokens.size())) {
				(token.startsWith(TURNS_KEY + "=") ? counts : others)
						.add(token);
			}
			// One that says its number may make a single turn, or none, and
			// be a loop of its own.
			int least = counts.isEmpty() ? 2 : 1;
			BigDecimal number = new BigDecimal(turns);
			if (number.compareTo(BigDecimal.valueOf(least)) < 0 ||
					number.compareTo(BigDecimal.valueOf(MAX_STEPS)) > 0) {
				error(Said.Kind.LOOP_TURNS,
					MAX_STEPS, turns, least);
				return;
			} else if (counts.size() > 1) {
				error(Said.Kind.REPEATED_KEY, TURNS_KEY);
				return;
			} else if (tokens.size() == 3) {
				error(Said.Kind.LOOP_ALONE,
					turns);
				return;
			}
			int errors = diagnostics.size();
			List<ProjectPath> files = new ArrayList<>();
			for (String token : others) {
				ProjectPath path = path(token);
				ProjectPath file = path != null
						? ShaderLanguage.passFile(path) : null;
				if (file == null) {
					continue;
				} else if (file.equals(ShaderLanguage.passFile(at.file()))) {
					error(Said.Kind.LOOP_ITSELF,
					token);
				} else if (files.contains(file)) {
					error(Said.Kind.LOOP_TWICE,
					file.toString());
				} else {
					files.add(file);
				}
			}
			ProjectPath count = counts.isEmpty() ? null : path(
					counts.get(0).substring(TURNS_KEY.length() + 1));
			named.addAll(files);
			name(count);
			if (diagnostics.size() == errors) {
				loop = new Loop(at.file(), at.line(), number.intValue(),
						files, count);
			}
		}

		private void sound(List<String> tokens) {
			if (tokens.size() < 3) {
				error(Said.Kind.SOUND_NEEDS);
				return;
			}
			// A name with spaces, without its quotes: not half of it is
			// said to be a path, and half to be too much.
			String whole = String.join(" ", tokens.subList(2, tokens.size()));
			if (tokens.size() > 3 && whole.indexOf('"') < 0 &&
					whole.endsWith(".frag")) {
				error(Said.Kind.SOUND_QUOTE_NAME, whole);
				return;
			}
			name(path(tokens.get(2)));
			if (tokens.size() > 3) {
				error(Said.Kind.SOUND_ONLY_PATH,
					tokens.get(3));
			}
		}

		// #pragma se draw MODE vertices=N [copies=M] [blend=add|mix]
		private void draw(List<String> tokens) {
			for (String token : tokens.subList(2, tokens.size())) {
				String key = token.split("=", 2)[0];
				if (LATER_DRAW_KEYS.contains(key)) {
					foreign = true;
					error(Said.Kind.DRAW_LATER_KEY,
					key);
					return;
				}
			}
			Mode mode = tokens.size() > 2 ? find(tokens.get(2),
					Mode.values()) : null;
			if (mode == null) {
				error(Said.Kind.DRAW_NEEDS_MODE,
					names(Mode.values()));
				return;
			}
			int errors = diagnostics.size();
			Map<String, String> options = options(tokens, 3, DRAW_KEYS,
					"draw");
			if (diagnostics.size() > errors) {
				return;
			} else if (!options.containsKey("vertices")) {
				error(Said.Kind.DRAW_NEEDS_VERTICES,
					mode.name().toLowerCase(Locale.ROOT));
				return;
			}
			int vertices = count(options, "vertices", 1000);
			int copies = options.containsKey("copies")
					? count(options, "copies", 64) : 1;
			Blend blend = choice(options, "blend", Blend.values());
			if (diagnostics.size() == errors) {
				draw = new Draw(at.file(), at.line(), mode, vertices,
						copies, blend);
			}
		}

		// A whole number from 1 to MAX_VERTICES, else 0 and an error that
		// shows example.
		private int count(Map<String, String> options, String key,
				int example) {
			String value = options.get(key);
			BigDecimal count = WHOLE.matcher(value).matches()
					? new BigDecimal(value) : null;
			if (count == null) {
				error(Said.Kind.WRITE_WHOLE,
					key, value, example);
			} else if (count.signum() == 0 ||
					count.compareTo(BigDecimal.valueOf(MAX_VERTICES)) > 0) {
				error(Said.Kind.OUT_OF_RANGE,
					key, value, MAX_VERTICES);
			} else {
				return count.intValue();
			}
			return 0;
		}

		// #pragma se control ["Name"] [min=n max=n | choices="A, B"]
		private void control(List<String> tokens) {
			int errors = diagnostics.size();
			String name = null;
			int first = 2;
			if (tokens.size() > 2 && tokens.get(2).startsWith("\"")) {
				name = quoted(tokens.get(2), "name", true);
				++first;
			}
			Map<String, String> options = options(tokens, first,
					CONTROL_KEYS, "control");
			Double min = number(options, "min");
			Double max = number(options, "max");
			List<String> choices = choices(options.get("choices"));
			if (diagnostics.size() == errors) {
				control = new ControlLine(at.file(), at.line(), name, min,
						max, choices);
			}
		}

		// The text between the quotes of token, or null after an error;
		// a name has 1 to MAX_NAME characters, some that show.
		private String quoted(String token, String what, boolean name) {
			String text = token.length() >= 2 && token.endsWith("\"") &&
					token.indexOf('"', 1) == token.length() - 1
					? token.substring(1, token.length() - 1)
					: null;
			if (text == null) {
				if (name) {
					error(Said.Kind.WRITE_QUOTED_NAME, token);
				} else {
					error(Said.Kind.WRITE_QUOTED, what, token);
				}
			} else if (name && (text.isBlank() || text.codePointCount(0,
					text.length()) > Control.MAX_NAME || hasControl(text))) {
				error(Said.Kind.NAME_LENGTH, token, Control.MAX_NAME);
				return null;
			}
			return text;
		}

		private static boolean hasControl(String text) {
			for (int i = 0; i < text.length(); ++i) {
				if (Character.isISOControl(text.charAt(i))) {
					return true;
				}
			}
			return false;
		}

		private Double number(Map<String, String> options, String key) {
			String value = options.get(key);
			Double number = value == null ? null
					: ControlDeclaration.number(value);
			if (value != null && (number == null ||
					value.indexOf('f') > -1 || value.indexOf('F') > -1)) {
				error(Said.Kind.WRITE_NUMBER,
					key, value, key.equals("min") ? "0" : "1");
				return null;
			}
			return number;
		}

		private List<String> choices(String value) {
			if (value == null) {
				return null;
			}
			String text = quoted(value, "choices", false);
			if (text == null) {
				return null;
			}
			List<String> choices = new ArrayList<>();
			for (String choice : text.split(",", -1)) {
				choice = choice.strip();
				if (choice.isEmpty() || choice.codePointCount(0,
						choice.length()) > Control.MAX_NAME) {
					error(Said.Kind.CHOICE_LENGTH,
					Control.MAX_NAME);
					return null;
				} else if (choices.contains(choice)) {
					error(Said.Kind.CHOICE_TWICE,
					choice);
					return null;
				}
				choices.add(choice);
			}
			if (choices.size() < 2) {
				error(Said.Kind.CHOICES_TWO);
				return null;
			}
			return choices;
		}

		// The initial path, also when other options are invalid.
		private ProjectPath initial(List<String> tokens) {
			for (int i = 2; i < tokens.size(); ++i) {
				if (tokens.get(i).startsWith("initial=")) {
					int errors = diagnostics.size();
					ProjectPath path = path(tokens.get(i).substring(8));
					diagnostics.subList(errors, diagnostics.size()).clear();
					return path;
				}
			}
			return null;
		}

		// Whole numbers are said by the type of the out variable alone.
		private Format format(Map<String, String> options) {
			List<Format> floats = new ArrayList<>();
			for (Format format : Format.values()) {
				if (!format.whole) {
					floats.add(format);
				} else if (format.name().toLowerCase(Locale.ROOT)
						.equals(options.get("format"))) {
					error(Said.Kind.WHOLE_FORMAT,
					options.get("format"));
					return null;
				}
			}
			return choice(options, "format", floats.toArray(new Format[0]));
		}

		// One number, or WIDTHxHEIGHT.
		private RenderPlan.Scale scale(String value) {
			if (value == null) {
				return null;
			}
			String[] axes = value.split("x", 3);
			Double x = share(value, axes.length > 2 ? value : axes[0]);
			Double y = x == null || axes.length == 1 ? x
					: share(value, axes[1]);
			return y != null ? new RenderPlan.Scale(x, y) : null;
		}

		// What axis says, in value; else null and an error.
		private Double share(String value, String axis) {
			if (!DECIMAL.matcher(axis).matches()) {
				error(Said.Kind.WRITE_SCALE,
					value);
				return null;
			}
			BigDecimal scale = new BigDecimal(axis);
			if (scale.scale() > 6) {
				error(Said.Kind.SCALE_DIGITS,
					value);
				return null;
			} else if (scale.signum() <= 0 ||
					scale.compareTo(BigDecimal.ONE) > 0) {
				error(Said.Kind.SCALE_RANGE,
					value);
				return null;
			}
			return scale.doubleValue();
		}

		// A whole number from 1 to max, else null and an error that shows
		// example.
		private Integer whole(Map<String, String> options, String key,
				int max, int example) {
			String value = options.get(key);
			if (value == null) {
				return null;
			} else if (!WHOLE.matcher(value).matches()) {
				error(Said.Kind.WRITE_WHOLE,
					key, value, example);
				return null;
			}
			BigDecimal number = new BigDecimal(value);
			if (number.signum() == 0 ||
					number.compareTo(BigDecimal.valueOf(max)) > 0) {
				error(Said.Kind.OUT_OF_RANGE,
					key, value, max);
				return null;
			}
			return number.intValue();
		}

		private int[] size(String key, String value) {
			if (value == null) {
				return null;
			}
			Matcher m = SIZE.matcher(value);
			if (!m.matches()) {
				error(key.equals("size") ? Said.Kind.WRITE_SIZE
						: Said.Kind.WRITE_WORLD, value);
				return null;
			}
			try {
				int[] size = {Integer.parseInt(m.group(1)),
						Integer.parseInt(m.group(2))};
				if (size[0] > 0 && size[1] > 0) {
					return size;
				}
				error(Said.Kind.SIZE_POSITIVE, key, value);
			} catch (NumberFormatException e) {
				error(Said.Kind.SIZE_TOO_LARGE, key, value);
			}
			return null;
		}

		private Map<String, String> options(
				List<String> tokens,
				int first,
				List<String> keys,
				String command) {
			Map<String, String> options = new LinkedHashMap<>();
			for (int i = first; i < tokens.size(); ++i) {
				String token = tokens.get(i);
				int equals = token.indexOf('=');
				if (token.startsWith("\"")) {
					error(command.equals("control") ? Said.Kind.NAME_FIRST
							: Said.Kind.PATH_FIRST, command);
				} else if (equals < 1) {
					error(Said.Kind.UNEXPECTED_TOKEN,
					token, command);
				} else if (!keys.contains(token.substring(0, equals))) {
					foreign = true;
					error(Said.Kind.UNKNOWN_KEY,
					token.substring(0, equals), command, String.join(", ", keys));
				} else if (options.put(token.substring(0, equals),
						token.substring(equals + 1)) != null) {
					error(Said.Kind.REPEATED_KEY,
					token.substring(0, equals));
				} else {
					continue;
				}
				break;
			}
			return options;
		}

		private <E extends Enum<E>> E choice(
				Map<String, String> options,
				String key,
				E[] values) {
			String value = options.get(key);
			if (value == null) {
				return null;
			}
			E found = find(value, values);
			if (found == null) {
				error(Said.Kind.BAD_CHOICE,
					key, value, names(values));
			}
			return found;
		}

		private Wrap[] wrap(String value) {
			if (value == null) {
				return null;
			}
			String[] parts = value.split(",", -1);
			Wrap s = find(parts[0], Wrap.values());
			Wrap t = parts.length == 2 ? find(parts[1], Wrap.values()) : s;
			if (parts.length > 2 || s == null || t == null) {
				error(Said.Kind.BAD_WRAP,
					value, names(Wrap.values()));
				return null;
			}
			return new Wrap[]{s, t};
		}

		private ProjectPath path(String quoted) {
			if (quoted.length() < 2 || !quoted.startsWith("\"") ||
					quoted.indexOf('"', 1) != quoted.length() - 1) {
				error(Said.Kind.WRITE_PATH,
					quoted);
				return null;
			}
			ProjectParseResult<ProjectPath> result = ProjectPath.resolve(
					at.file(), quoted.substring(1, quoted.length() - 1));
			if (!result.isSuccess()) {
				error(Said.Kind.REASON, result.diagnostic().said());
				return null;
			}
			return result.value();
		}

		private static <E extends Enum<E>> E find(String value, E[] values) {
			for (E e : values) {
				if (e.name().toLowerCase(Locale.ROOT).equals(value)) {
					return e;
				}
			}
			return null;
		}

		private static <E extends Enum<E>> String names(E[] values) {
			List<String> names = new ArrayList<>();
			for (E e : values) {
				names.add(e.name().toLowerCase(Locale.ROOT));
			}
			return String.join("|", names);
		}

		private void error(Said.Kind kind, Object... values) {
			diagnostics.add(HostDirective.error(at, Said.of(kind, values)));
		}
	}
}
