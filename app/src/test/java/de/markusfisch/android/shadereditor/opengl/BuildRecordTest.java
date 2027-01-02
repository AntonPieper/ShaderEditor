package de.markusfisch.android.shadereditor.opengl;

import static org.junit.Assert.fail;

import androidx.annotation.NonNull;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.BuildNames;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.Control;
import de.markusfisch.android.shadereditor.project.DatabaseProjectFiles;
import de.markusfisch.android.shadereditor.project.DirectiveCases;
import de.markusfisch.android.shadereditor.project.DirectiveOracle;
import de.markusfisch.android.shadereditor.project.DirectoryProjectFiles;
import de.markusfisch.android.shadereditor.project.ExamplesTest;
import de.markusfisch.android.shadereditor.project.FileTexts;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.project.legacy.KeptText;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter;
import de.markusfisch.android.shadereditor.project.shadertoy.Fixtures;
import de.markusfisch.android.shadereditor.project.shadertoy.ShaderToyProject;
import de.markusfisch.android.shadereditor.syntax.BundledShaders;
import de.markusfisch.android.shadereditor.tuning.ControlValues;
import de.markusfisch.android.shadereditor.tuning.TunedPreparation;

/**
 * Everything the build makes of the repository's texts is what
 * build-record/record.txt says it made: one line per build, "name sha", the
 * hash of every output of that build and of its text. A PR that means
 * to change what the build makes runs tools/build-record/record.sh, which
 * also writes the outputs in full to diff, and says why.
 *
 * <p>The texts: the examples as projects; the bundled shaders, the
 * directive and definition probes and 600 generated texts, each as a
 * project's main.frag and as a database shader through the converter;
 * the ShaderToy fixtures through their import.
 */
public class BuildRecordTest {
	private static final String RECORD = "src/test/resources/build-record/record.txt";
	private static final int SHOWN = 20;
	private static final Pattern UNIFORM = Pattern.compile(
			"\\buniform\\s+(?:\\w+\\s+)*?(\\w+)\\s*[;\\[,=]");
	private static final List<Tuning> TUNINGS = List.of(
			new Tuning("main", Tuning.Type.FLOAT, 1),
			new Tuning("time", Tuning.Type.FLOAT, 1));

	// Outputs by name, in the order they were made.
	private final Map<String, StringBuilder> outputs = new LinkedHashMap<>();
	private final File dump;
	private int builds;
	private int programs;
	private int rows;

	private BuildRecordTest(File dump) {
		this.dump = dump;
	}

	public BuildRecordTest() {
		this(null);
	}

	@Test
	public void theBuildMakesWhatItsRecordSays() throws IOException {
		Map<String, String> want = new LinkedHashMap<>();
		for (String line : Files.readAllLines(file(RECORD).toPath())) {
			int space = line.lastIndexOf(' ');
			want.put(line.substring(0, space), line.substring(space + 1));
		}
		repository();
		Map<String, String> got = lines();
		if (got.equals(want)) {
			return;
		}
		List<String> changed = new ArrayList<>();
		List<String> added = new ArrayList<>();
		for (Map.Entry<String, String> e : got.entrySet()) {
			String sha = want.get(e.getKey());
			if (sha == null) {
				added.add(e.getKey());
			} else if (!sha.equals(e.getValue())) {
				changed.add(e.getKey());
			}
		}
		List<String> gone = new ArrayList<>(want.keySet());
		gone.removeAll(got.keySet());
		fail("The build makes something else than " + RECORD + " says." +
				names("changed", changed) + names("new", added) +
				names("gone", gone) + "\nIf that is meant, run " +
				"tools/build-record/record.sh and say why in the PR.");
	}

	/**
	 * Writes the record. args[0]: the file; args[1..]: shader files or
	 * {@code @lists} of them, recorded instead of the repository's texts.
	 * -Ddefine=NAME defines NAME in each of those; -Ddump=dir writes
	 * every output in full under dir.
	 */
	public static void main(String[] args) throws IOException {
		String dump = System.getProperty("dump");
		BuildRecordTest record = new BuildRecordTest(
				dump == null ? null : new File(dump));
		if (args.length > 1) {
			record.files(List.of(args).subList(1, args.length),
					System.getProperty("define"));
		} else {
			record.repository();
		}
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, String> e : record.lines().entrySet()) {
			sb.append(e.getKey()).append(' ').append(e.getValue())
					.append('\n');
		}
		Files.writeString(new File(args[0]).toPath(), sb.toString());
		System.out.printf(Locale.ROOT,
				"%d builds, %d programs, %d outputs, %d lines, sha %s%n",
				record.builds, record.programs, record.rows,
				record.outputs.size(), DirectiveOracle.sha(sb.toString()));
	}

	private void repository() throws IOException {
		DirectoryProjectFiles examples = new DirectoryProjectFiles(
				ExamplesTest.folder());
		for (ProjectPath shader : ExamplesTest.shaders()) {
			build("examples/" + shader, examples, shader);
		}
		// Read sorted: the bundled shaders, then every file of the examples.
		for (Map.Entry<String, String> e : BundledShaders.read().entrySet()) {
			String name = e.getKey();
			if (name.startsWith("examples/")) {
				ProjectPath path = ProjectPath.parse(
						name.substring("examples/".length())).value();
				record(name, "named", BuildNames.named(path,
						decode(e.getValue())).toString());
			} else {
				single("raw/" + name, e.getValue());
			}
		}
		for (String name : List.of("media.json", "pace.json", "rings.json",
				"ripples.json", "trail.json")) {
			ShaderToyProject.Converted converted =
					ShaderToyProject.ofJson(Fixtures.text(name));
			Map<String, String> sorted = new TreeMap<>(converted.files());
			record("shadertoy/" + name, "files", sorted.toString());
			Map<ProjectPath, ProjectFiles.Content> files = new HashMap<>();
			for (Map.Entry<String, String> f : sorted.entrySet()) {
				files.put(ProjectPath.parse(f.getKey()).value(),
						content(f.getValue()));
			}
			build("shadertoy/" + name, files::get, ProjectPath.parse(
					ShaderToyProject.ENTRY).value());
		}
		File probes = DirectiveCases.probes();
		singles("probes/", probes);
		singles("definition/", new File(probes.getParentFile()
				.getParentFile(), "tree/probes"));
		singles("controls/", file(RECORD).getParentFile().toPath()
				.resolve("controls").toFile());
		for (int seed = 0; seed < 600; ++seed) {
			single("generated/" + seed, BuildNames.generated(seed));
		}
	}

	private void files(List<String> args, String define) throws IOException {
		List<String> paths = new ArrayList<>();
		for (String arg : args) {
			if (arg.startsWith("@")) {
				for (String line : Files.readAllLines(
						new File(arg.substring(1)).toPath())) {
					if (!line.isBlank()) {
						paths.add(line.strip());
					}
				}
			} else {
				paths.add(arg);
			}
		}
		for (String path : paths) {
			// Not every file of a corpus is UTF-8.
			String text = new String(Files.readAllBytes(new File(path)
					.toPath()), StandardCharsets.ISO_8859_1);
			if (define != null) {
				int at = text.startsWith("#version")
						? text.indexOf('\n') + 1 : 0;
				text = text.substring(0, at) + "#define " + define +
						" 1\n" + text.substring(at);
			}
			single(path, text);
		}
	}

	private void singles(String prefix, File dir) throws IOException {
		String[] names = dir.list();
		if (names == null) {
			throw new AssertionError("No " + dir);
		}
		for (String name : new TreeSet<>(List.of(names))) {
			single(prefix + name, SourceText.decode(Files.readAllBytes(
					new File(dir, name).toPath())));
		}
	}

	// One text as a project's running shader and as a database shader.
	private void single(String name, String text) {
		ProjectPath main = ProjectPath.parse("main.frag").value();
		Map<ProjectPath, ProjectFiles.Content> files = new HashMap<>();
		files.put(main, content(text));
		String project = name + "@project";
		build(project, files::get, main);
		record(project, "named", BuildNames.named(main, decode(text))
				.toString());
		String database = name + "@database";
		LegacyShaderConverter.Result conversion;
		try {
			// A texture for every name, so the converter writes inputs.
			conversion = LegacyShaderConverter.convert(text,
					n -> new LegacyShaderConverter.LibraryTexture(
							n.startsWith("c"), 4, 4),
					BuiltinNames.ALL.names());
		} catch (RuntimeException e) {
			record(database, "conversion", "throws " + e);
			return;
		}
		Map<String, String> sorted = new TreeMap<>();
		Map<ProjectPath, ProjectFiles.Content> converted = new HashMap<>();
		for (Map.Entry<ProjectPath, String> f :
				conversion.files().entrySet()) {
			sorted.put(f.getKey().toString(), f.getValue());
			converted.put(f.getKey(), content(f.getValue()));
		}
		record(database, "conversion", sorted + "\n" +
				conversion.textures() + "\n" + conversion.lines() + "\n" +
				diagnostics(conversion.diagnostics()));
		KeptText.Kept kept = KeptText.of(text, conversion);
		record(database, "kept", kept.shader() + "\n" + kept.loss());
		build(database, DatabaseProjectFiles.texts(converted::get,
				conversion), LegacyShaderConverter.SHADER);
	}

	private void build(String name, ProjectFiles files, ProjectPath entry) {
		++builds;
		Preparation preparation = Preparation.prepare(files, entry,
				ProjectLimits.DEFAULT, BuiltinNames.ALL);
		record(name, "diagnostics", diagnostics(preparation.diagnostics()));
		RenderPlan plan = preparation.plan();
		if (plan == null) {
			return;
		}
		record(name, "plan", plan.passes() + " " + plan.output() + " " +
				plan.reset());
		for (int p = 0; p < plan.programs().size(); ++p) {
			++programs;
			RenderPlan.Program program = plan.programs().get(p);
			String kind = "#" + p + " ";
			record(name, kind + "lines", program.text() + "\n" +
					program.sourceMap() + "\n" + program.head());
			for (int gles : new int[]{2, 3}) {
				List<ProjectDiagnostic> errors = new ArrayList<>();
				PlanSource source = PlanSource.of(program,
						CompiledSource.language(gles, 0), errors);
				record(name, kind + "es" + gles, source == null
						? "refused " + diagnostics(errors)
						: source.fragment() + "\n" + source.vertex() + "\n" +
								source.sourceMap() + "\n" +
								source.fTimeMax());
				if (source != null && gles == 3) {
					record(name, kind + "gl", glReads(source));
				}
			}
			List<ProjectDiagnostic> errors = new ArrayList<>();
			PlanSource tuned = PlanSource.of(program, 300, TUNINGS, errors);
			record(name, kind + "tuned", tuned == null
					? "refused " + diagnostics(errors)
					: tuned.fragment() + "\n" + tuned.sourceMap());
		}
		if (!plan.controls().isEmpty()) {
			controlled(name, files, plan);
		}
	}

	// The same shader with a value chosen for each of its controls: as
	// text, and as the uniforms of an adjustment.
	private void controlled(String name, ProjectFiles files,
			RenderPlan plan) {
		Map<Control.Key, Control.Value> values = new LinkedHashMap<>();
		for (Control control : plan.controls()) {
			double third = control.min() + (control.max() - control.min()) / 3;
			values.put(control.key(), control.kind() == Control.Kind.COLOUR
					? Control.Value.of(0.25, 0.5, 0.75)
					: Control.Value.of(control.kind() == Control.Kind.SPEED
					? 1 : third));
		}
		TunedPreparation.Project project = new TunedPreparation.Project() {
			@Override
			public Text text(@NonNull ProjectPath path) {
				return files.read(path) instanceof ProjectFiles.Content content
						? Text.of(new String(content.bytes(),
						StandardCharsets.UTF_8)) : null;
			}

			@Override
			public void prepare(
					@NonNull List<TunedPreparation.Replacement> replacements,
					@NonNull FileTexts.Callback<Preparation> done) {
				Map<ProjectPath, String> texts = new HashMap<>();
				List<TunedPreparation.Replacement> backwards =
						new ArrayList<>(replacements);
				backwards.sort((a, b) -> b.start() - a.start());
				done.done(Preparation.prepare(path -> {
					String text = texts.computeIfAbsent(path, k -> {
						Text original = text(k);
						String result = original == null ? null
								: original.toString();
						for (TunedPreparation.Replacement r : backwards) {
							if (result != null && r.path().equals(k)) {
								result = result.substring(0, r.start()) +
										r.text() + result.substring(r.end());
							}
						}
						return result;
					});
					return text == null ? null : content(text);
				}, plan.programs().get(0).file(), ProjectLimits.DEFAULT,
						BuiltinNames.ALL).asTemporary());
			}
		};
		for (boolean adjusting : new boolean[]{false, true}) {
			ControlValues.Build build = ControlValues.build(project,
					plan.controls(), values, adjusting
							? ControlValues.uniforms(plan) : Map.of());
			project.prepare(build.replacements(), prepared -> {
				String kind = adjusting ? "adjusted" : "chosen";
				record(name, kind, diagnostics(prepared.diagnostics()));
				if (prepared.plan() == null) {
					return;
				}
				for (RenderPlan.Program program :
						prepared.plan().programs()) {
					List<ProjectDiagnostic> errors = new ArrayList<>();
					PlanSource source = PlanSource.of(program, 300,
							build.tunings(), errors);
					record(name, kind + " " + program.file(), source == null
							? "refused " + diagnostics(errors)
							: source.fragment() + "\n" +
							source.sourceMap());
				}
			});
		}
	}

	// What the GL thread reads of the text after linking.
	private static String glReads(PlanSource source) {
		TreeSet<String> uniforms = new TreeSet<>();
		for (Matcher m = UNIFORM.matcher(source.fragment()); m.find(); ) {
			uniforms.add(m.group(1));
		}
		StringBuilder sb = new StringBuilder();
		for (String uniform : uniforms) {
			sb.append(uniform).append(':').append(
					UniformWarnings.declarationLine(source.code(), uniform))
					.append(' ');
		}
		return sb + "\n" + PlanBindings.externalSamplers(source.code());
	}

	private void record(String name, String kind, String output) {
		++rows;
		outputs.computeIfAbsent(name, k -> new StringBuilder())
				.append(kind).append(' ').append(output.length()).append('\n')
				.append(output).append('\n');
		if (dump != null) {
			String file = (name + "." + kind).replaceAll("[/ ]", "_");
			try {
				Files.writeString(new File(dump, file).toPath(), output);
			} catch (IOException e) {
				throw new AssertionError(e);
			}
		}
	}

	private Map<String, String> lines() {
		Map<String, String> lines = new LinkedHashMap<>();
		for (Map.Entry<String, StringBuilder> e : outputs.entrySet()) {
			lines.put(e.getKey(), DirectiveOracle.sha(e.getValue().toString()));
		}
		return lines;
	}

	private static String diagnostics(List<ProjectDiagnostic> list) {
		StringBuilder sb = new StringBuilder();
		for (ProjectDiagnostic d : list) {
			sb.append(d.severity()).append(' ').append(d).append('\n');
		}
		return sb.toString();
	}

	private static String names(String what, List<String> names) {
		if (names.isEmpty()) {
			return "";
		}
		int shown = Math.min(names.size(), SHOWN);
		return "\n" + names.size() + " " + what + ": " +
				String.join(", ", names.subList(0, shown)) +
				(shown < names.size() ? ", …" : "");
	}

	private static String decode(String text) {
		return SourceText.decode(text.getBytes(StandardCharsets.UTF_8));
	}

	private static ProjectFiles.Content content(String text) {
		return new ProjectFiles.Content(text.getBytes(StandardCharsets.UTF_8),
				"r");
	}

	private static File file(String relative) {
		for (String base : new String[]{".", "app"}) {
			File file = new File(base, relative);
			if (file.isFile()) {
				return file;
			}
		}
		throw new AssertionError("Cannot find " + relative);
	}
}
