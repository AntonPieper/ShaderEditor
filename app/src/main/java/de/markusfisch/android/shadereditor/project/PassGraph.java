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
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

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
		Node initialPass;
		ProjectPath initialImage;
		boolean history;
		boolean perFrame;
		// Whether the source, with its includes, has an entry point, as
		// far as the pass graph tells.
		boolean entryPoint;

		private Node(ProjectPath file) {
			this.file = file;
			language = ShaderLanguage.of(file.toString());
		}

		boolean hasInitial() {
			return initialPass != null || initialImage != null;
		}
	}

	// producer is null for an image or an engine sampler.
	// output is the location of the out variable of the producer it reads.
	record Edge(HostDirective.Input input, Node producer, int output) {
	}

	private record Link(Node from, Node to, ProjectPath file, int line,
			String verb) {
	}

	private static final Comparator<Node> BY_PATH = (a, b) ->
			a.file.toString().compareTo(b.file.toString());
	private static final Pattern BACKBUFFER = Pattern.compile(
			"\\bbackbuffer\\b");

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
	/** The running shader's pass, or null when the pass limit is 0. */
	final Node entry;
	/** What makes its sound, which is no pass of the picture, or null. */
	Node sound;

	private final Map<ProjectPath, Node> byPath = new HashMap<>();
	// The files inputs name that are pictures, by their bytes.
	private final Set<ProjectPath> pictures = new HashSet<>();
	private final CapturedFiles files;
	private final ProjectLimits limits;
	private final Builtins builtins;
	private boolean stopped;

	private PassGraph(CapturedFiles files, ProjectPath entry,
			ProjectLimits limits, Builtins builtins) {
		this.files = files;
		this.limits = limits;
		this.builtins = builtins;
		this.entry = node(entry, entry, 0);
	}

	static PassGraph discover(
			CapturedFiles files,
			ProjectPath entry,
			ProjectLimits limits,
			Builtins builtins) {
		PassGraph graph = new PassGraph(files, entry, limits, builtins);
		if (graph.entry == null) {
			return graph;
		} else if (graph.entry.source == null) {
			graph.error(entry, 0, about(entry, graph.entry.problem));
		} else if (!graph.entry.entryPoint) {
			int line = graph.entry.source.shaderToyLine();
			graph.error(entry, line, line > 0
					? ProjectDiagnostic.SHADERTOY_FORM
					: "defines no " + graph.entry.language.entryPoint() +
					", so it cannot run");
		}
		graph.findSound();
		Set<Node> seen = new HashSet<>();
		graph.collectControls(graph.entry, seen);
		graph.collectControls(graph.sound, seen);
		graph.validate();
		return graph;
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
		for (Control control : node.source != null
				? node.source.controls() : List.<Control>of()) {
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
		collectControls(node.initialPass, seen);
	}

	// A problem of the file that runs is located at it, so it does not
	// name it again; a database shader is shown without a file at all.
	private static String about(ProjectPath file, String problem) {
		String named = file + " ";
		return problem.startsWith(named)
				? problem.substring(named.length())
				: problem;
	}

	private Node node(ProjectPath file, ProjectPath from, int line) {
		Node node = byPath.get(file);
		if (node != null || stopped) {
			return node;
		} else if (byPath.size() >= limits.passes()) {
			stopped = true;
			error(from, line, "Project has more than the limit of " +
					limits.passes() + " passes");
			return null;
		}
		node = new Node(file);
		byPath.put(file, node);
		nodes.add(node);
		ProjectFiles.Read read = files.read(file);
		node.problem = CapturedFiles.problem(file, read);
		if (node.problem == null) {
			// A pass is text, whatever the file is called.
			FileKind kind = FileKind.of(
					((ProjectFiles.Content) read).bytes());
			node.problem = kind == FileKind.TEXT ? null
					: kind == FileKind.PICTURE
					? file + " is a picture, not a shader"
					: file + " is not text";
		}
		if (node.problem == null) {
			node.problem = node.language.refusal(file);
		}
		if (node.problem != null) {
			return node;
		}
		node.source = node.language.pass(files, file, limits, builtins);
		// Not told for a file with errors of its own: they come first,
		// and may be why no entry point is found.
		node.entryPoint = node.source.entryPoint() ||
				hasError(node.source.diagnostics());
		diagnostics.addAll(node.source.diagnostics());
		for (HostDirective.Input input : node.source.inputs()) {
			Node producer = source(input.source(), input.file(),
					input.line());
			node.inputs.add(new Edge(input, producer,
					check(node, input, producer)));
			if (producer != null && input.frame() == Frame.PREVIOUS) {
				producer.history = true;
			} else if (input.source() == null &&
					"backbuffer".equals(input.uniform())) {
				node.history = true;
			}
		}
		HostDirective.Target target = node.source.target();
		ProjectPath initial = target != null ? target.initial() : null;
		if (initial != null) {
			node.initialPass = source(initial, target.file(), target.line());
			node.initialImage = pictures.contains(initial) ? initial : null;
		}
		for (HostDirectives.Reference reference :
				node.source.references()) {
			source(reference.path(), reference.file(), reference.line());
		}
		return node;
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
				: node.language.pass(files, file, limits, builtins);
		sound = node;
		if (drawn == null) {
			diagnostics.addAll(node.source.diagnostics());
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
		HostDirective.Target target = node.source.target();
		if (target != null) {
			error(target.file(), target.line(), "A sound is always drawn " +
					"256 samples at a time, remove se target");
		}
		for (HostDirective.Input input : node.source.inputs()) {
			String why = notInASound(node, input);
			if (why != null) {
				error(input.file(), input.line(), why);
			}
			node.inputs.add(new Edge(input, null, check(node, input, null)));
			node.history |= "backbuffer".equals(input.uniform());
		}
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
			return "A sound cannot read itself; the block of samples " +
					"before is in " + node.language.declaration(
					TextureKind.FLAT, "backbuffer");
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
				"samples before is in " + node.language.declaration(
				TextureKind.FLAT, "backbuffer");
	}

	// Return the pass of a source that is text, null for a picture:
	// what a file an input names is used as follows from its bytes.
	private Node source(ProjectPath source, ProjectPath from, int line) {
		if (source == null || stopped) {
			return null;
		}
		ProjectFiles.Read read = files.read(source);
		String problem = CapturedFiles.problem(source, read);
		if (problem != null) {
			error(from, line, problem);
			return null;
		}
		FileKind kind = FileKind.of(((ProjectFiles.Content) read).bytes());
		if (kind == FileKind.PICTURE) {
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
		if (source == null) {
			return 0;
		} else if (producer != null) {
			if (producer.source == null) {
				return 0;
			}
			if (input.texture() != null &&
					input.texture() != TextureKind.FLAT) {
				error(input.file(), input.line(), "A pass is read as " +
						node.language.declaration(TextureKind.FLAT,
								input.uniform()) + ", not " +
						node.language.type(input.texture()));
			}
			return location(input, producer);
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
	// the one at location 0. A pass with one out variable at 0, or with
	// none, has nothing to choose.
	private int location(HostDirective.Input input, Node producer) {
		List<PassOutputs.Output> outputs = producer.source.outputs();
		StringBuilder names = new StringBuilder();
		boolean first = false;
		for (PassOutputs.Output output : outputs) {
			first |= output.location() == 0;
			if (output.name().equals(input.output())) {
				return Math.max(0, output.location());
			}
			names.append(names.length() > 0 ? ", " : "")
					.append(output.name());
		}
		String has = outputs.isEmpty() ? "has no out variable"
				: "has the out variables " + names;
		if (input.output() != null) {
			error(input.file(), input.line(), "output=" + input.output() +
					": " + input.source() + " " + has);
		} else if (!outputs.isEmpty() && !first) {
			error(input.file(), input.line(), input.source() + " writes " +
					"nothing at location 0, which a read without output= " +
					"takes; name one with output=: " + names);
		}
		return 0;
	}

	// An initial shader is drawn at reset and sees the initial content
	// of the passes it reads, so it depends on their initial sources.
	private void validate() {
		Map<Node, Set<Link>> current = new HashMap<>();
		Map<Node, Set<Link>> initial = new HashMap<>();
		Set<Node> readAtReset = new HashSet<>();
		for (Node node : nodes) {
			Node shader = node.initialPass;
			if (shader != null) {
				HostDirective.Target target = node.source.target();
				link(initial, node, shader, target.file(), target.line(),
						"starts as");
				for (Edge edge : shader.inputs) {
					if (edge.producer != null && edge.producer != shader &&
							edge.producer.hasInitial()) {
						readAtReset.add(edge.producer);
						link(initial, shader, edge.producer,
								edge.input.file(), edge.input.line(), "reads");
					}
				}
			}
			for (Edge edge : node.inputs) {
				if (edge.producer != null &&
						edge.input.frame() != Frame.PREVIOUS) {
					link(current, node, edge.producer, edge.input.file(),
							edge.input.line(), "reads");
				}
			}
		}
		markPerFrame();
		checkRuns();
		List<Node> order = order(current, "Current-frame cycle",
				"read one of them with frame=previous", true);
		List<Node> resetOrder = order(initial, "Initial source cycle",
				"start one of them from an image or from black", false);
		if (order != null) {
			nodes.clear();
			nodes.addAll(order);
		}
		if (resetOrder != null) {
			for (Node node : resetOrder) {
				if (node.hasInitial()) {
					reset.add(node);
				}
			}
		}
		// With a backbuffer in the text, linking decides.
		for (Node node : nodes) {
			if (node.hasInitial() && !node.history &&
					!readAtReset.contains(node) && !mentionsBackbuffer(node)) {
				HostDirective.Target target = node.source.target();
				diagnostics.add(Preparation.initialWithoutEffect(node.file,
						target.file(), target.line()));
			}
		}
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
			runs += target != null && target.steps() != null
					? target.steps() : 1;
			if (runs > HostDirective.MAX_RUNS) {
				error(target != null ? target.file() : node.file,
						target != null ? target.line() : 0,
						"The passes of this build would run more than " +
								HostDirective.MAX_RUNS + " times a frame; " +
								"lower steps= here or in another pass");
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
	 * Report cycles, self-links included, or return the nodes with
	 * every link target before its source, ties broken by path.
	 */
	private List<Node> order(Map<Node, Set<Link>> links, String cycle,
			String hint, boolean itself) {
		List<Node> sorted = new ArrayList<>(nodes);
		Collections.sort(sorted, BY_PATH);
		Map<Node, Integer> state = new HashMap<>();
		int errors = diagnostics.size();
		for (Node node : sorted) {
			// The remedy comes first: a row of the code is cut short.
			visit(node, links, state, new ArrayList<>(), itself,
					cycle + ", " + hint + ": %s");
		}
		if (diagnostics.size() > errors) {
			return null;
		}
		// Passes are few, so scan for the first ready one by path.
		List<Node> order = new ArrayList<>();
		while (order.size() < sorted.size()) {
			for (Node node : sorted) {
				if (!order.contains(node) && ready(node, links, order)) {
					order.add(node);
					break;
				}
			}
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
			Map<Node, Integer> state, List<Link> path, boolean itself,
			String message) {
		if (state.containsKey(node)) {
			return;
		}
		state.put(node, 1);
		for (Link link : out(links, node)) {
			Integer seen = state.get(link.to);
			path.add(link);
			if (seen == null) {
				visit(link.to, links, state, path, itself, message);
			} else if (seen == 1) {
				reportCycle(path, itself, message);
			}
			path.remove(path.size() - 1);
		}
		state.put(node, 2);
	}

	private static Set<Link> out(Map<Node, Set<Link>> links, Node node) {
		Set<Link> out = links.get(node);
		return out != null ? out : Set.of();
	}

	private void reportCycle(List<Link> path, boolean itself,
			String message) {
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
		if (itself && path.size() - first == 1) {
			error(at.file, at.line, at.to.file.getFileName() +
					" reads itself: add frame=previous");
			return;
		}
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

	// Whether the code of node, comments apart, names the backbuffer.
	private static boolean mentionsBackbuffer(Node node) {
		for (String code : node.source.code()) {
			if (BACKBUFFER.matcher(code).find()) {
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
