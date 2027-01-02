package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.Room;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

/**
 * A running shader prepared for rendering. Rendering takes the plan, the
 * editor the diagnostics, sharing and wallpaper snapshots the files it
 * uses.
 *
 * @param plan       null when diagnostics contain an error
 * @param uses       the files the running shader is made of, in order,
 *                   with the revision used, null when absent or
 *                   unreadable; not the manifest, nor a file read only to
 *                   check that the manifest's entry exists
 * @param files      the content of every file read, in reading order:
 *                   later stages use these bytes and never read a file
 *                   again, but for a sound file and a large OpenEXR file,
 *                   of which these are the first (Content.whole)
 * @param author     the same as its author has them: other than files where
 *                   what somebody chose for the controls is in their text
 * @param temporary  whether a text no document has went into it, as while
 *                   a number is tuned: it runs and is never kept, as the
 *                   wallpaper is
 */
public record Preparation(
		RenderPlan plan,
		List<ProjectDiagnostic> diagnostics,
		List<SourceAssembly.Dependency> uses,
		Map<ProjectPath, ProjectFiles.Content> files,
		Map<ProjectPath, ProjectFiles.Content> author,
		Map<ProjectPath, FileRole> roles,
		boolean temporary) {
	public Preparation {
		diagnostics = List.copyOf(diagnostics);
		uses = List.copyOf(uses);
		files = Collections.unmodifiableMap(new LinkedHashMap<>(files));
		author = Collections.unmodifiableMap(new LinkedHashMap<>(author));
		roles = Collections.unmodifiableMap(new LinkedHashMap<>(roles));
	}

	public static final String NO_MEMORY =
			Said.of(Said.Kind.TOO_LARGE_TO_RUN).english();

	/** A preparation of no files at all, as for a shader of the database. */
	public Preparation(RenderPlan plan, List<ProjectDiagnostic> diagnostics,
			List<SourceAssembly.Dependency> uses,
			Map<ProjectPath, ProjectFiles.Content> files) {
		this(plan, diagnostics, uses, files, files, Map.of(), false);
	}

	/** Whether both read the same files with the same bytes. */
	public static boolean sameFiles(
			Map<ProjectPath, ProjectFiles.Content> a,
			Map<ProjectPath, ProjectFiles.Content> b) {
		boolean same = a.keySet().equals(b.keySet());
		for (var file : a.entrySet()) {
			ProjectFiles.Content one = file.getValue();
			ProjectFiles.Content other = b.get(file.getKey());
			same = same && Arrays.equals(one.bytes(), other.bytes()) &&
					(one.whole() == null ||
							one.revision().equals(other.revision()));
		}
		return same;
	}

	/**
	 * The texts of the files that are compiled together with file, in any
	 * program; of all the shader's where there is no plan.
	 */
	public String compiledWith(ProjectPath file) {
		Set<ProjectPath> with = new LinkedHashSet<>();
		if (plan == null) {
			with.addAll(files.keySet());
		} else {
			for (RenderPlan.Program program : plan.allPrograms()) {
				addWith(file, program.sourceMap(), with);
				if (program.vertex() != null) {
					addWith(file, program.vertex().sourceMap(), with);
				}
			}
		}
		with.remove(file);
		StringBuilder texts = new StringBuilder();
		for (ProjectPath path : with) {
			ProjectFiles.Content content = files.get(path);
			if (content != null &&
					ShaderLanguage.of(path.getFileName()) != null) {
				texts.append(new String(content.bytes(),
						StandardCharsets.UTF_8)).append('\n');
			}
		}
		return texts.toString();
	}

	private static void addWith(ProjectPath file, SourceMap map,
			Set<ProjectPath> with) {
		Set<ProjectPath> all = new LinkedHashSet<>();
		for (SourceLocation line : map.lines()) {
			if (!line.isGenerated()) {
				all.add(line.file());
			}
		}
		if (all.contains(file)) {
			with.addAll(all);
		}
	}

	/** What this read, with contents for its files, for a build of them. */
	public ProjectFiles reading(
			Map<ProjectPath, ProjectFiles.Content> contents) {
		return new ProjectFiles() {
			@Override
			public Read read(ProjectPath path) {
				return contents.get(path);
			}

			// Also the file that marks the project and is not read.
			@Override
			public boolean exists(ProjectPath path) {
				return contents.containsKey(path) || uses.contains(
						new SourceAssembly.Dependency(path,
								SourceAssembly.Dependency.MARKS));
			}
		};
	}

	/** Whether it has no plan for lack of memory. */
	public boolean isNoMemory() {
		return plan == null && diagnostics.size() == 1 &&
				NO_MEMORY.equals(diagnostics.get(0).message());
	}

	public Preparation asTemporary() {
		return new Preparation(plan, diagnostics, uses, files, author,
				roles, true);
	}

	/**
	 * Prepare entry, a text file of any name. Each file is read once, and
	 * only the manifest, entry and the files it depends on are read. What
	 * a file an input names is, a picture or a pass, is told from those
	 * bytes; images are not decoded. Where this device has not the memory
	 * for it, that is the error.
	 */
	public static Preparation prepare(
			ProjectFiles files,
			ProjectPath entry,
			ProjectLimits limits,
			Builtins builtins) {
		try {
			return read(files, entry, limits, builtins);
		} catch (OutOfMemoryError e) {
			return noMemory(entry);
		}
	}

	/** Of a shader this device has not the memory to put together. */
	public static Preparation noMemory(ProjectPath entry) {
		return new Preparation(null, List.of(new ProjectDiagnostic(
				ProjectDiagnostic.Severity.ERROR, NO_MEMORY, entry, 0)),
				List.of(), Map.of());
	}

	private static Preparation read(ProjectFiles files, ProjectPath entry,
			ProjectLimits limits, Builtins builtins) {
		CapturedFiles captured = new CapturedFiles(files, limits);
		List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		ProjectParseResult<ProjectManifest> manifest = readManifest(captured);
		if (manifest != null && !manifest.isSuccess()) {
			diagnostics.add(manifest.diagnostic());
		}
		ProjectDiagnostic warning = manifestWarning(files, entry, manifest);
		if (warning != null) {
			diagnostics.add(warning);
		}
		int before = captured.dependencies().size();
		PassGraph graph = PassGraph.discover(captured, entry, limits,
				builtins);
		List<SourceAssembly.Dependency> read = captured.dependencies();
		List<SourceAssembly.Dependency> uses = read.subList(before,
				read.size());
		diagnostics.addAll(graph.diagnostics);
		if (manifest != null && manifest.isSuccess() &&
				!manifest.value().entry().equals(entry)) {
			ProjectDiagnostic missing = checkEntry(captured,
					manifest.value().entry());
			if (missing != null) {
				diagnostics.add(missing);
			}
		}
		if (!hasErrors(diagnostics)) {
			for (PassGraph.Node node : graph.all()) {
				addEndlessLoops(node.source, diagnostics);
				addEndlessLoops(node.vertex, diagnostics);
			}
		}
		RenderPlan plan = hasErrors(diagnostics)
				? null
				: plan(graph, diagnostics);
		return new Preparation(plan, diagnostics, uses, captured.contents(),
				captured.contents(), roles(graph), false);
	}

	// No driver gets a loop that never ends: it can take the device down.
	private static void addEndlessLoops(PassSource source,
			List<ProjectDiagnostic> diagnostics) {
		String code = source == null ? "" : String.join("\n", source.code());
		if (Word.find(code, "for", 0) < 0 && Word.find(code, "while", 0) < 0) {
			return;
		}
		CompiledSource compiled = CompiledSource.of(source.lines(),
				source.head(), source.sourceMap());
		String text = compiled.text();
		for (int start : Room.orElse(() -> ShaderTree.read(text).endlessLoops(),
				List.<Integer>of())) {
			SourceLocation at = compiled.sourceMap().locate(
					text.substring(0, start).split("\n", -1).length);
			ProjectDiagnostic error = new ProjectDiagnostic(
					ProjectDiagnostic.Severity.ERROR,
					Said.of(Said.Kind.ENDLESS_LOOP), at.file(), at.line());
			// Passes may share the file it is in.
			if (!diagnostics.contains(error)) {
				diagnostics.add(error);
			}
		}
	}

	/**
	 * Return the programs of entry's passes as prepare plans them, also
	 * where an error leaves no plan: each with what its assembly put
	 * together and what it lacks. The editor reads names from them while
	 * the shader cannot run.
	 */
	public static List<RenderPlan.Program> programs(ProjectFiles files,
			ProjectPath entry, ProjectLimits limits, Builtins builtins) {
		List<RenderPlan.Program> programs = new ArrayList<>();
		for (PassGraph.Node node : PassGraph.discover(new CapturedFiles(files,
				limits), entry, limits, builtins).all()) {
			if (node.source != null) {
				programs.add(program(node));
			}
		}
		return programs;
	}

	// Of a pass that was read, with its vertex shader.
	private static RenderPlan.Program program(PassGraph.Node node) {
		PassSource source = node.source;
		PassSource vertex = node.vertex;
		return new RenderPlan.Program(node.file, source.lines(),
				source.sourceMap(), source.head(), lacks(source, node.file),
				source.outputs(), vertex != null
				? new RenderPlan.Vertex(node.vertexFile, vertex.lines(),
						vertex.sourceMap(), vertex.head(),
						lacks(vertex, node.vertexFile))
				: null, asks(node));
	}

	// Of both its shaders.
	private static List<HostDirective.Ask> asks(PassGraph.Node node) {
		List<HostDirective.Ask> asks = new ArrayList<>(node.source.asks());
		if (node.vertex != null) {
			asks.addAll(node.vertex.asks());
		}
		return asks;
	}

	private static ProjectPath lacks(PassSource source, ProjectPath file) {
		return source.unread() != null ? source.unread()
				: hasErrors(source.diagnostics()) ? file : null;
	}

	// What each file is to the running shader, from the pass graph: a
	// file that is two things is the first of FileRole.Kind's order.
	private static Map<ProjectPath, FileRole> roles(PassGraph graph) {
		Map<ProjectPath, FileRole.Kind> kinds = new LinkedHashMap<>();
		Map<ProjectPath, Set<ProjectPath>> of = new LinkedHashMap<>();
		for (PassGraph.Node node : graph.all()) {
			role(kinds, of, node.file, node == graph.entry
					? FileRole.Kind.RUNS
					: node == graph.sound
					? FileRole.Kind.SOUND
					: FileRole.Kind.PASS, node == graph.sound
					? graph.entry.file
					: null);
			if (node.source == null) {
				continue;
			}
			List<SourceLocation> lines = new ArrayList<>(
					node.source.sourceMap().lines());
			if (node.vertex != null) {
				role(kinds, of, node.vertexFile, FileRole.Kind.VERTEX,
						node.file);
				lines.addAll(node.vertex.sourceMap().lines());
			}
			for (SourceLocation at : lines) {
				for (SourceLocation site = at; site != null &&
						site.includedFrom() != null;
						site = site.includedFrom()) {
					role(kinds, of, site.file(), FileRole.Kind.INCLUDE,
							site.includedFrom().file());
				}
			}
			for (PassGraph.Edge edge : node.inputs) {
				ProjectPath source = edge.input().source();
				if (source != null && edge.producer() == null) {
					role(kinds, of, source, graph.texts.contains(source)
							? FileRole.Kind.TEXT : FileRole.Kind.TEXTURE,
							node.file);
				}
			}
			for (PassGraph.Start start : node.starts) {
				role(kinds, of, start.pass() != null ? start.pass().file
						: start.image(), FileRole.Kind.FIRST_FRAME, node.file);
			}
		}
		role(kinds, of, graph.song, FileRole.Kind.SONG, graph.entry.file);
		Map<ProjectPath, FileRole> roles = new LinkedHashMap<>();
		for (Map.Entry<ProjectPath, FileRole.Kind> kind : kinds.entrySet()) {
			Set<ProjectPath> to = of.get(kind.getKey());
			roles.put(kind.getKey(), new FileRole(kind.getValue(),
					to != null ? new ArrayList<>(to) : List.of()));
		}
		return roles;
	}

	private static void role(Map<ProjectPath, FileRole.Kind> kinds,
			Map<ProjectPath, Set<ProjectPath>> of, ProjectPath file,
			FileRole.Kind kind, ProjectPath to) {
		if (file == null) {
			return;
		}
		FileRole.Kind was = kinds.get(file);
		if (was == null || kind.ordinal() < was.ordinal()) {
			kinds.put(file, kind);
			of.remove(file);
		} else if (kind != was) {
			return;
		}
		if (to != null && !to.equals(file)) {
			Set<ProjectPath> files = of.get(file);
			if (files == null) {
				files = new LinkedHashSet<>();
				of.put(file, files);
			}
			files.add(to);
		}
	}

	// At the target directive. Preparation gives it when the text cannot
	// read the previous frame, linking when its backbuffer turns out unused.
	public static ProjectDiagnostic initialWithoutEffect(ProjectPath pass,
			ProjectPath file, int line) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				Said.of(Said.Kind.INITIAL_UNUSED, pass.toString()), file,
				line);
	}

	// For a folder in which nothing runs: of its manifest and of those among
	// open, the files in the editor; none when valid or absent.
	public static List<ProjectDiagnostic> checkManifests(ProjectFiles files,
			Collection<ProjectPath> open) {
		ProjectParseResult<ProjectManifest> manifest = Room.orElse(
				() -> readManifest(files), ProjectParseResult.error(
						CapturedFiles.said(ProjectManifest.FILE,
								new ProjectFiles.Failed(
										ProjectFiles.NO_MEMORY)),
						ProjectManifest.FILE, 0));
		List<ProjectDiagnostic> found = new ArrayList<>();
		if (manifest != null && !manifest.isSuccess()) {
			found.add(manifest.diagnostic());
		}
		for (ProjectPath path : open) {
			if (!path.equals(ProjectManifest.FILE) &&
					path.equals(ProjectManifest.beside(path))) {
				ProjectDiagnostic problem = Room.orElse(() -> problem(path,
						readManifest(files, path)), null);
				if (problem != null) {
					found.add(problem);
				}
			}
		}
		return found;
	}

	// Of the manifest of entry's project, which below the top, as in the
	// app's library, is not the one top holds; null for none. Only told: no
	// later stage reads it, so it is none of the build's files.
	private static ProjectDiagnostic manifestWarning(ProjectFiles files,
			ProjectPath entry, ProjectParseResult<ProjectManifest> top) {
		ProjectPath marker = ProjectManifest.marker(entry, files.noProject(),
				files::exists);
		ProjectPath path = marker != null
				? ProjectManifest.beside(marker)
				: ProjectManifest.FILE;
		return problem(path, path.equals(ProjectManifest.FILE)
				? top : readManifest(files, path));
	}

	// What is wrong with own, the manifest at path, or null.
	private static ProjectDiagnostic problem(ProjectPath path,
			ProjectParseResult<ProjectManifest> own) {
		// The top's manifest that is not valid stops the build, and is told
		// there; one below only goes unread, which is told as a warning.
		ProjectDiagnostic problem = own == null ? null
				: own.isSuccess() ? own.value().problem()
				: path.equals(ProjectManifest.FILE) ? null
				: new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
						own.diagnostic().message(), path,
						own.diagnostic().line(), own.diagnostic().raw(),
						own.diagnostic().said());
		return problem == null ? null : problem.at(path, problem.line());
	}

	// Return null when there is no manifest.
	private static ProjectParseResult<ProjectManifest> readManifest(
			ProjectFiles files) {
		return readManifest(files, ProjectManifest.FILE);
	}

	private static ProjectParseResult<ProjectManifest> readManifest(
			ProjectFiles files, ProjectPath path) {
		ProjectFiles.Read read = files.read(path);
		if (read == null) {
			return null;
		}
		if (!(read instanceof ProjectFiles.Content content)) {
			return ProjectParseResult.error(CapturedFiles.said(
					ProjectManifest.FILE, read), ProjectManifest.FILE, 0);
		}
		String text = SourceText.decode(content.bytes());
		if (text == null) {
			return ProjectParseResult.error(Said.of(Said.Kind.NOT_UTF8,
					ProjectManifest.FILE.toString()), ProjectManifest.FILE, 0);
		}
		return ProjectManifest.parse(text);
	}

	// A configured entry that is not the running shader must exist too.
	private static ProjectDiagnostic checkEntry(ProjectFiles files,
			ProjectPath configured) {
		ProjectFiles.Read read = files.read(configured);
		if (read == null) {
			return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					Said.of(Said.Kind.ENTRY_MISSING, configured.toString(),
							ProjectManifest.FILE.toString()),
					ProjectManifest.FILE, 0);
		} else if (!(read instanceof ProjectFiles.Content)) {
			return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					CapturedFiles.said(configured, read), ProjectManifest.FILE,
					0);
		}
		return null;
	}

	// Return null after adding the errors when an input is invalid.
	private static RenderPlan plan(
			PassGraph graph,
			List<ProjectDiagnostic> diagnostics) {
		Map<PassGraph.Node, Integer> index = new HashMap<>();
		for (PassGraph.Node node : graph.nodes) {
			index.put(node, index.size());
		}
		List<RenderPlan.Program> programs = new ArrayList<>();
		List<RenderPlan.Pass> passes = new ArrayList<>();
		for (PassGraph.Node node : graph.nodes) {
			int self = index.get(node);
			programs.add(program(node));
			List<RenderPlan.Input> inputs = inputs(node, index,
					false, diagnostics);
			List<RenderPlan.Start> starts = new ArrayList<>();
			for (PassGraph.Start start : node.starts) {
				starts.add(new RenderPlan.Start(start.location(),
						start.pass() != null ? Source.pass(
								index.get(start.pass()), start.from())
								: Source.image(start.image(),
								graph.exact.get(start.image())),
						start.said().file(), start.said().line()));
			}
			RenderPlan.Pass pass = new RenderPlan.Pass(self, inputs,
					target(node), starts, node.history, node.perFrame,
					node.vertex != null ? node.vertex.draw() : null,
					loop(node, index), node.keep());
			passes.add(pass);
			Said problem = pass.keep() != null ? pass.keep().problem(
					pass.target(), node.source) : null;
			if (problem != null) {
				diagnostics.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.ERROR, problem,
						pass.keep().file(), pass.keep().line()));
			}
		}
		List<Integer> reset = new ArrayList<>();
		for (PassGraph.Node node : graph.reset) {
			reset.add(index.get(node));
		}
		RenderPlan.Sound sound = sound(graph, index, diagnostics);
		return hasErrors(diagnostics)
				? null
				: new RenderPlan(programs, passes, index.get(graph.entry),
						reset, graph.controls, orientation(graph.entry),
						sound, world(graph, index));
	}

	private static RenderPlan.Loop loop(PassGraph.Node node,
			Map<PassGraph.Node, Integer> index) {
		RenderPlan.Loop loop = node.loop;
		return loop == null || node.count == null ? loop
				: new RenderPlan.Loop(loop.file(), loop.line(), loop.turns(),
						index.get(node.count), Math.max(0, node.count.source
						.outputs().get(0).location()));
	}

	private static RenderPlan.World world(PassGraph graph,
			Map<PassGraph.Node, Integer> index) {
		PassGraph.Node node = graph.world;
		if (node == null) {
			return null;
		}
		List<RenderPlan.Size> units = new ArrayList<>();
		for (PassGraph.Node each : graph.nodes) {
			units.add(each.unit);
		}
		return new RenderPlan.World(index.get(node),
				node.source.target().world(), index.get(node.window),
				Math.max(0, node.window.source.outputs().get(0).location()),
				graph.step, units);
	}

	static RenderPlan.Target target(PassGraph.Node node) {
		HostDirective.Output said = node.source.said().get(0);
		return RenderPlan.Target.of(node.source.target(),
				node.source.outputs().isEmpty()
						? node.source.format(0)
						: HostDirective.Format.RGBA8,
				said != null ? said.line() : 0, node.file,
				node.sized != null ? target(node.sized) : null);
	}

	// Only the running file's line says it.
	private static HostDirective.Orientation orientation(PassGraph.Node entry) {
		var target = entry.source.target();
		return target != null ? target.orientation() : null;
	}

	private static RenderPlan.Sound sound(PassGraph graph,
			Map<PassGraph.Node, Integer> index,
			List<ProjectDiagnostic> diagnostics) {
		PassGraph.Node node = graph.sound;
		if (node == null && graph.song == null) {
			return null;
		}
		HostDirectives.Reference at = graph.entry.source.sound();
		if (node == null) {
			return new RenderPlan.Sound(null, graph.song, at.file(),
					at.line());
		}
		RenderPlan.Target target = new RenderPlan.Target(1,
				RenderPlan.SOUND_BLOCK, 1, HostDirective.Format.RGBA16F, 0,
				HostDirective.Filter.NEAREST, 0, 1, 1,
				HostDirective.Order.DOWN, node.file, 0);
		// Its first output only is drawn: no sheet shows the others. The
		// one at the highest location stays named, so that a device that
		// cannot write it says so on its line.
		RenderPlan.Program program = new RenderPlan.Program(node.file,
				node.source.lines(), node.source.sourceMap(),
				node.source.head(), null, highest(node.source.outputs()),
				null, asks(node));
		return new RenderPlan.Sound(new RenderPlan(List.of(program),
				List.of(new RenderPlan.Pass(0, inputs(node, index, true,
						diagnostics), target, List.of(), node.history, true)), 0,
				List.of()), null, at.file(), at.line());
	}

	// Of one, the schedule draws location 0 alone, whatever it names.
	private static List<PassOutputs.Output> highest(
			List<PassOutputs.Output> outputs) {
		PassOutputs.Output highest = null;
		for (PassOutputs.Output output : outputs) {
			if (highest == null || output.location() > highest.location()) {
				highest = output;
			}
		}
		return highest != null ? List.of(highest) : List.of();
	}

	// Adds an error for an input that cannot be sampled as it says. index is
	// of the passes of the picture; a sound is the only one of its own plan.
	private static List<RenderPlan.Input> inputs(PassGraph.Node node,
			Map<PassGraph.Node, Integer> index,
			boolean sound,
			List<ProjectDiagnostic> diagnostics) {
		List<RenderPlan.Input> inputs = new ArrayList<>();
		for (PassGraph.Edge edge : node.inputs) {
			HostDirective.Input input = edge.input();
			ProjectParseResult<Sampling> sampling = Sampling.of(input,
					edge.producer() == null && edge.exact() == null);
			if (!sampling.isSuccess()) {
				diagnostics.add(sampling.diagnostic());
				continue;
			}
			Sampling sampled = sampling.value();
			Source from = Source.ENGINE;
			Frame frame = Frame.CURRENT;
			if (edge.producer() != null) {
				from = !sound
						? Source.pass(index.get(edge.producer()), edge.output())
						: edge.producer() == node
						? Source.pass(0, edge.output())
						: Source.drawn(edge.producer().file,
								index.get(edge.producer()), edge.output());
				frame = input.frame() != null ? input.frame() : frame;
				// GL reads no level but the first without a mipmap filter,
				// not with textureLod either.
				if (input.mipmap() == null && edge.producer() != node &&
						edge.producer().levels() > 1) {
					sampled = sampled.withMipmap(
							HostDirective.Mipmap.NEAREST);
				}
			} else if (input.word() != null) {
				from = Source.word(input.word());
			} else if (input.source() != null) {
				from = Source.image(input.source(), edge.exact());
				// As the input's line was told.
				if (edge.exact() != null && edge.exact().bits == 32) {
					sampled = sampled.withoutMipmap();
				}
			}
			inputs.add(new RenderPlan.Input(input.uniform(),
					input.texture(), from, frame, sampled,
					input.file(), input.line()));
		}
		return inputs;
	}

	public static boolean hasErrors(List<ProjectDiagnostic> diagnostics) {
		for (ProjectDiagnostic diagnostic : diagnostics) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				return true;
			}
		}
		return false;
	}

	private static ProjectDiagnostic error(String message, ProjectPath file) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, file, 0);
	}
}
