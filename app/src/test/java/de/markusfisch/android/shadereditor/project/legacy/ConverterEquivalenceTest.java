package de.markusfisch.android.shadereditor.project.legacy;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.Pictures;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.LibraryTexture;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.Result;
import de.markusfisch.android.shadereditor.project.legacy.LegacyShaderConverter.TextureFile;

/**
 * A database shader, converted and built, compiles to the GLSL today's
 * renderer compiles, and binds the textures it binds, except where
 * SPEC 12.1 lists a difference.
 * <p>
 * The goldens in {@code resources/equivalence} were made once, by
 * running upstream's renderer ({@code opengl/ShaderSourcePreparer} of
 * markusfisch/ShaderEditor at ff323ae1c) over each input: upstream's 12
 * bundled samples and 16 SPEC 12 rows. Each holds the input, the
 * samplers that renderer binds, and the GLSL it compiles. They are never
 * regenerated from this code: they are what the converter must match.
 * <p>
 * GLSL compares without comments, white space and blank lines. A
 * binding reads name, kind, min, mag, wrap s and wrap t in the old
 * renderer's shortcuts, and "preset" for a backbuffer that starts from
 * a texture.
 */
public class ConverterEquivalenceTest {
	private static final File GOLDENS = new File(
			"src/test/resources/equivalence");

	private static final Map<String, String> GLSL_BY_DESIGN = Map.of(
			"row12", "A sampler in a conditional block moves in front of " +
					"it, with a warning");
	private static final Map<String, String> BINDINGS_BY_DESIGN = Map.of(
			"row04", "A cube map's wrap is dropped, without a warning: it " +
					"only ever affected face seams on GLES2",
			"row13", "A library texture named like a camera sampler is " +
					"not bound, with a warning",
			"row14", "A sampler a macro declares is not bound, with a " +
					"warning");
	// The engine binds these by name, so the plan lists no input for
	// them unless the shader gives settings: the goldens' bindings of
	// them cannot be judged here.
	private static final Set<String> BY_NAME = Set.of("cameraBack",
			"cameraFront");
	private static final Set<String> BOUND_BY_NAME = Set.of(
			"sample_camera_back", "row07");

	@Test
	public void convertedShadersCompileAndBindAsTodaysRenderer()
			throws IOException {
		File[] goldens = GOLDENS.listFiles((dir, name) ->
				name.endsWith(".txt"));
		assertNotNull(goldens);
		assertEquals(28, goldens.length);
		Arrays.sort(goldens);
		List<String> differences = new ArrayList<>();
		for (File file : goldens) {
			String name = file.getName().replace(".txt", "");
			Golden golden = Golden.read(file);
			Built built = build(golden.input);
			assertTrue(name + ": " + built.errors, built.errors.isEmpty());
			if (!normalized(golden.glsl).equals(normalized(built.glsl))) {
				differences.add(name + " glsl");
			}
			List<String> expected = new ArrayList<>(golden.bindings);
			if (BOUND_BY_NAME.contains(name)) {
				assertTrue(name, expected.removeIf(binding -> {
					String uniform = binding.split(" ")[0];
					return BY_NAME.contains(uniform) &&
							!built.uniforms.contains(uniform);
				}));
			}
			Collections.sort(expected);
			if (!expected.equals(built.bindings)) {
				differences.add(name + " bindings");
			}
		}
		List<String> byDesign = new ArrayList<>();
		for (String name : GLSL_BY_DESIGN.keySet()) {
			byDesign.add(name + " glsl");
		}
		for (String name : BINDINGS_BY_DESIGN.keySet()) {
			byDesign.add(name + " bindings");
		}
		Collections.sort(byDesign);
		assertEquals(byDesign, differences);
	}

	private record Golden(String input, List<String> bindings, String glsl) {
		static Golden read(File file) throws IOException {
			String text = new String(Files.readAllBytes(file.toPath()),
					StandardCharsets.UTF_8);
			int bindings = text.indexOf("\n==== bindings\n");
			int glsl = text.indexOf("\n==== glsl\n");
			assertTrue(file.getName(), text.startsWith("==== input\n") &&
					bindings > 0 && glsl > bindings);
			String listed = text.substring(bindings + 15, glsl + 1);
			return new Golden(text.substring(11, bindings + 1),
					listed.isEmpty() ? List.of()
							: Arrays.asList(listed.split("\n")),
					text.substring(glsl + 11));
		}
	}

	private record Built(String glsl, List<String> bindings,
			Set<String> uniforms, List<String> errors) {
	}

	private static Built build(String text) {
		// Every name is a library texture, as in the probe that judged
		// the goldens; only sky is a cube map.
		Result result = LegacyShaderConverter.convert(text,
				name -> new LibraryTexture(name.equals("sky"), 256, 256),
				BuiltinNames.ALL.names());
		Map<ProjectPath, byte[]> files = new HashMap<>();
		for (Map.Entry<ProjectPath, String> file : result.files().entrySet()) {
			files.put(file.getKey(),
					file.getValue().getBytes(StandardCharsets.UTF_8));
		}
		for (TextureFile texture : result.textures()) {
			files.put(texture.path(), Pictures.png(1));
		}
		ProjectFiles project = path -> files.containsKey(path)
				? new ProjectFiles.Content(files.get(path), "1")
				: null;
		Preparation preparation = Preparation.prepare(project,
				LegacyShaderConverter.SHADER, ProjectLimits.DEFAULT,
				BuiltinNames.ALL);
		List<String> errors = new ArrayList<>();
		for (ProjectDiagnostic diagnostic : preparation.diagnostics()) {
			if (diagnostic.severity() == ProjectDiagnostic.Severity.ERROR) {
				errors.add(diagnostic.toString());
			}
		}
		RenderPlan plan = preparation.plan();
		if (plan == null) {
			errors.add("no plan");
			return new Built(null, List.of(), Set.of(), errors);
		}
		RenderPlan.Pass output = plan.passes().get(plan.output());
		RenderPlan.Program program = plan.programs().get(output.program());
		String glsl = CompiledSource.of(program.lines(), program.head(),
				program.sourceMap()).text();
		List<String> bindings = new ArrayList<>();
		Set<String> uniforms = new HashSet<>();
		for (RenderPlan.Input input : output.inputs()) {
			RenderPlan.Sampling sampling = input.sampling();
			// A backbuffer no line speaks of has no type in the plan.
			var kind = input.texture() != null ? input.texture()
					: HostDirective.TextureKind.FLAT;
			bindings.add(input.uniform() + " " + kind + " " +
					filter(sampling.min()) + mipmap(sampling.mipmap()) + " " +
					filter(sampling.mag()) + " " + wrap(sampling.wrapS()) +
					" " + wrap(sampling.wrapT()) +
					("backbuffer".equals(input.uniform()) &&
							!output.starts().isEmpty() ? " preset" : ""));
			uniforms.add(input.uniform());
		}
		Collections.sort(bindings);
		return new Built(glsl, bindings, uniforms, errors);
	}

	private static List<String> normalized(String glsl) {
		String code = glsl.replaceAll("(?s)/\\*.*?\\*/", " ")
				.replaceAll("//[^\n]*", "");
		List<String> lines = new ArrayList<>();
		for (String line : code.split("\n")) {
			line = line.trim().replaceAll("\\s+", " ");
			if (!line.isEmpty()) {
				lines.add(line);
			}
		}
		return lines;
	}

	private static String filter(HostDirective.Filter filter) {
		return filter == HostDirective.Filter.NEAREST ? "n" : "l";
	}

	private static String mipmap(HostDirective.Mipmap mipmap) {
		return mipmap == HostDirective.Mipmap.NONE ? ""
				: mipmap == HostDirective.Mipmap.NEAREST ? "n" : "l";
	}

	private static String wrap(HostDirective.Wrap wrap) {
		return wrap == HostDirective.Wrap.CLAMP ? "c"
				: wrap == HostDirective.Wrap.MIRROR ? "m" : "r";
	}
}
