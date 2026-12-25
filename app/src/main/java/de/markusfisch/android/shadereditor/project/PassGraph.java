package de.markusfisch.android.shadereditor.project;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;

/**
 * The pass files reachable from the running shader through shader
 * inputs, current and previous, and initial sources. One normalized
 * path is one pass. Only reachable files are read.
 */
final class PassGraph {
	// source is null when the file cannot be read; problem says why.
	static final class Node {
		final ProjectPath file;
		final ShaderLanguage language;
		final List<Edge> inputs = new ArrayList<>();
		String problem;
		PassSource source;
		final List<Start> starts = new ArrayList<>();
		boolean history;
		boolean perFrame;
		// Whether it is a rule file: X.vert without X.frag, which draws
		// nothing and writes a struct.
		boolean rule;
		// The loop it takes turns in, or null.
		RenderPlan.Loop loop;
		// The pass whose size it takes, or null; not in nodes unless it is
		// drawn too.
		Node sized;
		// Whether the source, with its includes, has an entry point, as
		// far as the pass graph tells.
		boolean entryPoint;
		// Its vertex shader, or null when it covers its target.
		PassSource vertex;
		ProjectPath vertexFile;

		private Node(ProjectPath file) {
			this.file = file;
			language = ShaderLanguage.of(file.toString());
		}

		// How many times it is drawn in a turn, each level steps times.
		int runs() {
			HostDirective.Target target = target();
			return target != null && target.steps() != null
					? target.steps() * levels() : levels();
		}

		// The same in a frame.
		int drawn() {
			return loop != null ? loop.turns() * runs() : runs();
		}

		int fps() {
			HostDirective.Target target = target();
			return target != null && target.fps() != null
					? target.fps() : 0;
		}

		int levels() {
			HostDirective.Target target = target();
			return target != null && target.levels() != null
					? target.levels() : 1;
		}

		private HostDirective.Target target() {
			return source != null ? source.target() : null;
		}

		// What its lines say of keep=yes, or null.
		RenderPlan.Keep keep() {
			int locations = 0;
			HostDirective.Output first = null;
			for (Map.Entry<Integer, HostDirective.Output> of : source != null
					? source.said().entrySet()
					: Map.<Integer, HostDirective.Output>of().entrySet()) {
				if (of.getValue().keep()) {
					locations |= 1 << of.getKey();
					first = first == null ? of.getValue() : first;
				}
			}
			return first != null ? new RenderPlan.Keep(locations,
					first.file(), first.line()) : null;
		}

		boolean hasInitial() {
			return !starts.isEmpty();
		}
	}

	// producer is null for an image or an engine sampler.
	// output is the location of the out variable of the producer it reads.
	record Edge(HostDirective.Input input, Node producer, int output) {
	}

	// What said names for the output at location: what a pass draws at
	// location from, or an image.
	record Start(HostDirective.Output said, int location, Node pass,
			int from, ProjectPath image) {
	}

	private record Link(Node from, Node to, ProjectPath file, int line,
			String verb) {
	}

	private static final Comparator<Node> BY_PATH = (a, b) ->
			a.file.toString().compareTo(b.file.toString());

	// The warnings of loops, told where nothing is wrong.
	private final List<ProjectDiagnostic> sameTurns = new ArrayList<>();
	/** Passes in execution order, or in discovery order on errors. */
	final List<Node> nodes = new ArrayList<>();
	/** Passes with an initial source, in the order of reset. */
	final List<Node> reset = new ArrayList<>();
	final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
	/**
	 * What the author lets others turn, in the order of the text: the
	 * running shader, then its inputs in their order, then what starts
	 * them, then its sound. A control is its file and constant, however
	 * many passes read it.
	 */
	final List<Control> controls = new ArrayList<>();
	/** The running shader's pass. */
	final Node entry;
	/** What makes its sound, which is no pass of the picture, or null. */
	Node sound;
	/** The pass of one pixel that se ask names, or null: none that fits. */
	Node ask;

	private final Map<ProjectPath, Node> byPath = new HashMap<>();
	// The files inputs name that are pictures, by their bytes.
	private final Set<ProjectPath> pictures = new HashSet<>();
	private final CapturedFiles files;
	private final ProjectLimits limits;
	private final Builtins builtins;
	private final ProjectPath running;

	private PassGraph(CapturedFiles files, ProjectPath entry,
			ProjectLimits limits, Builtins builtins) {
		this.files = files;
		this.limits = limits;
		this.builtins = builtins;
		running = entry;
		this.entry = node(entry, entry, 0);
	}

	static PassGraph discover(
			CapturedFiles files,
			ProjectPath entry,
			ProjectLimits limits,
			Builtins builtins) {
		PassGraph graph = new PassGraph(files, entry, limits, builtins);
		if (graph.entry.source == null) {
			graph.error(graph.entry.file, 0, about(graph.entry.file,
					graph.entry.problem));
		} else if (!graph.entry.entryPoint) {
			int line = graph.entry.source.shaderToyLine();
			graph.error(graph.entry.file, line, line > 0
					? ProjectDiagnostic.SHADERTOY_FORM
					: "defines no " + graph.entry.language.entryPoint() +
					", so it cannot run");
		}
		graph.findAsk();
		graph.findSound();
		Set<Node> seen = new HashSet<>();
		graph.collectControls(graph.entry, seen);
		graph.collectControls(graph.ask, seen);
		graph.collectControls(graph.sound, seen);
		graph.findSizes();
		graph.validate();
		return graph;
	}

	// A size is said by the text of the file it names, so that alone is
	// read of one that nothing draws: only an error in that line counts,
	// and what a file run by itself leaves out keeps its size.
	private void findSizes() {
		Map<ProjectPath, Node> read = new HashMap<>(byPath);
		Map<Node, Set<Link>> sizes = new HashMap<>();
		Deque<Node> left = new ArrayDeque<>(nodes);
		while (!left.isEmpty()) {
			Node node = left.remove();
			HostDirective.Target said = node.target();
			if (said == null || said.of() == null) {
				continue;
			}
			ProjectPath file = ShaderLanguage.passFile(said.of());
			Node of = read.get(file);
			if (of == null) {
				of = new Node(file);
				read.put(file, of);
				of.problem = problem(file, of.language);
				if (of.problem == null) {
					of.source = of.language.pass(files, file, limits,
							builtins, false);
					of.entryPoint = of.source.entryPoint();
					for (ProjectDiagnostic problem : of.source.diagnostics()) {
						if (problem.severity() ==
								ProjectDiagnostic.Severity.ERROR) {
							// It may be why no entry point is found.
							of.entryPoint = true;
							if (isOfSize(problem)) {
								diagnostics.add(problem);
							}
						}
					}
					left.add(of);
				}
			}
			if (of.problem != null || !of.entryPoint) {
				error(said.file(), said.line(), of.problem != null ? of.problem
						: file + " defines no " + of.language.entryPoint() +
						", so it is no pass and has no size");
				continue;
			}
			node.sized = of;
			link(sizes, node, of, said.file(), said.line(), "is sized as");
		}
		isAcyclic(sizes, "Size cycle",
				"write size=WIDTHxHEIGHT in one of them", false);
	}

	private boolean isOfSize(ProjectDiagnostic problem) {
		String text = files.read(problem.file()) instanceof
				ProjectFiles.Content content
				? SourceText.decode(content.bytes()) : null;
		String[] lines = text != null ? text.split("\n", -1) : new String[0];
		return problem.line() > 0 && problem.line() <= lines.length &&
				PassLine.saysSize(lines[problem.line() - 1]);
	}

	// The passes and the sound, a file that is both once.
	List<Node> all() {
		List<Node> all = new ArrayList<>(nodes);
		if (sound != null && !byPath.containsKey(sound.file)) {
			all.add(sound);
		}
		return all;
	}

	private void collectControls(Node node, Set<Node> seen) {
		if (node == null || !seen.add(node)) {
			return;
		}
		List<Control> own = new ArrayList<>();
		if (node.source != null) {
			own.addAll(node.source.controls());
		}
		if (node.vertex != null) {
			own.addAll(node.vertex.controls());
		}
		for (Control control : own) {
			Control speed = null;
			boolean known = false;
			for (Control other : controls) {
				known |= other.key().equals(control.key());
				speed = other.kind() == Control.Kind.SPEED ? other : speed;
			}
			if (known) {
				continue;
			} else if (speed != null && control.kind() == Control.Kind.SPEED) {
				error(control.file(), control.line(), "time is a control " +
						"already, in " + speed.file() + ":" + speed.line() +
						"; the speed is set once in a shader");
				continue;
			}
			controls.add(control);
		}
		for (Edge edge : node.inputs) {
			collectControls(edge.producer, seen);
		}
		for (Start start : node.starts) {
			collectControls(start.pass, seen);
		}
	}

	// A problem of the file that runs is located at it, so it does not
	// name it again; a database shader is shown without a file at all.
	private static String about(ProjectPath file, String problem) {
		String named = file + " ";
		return problem.startsWith(named)
				? problem.substring(named.length())
				: problem;
	}

	private Node node(ProjectPath named, ProjectPath from, int line) {
		// The vertex shader of a pass stands for it.
		ProjectPath file = there(ShaderLanguage.passOf(named.toString()));
		file = file != null ? file : named;
		Node node = byPath.get(file);
		if (node != null) {
			return node;
		}
		node = new Node(file);
		byPath.put(file, node);
		nodes.add(node);
		node.problem = problem(file, node.language);
		if (node.problem != null) {
			return node;
		}
		node.source = node.language.pass(files, file, limits, builtins,
				false);
		// Not told for a file with errors of its own: they come first,
		// and may be why no entry point is found.
		node.entryPoint = node.source.entryPoint() ||
				hasError(node.source.diagnostics());
		diagnostics.addAll(node.source.diagnostics());
		HostDirective.Draw draw = node.source.draw();
		// One that says what it draws only lacks its fragment shader.
		node.rule = draw == null && node.source.writesStruct() &&
				ShaderLanguage.passOf(file.toString()) != null;
		if (node.rule) {
			checkRule(node);
		} else if (draw != null) {
			String name = file.getFileName();
			String stem = name.contains(".")
					? name.substring(0, name.lastIndexOf('.')) : name;
			error(draw.file(), draw.line(), node.language.directive("draw") +
					" belongs in the vertex shader of a pass, a file " + stem +
					ShaderLanguage.VERTEX + " beside " + stem +
					ShaderLanguage.PASS);
		}
		addInputs(node, node.source.inputs());
		vertex(node);
		addBackbuffer(node);
		addTiles(node);
		for (Map.Entry<Integer, HostDirective.Output> of :
				node.source.said().entrySet()) {
			start(node, of.getKey(), of.getValue());
		}
		for (HostDirectives.Reference reference :
				node.source.references()) {
			source(reference.path(), reference.file(), reference.line());
		}
		return node;
	}

	private void checkRule(Node node) {
		PassSource rule = node.source;
		if (node.file.equals(running)) {
			error(node.file, 0, "is a rule file and draws nothing; run the " +
					"shader that reads it");
		}
		HostDirective.Target target = rule.target();
		if (target != null && (target.width() != null ||
				target.scale() != null || target.of() != null ||
				target.levels() != null || target.order() != null ||
				target.present() != null || target.tiles() != null ||
				target.orientation() != null)) {
			error(target.file(), target.line(), "A rule file draws nothing, " +
					"only fps= and steps= apply to it; remove the rest");
		}
		for (HostDirective.Output said : rule.said().values()) {
			if (said.format() != null || said.initial() != null) {
				error(said.file(), said.line(), "A rule file writes no " +
						"picture, only keep=yes applies to it; remove the rest");
			}
		}
		if (hasError(rule.diagnostics())) {
			return;
		}
		List<PassOutputs.Output> outputs = rule.outputs();
		if (outputs.size() != 1 || outputs.get(0).conditional()) {
			SourceLocation at = rule.sourceMap().locate(
					outputs.get(outputs.size() - 1).line());
			error(at.file(), at.line(), "A rule file writes one " +
							"struct: declare it once, outside #if, as in " +
							"out Hero hero;");
		}
		for (int i = 0; i < rule.code().size(); ++i) {
			if (Word.find(rule.code().get(i), "gl_VertexID", 0) >= 0) {
				SourceLocation at = rule.sourceMap().locate(i + 1);
				error(at.file(), at.line(), "A rule file runs once, not for " +
						"each vertex; remove gl_VertexID");
				break;
			}
		}
	}

	private void start(Node node, int location, HostDirective.Output said) {
		ProjectPath initial = said.initial();
		Node shader = initial != null
				? source(initial, said.file(), said.line()) : null;
		if (shader == null ? !pictures.contains(initial)
				: shader.source == null) {
			return;
		} else if (shader != null && shader.rule) {
			error(said.file(), said.line(), initial + " is a rule file and " +
					"draws nothing to start as");
			return;
		}
		List<PassOutputs.Output> drawn = shader != null
				? shader.source.outputs() : List.of();
		String name = null;
		for (PassOutputs.Output output : node.source.outputs()) {
			name = output.location() == location ? output.name() : name;
		}
		int from = PassOutputs.start(drawn, name);
		if (from < 0) {
			error(said.file(), said.line(), initial + " has the outputs " +
					PassOutputs.list(drawn) + ": the one this starts as is " +
					"the one of the same name" + (name != null ? ", " +
					name + ", which it lacks" : ""));
			return;
		}
		node.starts.add(new Start(said, location, shader, from, initial));
	}

	// Why file cannot be a shader in language, or null.
	private String problem(ProjectPath file, ShaderLanguage language) {
		ProjectFiles.Read read = files.read(file);
		String problem = CapturedFiles.problem(file, read);
		if (problem != null) {
			return problem;
		}
		// A pass is text, whatever the file is called.
		FileKind kind = FileKind.of(((ProjectFiles.Content) read).bytes());
		return kind == FileKind.PICTURE ? file + " is a picture, not a shader"
				: kind != FileKind.TEXT ? file + " is not text"
				: language.refusal(file);
	}

	private void addInputs(Node node, List<HostDirective.Input> inputs) {
		for (HostDirective.Input input : inputs) {
			if (input.uniform().equals(HostDirective.TILES)) {
				error(input.file(), input.line(), input.uniform() + " is " +
						"what where= is read by, give it another name");
				continue;
			}
			// Each is resolved and told on its own.
			Node producer = input.isSelf() ? node : source(input.source(),
					input.file(), input.line());
			if (producer == node && input.source() != null) {
				error(input.file(), input.line(), input.source() + " reads " +
						"itself by its name: write se input self" +
						(input.frame() == Frame.PREVIOUS || node.runs() == 1
								? " frame=previous" : ""));
				continue;
			}
			Edge edge = new Edge(input, producer,
					check(node, input, producer));
			// One name in both files of a pass is one input.
			Edge same = null;
			for (Edge other : node.inputs) {
				same = other.input.uniform().equals(input.uniform()) &&
						!other.input.file().equals(input.file())
						? other : same;
			}
			if (same != null) {
				if (resolved(same) && resolved(edge) &&
						!sameRead(same, edge)) {
					HostDirective.Input first = same.input;
					error(input.file(), input.line(), input.uniform() +
							" is an input in " + first.file() + ":" +
							first.line() + " already, which reads it " +
							"otherwise; write it once");
				}
				continue;
			}
			node.inputs.add(edge);
			if (producer != null && input.frame() == Frame.PREVIOUS) {
				producer.history = true;
			}
		}
	}

	// A uniform backbuffer without a line reads what one with self
	// frame=previous does. Its text may only seem to have one: linking
	// knows, and leaves out what the program does not have.
	private static void addBackbuffer(Node node) {
		List<String> code = new ArrayList<>(node.source.code());
		if (node.vertex != null) {
			code.addAll(node.vertex.code());
		}
		boolean named = false;
		for (String line : code) {
			named |= line.contains("backbuffer");
		}
		for (Edge edge : node.inputs) {
			named &= !edge.input.uniform().equals("backbuffer");
		}
		if (named) {
			node.inputs.add(0, new Edge(HostDirective.Input.backbuffer(
					node.file), node, 0));
			node.history = true;
		}
	}

	// The pass that says which tiles of node are drawn is drawn before it, as
	// what an input reads, and is one: its vertices read it.
	private void addTiles(Node node) {
		HostDirective.Target said = node.target();
		if (said == null || said.tiles() == null) {
			return;
		}
		ProjectPath file = said.tiles();
		if (ShaderLanguage.passFile(file).equals(node.file)) {
			error(said.file(), said.line(), file + " cannot say its own " +
					"tiles: name a small pass that reads it with " +
					"frame=previous");
			return;
		}
		Node busy = source(file, said.file(), said.line());
		if (busy == null) {
			if (pictures.contains(file)) {
				error(said.file(), said.line(), file + " is a picture; " +
						"where= names a pass, whose red says where this one " +
						"is drawn");
			}
			return;
		} else if (busy.source == null) {
			return;
		} else if (busy.rule) {
			error(said.file(), said.line(), file + " is a rule file and " +
					"draws nothing; where= names a pass, whose red says " +
					"where this one is drawn");
			return;
		}
		List<PassOutputs.Output> outputs = busy.source.outputs();
		int location = PassOutputs.above(outputs, 0);
		if (location < 0) {
			error(said.file(), said.line(), "where= needs a pass with one " +
					"output, and " + file + " has " +
					PassOutputs.list(outputs));
		} else if (node.vertex != null) {
			error(said.file(), said.line(), "where= is of a pass that " +
					"covers its target, and " +
					node.vertexFile.getFileName() + " says what this one " +
					"draws; remove where=");
		} else if (node != entry && node.fps() > 0 &&
				node.fps() != busy.fps()) {
			// What it marks between two draws of node nobody would see.
			error(said.file(), said.line(), "A pass and its tiles are " +
					"drawn together, write fps=" + node.fps() + " in " + file +
					" too");
		}
		location = Math.max(0, location);
		node.inputs.add(new Edge(new HostDirective.Input(said.file(),
				said.line(), HostDirective.TILES,
				busy.source.format(location).whole ? TextureKind.WHOLE
						: TextureKind.FLAT, file, null, null, null, null,
				null, null), busy, location));
	}

	// Whether what edge reads was found: a pass, a picture or what the
	// engine provides.
	private boolean resolved(Edge edge) {
		ProjectPath source = edge.input.source();
		return source == null || edge.producer != null ||
				pictures.contains(source);
	}

	// Whether b reads what a does, as both resolve: the same pass or
	// picture, out variable, frame and sampling, defaults applied.
	private boolean sameRead(Edge a, Edge b) {
		boolean picture = a.producer == null && a.input.source() != null;
		ProjectParseResult<RenderPlan.Sampling> was =
				RenderPlan.Sampling.of(a.input, picture);
		ProjectParseResult<RenderPlan.Sampling> is =
				RenderPlan.Sampling.of(b.input, picture);
		if (!is.isSuccess()) {
			// Told as for any input.
			diagnostics.add(is.diagnostic());
			return true;
		}
		return a.producer == b.producer && a.output == b.output &&
				(a.producer != null || Objects.equals(a.input.source(),
						b.input.source())) &&
				texture(a.input) == texture(b.input) &&
				(a.producer == null || frame(a.input) == frame(b.input)) &&
				was.isSuccess() && was.value().equals(is.value());
	}

	private static TextureKind texture(HostDirective.Input input) {
		return input.texture() != null ? input.texture() : TextureKind.FLAT;
	}

	private static Frame frame(HostDirective.Input input) {
		return input.frame() != null ? input.frame() : Frame.CURRENT;
	}

	// The vertex shader of a pass X.frag is X.vert beside it; a file there
	// that cannot be read is an error of the pass. Its inputs are the
	// pass's, its target is not its own.
	private void vertex(Node node) {
		ProjectPath file = there(ShaderLanguage.vertexOf(
				node.file.toString()));
		if (file == null) {
			return;
		}
		ShaderLanguage language = ShaderLanguage.of(file.toString());
		String problem = problem(file, language);
		if (problem != null) {
			error(node.file, 0, problem);
			return;
		}
		PassSource vertex = language.pass(files, file, limits, builtins,
				true);
		node.vertex = vertex;
		node.vertexFile = file;
		diagnostics.addAll(vertex.diagnostics());
		HostDirective.Target target = vertex.target();
		HostDirective.Draw draw = vertex.draw();
		// Of several outputs the first that cannot be blended.
		HostDirective.Format format = node.source.format(0);
		for (PassOutputs.Output output : node.source.outputs()) {
			format = format.bits == 32 ? format
					: node.source.format(output.location());
		}
		if (target != null) {
			error(target.file(), target.line(), "The target of a pass is " +
					"set in its fragment shader, move this line to " +
					node.file.getFileName());
		}
		if (hasError(vertex.diagnostics())) {
			// Its own errors come first.
		} else if (!vertex.entryPoint()) {
			error(file, 0, "defines no " + language.entryPoint() + ", so " +
					"it cannot be the vertex shader of " +
					node.file.getFileName());
		} else if (draw == null) {
			SourceLocation at = vertex.sourceMap().locate(vertex.head());
			error(file, at != null ? at.line() : 0, file.getFileName() +
					" does not say what it draws: add " +
					language.directive("draw") +
					" points vertices=1000 blend=add");
		} else if (draw.blend() == null) {
			// Without blend, what is nearer will hide what is behind.
			error(draw.file(), draw.line(), "Without blend= a later " +
					"version draws what is nearer over what is behind; " +
					"this one needs blend=add or blend=mix");
		} else if (format.bits == 32) {
			error(draw.file(), draw.line(), "blend=" +
					draw.blend().name().toLowerCase(Locale.ROOT) + " into " +
					(format.whole ? "whole numbers is not possible"
					: "a 32-bit float target is not possible; write format=" +
					(format.channels == 4 ? "rgba16f" : format.channels == 2
					? "rg16f" : "r16f") + " in " + node.file.getFileName()));
		}
		HostDirectives.Reference sound = vertex.sound();
		if (sound != null) {
			error(sound.file(), sound.line(), "The sound of a shader is " +
					"named in its fragment shader, move this line to " +
					node.file.getFileName());
		}
		HostDirectives.Reference ask = vertex.ask();
		if (ask != null) {
			error(ask.file(), ask.line(), "The se ask pass of a shader is " +
					"named in its fragment shader, move this line to " +
					node.file.getFileName());
		}
		HostDirective.Loop loop = vertex.loop();
		if (loop != null) {
			error(loop.file(), loop.line(), "The loop of a pass is said in " +
					"its fragment shader, move this line to " +
					node.file.getFileName());
		}
		addInputs(node, vertex.inputs());
		for (HostDirectives.Reference reference : vertex.references()) {
			source(reference.path(), reference.file(), reference.line());
		}
	}

	// The pass se ask names in the file that runs: one more pass of the
	// picture, which nothing has to read. A pass that another reads keeps
	// its own line for when it runs itself.
	// Looked at before it joins the passes: what cannot be asked and
	// nothing else reads is not drawn, and lists no controls.
	private void findAsk() {
		HostDirectives.Reference from = entry.source != null
				? entry.source.ask()
				: null;
		if (from == null) {
			return;
		}
		// The vertex shader of a pass stands for it.
		ProjectPath file = there(ShaderLanguage.passOf(
				from.path().toString()));
		file = file != null ? file : from.path();
		PassSource pass = shader(file);
		boolean broken = pass != null && hasError(pass.diagnostics());
		if (pass == null || !broken && !pass.entryPoint()) {
			warn(Said.of(Said.Kind.ASK_NO_PASS, from.path().toString()),
					from);
		} else if (!broken && (file.equals(entry.file) ||
				!ofOnePixel(pass))) {
			warn(Said.of(Said.Kind.ASK_SIZE, file.toString()), from);
		} else {
			// The errors of a shader stay errors.
			ask = source(from.path(), from.file(), from.line());
		}
	}

	// The text of file as a pass, or null: missing, a picture, a model.
	private PassSource shader(ProjectPath file) {
		Node node = byPath.get(file);
		if (node != null) {
			return node.source;
		}
		ProjectFiles.Read read = files.read(file);
		if (CapturedFiles.problem(file, read) != null ||
				file.toString().toLowerCase(Locale.ROOT).endsWith(".obj") ||
				FileKind.of(((ProjectFiles.Content) read).bytes()) !=
						FileKind.TEXT) {
			return null;
		}
		return ShaderLanguage.of(file.toString()).pass(files, file, limits,
				builtins, false);
	}

	// A tap reads the first pixel of what it drew in the frame before the
	// finger left: one that draws more, another format or not in every
	// frame is not asked.
	private static boolean ofOnePixel(PassSource pass) {
		HostDirective.Target said = pass.target();
		return said != null && Integer.valueOf(1).equals(said.width()) &&
				Integer.valueOf(1).equals(said.height()) &&
				said.fps() == null && said.levels() == null &&
				pass.format(0) == HostDirective.Format.RGBA8;
	}

	private void warn(Said said, HostDirectives.Reference at) {
		diagnostics.add(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.WARNING, said, at.file(),
				at.line()));
	}

	// The shader se sound names in the file that runs: its inputs
	// are pictures and its own block before. A pass that another reads
	// keeps its own line for when it runs itself.
	private void findSound() {
		HostDirectives.Reference from = entry.source != null
				? entry.source.sound()
				: null;
		if (from == null) {
			warnOfSilence();
			return;
		}
		ProjectPath file = from.path();
		Node node = new Node(file);
		ProjectFiles.Read read = files.read(file);
		String problem = CapturedFiles.problem(file, read);
		if (problem == null && FileKind.of(((ProjectFiles.Content) read)
				.bytes()) != FileKind.TEXT) {
			problem = file + " is not a shader; name one that writes a " +
					"sample into each pixel";
		} else if (problem == null) {
			problem = node.language.refusal(file);
		}
		if (problem != null) {
			error(from.file(), from.line(), problem);
			return;
		}
		Node drawn = byPath.get(file);
		node.source = drawn != null && drawn.source != null
				? drawn.source
				: node.language.pass(files, file, limits, builtins,
						false);
		sound = node;
		if (drawn == null) {
			diagnostics.addAll(node.source.diagnostics());
			ProjectPath unused = there(ShaderLanguage.vertexOf(
					file.toString()));
			if (unused != null) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING, unused + " is " +
						"not used: a sound has no vertex shader",
						from.file(), from.line()));
			}
		}
		if (!node.source.entryPoint() &&
				!hasError(node.source.diagnostics())) {
			error(from.file(), from.line(), file + " defines no " +
					node.language.entryPoint() + ", so it makes no sound");
		}
		HostDirectives.Reference own = node.source.sound();
		// Whatever else the file is, as the sound it has none.
		if (own != null) {
			error(own.file(), own.line(), "A sound has no sound itself, " +
					"remove the line");
		}
		HostDirectives.Reference asked = node.source.ask();
		if (asked != null) {
			error(asked.file(), asked.line(), "A sound has no buttons, " +
					"remove se ask");
		}
		HostDirective.Target target = node.source.target();
		if (target != null) {
			error(target.file(), target.line(), "A sound is always drawn " +
					"256 samples at a time, remove se pass");
		}
		// The samples are read as floats.
		for (HostDirective.Output output : node.source.said().values()) {
			error(output.file(), output.line(), "A sound is always made of " +
					"the same numbers and starts with none, remove " +
					"se output");
		}
		if (node.source.format(0).whole) {
			error(from.file(), from.line(), file + " draws whole numbers " +
					"and makes no sound, write out vec4 there");
		}
		HostDirective.Loop loop = node.source.loop();
		if (loop != null) {
			error(loop.file(), loop.line(), "A sound takes no turns, " +
					"remove se loop");
		}
		HostDirective.Draw draw = node.source.draw();
		if (draw != null) {
			error(draw.file(), draw.line(), "A sound is no vertex shader, " +
					"remove se draw");
		}
		for (HostDirective.Input input : node.source.inputs()) {
			String why = notInASound(node, input);
			if (why != null) {
				error(input.file(), input.line(), why);
			}
			Node self = input.isSelf() ? node : null;
			node.inputs.add(new Edge(input, self, check(node, input, self)));
			node.history |= self != null;
		}
		addBackbuffer(node);
	}

	private void warnOfSilence() {
		for (Node node : nodes) {
			for (Edge edge : node.inputs) {
				HostDirective.Input input = edge.input;
				if (HostDirective.SOUND.equals(input.word())) {
					diagnostics.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.WARNING,
							input.uniform() + " reads silence, because " +
									entry.file + " has no sound; name one " +
									"there with se sound \"Song.frag\"",
							input.file(), input.line()));
				}
			}
		}
	}

	private String notInASound(Node node, HostDirective.Input input) {
		if (HostDirective.SOUND.equals(input.word())) {
			return "A sound cannot read all that was heard; the block of " +
					"samples before is se input self frame=previous";
		} else if (input.isSelf()) {
			return null;
		} else if (input.word() != null) {
			return "A sound cannot read the " + input.word() + ", which " +
					"would hear it; read it in a pass of the picture";
		} else if (input.texture() == TextureKind.EXTERNAL) {
			return "A sound cannot read the camera, remove it";
		} else if (input.source() == null) {
			return null;
		}
		ProjectFiles.Read read = files.read(input.source());
		String problem = CapturedFiles.problem(input.source(), read);
		if (problem != null) {
			return problem;
		} else if (FileKind.of(((ProjectFiles.Content) read).bytes()) ==
				FileKind.PICTURE) {
			pictures.add(input.source());
			return null;
		}
		return "A sound reads pictures but no passes; the block of " +
				"samples before is se input self frame=previous";
	}

	// The file at path, null for none, when one is there, readable or not.
	private ProjectPath there(String path) {
		ProjectPath file = path != null ? ProjectPath.parse(path).value()
				: null;
		return file != null && files.exists(file) ? file : null;
	}


	// Return the pass of a source that is text, null for a picture:
	// what a file an input names is used as follows from its bytes.
	private Node source(ProjectPath source, ProjectPath from, int line) {
		if (source == null) {
			return null;
		} else if (source.toString().toLowerCase(Locale.ROOT)
				.endsWith(".obj")) {
			// Kept for models, whatever the file holds.
			error(from, line, source + " is a model, which this version " +
					"does not use yet; it cannot be an input");
			return null;
		}
		ProjectFiles.Read read = files.read(source);
		String problem = CapturedFiles.problem(source, read);
		if (problem != null) {
			String name = source.getFileName();
			error(from, line, read == null && HostDirective.WORDS.contains(name)
					? problem + String.format(CapturedFiles.WITHOUT_QUOTES, name)
					: problem);
			return null;
		}
		FileKind kind = FileKind.of(((ProjectFiles.Content) read).bytes());
		if (kind == FileKind.PICTURE || kind == FileKind.TEXT &&
				FileKind.words(source.toString())) {
			// A text is drawn into a picture.
			pictures.add(source);
			return null;
		} else if (kind == FileKind.OTHER) {
			error(from, line, source + " is neither a picture (PNG, " +
					"JPEG) nor text");
			return null;
		}
		boolean seen = byPath.containsKey(source);
		Node producer = node(source, from, line);
		if (producer != null && producer.source == null) {
			error(from, line, producer.problem);
		} else if (producer != null && !producer.entryPoint && !seen) {
			int toy = producer.source.shaderToyLine();
			error(from, line, source + (toy > 0
					? " is Shadertoy's form; open it to convert it"
					: " defines no " + producer.language.entryPoint() +
					", so it cannot be an input; include it instead"));
			// In the pass itself, where the offer to convert is.
			if (toy > 0) {
				error(source, toy, ProjectDiagnostic.SHADERTOY_PASS);
			}
		}
		return producer;
	}

	// The options of an input that depend on what its file is; the
	// location it reads of a pass.
	private int check(Node node, HostDirective.Input input,
			Node producer) {
		ProjectPath source = input.source();
		if (producer != null) {
			if (producer.source == null) {
				return 0;
			} else if (producer == node && node.runs() == 1 &&
					input.frame() != Frame.PREVIOUS) {
				error(input.file(), input.line(), "self is what the run " +
						"just before drew in this frame, and this pass runs " +
						"once: write self frame=previous");
				return 0;
			}
			boolean values = input.texture() == TextureKind.VALUES;
			if (values != producer.rule) {
				error(input.file(), input.line(), values
						? ShaderLanguage.passOf(producer.file.toString()) != null
						? producer.file + " writes no struct, declare one " +
						"there as in out Hero hero;"
						: producer.file + " draws a picture, read it as " +
						node.language.declaration(TextureKind.FLAT,
								input.uniform())
						: producer.file + " is a rule file, read what it " +
						"writes as " + HostDirectives.BLOCK);
				return 0;
			} else if (values) {
				return 0;
			}
			int location = location(input, producer);
			TextureKind kind = producer.source.format(location).whole
					? TextureKind.WHOLE : TextureKind.FLAT;
			if (input.texture() != null && input.texture() != kind) {
				error(input.file(), input.line(), (kind == TextureKind.WHOLE
						? producer.file + " draws whole numbers, which are read as "
						: "A pass is read as ") +
						node.language.declaration(kind, input.uniform()) +
						", not " + node.language.type(input.texture()));
			}
			return location;
		} else if (source == null) {
			return 0;
		} else if (input.texture() == TextureKind.VALUES) {
			error(input.file(), input.line(), source + " is a picture, read " +
					"it as " + node.language.declaration(TextureKind.FLAT,
							input.uniform()));
		} else if (input.texture() == TextureKind.WHOLE) {
			error(input.file(), input.line(), source + " is a picture and " +
					"holds no whole numbers, read it as " +
					node.language.declaration(TextureKind.FLAT,
							input.uniform()));
		} else if (pictures.contains(source) && input.frame() != null) {
			error(input.file(), input.line(), "frame= applies only to " +
					"a pass, " + source + " is a picture; remove it");
		} else if (pictures.contains(source) && input.output() != null) {
			error(input.file(), input.line(), "output= applies only to " +
					"a pass, " + source + " is a picture; remove it");
		}
		return 0;
	}

	// Where in the producer the input reads: the out variable it names, or
	// the only one there is. A backbuffer without a name is at location 0.
	private int location(HostDirective.Input input, Node producer) {
		List<PassOutputs.Output> outputs = producer.source.outputs();
		boolean first = false;
		for (PassOutputs.Output output : outputs) {
			first |= output.location() == 0;
			if (output.name().equals(input.output())) {
				return Math.max(0, output.location());
			}
		}
		String names = PassOutputs.list(outputs);
		int only = PassOutputs.above(outputs, 0);
		if (input.output() != null) {
			error(input.file(), input.line(), "output=" + input.output() +
					": " + producer.file + " " + (outputs.isEmpty()
					? "has no out variable"
					: "has the out variables " + names));
		} else if (only < 0 && !(first && input.source() == null &&
				input.word() == null)) {
			error(input.file(), input.line(), producer.file + " has the " +
					"outputs " + names + ": name the one to read with " +
					"output=");
		}
		return Math.max(0, only);
	}

	// An initial shader is drawn at reset and sees the initial content
	// of the passes it reads, so it depends on their initial sources.
	private void validate() {
		Map<Node, Set<Link>> current = new HashMap<>();
		Map<Node, Set<Link>> initial = new HashMap<>();
		for (Node node : nodes) {
			for (Start start : node.starts) {
				Node shader = start.pass;
				if (shader == null) {
					continue;
				}
				link(initial, node, shader, start.said.file(),
						start.said.line(), "starts as");
				for (Edge edge : shader.inputs) {
					if (edge.producer != null && edge.producer != shader &&
							edge.producer.hasInitial()) {
						link(initial, shader, edge.producer,
								edge.input.file(), edge.input.line(), "reads");
					}
				}
			}
			for (Edge edge : node.inputs) {
				// What a pass reads of itself its runs before drew.
				if (edge.producer != null && edge.producer != node &&
						edge.input.frame() != Frame.PREVIOUS) {
					link(current, node, edge.producer, edge.input.file(),
							edge.input.line(), "reads");
				}
			}
		}
		markPerFrame();
		for (Node node : nodes) {
			if (node.perFrame && node.source != null &&
					node.source.loop() != null) {
				loop(node, node.source.loop());
			}
		}
		checkRuns();
		List<Node> order = order(current, "Current-frame cycle",
				"read one of them with frame=previous", false);
		if (order != null) {
			order = order(sideBySide(current), "Drawn between two files of " +
					"a loop", "name it in the loop too, or read one of them " +
					"with frame=previous", true);
		}
		List<Node> resetOrder = order(initial, "Initial source cycle",
				"start one of them from an image or from black", false);
		if (resetOrder != null) {
			for (Node node : resetOrder) {
				if (node.hasInitial()) {
					reset.add(node);
				}
			}
		}
		// From the last to the first, as the engine does: only a shader that
		// is drawn on reset reads what other passes start as.
		Set<Node> drawn = new HashSet<>();
		Set<Node> read = new HashSet<>();
		for (int i = reset.size() - 1; i >= 0; --i) {
			Node node = reset.get(i);
			if (!node.history && !read.contains(node)) {
				HostDirective.Output said = node.starts.get(0).said;
				diagnostics.add(Preparation.initialWithoutEffect(node.file,
						said.file(), said.line()));
				continue;
			}
			for (Start start : node.starts) {
				if (start.pass != null && drawn.add(start.pass)) {
					for (Edge edge : start.pass.inputs) {
						read.add(edge.producer);
					}
				}
			}
		}
		for (Node node : nodes) {
			RenderPlan.Keep keep = node.keep();
			// Drawn in tiles, it goes on from its own picture.
			if (keep != null && !node.history && (node.target() == null ||
					node.target().tiles() == null)) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING, "keep=yes has " +
						"no effect because nothing reads the previous frame " +
						"of " + node.file + ", read it with frame=previous " +
						"or remove keep=yes", keep.file(), keep.line()));
			}
		}
		checkVertices(drawn);
		// What an error left out may be what the turns go on by.
		if (!hasError(diagnostics)) {
			diagnostics.addAll(sameTurns);
		}
		if (order != null) {
			nodes.clear();
			nodes.addAll(order);
		}
	}

	// What it names that nothing reads is not drawn, in the loop or not:
	// a file of the loop that runs by itself may leave one out.
	private void loop(Node node, HostDirective.Loop said) {
		RenderPlan.Loop loop = new RenderPlan.Loop(said.file(), said.line(),
				said.turns());
		List<Node> members = new ArrayList<>(List.of(node));
		for (ProjectPath file : said.files()) {
			Node named = byPath.get(file);
			String problem = named == null
					? problem(file, ShaderLanguage.of(file.toString())) : null;
			if (problem != null) {
				error(said.file(), said.line(), problem);
			} else if (named != null && named.perFrame) {
				members.add(named);
			}
		}
		boolean goesOn = false;
		for (Node member : members) {
			if (member.loop != null) {
				error(said.file(), said.line(), member.file + " takes turns " +
						"in the loop on " + member.loop.file() + ":" +
						member.loop.line() + " already; a loop is said once, " +
						"in one of its files");
				return;
			} else if (member.fps() != node.fps()) {
				error(said.file(), said.line(), "The files of a loop are " +
						"drawn together, write the same fps= in " + node.file +
						" and " + member.file);
			}
			member.loop = loop;
			for (Edge edge : member.inputs) {
				goesOn |= members.contains(edge.producer) &&
						frame(edge.input) == Frame.PREVIOUS;
			}
		}
		if (!goesOn) {
			sameTurns.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.WARNING, "Every turn draws " +
					"what the one before did, because no file of the loop " +
					"reads another or itself with frame=previous",
					said.file(), said.line()));
		}
	}

	// What reads a file of a loop from outside is drawn after all of them,
	// and what one of them reads there before all.
	private Map<Node, Set<Link>> sideBySide(Map<Node, Set<Link>> links) {
		Map<Node, Set<Link>> all = new HashMap<>();
		for (Set<Link> out : links.values()) {
			for (Link link : out) {
				for (Node from : beside(link.from, link.to)) {
					for (Node to : beside(link.to, link.from)) {
						link(all, from, to, link.file, link.line, link.verb);
					}
				}
			}
		}
		return all;
	}

	// The files of the loop of node, or itself where other is one too.
	private List<Node> beside(Node node, Node other) {
		List<Node> beside = new ArrayList<>();
		for (Node each : nodes) {
			if (each == node || node.loop != null && node.loop != other.loop &&
					each.loop == node.loop) {
				beside.add(each);
			}
		}
		return beside;
	}

	// A build runs its passes at most MAX_RUNS times a frame, those with
	// fps= counted as if they were due; the pass that passes it is told.
	private void checkRuns() {
		int runs = 0;
		for (Node node : nodes) {
			if (!node.perFrame || node.source == null) {
				continue;
			}
			HostDirective.Target target = node.source.target();
			runs += node.drawn();
			if (runs > HostDirective.MAX_RUNS) {
				error(target != null ? target.file() : node.file,
						target != null ? target.line() : 0,
						"The passes of this build would run more than " +
								HostDirective.MAX_RUNS + " times a frame; " +
								"lower steps=, levels= or the turns of a loop, " +
								"here or in another pass");
				return;
			}
		}
	}

	// The vertices of a frame, each pass's copies as often as it is drawn,
	// are at most MAX_VERTICES; the pass that passes it is told. The first
	// frame draws the most: initial, what others start as, once more.
	private void checkVertices(Set<Node> initial) {
		long vertices = 0;
		for (Node node : nodes) {
			HostDirective.Draw draw = node.vertex != null
					? node.vertex.draw() : null;
			if (draw == null) {
				continue;
			}
			vertices += (long) draw.vertices() * draw.copies() *
					((node.perFrame ? node.drawn() : 0) +
							(initial.contains(node) ? node.levels() : 0));
			if (vertices > HostDirective.MAX_VERTICES) {
				error(draw.file(), draw.line(), "The passes of this build " +
						"would draw more than " + HostDirective.MAX_VERTICES +
						" vertices a frame, copies counted; lower vertices= " +
						"or copies= here or in another pass");
				return;
			}
		}
	}

	private static void link(Map<Node, Set<Link>> links, Node from, Node to,
			ProjectPath file, int line, String verb) {
		Set<Link> out = links.get(from);
		if (out == null) {
			out = new LinkedHashSet<>();
			links.put(from, out);
		}
		out.add(new Link(from, to, file, line, verb));
	}

	private void markPerFrame() {
		Deque<Node> queue = new ArrayDeque<>();
		entry.perFrame = true;
		queue.add(entry);
		if (ask != null && ask != entry) {
			ask.perFrame = true;
			queue.add(ask);
		}
		while (!queue.isEmpty()) {
			for (Edge edge : queue.remove().inputs) {
				if (edge.producer != null && !edge.producer.perFrame) {
					edge.producer.perFrame = true;
					queue.add(edge.producer);
				}
			}
		}
	}

	/**
	 * Report cycles, self-links included. first: the first cycle found
	 * says it all.
	 */
	private boolean isAcyclic(Map<Node, Set<Link>> links, String cycle,
			String hint, boolean first) {
		List<Node> sorted = new ArrayList<>(nodes);
		Collections.sort(sorted, BY_PATH);
		Map<Node, Integer> state = new HashMap<>();
		int errors = diagnostics.size();
		for (Node node : sorted) {
			// The remedy comes first: a row of the code is cut short.
			visit(node, links, state, new ArrayList<>(),
					cycle + ", " + hint + ": %s");
		}
		if (diagnostics.size() > errors) {
			if (first) {
				diagnostics.subList(errors + 1, diagnostics.size()).clear();
			}
			return false;
		}
		return true;
	}

	/**
	 * Report cycles, or return the nodes with every link target before
	 * its source, ties broken by path.
	 */
	private List<Node> order(Map<Node, Set<Link>> links, String cycle,
			String hint, boolean first) {
		if (!isAcyclic(links, cycle, hint, first)) {
			return null;
		}
		List<Node> sorted = new ArrayList<>(nodes);
		Collections.sort(sorted, BY_PATH);
		// Passes are few, so scan for the first ready one by path; a loop
		// that was begun is finished first.
		List<Node> order = new ArrayList<>();
		RenderPlan.Loop begun = null;
		while (order.size() < sorted.size()) {
			Node next = null;
			for (Node node : sorted) {
				if (!order.contains(node) && ready(node, links, order) &&
						(next == null || begun != null &&
								node.loop == begun && next.loop != begun)) {
					next = node;
				}
			}
			order.add(next);
			begun = next.loop;
		}
		return order;
	}

	private static boolean ready(Node node, Map<Node, Set<Link>> links,
			List<Node> placed) {
		for (Link link : out(links, node)) {
			if (!placed.contains(link.to)) {
				return false;
			}
		}
		return true;
	}

	// State 1 is on the current path, 2 is done.
	private void visit(Node node, Map<Node, Set<Link>> links,
			Map<Node, Integer> state, List<Link> path, String message) {
		if (state.containsKey(node)) {
			return;
		}
		state.put(node, 1);
		for (Link link : out(links, node)) {
			Integer seen = state.get(link.to);
			path.add(link);
			if (seen == null) {
				visit(link.to, links, state, path, message);
			} else if (seen == 1) {
				reportCycle(path, message);
			}
			path.remove(path.size() - 1);
		}
		state.put(node, 2);
	}

	private static Set<Link> out(Map<Node, Set<Link>> links, Node node) {
		Set<Link> out = links.get(node);
		return out != null ? out : Set.of();
	}

	private void reportCycle(List<Link> path, String message) {
		Node start = path.get(path.size() - 1).to;
		int first = path.size() - 1;
		while (path.get(first).from != start) {
			--first;
		}
		StringBuilder files = new StringBuilder(start.file.toString());
		StringBuilder sites = new StringBuilder();
		for (Link link : path.subList(first, path.size())) {
			files.append(" -> ").append(link.to.file);
			sites.append(sites.length() > 0 ? ", " : "")
					.append(link.file).append(':').append(link.line)
					.append(' ').append(link.verb).append(' ')
					.append(link.to.file);
		}
		Link at = path.get(first);
		error(at.file, at.line, String.format(message,
				files + " (" + sites + ")"));
	}

	private static boolean hasError(List<ProjectDiagnostic> diagnostics) {
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				return true;
			}
		}
		return false;
	}

	private void error(ProjectPath file, int line, String message) {
		diagnostics.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line));
	}
}
