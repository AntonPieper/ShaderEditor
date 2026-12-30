package de.markusfisch.android.shadereditor.project;

import java.io.Serializable;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;

/**
 * What to render, with every default applied. Passes refer to programs
 * and to other passes by index.
 *
 * @param passes in execution order: a pass comes after every pass it
 *               reads in the current frame, ties broken by the order of
 *               the pass files' paths
 * @param output index of the running shader's pass
 * @param reset  indices of passes with an initial source, in the order
 *               their history is initialized on reset
 * @param controls what the author lets others turn, in the order of the
 *               text (SPEC 3.3); they change nothing of the plan
 * @param orientation how the running shader wants the screen held while its
 *                 picture is alone on it (SPEC 5), null for any way
 * @param sound  what makes its sound, or null
 * @param world  the larger picture that passes are a part of, or null
 */
public record RenderPlan(
		List<Program> programs,
		List<Pass> passes,
		int output,
		List<Integer> reset,
		List<Control> controls,
		HostDirective.Orientation orientation,
		Sound sound,
		World world) {
	/** The samples a block of a sound has, one a pixel. */
	public static final int SOUND_BLOCK = 256;

	/**
	 * What is left once linking knows which passes read a backbuffer that
	 * no line says: the others only seemed to.
	 */
	public RenderPlan linked(boolean[] backbuffer) {
		List<Pass> linked = new ArrayList<>();
		for (int i = 0; i < passes.size(); ++i) {
			Pass pass = passes.get(i);
			List<Input> inputs = new ArrayList<>();
			for (Input input : pass.inputs()) {
				if (input.line() > 0 || backbuffer[i]) {
					inputs.add(input);
				}
			}
			linked.add(new Pass(pass.program(), inputs, pass.target(),
					pass.starts(), pass.history(), pass.perFrame(),
					pass.draw(), pass.loop(), pass.keep()));
		}
		return new RenderPlan(programs, linked, output, reset, controls,
				orientation, sound, world);
	}

	public RenderPlan {
		programs = List.copyOf(programs);
		passes = List.copyOf(passes);
		reset = List.copyOf(reset);
		controls = List.copyOf(controls);
	}

	public RenderPlan(List<Program> programs, List<Pass> passes, int output,
			List<Integer> reset) {
		this(programs, passes, output, reset, List.of(), null, null, null);
	}

	/**
	 * Whether the sound may be made of what the microphone or other apps
	 * say: it reads a pass, and any program of the picture reads those. Not
	 * which pass it goes through: a way overlooked would record a room.
	 */
	public boolean hearsRoom() {
		if (sound == null || sound.reads().isEmpty()) {
			return false;
		}
		for (Pass pass : passes) {
			for (Input input : pass.inputs()) {
				String word = input.source().word();
				if (HostDirective.MICROPHONE.equals(word) ||
						HostDirective.PLAYBACK.equals(word)) {
					return true;
				}
			}
		}
		for (Program program : programs) {
			if (saysLoudness(program.lines) || program.vertex != null &&
					saysLoudness(program.vertex.lines)) {
				return true;
			}
		}
		return false;
	}

	private static boolean saysLoudness(List<String> lines) {
		for (String line : lines) {
			if (line.contains("micAmplitude")) {
				return true;
			}
		}
		return false;
	}

	/** The programs of the picture and of its sound, each file once. */
	public List<Program> allPrograms() {
		if (sound == null) {
			return programs;
		}
		Program heard = sound.plan.programs.get(0);
		for (Program program : programs) {
			if (program.file.equals(heard.file)) {
				return programs;
			}
		}
		List<Program> all = new ArrayList<>(programs);
		all.add(heard);
		return all;
	}

	/**
	 * A sound: a plan of one pass, SOUND_BLOCK x 1 half floats, and the
	 * line of file that names it.
	 */
	public record Sound(RenderPlan plan, ProjectPath file, int line) {
		/** What it reads of the picture, each output once. */
		public List<Drawn> reads() {
			Map<Integer, Drawn> reads = new LinkedHashMap<>();
			for (Input input : plan.passes.get(0).inputs()) {
				Source source = input.source();
				if (source.kind() == Source.Kind.DRAWN) {
					int key = source.pass() * Integer.SIZE + source.output();
					Drawn before = reads.get(key);
					reads.put(key, new Drawn(source.pass(), source.output(),
							input.sampling().mipmap() != Mipmap.NONE ||
									before != null && before.mipmaps));
				}
			}
			return List.copyOf(reads.values());
		}
	}

	/** An output of a pass that a sound reads, with mipmaps or without. */
	public record Drawn(int pass, int output, boolean mipmaps) {
	}

	/**
	 * A picture larger than the pass that says it, which is a window in it,
	 * with all passes of its size.
	 *
	 * @param pass   the one whose line says world=
	 * @param size   of the whole
	 * @param window the pass whose output at the location output, a pixel of
	 *               two whole numbers, is the lower left corner
	 * @param step   the corner is a multiple of it, as both sizes are, so
	 *               that every pass moves by whole pixels
	 * @param units  by pass, how many of its pixels a step is, 0x0 for one
	 *               that is no part of it
	 */
	public record World(int pass, Size size, int window, int output, int step,
			List<Size> units) {
		public World {
			units = List.copyOf(units);
		}

		/** Whether pass is a part of it. */
		public boolean has(int pass) {
			return units.get(pass).width > 0;
		}
	}

	/**
	 * One pass file with its includes expanded and host directives blanked.
	 *
	 * @param lines the source the compiler gets, without the lines the
	 *              engine generates
	 * @param head  how many of the lines must stay first; an engine adds
	 *              the lines it generates after them, at the top when 0
	 * @param lacks null for a whole program, as every one of a plan; else,
	 *              of one read where a plan cannot be made, the first file
	 *              its includes name that cannot be read, or file where
	 *              its text has errors but every file named could be read
	 * @param outputs its out variables, as {@link PassOutputs} reads them
	 * @param vertex  its own vertex shader, or null for the engine's, which
	 *                covers the target
	 */
	public record Program(
			ProjectPath file,
			List<String> lines,
			SourceMap sourceMap,
			int head,
			ProjectPath lacks,
			List<PassOutputs.Output> outputs,
			Vertex vertex,
			List<HostDirective.Ask> asks) {
		public Program {
			lines = List.copyOf(lines);
			outputs = List.copyOf(outputs);
			asks = List.copyOf(asks);
		}

		public Program(ProjectPath file, List<String> lines,
				SourceMap sourceMap, int head, ProjectPath lacks,
				List<PassOutputs.Output> outputs, Vertex vertex) {
			this(file, lines, sourceMap, head, lacks, outputs, vertex,
					List.of());
		}

		public Program(ProjectPath file, List<String> lines,
				SourceMap sourceMap, int head, ProjectPath lacks,
				List<PassOutputs.Output> outputs) {
			this(file, lines, sourceMap, head, lacks, outputs, null);
		}

		public Program(ProjectPath file, List<String> lines,
				SourceMap sourceMap, int head, ProjectPath lacks) {
			this(file, lines, sourceMap, head, lacks, List.of());
		}

		public Program(ProjectPath file, List<String> lines,
				SourceMap sourceMap, int head) {
			this(file, lines, sourceMap, head, null, List.of());
		}

		public String text() {
			return lines.isEmpty() ? "" : String.join("\n", lines) + "\n";
		}
	}

	/** What the target of pass holds of the out variable at location. */
	public Format format(int pass, int location) {
		return PassOutputs.format(programs.get(passes.get(pass).program())
				.outputs(), location, passes.get(pass).target().format());
	}

	/** The same of each location that is a bit of read, ascending. */
	public Format[] formats(int pass, int read) {
		Format[] formats = new Format[Integer.bitCount(read)];
		for (int slot = 0, at = 0; slot < formats.length; ++at) {
			if ((read & 1 << at) != 0) {
				formats[slot++] = format(pass, at);
			}
		}
		return formats;
	}

	/**
	 * The vertex shader of a pass, as a {@link Program}'s fragment shader:
	 * includes expanded, host directives blanked; lacks as there.
	 */
	public record Vertex(
			ProjectPath file,
			List<String> lines,
			SourceMap sourceMap,
			int head,
			ProjectPath lacks) {
		public Vertex {
			lines = List.copyOf(lines);
		}
	}

	/**
	 * What the output at location starts as on reset, as a line of file
	 * says: an image, or an output of a pass drawn once with time and frame
	 * at zero.
	 */
	public record Start(int location, Source source, ProjectPath file,
			int line) {
	}

	/**
	 * One draw per project frame into its own target.
	 *
	 * @param starts   what its outputs start as; the others are black
	 * @param history  whether a declared input reads its previous frame
	 * @param perFrame false for a pass only drawn on reset, as an initial
	 *                 source
	 * @param draw     what its vertex shader draws, null when it covers
	 *                 its target
	 * @param loop     the loop it takes turns in, null for none; the passes
	 *                 of one stand side by side
	 * @param keep     which of its outputs outlive the app, null for none
	 */
	public record Pass(
			int program,
			List<Input> inputs,
			Target target,
			List<Start> starts,
			boolean history,
			boolean perFrame,
			HostDirective.Draw draw,
			Loop loop,
			Keep keep) {
		public Pass {
			inputs = List.copyOf(inputs);
			starts = List.copyOf(starts);
		}

		public Pass(int program, List<Input> inputs, Target target,
				List<Start> starts, boolean history, boolean perFrame) {
			this(program, inputs, target, starts, history, perFrame, null, null,
					null);
		}

		// One that covers its target reads as a plan always said.
		@Override
		public String toString() {
			return "Pass[program=" + program + ", inputs=" + inputs +
					", target=" + target + ", starts=" + starts +
					", history=" + history + ", perFrame=" + perFrame +
					(draw != null ? ", draw=" + draw : "") +
					(loop != null ? ", loop=" + loop : "") +
					(keep != null ? ", keep=" + keep : "") + "]";
		}

		/** Whether both take turns in one loop. */
		public boolean takesTurnsWith(Pass other) {
			return loop != null && loop.equals(other.loop);
		}

		/** Whether a pass says how many turns it takes. */
		public boolean isCounted() {
			return loop != null && loop.isCounted();
		}

		public int turns() {
			return loop != null ? loop.turns : 1;
		}

		/** How often it is drawn at a level when it is due, at most. */
		public int runs() {
			return turns() * target.steps();
		}
	}

	/**
	 * The outputs a pass keeps, as bits, those of them that all states
	 * share, and the first line that says so.
	 */
	public record Keep(int locations, int shared, ProjectPath file,
			int line) {
		/** Most bytes one pass keeps: they are read back and written whole. */
		static final int MOST = 1 << 24;

		// Why what the pass draws cannot be kept, or null.
		Said problem(Target target, PassSource source) {
			if (!target.isFixed()) {
				return Said.of(Said.Kind.KEEP_SIZE);
			}
			Size size = target.size(new Size(1, 1));
			long bytes = 0;
			for (int at = 0; at < Integer.SIZE; ++at) {
				if ((locations & 1 << at) != 0) {
					Format format = source.format(at);
					for (int i = 0; i < target.levels(size); ++i) {
						Size level = size.level(i);
						bytes += (long) level.width * level.height *
								format.channels * format.bits / 8;
					}
				}
			}
			// Up, as 16.5 is not at most 16.
			return bytes > MOST ? Said.of(Said.Kind.KEEP_LARGE,
					"" + (bytes + (1 << 20) - 1 >> 20), "" + (MOST >> 20))
					: null;
		}
	}

	/**
	 * Passes drawn one after the other, turns times; line of file says so.
	 * With count, the index of a pass of one pixel, as often as that says in
	 * its out variable at output, at most turns times; else count is -1.
	 */
	public record Loop(ProjectPath file, int line, int turns, int count,
			int output) {
		public Loop(ProjectPath file, int line, int turns) {
			this(file, line, turns, -1, 0);
		}

		public boolean isCounted() {
			return count >= 0;
		}
	}

	/**
	 * A texture a program reads and where it comes from.
	 *
	 * @param uniform the name the program's text declares it with
	 * @param frame   images and engine samplers are always
	 *                {@link Frame#CURRENT}
	 * @param line    of the input directive, from 1, or 0 for a backbuffer
	 *                without one, which linking keeps when it is read
	 */
	public record Input(
			String uniform,
			TextureKind texture,
			Source source,
			Frame frame,
			Sampling sampling,
			ProjectPath file,
			int line) {
	}

	/**
	 * An image, the output of a pass, one of the picture's that a sound
	 * reads (DRAWN: pass is of the picture's plan, image the pass's file),
	 * the engine sampler named by the input's uniform, or what the engine makes of a word (HostDirective.WORDS).
	 * image is null, pass -1 and word null where they do not apply.
	 * output is the location of the pass's out variable that is read.
	 */
	public record Source(Kind kind, ProjectPath image, int pass,
			int output, String word) {
		public enum Kind {IMAGE, PASS, DRAWN, ENGINE, WORD}

		public static final Source ENGINE = new Source(Kind.ENGINE, null, -1);

		public Source(Kind kind, ProjectPath image, int pass) {
			this(kind, image, pass, 0, null);
		}

		// The first out variable and a word that is none are not written:
		// whoever has them reads what the text of a plan always said.
		@Override
		public String toString() {
			return "Source[kind=" + kind + ", image=" + image + ", pass=" +
					pass + (output != 0 ? ", output=" + output : "") +
					(word != null ? ", word=" + word : "") + "]";
		}

		public static Source image(ProjectPath image) {
			return new Source(Kind.IMAGE, image, -1);
		}

		public static Source pass(int pass) {
			return new Source(Kind.PASS, null, pass);
		}

		public static Source pass(int pass, int output) {
			return new Source(Kind.PASS, null, pass, output, null);
		}

		static Source drawn(ProjectPath file, int pass, int output) {
			return new Source(Kind.DRAWN, file, pass, output, null);
		}

		public static Source word(String word) {
			return new Source(Kind.WORD, null, -1, 0, word);
		}
	}

	public record Sampling(
			Filter min,
			Filter mag,
			Mipmap mipmap,
			Wrap wrapS,
			Wrap wrapT) {
		public static final Sampling IMAGE = new Sampling(Filter.LINEAR,
				Filter.LINEAR, Mipmap.NONE, Wrap.CLAMP, Wrap.CLAMP);
		/** Pass outputs, including the backbuffer. */
		public static final Sampling PASS = new Sampling(Filter.NEAREST,
				Filter.NEAREST, Mipmap.NONE, Wrap.CLAMP, Wrap.CLAMP);
		/** The same with its base filter for the mipmap filter. */
		public Sampling withoutMipmap() {
			return withMipmap(Mipmap.NONE);
		}

		public Sampling withMipmap(Mipmap mipmap) {
			return new Sampling(min, mag, mipmap, wrapS, wrapT);
		}

		/** The camera samplers' existing default. */
		public static final Sampling CAMERA = new Sampling(Filter.NEAREST,
				Filter.LINEAR, Mipmap.NONE, Wrap.CLAMP, Wrap.CLAMP);

		// picture tells that the file input names is a picture, not a pass.
		public static ProjectParseResult<Sampling> of(HostDirective.Input input,
				boolean picture) {
			Sampling defaults;
			if (input.word() != null) {
				// Samples, which nothing smooths.
				defaults = PASS;
			} else if (input.source() != null) {
				// Whole numbers, a text's, are read by nearest only.
				defaults = picture && input.texture() != TextureKind.WHOLE
						? IMAGE : PASS;
			} else if (input.isSelf()) {
				defaults = PASS;
			} else {
				defaults = CAMERA;
				if (input.mipmap() != null) {
					return ProjectParseResult.error(
							Said.of(Said.Kind.CAMERA_NO_MIPMAPS),
							input.file(), input.line());
				}
				if ((input.wrapS() != null && input.wrapS() != Wrap.CLAMP) ||
						(input.wrapT() != null && input.wrapT() != Wrap.CLAMP)) {
					return ProjectParseResult.error(
							Said.of(Said.Kind.CAMERA_ONLY_CLAMP),
							input.file(), input.line());
				}
			}
			return ProjectParseResult.success(new Sampling(
					or(input.min(), defaults.min),
					or(input.mag(), defaults.mag),
					or(input.mipmap(), defaults.mipmap),
					or(input.wrapS(), defaults.wrapS),
					or(input.wrapT(), defaults.wrapT)));
		}

		private static <T> T or(T value, T fallback) {
			return value != null ? value : fallback;
		}
	}

	/**
	 * The output of a pass: scaled from the project render size when
	 * width and height are 0, else that fixed size. With of, scaled from
	 * the size of that one.
	 *
	 * @param scale   its share of that size
	 * @param format  of the output where no out variable has one: of
	 *                gl_FragColor, said on formatLine of the pass file
	 * @param present how the running shader's output is scaled to the
	 *                surface; no effect on other passes
	 * @param fps     the most often the pass is drawn a second, and of the
	 *                running shader the whole picture; 0 for every frame
	 * @param steps   how many times it runs when it is drawn, from 1
	 * @param levels  how many mip levels of its target it draws, each
	 *                steps times, from 1
	 * @param order   which of them comes first
	 * @param file    the pass file when there is no target directive
	 * @param line    of the directive, from 1, or 0
	 * @param of      the target of the pass whose size it takes, or null
	 */
	public record Target(
			Scale scale,
			int width,
			int height,
			Format format,
			int formatLine,
			Filter present,
			int fps,
			int steps,
			int levels,
			HostDirective.Order order,
			ProjectPath file,
			int line,
			Target of) implements Serializable {
		public Target(double scale, int width, int height, Format format,
				int formatLine, Filter present, int fps, int steps, int levels,
				HostDirective.Order order, ProjectPath file, int line) {
			this(new Scale(scale), width, height, format, formatLine, present,
					fps, steps, levels, order, file, line, null);
		}

		public static Target of(HostDirective.Target target, Format format,
				int formatLine, ProjectPath file) {
			return of(target, format, formatLine, file, null);
		}

		/** A share of the project size, or of the size of of. */
		public static Target share(Scale scale, Target of) {
			return new Target(scale, 0, 0, null, 0, null, 0, 1, 1, null, null,
					0, of);
		}

		// target may be null, and sized, whose size it takes.
		static Target of(HostDirective.Target target, Format format,
				int formatLine, ProjectPath file, Target sized) {
			if (target == null) {
				return new Target(1, 0, 0, format, formatLine, Filter.NEAREST,
						0, 1, 1, HostDirective.Order.DOWN, file, 0);
			}
			boolean fixed = target.width() != null;
			return new Target(
					target.scale() != null ? target.scale() : new Scale(1),
					fixed ? target.width() : 0,
					fixed ? target.height() : 0,
					format, formatLine,
					target.present() != null ? target.present() : Filter.NEAREST,
					target.fps() != null ? target.fps() : 0,
					target.steps() != null ? target.steps() : 1,
					target.levels() != null ? target.levels() : 1,
					target.order() != null ? target.order()
							: HostDirective.Order.DOWN,
					target.file(), target.line(), sized);
		}

		/** Whether it is the same on every screen. */
		public boolean isFixed() {
			return of != null ? of.isFixed() : width > 0;
		}

		/** Its size for a project size, however large. */
		public Size size(Size project) {
			if (width > 0) {
				return new Size(width, height);
			}
			Size whole = of != null ? of.size(project) : project;
			return new Size(scaled(scale.x, whole.width),
					scaled(scale.y, whole.height));
		}

		// Its size for a project size, or why textures of at most maxSize
		// cannot hold it.
		public ProjectParseResult<Size> size(Size project, int maxSize) {
			Size size = size(project);
			if (size.width > maxSize || size.height > maxSize) {
				return ProjectParseResult.error(Said.of(
						Said.Kind.TARGET_TOO_LARGE,
						size.width + "x" + size.height, maxSize), file, line);
			}
			if (isFixed() && levels > size.levels()) {
				return ProjectParseResult.error(Said.of(
						Said.Kind.LEVELS_TOO_MANY, levels,
						size.width + "x" + size.height, size.levels()),
						file, line);
			}
			return ProjectParseResult.success(size);
		}

		/**
		 * How many levels are drawn of a target of this size. One that
		 * follows the screen has fewer on a small one.
		 */
		public int levels(Size size) {
			return Math.min(levels, size.levels());
		}

		// A written scale has at most six digits after the point, so in
		// millionths it is a whole number and this is exactly that decimal.
		private static int scaled(double scale, int dimension) {
			return (int) Math.max(1,
					Math.round(scale * 1000000) * dimension / 1000000);
		}
	}

	/**
	 * A share of a width and of a height, each a decimal with at most six
	 * digits after the point.
	 */
	public record Scale(double x, double y) implements Serializable {
		public Scale(double both) {
			this(both, both);
		}

		/** As a line says it: 0.5 for both, or 0.5x0.25. */
		public String written() {
			return x == y ? decimal(x) : decimal(x) + "x" + decimal(y);
		}

		// In a plan's text, which BuildRecordTest compares, one number
		// for both reads as that number.
		@Override
		public String toString() {
			return x == y ? String.valueOf(x) : x + "x" + y;
		}

		private static String decimal(double share) {
			return new BigDecimal(share).setScale(6, RoundingMode.HALF_UP)
					.stripTrailingZeros().toPlainString();
		}
	}

	public record Size(int width, int height) {
		/** Of a mip level, as GL has it: halved, rounded down, from 1. */
		public Size level(int level) {
			return new Size(Math.max(1, width >> level),
					Math.max(1, height >> level));
		}

		/** How many mip levels it has, itself the first. */
		public int levels() {
			return 32 - Integer.numberOfLeadingZeros(
					Math.max(width, height));
		}

		// As the engine has always computed it, or why it is invalid.
		public static ProjectParseResult<Size> project(
				int surfaceWidth,
				int surfaceHeight,
				float quality,
				int maxSize) {
			if (surfaceWidth < 1 || surfaceHeight < 1) {
				return ProjectParseResult.error("Invalid surface size " +
						surfaceWidth + "x" + surfaceHeight, null, 0);
			} else if (!(quality > 0) || Float.isInfinite(quality)) {
				return ProjectParseResult.error("Invalid quality " + quality,
						null, 0);
			}
			int width = Math.max(1, Math.round(surfaceWidth * quality));
			int height = Math.max(1, Math.round(surfaceHeight * quality));
			if (width > maxSize || height > maxSize) {
				return ProjectParseResult.error(Said.of(
						Said.Kind.RENDER_TOO_LARGE, width + "x" + height,
						maxSize), null, 0);
			}
			return ProjectParseResult.success(new Size(width, height));
		}
	}
}
