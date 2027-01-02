package de.markusfisch.android.shadereditor.project;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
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

import de.markusfisch.android.shadereditor.opengl.ExrFile;
import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Format;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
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
		Said problem;
		PassSource source;
		final List<Start> starts = new ArrayList<>();
		boolean history;
		boolean perFrame;
		// The loop it takes turns in, or null.
		RenderPlan.Loop loop;
		// The pass that says how many turns that makes, or null.
		Node count;
		// The pass whose size it takes, or null; not in nodes unless it is
		// drawn too.
		Node sized;
		// Whether the source, with its includes, has an entry point, as
		// far as the pass graph tells.
		boolean entryPoint;
		// Its vertex shader, or null when it covers its target.
		PassSource vertex;
		ProjectPath vertexFile;

		// The pass that says which part of its world it is, or null.
		Node window;
		// How many of its pixels a step of the world is, 0x0 outside of it.
		RenderPlan.Size unit;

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

		// What its lines say of keep=, or null.
		RenderPlan.Keep keep() {
			int locations = 0;
			int shared = 0;
			HostDirective.Output first = null;
			for (Map.Entry<Integer, HostDirective.Output> of : source != null
					? source.said().entrySet()
					: Map.<Integer, HostDirective.Output>of().entrySet()) {
				if (of.getValue().keep()) {
					locations |= 1 << of.getKey();
					shared |= of.getValue().shared() ? 1 << of.getKey() : 0;
					first = first == null ? of.getValue() : first;
				}
			}
			return first != null ? new RenderPlan.Keep(locations,
					shared, first.file(), first.line()) : null;
		}

		boolean hasInitial() {
			return !starts.isEmpty();
		}
	}

	// producer is null for an image or an engine sampler.
	// output is the location of the out variable of the producer it reads.
	// exact is the format of a picture of exact numbers, else null.
	record Edge(HostDirective.Input input, Node producer, int output,
			Format exact) {
		Edge(HostDirective.Input input, Node producer, int output) {
			this(input, producer, output, null);
		}
	}

	// What said names for the output at location: what a pass draws at
	// location from, or an image.
	record Start(HostDirective.Output said, int location, Node pass,
			int from, ProjectPath image) {
	}

	private record Link(Node from, Node to, ProjectPath file, int line,
			Said.Kind verb) {
	}

	// Most pixels the window of a world moves by at once.
	private static final int MAX_STEP = 32;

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
	/** The pass that is a window in a world, or null, and the world's step. */
	Node world;
	int step;
	/** What makes its sound, which is no pass of the picture, or null. */
	Node sound;
	/** The file that is its sound, or null: a shader makes it, or none. */
	ProjectPath song;

	private final Map<ProjectPath, Node> byPath = new HashMap<>();
	// The files inputs name that are pictures, by their bytes.
	private final Set<ProjectPath> pictures = new HashSet<>();
	// Of those, the ones of exact numbers, and what holds them.
	final Map<ProjectPath, Format> exact = new HashMap<>();
	// Those they read as texts.
	final Set<ProjectPath> texts = new HashSet<>();
	private final CapturedFiles files;
	private final ProjectLimits limits;
	private final Builtins builtins;

	private PassGraph(CapturedFiles files, ProjectPath entry,
			ProjectLimits limits, Builtins builtins) {
		this.files = files;
		this.limits = limits;
		this.builtins = builtins;
		this.entry = node(entry, false);
	}

	static PassGraph discover(
			CapturedFiles files,
			ProjectPath entry,
			ProjectLimits limits,
			Builtins builtins) {
		PassGraph graph = new PassGraph(files, entry, limits, builtins);
		Twigl twigl = graph.entry.source != null && !files.ofDatabase() &&
				files.read(graph.entry.file) instanceof ProjectFiles.Content content
				? Twigl.of(SourceText.decode(content.bytes())) : null;
		if (graph.entry.source == null) {
			graph.error(graph.entry.file, 0, about(graph.entry.problem));
		} else if (twigl != null) {
			graph.error(graph.entry.file, twigl.line(), Said.of(twigl.sound()
					? Said.Kind.TWIGL_SOUND : Said.Kind.TWIGL_FORM));
		} else if (!graph.entry.entryPoint) {
			int line = graph.entry.source.shaderToyLine();
			graph.error(graph.entry.file, line, line > 0
					? Said.of(Said.Kind.SHADERTOY_FORM)
					: Said.of(Said.Kind.NO_ENTRY_POINT,
							graph.entry.language.entryPoint()));
		}
		graph.findSound();
		Set<Node> seen = new HashSet<>();
		graph.collectControls(graph.entry, seen);
		graph.collectControls(graph.sound, seen);
		graph.findSizes();
		graph.validate();
		if (!hasError(graph.diagnostics)) {
			graph.findWorld();
		}
		return graph;
	}

	// What is wrong with a line a library brought to pass is told where the
	// user wrote the include there, and names the library's line: of the
	// problems from the one at first on.
	private void sayAtTheInclude(PassSource pass, int first) {
		Set<String> lines = new HashSet<>();
		for (HostDirective.Input input : pass.inputs()) {
			if (isInLib(input.file())) {
				lines.add(input.file() + ":" + input.line());
			}
		}
		if (lines.isEmpty() || first == diagnostics.size()) {
			return;
		}
		Map<String, SourceLocation> includes = new HashMap<>();
		for (SourceLocation at : pass.sourceMap().lines()) {
			SourceLocation site = at;
			while (site != null && !site.isGenerated() &&
					isInLib(site.file())) {
				site = site.includedFrom();
			}
			String line = at.file() + ":" + at.line();
			if (site != null && site != at && lines.contains(line) &&
					!includes.containsKey(line)) {
				includes.put(line, site);
			}
		}
		for (int i = first; i < diagnostics.size(); ++i) {
			ProjectDiagnostic problem = diagnostics.get(i);
			String line = problem.file() + ":" + problem.line();
			SourceLocation at = includes.get(line);
			if (at != null) {
				diagnostics.set(i, new ProjectDiagnostic(problem.severity(),
						Said.of(Said.Kind.NAMED, line, problem.said()),
						at.file(), at.line()));
			}
		}
	}

	private static boolean isInLib(ProjectPath file) {
		return ("/" + file).contains("/lib/");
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
				of.problem = shaderProblem(file, of.language);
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
			// An input may have read it as GLSL by as=.
			Said problem = of.problem != null ? of.problem
					: of.language.refusal(file);
			if (problem != null || !of.entryPoint) {
				error(said.file(), said.line(), problem != null ? problem
						: Said.of(Said.Kind.NO_PASS_SIZE, file.toString(),
								of.language.entryPoint()));
				continue;
			}
			node.sized = of;
			link(sizes, node, of, said.file(), said.line(),
					Said.Kind.LINK_SIZED);
		}
		isAcyclic(sizes, Said.Kind.SIZE_CYCLE, false);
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
			if (control.kind() == Control.Kind.PICTURE) {
				// Read and checked; nothing sets one yet.
				continue;
			}
			Control speed = null;
			boolean known = false;
			for (Control other : controls) {
				known |= other.key().equals(control.key());
				speed = other.kind() == Control.Kind.SPEED ? other : speed;
			}
			if (known) {
				continue;
			} else if (speed != null && control.kind() == Control.Kind.SPEED) {
				error(control.file(), control.line(),
						Said.of(Said.Kind.TIME_CONTROL_TWICE,
						speed.file().toString(), speed.line()));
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
	private static Said about(Said problem) {
		return switch (problem.kind()) {
			case IS_PICTURE_NOT_SHADER -> Said.of(Said.Kind.ENTRY_PICTURE);
			case IS_NOT_TEXT -> Said.of(Said.Kind.ENTRY_NOT_TEXT);
			case OTHER_LANGUAGE ->
					Said.of(Said.Kind.ENTRY_OTHER_LANGUAGE);
			default -> problem;
		};
	}

	// said: an input says that the file is GLSL, whatever its name.
	private Node node(ProjectPath named, boolean said) {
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
		node.problem = said ? problem(file)
				: shaderProblem(file, node.language);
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
		if (draw != null) {
			String name = file.getFileName();
			String stem = name.contains(".")
					? name.substring(0, name.lastIndexOf('.')) : name;
			error(draw.file(), draw.line(), Said.of(Said.Kind.DRAW_IN_VERTEX,
					node.language.directive("draw"), stem));
		}
		addInputs(node, node.source);
		vertex(node);
		addBackbuffer(node);
		addTiles(node);
		HostDirective.Target target = node.target();
		if (target != null && target.window() != null) {
			// Read back, so no frame draws it for the pass itself.
			node.window = source(target.window(), target.file(),
					target.line(), null);
			if (pictures.contains(target.window())) {
				error(target.file(), target.line(), Said.of(
						Said.Kind.WINDOW_PASS, target.window().toString()));
			}
		}
		HostDirective.Loop loop = node.source.loop();
		if (loop != null && loop.count() != null) {
			node.count = source(loop.count(), loop.file(), loop.line(), null);
			if (pictures.contains(loop.count())) {
				error(loop.file(), loop.line(), Said.of(Said.Kind.LOOP_COUNT,
						loop.count().toString()));
			}
		}
		for (Map.Entry<Integer, HostDirective.Output> of :
				node.source.said().entrySet()) {
			start(node, of.getKey(), of.getValue());
		}
		references(node.source);
		return node;
	}

	private void start(Node node, int location, HostDirective.Output said) {
		ProjectPath initial = said.initial();
		Node shader = initial != null
				? source(initial, said.file(), said.line(), null) : null;
		if (shader == null ? !pictures.contains(initial)
				: shader.source == null) {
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
			error(said.file(), said.line(), name != null
					? Said.of(Said.Kind.NO_OUTPUT_NAMED, initial.toString(),
							PassOutputs.list(drawn), name)
					: Said.of(Said.Kind.NO_OUTPUT_TO_START, initial.toString(),
							PassOutputs.list(drawn)));
			return;
		}
		node.starts.add(new Start(said, location, shader, from, initial));
	}

	// Why a place that does not say what file is cannot take it as a
	// shader, or null.
	private Said shaderProblem(ProjectPath file, ShaderLanguage language) {
		Said problem = problem(file);
		return problem != null ? problem : language.refusal(file);
	}

	// Why file holds no shader's text, or null.
	private Said problem(ProjectPath file) {
		ProjectFiles.Read read = files.read(file);
		if (!(read instanceof ProjectFiles.Content content)) {
			return CapturedFiles.said(file, read);
		}
		// A pass is text, whatever the file is called.
		FileKind kind = FileKind.of(content.bytes());
		return kind == FileKind.PICTURE
				? Said.of(Said.Kind.IS_PICTURE_NOT_SHADER, file.toString())
				: kind != FileKind.TEXT
				? Said.of(Said.Kind.IS_NOT_TEXT, file.toString()) : null;
	}

	private void addInputs(Node node, PassSource pass) {
		int problems = diagnostics.size();
		for (HostDirective.Input said : pass.inputs()) {
			HostDirective.Input input = said.ofText();
			if (input.uniform().equals(HostDirective.TILES)) {
				error(input.file(), input.line(), Said.of(Said.Kind.TILES_NAME,
						input.uniform()));
				continue;
			}
			// Each is resolved and told on its own.
			Node producer = input.isSelf() ? node : source(input.source(),
					input.file(), input.line(), input);
			if (producer == node && input.source() != null) {
				error(input.file(), input.line(), Said.of(
						input.frame() == Frame.PREVIOUS || node.runs() == 1
								? Said.Kind.READS_ITSELF_PREVIOUS
								: Said.Kind.READS_ITSELF,
						input.source().toString()));
				continue;
			}
			Edge edge = new Edge(input, producer,
					check(node, input, producer), exact.get(input.source()));
			// One name in both files of a pass is one input, also where
			// both include the line.
			Edge same = null;
			for (Edge other : node.inputs) {
				same = other.input.uniform().equals(input.uniform()) &&
						(!other.input.file().equals(input.file()) ||
								other.input.line() == input.line())
						? other : same;
			}
			if (same != null && input.word() != null &&
					input.word().equals(same.input.word()) &&
					(input.byName() || same.input.byName())) {
				// The line says more than the name in the other file.
				if (same.input.byName()) {
					node.inputs.set(node.inputs.indexOf(same), edge);
				}
				continue;
			} else if (same != null) {
				if (resolved(same) && resolved(edge) &&
						!sameRead(same, edge)) {
					HostDirective.Input first = same.input;
					error(input.file(), input.line(),
							Said.of(Said.Kind.INPUT_TWICE, input.uniform(),
							first.file().toString(), first.line()));
				}
				continue;
			}
			node.inputs.add(edge);
			if (producer != null && input.frame() == Frame.PREVIOUS) {
				producer.history = true;
			}
		}
		sayAtTheInclude(pass, problems);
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
			error(said.file(), said.line(), Said.of(Said.Kind.OWN_TILES,
					file.toString()));
			return;
		}
		Node busy = source(file, said.file(), said.line(), null);
		if (busy == null) {
			if (pictures.contains(file)) {
				error(said.file(), said.line(), Said.of(Said.Kind.TILES_PICTURE,
						file.toString()));
			}
			return;
		} else if (busy.source == null) {
			return;
		}
		List<PassOutputs.Output> outputs = busy.source.outputs();
		int location = PassOutputs.above(outputs, 0);
		if (location < 0) {
			error(said.file(), said.line(), Said.of(Said.Kind.TILES_OUTPUTS,
					file.toString(), PassOutputs.list(outputs)));
		} else if (node.vertex != null) {
			error(said.file(), said.line(), Said.of(Said.Kind.TILES_VERTEX,
					node.vertexFile.getFileName()));
		} else if (node != entry && node.fps() > 0 &&
				node.fps() != busy.fps()) {
			// What it marks between two draws of node nobody would see.
			error(said.file(), said.line(), Said.of(Said.Kind.TILES_FPS,
					node.fps(), file.toString()));
		}
		location = Math.max(0, location);
		node.inputs.add(new Edge(new HostDirective.Input(said.file(),
				said.line(), HostDirective.TILES,
				busy.source.format(location).whole ? TextureKind.WHOLE
						: TextureKind.FLAT, file, null, null, null, null,
				null, null), busy, location));
	}

	private void findWorld() {
		for (Node node : nodes) {
			HostDirective.Target said = node.target();
			if (!node.perFrame || said == null || said.world() == null) {
				continue;
			} else if (world != null) {
				error(said.file(), said.line(), Said.of(Said.Kind.WORLD_TWICE,
						world.file.toString(), world.target().line()));
				return;
			}
			world = node;
		}
		for (Node node : nodes) {
			warnOfUnreadWorld(node);
		}
		if (world == null) {
			return;
		}
		HostDirective.Target said = world.target();
		RenderPlan.Target own = Preparation.target(world);
		RenderPlan.Size size = own.size(new RenderPlan.Size(1, 1));
		RenderPlan.Size whole = said.world();
		Said problem = !own.isFixed()
				? Said.of(Said.Kind.WORLD_FOLLOWS_SCREEN)
				: whole.width() < size.width() ||
				whole.height() < size.height()
				? Said.of(Said.Kind.WORLD_SMALL,
						whole.width() + "x" + whole.height(),
						size.width() + "x" + size.height())
				: !saysCorner(world.window)
				? Said.of(Said.Kind.WINDOW_PASS, said.window().toString())
				: null;
		step = 1;
		for (Node node : nodes) {
			long[][] share = share(node);
			if (share == null || problem != null) {
				continue;
			}
			HostDirective.Target line = node.target();
			if (!widen(node)) {
				return;
			}
			if (node.levels() > 1 && node.history) {
				error(line.file(), line.line(),
						Said.of(Said.Kind.WORLD_LEVELS));
			}
			if (node.history && node.keep() != null &&
					node.keep().shared() != 0) {
				error(node.keep().file(), node.keep().line(),
						Said.of(Said.Kind.WORLD_SHARED));
			}
			for (Start start : node.starts) {
				long[][] other = start.pass != null ? share(start.pass) : null;
				if (!Arrays.deepEquals(other, share) || start.pass.levels() > 1) {
					error(start.said.file(), start.said.line(), Said.of(
							Said.Kind.WORLD_START, start.said.initial()
									.toString(), node.file.toString()));
				}
			}
		}
		// A pass only named on the way has a whole size, though it never
		// moves. All of them are in need, or the size it asks for is refused
		// again.
		boolean odd = (size.width() % step | size.height() % step) != 0;
		long need = step;
		Node unwhole = null;
		for (Node node : nodes) {
			// Above the world there is no share of it.
			for (Node of = problem == null && node != world &&
					share(node) != null ? node.sized : null;
					of != null && of != world; of = of.sized) {
				long[][] share = share(of);
				long part = lcm(share[0][1], share[1][1]);
				need = lcm(need, part);
				if ((size.width() % share[0][1] |
						size.height() % share[1][1]) != 0 ||
						odd && step % part != 0) {
					unwhole = of;
				}
			}
		}
		if (problem == null && unwhole != null) {
			// need is a multiple of step, so size= is told once; world= is
			// not the named pass's matter.
			problem = Said.of(Said.Kind.WORLD_NAMED, unwhole.file.toString(),
					need);
			if ((whole.width() % step | whole.height() % step) != 0) {
				error(said.file(), said.line(),
						Said.of(Said.Kind.WORLD_WHOLE, step));
			}
		} else if (problem == null && (odd ||
				(whole.width() % step | whole.height() % step) != 0)) {
			problem = Said.of(Said.Kind.WORLD_WHOLE, step);
		}
		if (problem != null) {
			error(said.file(), said.line(), problem);
			return;
		}
		for (Node node : nodes) {
			long[][] share = share(node);
			node.unit = share != null
					? new RenderPlan.Size(unit(share[0]), unit(share[1]))
					: new RenderPlan.Size(0, 0);
		}
	}

	// One step for both axes, widened so that node moves by whole pixels.
	// Says where no step does; an axis is blamed only where it alone does it.
	private boolean widen(Node node) {
		long[][] share = share(node);
		long x = lcm(step, share[0][1]);
		long y = lcm(step, share[1][1]);
		long next = lcm(x, share[1][1]);
		if (next <= MAX_STEP) {
			step = (int) next;
			return true;
		}
		error(node.target().file(), node.target().line(),
				(x > MAX_STEP) == (y > MAX_STEP)
						? Said.of(Said.Kind.WORLD_STEP, next)
						: Said.of(Said.Kind.WORLD_STEP_AXIS, next,
						x > MAX_STEP ? "x" : "y"));
		return false;
	}

	private static long lcm(long a, long b) {
		return a / gcd(a, b) * b;
	}

	// A size is only asked, so a pass with world= that nothing reads is not
	// drawn, and what takes its size is no part of a world.
	private void warnOfUnreadWorld(Node node) {
		for (Node of = node.sized; node.perFrame && share(node) == null &&
				of != null; of = of.sized) {
			if (!of.perFrame && of.target() != null &&
					of.target().world() != null) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING, Said.of(
								Said.Kind.WORLD_UNREAD, of.file.toString()),
						node.target().file(), node.target().line()));
				return;
			}
		}
	}

	private int unit(long[] axis) {
		return (int) (step / axis[1] * axis[0]);
	}

	// Whether it is a pixel of two whole numbers, and no part of the world.
	private boolean saysCorner(Node node) {
		return share(node) == null && isPixel(node, "uvec2");
	}

	// Whether it is a pass of one pixel with one output of type.
	private static boolean isPixel(Node node, String type) {
		if (node.source == null) {
			return false;
		}
		RenderPlan.Target target = Preparation.target(node);
		List<PassOutputs.Output> outputs = node.source.outputs();
		return target.isFixed() &&
				target.size(new RenderPlan.Size(1, 1)).equals(
						new RenderPlan.Size(1, 1)) &&
				outputs.size() == 1 && !outputs.get(0).array() &&
				outputs.get(0).type().equals(type);
	}

	// How wide and how high node is beside the window of the world, as
	// fractions in lowest terms, or null where it does not take its size
	// from it.
	private long[][] share(Node node) {
		long[][] of = node == world ? new long[][]{{1, 1}, {1, 1}}
				: node.sized != null ? share(node.sized) : null;
		RenderPlan.Scale scale = node.target() != null
				? node.target().scale() : null;
		return of == null || node == world || scale == null ? of
				: new long[][]{share(of[0], scale.x()),
				share(of[1], scale.y())};
	}

	private static long[] share(long[] of, double scale) {
		if (of[1] > MAX_STEP) {
			return of;
		}
		// With at most six digits after the point.
		long over = of[0] * Math.round(scale * 1000000);
		long under = of[1] * 1000000;
		long common = gcd(over, under);
		return new long[]{over / common, under / common};
	}

	private static long gcd(long a, long b) {
		return b == 0 ? a : gcd(b, a % b);
	}

	// Whether what edge reads was found: a pass, a picture or what the
	// engine provides.
	private boolean resolved(Edge edge) {
		ProjectPath source = edge.input.source();
		return source == null || edge.producer != null ||
				pictures.contains(source) || texts.contains(source);
	}

	// Whether b reads what a does, as both resolve: the same pass or
	// picture, out variable, frame and sampling, defaults applied.
	private boolean sameRead(Edge a, Edge b) {
		boolean picture = a.producer == null && a.input.source() != null &&
				a.exact == null;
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
		Said problem = problem(file);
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
			error(target.file(), target.line(),
					Said.of(Said.Kind.TARGET_IN_FRAGMENT,
					node.file.getFileName()));
		}
		if (hasError(vertex.diagnostics())) {
			// Its own errors come first.
		} else if (!vertex.entryPoint()) {
			error(file, 0, Said.of(Said.Kind.NOT_VERTEX, language.entryPoint(),
					node.file.getFileName()));
		} else if (draw == null) {
			SourceLocation at = vertex.sourceMap().locate(vertex.head());
			error(file, at != null ? at.line() : 0,
					Said.of(Said.Kind.SAYS_NO_DRAW, file.getFileName(),
					language.directive("draw")));
		} else if (draw.blend() == null) {
			// Without blend, what is nearer will hide what is behind.
			error(draw.file(), draw.line(), Said.of(Said.Kind.NEEDS_BLEND));
		} else if (format.bits == 32) {
			error(draw.file(), draw.line(), format.whole
					? Said.of(Said.Kind.BLEND_WHOLE,
							draw.blend().name().toLowerCase(Locale.ROOT))
					: Said.of(Said.Kind.BLEND_FLOAT,
							draw.blend().name().toLowerCase(Locale.ROOT),
							format.channels == 4 ? "rgba16f"
									: format.channels == 2 ? "rg16f" : "r16f",
							node.file.getFileName()));
		}
		HostDirectives.Reference sound = vertex.sound();
		if (sound != null) {
			error(sound.file(), sound.line(),
					Said.of(Said.Kind.SOUND_IN_FRAGMENT,
					node.file.getFileName()));
		}
		HostDirective.Loop loop = vertex.loop();
		if (loop != null) {
			error(loop.file(), loop.line(), Said.of(Said.Kind.LOOP_IN_FRAGMENT,
					node.file.getFileName()));
		}
		addInputs(node, vertex);
		references(vertex);
	}

	// What invalid directives name is read all the same. A file that is
	// text by its ending or another shading language's, or whose line says
	// as=, is only read: the line may have meant it as no pass.
	private void references(PassSource pass) {
		for (HostDirectives.Reference reference : pass.references()) {
			ProjectPath path = reference.path();
			if ((reference.saysAs() ||
					ShaderLanguage.textByDefault(path.toString()) ||
					ShaderLanguage.of(path.toString()).refusal(path) !=
							null) &&
					files.read(path) instanceof ProjectFiles.Content) {
				continue;
			}
			source(path, reference.file(), reference.line(), null);
		}
	}

	// Of a file that is neither a sound nor a shader that makes one: by its
	// name it was meant as a sound, else shader is said.
	private static Said noSound(ProjectPath file, Said shader) {
		return ShaderLanguage.isSoundName(file.getFileName())
				? Said.of(Said.Kind.SONG_NO_SOUND, file.toString())
				: shader;
	}

	// The file se sound names in the one that runs. Of a shader, the inputs are
	// pictures, texts, its own block before and passes of the picture, which
	// are drawn for it where nothing else reads them. A pass that another reads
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
		ProjectFiles.Read read = files.readSound(file);
		Said problem = null;
		if (!(read instanceof ProjectFiles.Content content)) {
			problem = CapturedFiles.said(file, read);
		} else if (FileKind.isSound(content.bytes())) {
			song = file;
			return;
		} else if (FileKind.picture(content.bytes()) != null) {
			problem = noSound(file, Said.of(Said.Kind.NOT_SOUND_SHADER,
					file.toString()));
		} else {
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
						ProjectDiagnostic.Severity.WARNING, Said.of(
						Said.Kind.SOUND_VERTEX_UNUSED, unused.toString()),
						from.file(), from.line()));
			}
		}
		if (!node.source.entryPoint() &&
				!hasError(node.source.diagnostics())) {
			error(from.file(), from.line(), noSound(file, Said.of(
					Said.Kind.MAKES_NO_SOUND, file.toString(),
					node.language.entryPoint())));
		}
		HostDirectives.Reference own = node.source.sound();
		// Whatever else the file is, as the sound it has none.
		if (own != null) {
			error(own.file(), own.line(), Said.of(Said.Kind.SOUND_HAS_SOUND));
		}
		HostDirective.Target target = node.source.target();
		if (target != null) {
			error(target.file(), target.line(),
					Said.of(Said.Kind.SOUND_HAS_PASS));
		}
		// The samples are read as floats.
		for (HostDirective.Output output : node.source.said().values()) {
			error(output.file(), output.line(),
					Said.of(Said.Kind.SOUND_HAS_OUTPUT));
		}
		if (node.source.format(0).whole) {
			error(from.file(), from.line(), Said.of(Said.Kind.SOUND_WHOLE,
					file.toString()));
		}
		HostDirective.Loop loop = node.source.loop();
		if (loop != null) {
			error(loop.file(), loop.line(), Said.of(Said.Kind.SOUND_HAS_LOOP));
		}
		HostDirective.Draw draw = node.source.draw();
		if (draw != null) {
			error(draw.file(), draw.line(), Said.of(Said.Kind.SOUND_HAS_DRAW));
		}
		int problems = diagnostics.size();
		for (HostDirective.Input said : node.source.inputs()) {
			HostDirective.Input input = said.ofText();
			Said why = notInASound(node, input);
			if (why != null) {
				error(input.file(), input.line(), why);
			}
			Node producer = why != null ? null : input.isSelf() ? node
					: source(input.source(), input.file(), input.line(), input);
			node.inputs.add(new Edge(input, producer,
					check(node, input, producer), exact.get(input.source())));
			node.history |= producer == node;
		}
		sayAtTheInclude(node.source, problems);
		addBackbuffer(node);
	}

	private void warnOfSilence() {
		for (Node node : nodes) {
			int problems = diagnostics.size();
			for (Edge edge : node.inputs) {
				HostDirective.Input input = edge.input;
				if (HostDirective.SOUND.equals(input.word())) {
					diagnostics.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.WARNING,
							Said.of(Said.Kind.READS_SILENCE, input.uniform(),
									entry.file.toString()),
							input.file(), input.line()));
				}
			}
			if (node.source != null) {
				sayAtTheInclude(node.source, problems);
			}
		}
	}

	private Said notInASound(Node node, HostDirective.Input input) {
		if (HostDirective.SOUND.equals(input.word())) {
			return Said.of(Said.Kind.SOUND_ALL_HEARD);
		} else if (input.isSelf()) {
			return null;
		} else if (input.word() != null) {
			return Said.of(Said.Kind.SOUND_HEARS_IT, input.word());
		} else if (input.texture() == TextureKind.EXTERNAL) {
			return Said.of(Said.Kind.SOUND_NO_CAMERA_IT);
		} else if (input.source() == null || input.readsText()) {
			return null;
		} else if (node.file.equals(input.source())) {
			return Said.of(Said.Kind.READS_ITSELF_PREVIOUS,
					input.source().toString());
		}
		// The picture finished last is the only one there is.
		return input.frame() != null
				? Said.of(Said.Kind.SOUND_PASS_FRAME) : null;
	}

	// The file at path, null for none, when one is there, readable or not.
	private ProjectPath there(String path) {
		ProjectPath file = path != null ? ProjectPath.parse(path).value()
				: null;
		return file != null && files.exists(file) ? file : null;
	}


	// Return the pass of a source that is text, null for a picture:
	// what a file an input names is used as follows from its bytes.
	// input is the line that names it where an input does, which can say
	// what the file is; else it is taken as GLSL.
	private Node source(ProjectPath source, ProjectPath from, int line,
			HostDirective.Input input) {
		HostDirective.As as = input != null ? input.as() : null;
		if (source == null) {
			return null;
		} else if (as != HostDirective.As.TEXT && source.toString()
				.toLowerCase(Locale.ROOT).endsWith(".obj")) {
			// Kept for models, whatever the file holds.
			error(from, line, Said.of(Said.Kind.IS_MODEL, source.toString()));
			return null;
		}
		ProjectFiles.Read read = files.read(source);
		if (!(read instanceof ProjectFiles.Content content)) {
			Said problem = CapturedFiles.said(source, read);
			String name = source.getFileName();
			error(from, line, read == null && HostDirective.WORDS.contains(name)
					? Said.of(Said.Kind.WITHOUT_QUOTES, problem, name)
					: problem);
			return null;
		}
		FileKind kind = FileKind.of(content.bytes());
		if (kind == FileKind.PICTURE) {
			// Its bytes come before what the line says of it.
			if (as != null) {
				error(from, line, pictureAs(as, source));
			}
			pictures.add(source);
			if (FileKind.EXR.equals(FileKind.picture(content.bytes()))) {
				try {
					exact.put(source, ExrFile.of(content.bytes()).format);
				} catch (ExrFile.Refused e) {
					// What it holds is unknown: nothing else is said of it.
					pictures.remove(source);
					error(from, line, e.said(source.toString()));
				}
			}
			return null;
		} else if (kind == FileKind.OTHER) {
			error(from, line, Said.of(Said.Kind.NEITHER, source.toString()));
			return null;
		} else if (input != null && input.readsText()) {
			texts.add(source);
			return null;
		}
		ShaderLanguage language = ShaderLanguage.of(source.toString());
		// Also where an input that says it is GLSL has read the file.
		if (as == null && language.refusal(source) != null) {
			if (input != null) {
				error(from, line, Said.of(Said.Kind.OTHER_SHADING_LANGUAGE,
						source.toString()));
			} else {
				error(from, line, language.refusal(source));
			}
			return null;
		}
		boolean seen = byPath.containsKey(source);
		Node producer = node(source, as == HostDirective.As.GLSL);
		if (producer != null && producer.source == null) {
			error(from, line, producer.problem);
		} else if (producer != null && !producer.entryPoint && !seen) {
			int toy = producer.source.shaderToyLine();
			error(from, line, toy > 0
					? Said.of(Said.Kind.TOY_INPUT, source.toString())
					: Said.of(input != null ? Said.Kind.INPUT_WITHOUT_MAIN
					: Said.Kind.NO_ENTRY_INPUT, source.toString(),
							producer.language.entryPoint()));
			// In the pass itself, where the offer to convert is.
			if (toy > 0) {
				error(source, toy, Said.of(Said.Kind.SHADERTOY_PASS));
			}
		}
		return producer;
	}

	// The options of an input that depend on what its file is; the
	// location it reads of a pass.
	private int check(Node node, HostDirective.Input input,
			Node producer) {
		ProjectPath source = input.source();
		Format format = exact.get(source);
		if (producer != null) {
			if (producer.source == null) {
				return 0;
			} else if (producer == node && node.runs() == 1 &&
					input.frame() != Frame.PREVIOUS) {
				error(input.file(), input.line(), Said.of(Said.Kind.SELF_ONCE));
				return 0;
			}
			int location = location(input, producer);
			TextureKind kind = producer.source.format(location).whole
					? TextureKind.WHOLE : TextureKind.FLAT;
			if (input.texture() == TextureKind.WHOLE && kind != input.texture()
					&& source != null) {
				error(input.file(), input.line(), Said.of(
						Said.Kind.DRAWS_COLOURS, producer.file.toString(),
						input.uniform()));
			} else if (input.texture() != null && input.texture() != kind) {
				error(input.file(), input.line(), kind == TextureKind.WHOLE
						? Said.of(Said.Kind.READ_WHOLE,
								producer.file.toString(),
								node.language.declaration(kind,
										input.uniform()),
								node.language.type(input.texture()))
						: Said.of(Said.Kind.READ_PASS_AS,
								node.language.declaration(kind,
										input.uniform()),
								node.language.type(input.texture())));
			}
			return location;
		} else if (source == null) {
			return 0;
		} else if (texts.contains(source)) {
			checkText(node, input);
		} else if (format != null && input.texture() == TextureKind.CUBE) {
			error(input.file(), input.line(),
					Said.of(Said.Kind.EXR_CUBE, source.toString(),
					node.language.declaration(format, input.uniform())));
		} else if (format != null && format.whole && input.texture() != null &&
				input.texture() != TextureKind.WHOLE) {
			error(input.file(), input.line(),
					Said.of(Said.Kind.PICTURE_WHOLE, source.toString(),
					node.language.declaration(format, input.uniform())));
		} else if (input.texture() == TextureKind.WHOLE &&
				pictures.contains(source) &&
				(format == null || !format.whole)) {
			error(input.file(), input.line(),
					Said.of(Said.Kind.PICTURE_NOT_WHOLE, source.toString(),
					format != null ? node.language.declaration(format,
							input.uniform()) : node.language.declaration(
							TextureKind.FLAT, input.uniform())));
		} else if (pictures.contains(source) && input.frame() != null) {
			error(input.file(), input.line(), Said.of(Said.Kind.FRAME_ONLY_PASS,
					source.toString()));
		} else if (pictures.contains(source) && input.output() != null) {
			error(input.file(), input.line(),
					Said.of(Said.Kind.OUTPUT_ONLY_PASS_PICTURE,
					source.toString()));
		} else if (format != null && format.bits == 32) {
			checkFilter(input, format);
		}
		return 0;
	}

	// GL filters no numbers of 32 bits, as of a pass in such a format.
	private void checkFilter(HostDirective.Input input, Format format) {
		String file = input.source().toString();
		if (input.min() == Filter.LINEAR || input.mag() == Filter.LINEAR) {
			error(input.file(), input.line(), Said.of(Said.Kind.LINEAR_INPUT,
					input.uniform(), file, Said.of(format.whole
							? Said.Kind.WHY_WHOLE : Said.Kind.WHY_FLOAT)));
		} else if (input.mipmap() != null && input.mipmap() != Mipmap.NONE) {
			diagnostics.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.WARNING, Said.of(
					Said.Kind.NO_MIPMAPS_INPUT, input.uniform(), file,
					"nearest", Said.of(Said.Kind.MIPMAP_FLOAT32,
							format.name().toLowerCase(Locale.ROOT))),
					input.file(), input.line()));
		}
	}

	// A text is whole numbers, read by texelFetch: it has no frames and no
	// outputs, and nothing to sample it with.
	private void checkText(Node node, HostDirective.Input input) {
		PassSource reader = input.file().equals(node.vertexFile)
				? node.vertex : node.source;
		String file = input.source().toString();
		String option = input.frame() != null ? "frame"
				: input.output() != null ? "output"
				: input.min() != null && input.min() == input.mag() ? "filter"
				: input.min() != null ? "min"
				: input.mag() != null ? "mag"
				: input.mipmap() != null ? "mipmap"
				: input.wrapS() != null ? "wrap" : null;
		// An older shader is told so first: it cannot declare the sampler.
		if (!node.language.readsWholeNumbers(reader)) {
			error(input.file(), input.line(), Said.of(
					Said.Kind.TEXT_NEEDS_300, file));
		} else if (input.texture() != TextureKind.WHOLE) {
			error(input.file(), input.line(), Said.of(input.as() != null
					? Said.Kind.TEXT_DECLARE : Said.Kind.TEXT_DECLARE_OR_GLSL,
					file, input.uniform()));
		} else if (option != null) {
			error(input.file(), input.line(), Said.of(Said.Kind.TEXT_HAS_NO,
					option, file));
		}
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
			error(input.file(), input.line(), outputs.isEmpty()
					? Said.of(Said.Kind.NO_OUT_VARIABLE, input.output(),
							producer.file.toString())
					: Said.of(Said.Kind.HAS_OUT_VARIABLES, input.output(),
							producer.file.toString(), names));
		} else if (only < 0 && !(first && input.source() == null &&
				input.word() == null)) {
			error(input.file(), input.line(), Said.of(Said.Kind.NAME_OUTPUT,
					producer.file.toString(), names));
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
						start.said.line(), Said.Kind.LINK_STARTS);
				for (Edge edge : shader.inputs) {
					if (edge.producer != null && edge.producer != shader &&
							edge.producer.hasInitial()) {
						link(initial, shader, edge.producer,
								edge.input.file(), edge.input.line(),
										Said.Kind.LINK_READS);
					}
				}
			}
			for (Edge edge : node.inputs) {
				// What a pass reads of itself its runs before drew.
				if (edge.producer != null && edge.producer != node &&
						edge.input.frame() != Frame.PREVIOUS) {
					link(current, node, edge.producer, edge.input.file(),
							edge.input.line(), Said.Kind.LINK_READS);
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
		List<Node> order = order(current, Said.Kind.CURRENT_CYCLE, false);
		if (order != null) {
			order = order(sideBySide(current), Said.Kind.LOOP_CYCLE, true);
		}
		List<Node> resetOrder = order(initial, Said.Kind.INITIAL_CYCLE, false);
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
						ProjectDiagnostic.Severity.WARNING, Said.of(
								Said.Kind.KEEP_NO_HISTORY, node.file.toString()),
						keep.file(), keep.line()));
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
			Said problem = named == null
					? shaderProblem(file, ShaderLanguage.of(file.toString()))
					: named.language.refusal(file);
			if (problem != null) {
				error(said.file(), said.line(), problem);
			} else if (named != null && named.perFrame) {
				members.add(named);
			}
		}
		if (node.count != null && (members.contains(node.count) ||
				!isPixel(node.count, "uint"))) {
			error(said.file(), said.line(), Said.of(Said.Kind.LOOP_COUNT,
					said.count().toString()));
			return;
		}
		boolean goesOn = said.turns() == 1;
		for (Node member : members) {
			if (member.loop != null) {
				error(said.file(), said.line(), Said.of(Said.Kind.LOOP_ALREADY,
						member.file.toString(), member.loop.file().toString(),
						member.loop.line()));
				return;
			} else if (member.fps() != node.fps()) {
				error(said.file(), said.line(), Said.of(Said.Kind.LOOP_SAME_FPS,
						node.file.toString(), member.file.toString()));
			}
			member.loop = loop;
			member.count = node.count;
			for (Edge edge : member.inputs) {
				goesOn |= members.contains(edge.producer) &&
						frame(edge.input) == Frame.PREVIOUS;
			}
		}
		if (!goesOn) {
			sameTurns.add(new ProjectDiagnostic(
					ProjectDiagnostic.Severity.WARNING,
					Said.of(Said.Kind.SAME_TURNS),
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
						Said.of(Said.Kind.TOO_MANY_RUNS,
								HostDirective.MAX_RUNS));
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
				error(draw.file(), draw.line(),
						Said.of(Said.Kind.TOO_MANY_VERTICES,
						HostDirective.MAX_VERTICES));
				return;
			}
		}
	}

	private static void link(Map<Node, Set<Link>> links, Node from, Node to,
			ProjectPath file, int line, Said.Kind verb) {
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
		if (sound != null) {
			for (Edge edge : sound.inputs) {
				if (edge.producer != null && edge.producer != sound) {
					edge.producer.perFrame = true;
					queue.add(edge.producer);
				}
			}
		}
		while (!queue.isEmpty()) {
			Node drawn = queue.remove();
			if (drawn.window != null && !drawn.window.perFrame) {
				drawn.window.perFrame = true;
				queue.add(drawn.window);
			}
			if (drawn.count != null && !drawn.count.perFrame) {
				drawn.count.perFrame = true;
				queue.add(drawn.count);
			}
			for (Edge edge : drawn.inputs) {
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
	private boolean isAcyclic(Map<Node, Set<Link>> links, Said.Kind cycle,
			boolean first) {
		List<Node> sorted = new ArrayList<>(nodes);
		Collections.sort(sorted, BY_PATH);
		Map<Node, Integer> state = new HashMap<>();
		int errors = diagnostics.size();
		for (Node node : sorted) {
			// The remedy comes first: a row of the code is cut short.
			visit(node, links, state, new ArrayList<>(), cycle);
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
	private List<Node> order(Map<Node, Set<Link>> links, Said.Kind cycle,
			boolean first) {
		if (!isAcyclic(links, cycle, first)) {
			return null;
		}
		List<Node> sorted = new ArrayList<>(nodes);
		Collections.sort(sorted, BY_PATH);
		// Scan for the first ready one by path; a loop that was begun is
		// finished first. A set, as it is asked for every link of every node
		// at every place: a list took most of the time of 500 passes.
		Set<Node> order = new LinkedHashSet<>();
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
		return new ArrayList<>(order);
	}

	private static boolean ready(Node node, Map<Node, Set<Link>> links,
			Set<Node> placed) {
		for (Link link : out(links, node)) {
			if (!placed.contains(link.to)) {
				return false;
			}
		}
		return true;
	}

	// State 1 is on the current path, 2 is done.
	private void visit(Node node, Map<Node, Set<Link>> links,
			Map<Node, Integer> state, List<Link> path, Said.Kind message) {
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

	private void reportCycle(List<Link> path, Said.Kind message) {
		Node start = path.get(path.size() - 1).to;
		int first = path.size() - 1;
		while (path.get(first).from != start) {
			--first;
		}
		StringBuilder files = new StringBuilder(start.file.toString());
		Said sites = null;
		for (Link link : path.subList(first, path.size())) {
			files.append(" -> ").append(link.to.file);
			Said site = Said.of(link.verb, link.file.toString(), link.line,
					link.to.file.toString());
			sites = sites == null ? site
					: Said.of(Said.Kind.LIST_COMMA, sites, site);
		}
		Link at = path.get(first);
		error(at.file, at.line, Said.of(message, files.toString(), sites));
		sayAtTheInclude(at.from.source, diagnostics.size() - 1);
		if (at.from.vertex != null) {
			sayAtTheInclude(at.from.vertex, diagnostics.size() - 1);
		}
	}

	private static boolean hasError(List<ProjectDiagnostic> diagnostics) {
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				return true;
			}
		}
		return false;
	}

	private static Said pictureAs(HostDirective.As as, ProjectPath file) {
		return Said.of(as == HostDirective.As.TEXT ? Said.Kind.PICTURE_AS_TEXT
				: Said.Kind.PICTURE_AS_GLSL, file.toString());
	}

	private void error(ProjectPath file, int line, Said message) {
		diagnostics.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, line));
	}
}
