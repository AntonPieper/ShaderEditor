package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.editor.AddPrecision;
import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.SourceMap;
import de.markusfisch.android.shadereditor.project.Word;
import de.markusfisch.android.shadereditor.tree.ShaderTree;

// One pass of a plan linked in the current context; on GLES3 with a
// sampler object per input.
final class PlanPass {
	// The textures that hold the frames of the passes of a plan, null
	// for a pass without one, each asked for just before it is bound to
	// unit.
	interface Outputs {
		@Nullable
		GlTexture2D get(int unit, int pass, int location,
				@NonNull Frame frame);
	}

	@NonNull
	final RenderPlan.Pass pass;
	@NonNull
	final GlProgram program;
	@NonNull
	final PlanBindings bindings;
	// The active uniforms as the text declares them.
	@NonNull
	final Map<String, GlUniform> uniforms;
	// The lists its lines ask for.
	@NonNull
	final List<HostDirective.Ask> asks;
	// What of them the engine fills.
	@NonNull
	final List<UniformDef> table;
	// Inputs the compiler removed, and uniforms nothing provides.
	@NonNull
	final List<ProjectDiagnostic> warnings;
	// Its first line that reads the weather, else null.
	@Nullable
	final ProjectDiagnostic weatherLine;
	final float fTimeMax;
	// When what it reads changes, the pictures of other passes' frames not
	// counted.
	@NonNull
	final Set<Change> changes;
	@NonNull
	private final GlDevice device;
	// What program was compiled from, but for the declarations of tunings.
	@NonNull
	private final RenderPlan.Program compiled;
	// The kind of its mask, null without where=, and whether its shader may
	// leave out pixels, which are black then.
	@Nullable
	private final TextureKind tiles;
	final boolean discards;
	// Whether its text names a tuning, whose value it holds.
	final boolean tuned;
	// Until every warning is told.
	@Nullable
	private PlanSource source;
	// Per image and per pass binding on a GLES3 context, else null.
	@Nullable
	private int[] samplers;
	@Nullable
	private int[] passSamplers;
	// Of bindings.sounds: one texture that two inputs may read with
	// different settings.
	private int[] soundSamplers;
	// Of bindings.drawn, and where a sound gets them; null for black.
	@Nullable
	private int[] drawnSamplers;
	@Nullable
	PassCopies copies;

	private PlanPass(
			@NonNull GlDevice device,
			@NonNull RenderPlan.Pass pass,
			@NonNull GlProgram program,
			@NonNull PlanBindings bindings,
			@NonNull Map<String, GlUniform> uniforms,
			@NonNull List<UniformDef> table,
			@NonNull List<ProjectDiagnostic> warnings,
			@NonNull PlanSource source,
			@NonNull RenderPlan.Program compiled,
			boolean tuned,
			int glesVersion) {
		this.device = device;
		this.compiled = compiled;
		this.tuned = tuned;
		tiles = tiles(pass);
		discards = Word.find(source.code(), "discard", 0) >= 0;
		this.pass = pass;
		this.program = program;
		this.bindings = bindings;
		this.uniforms = uniforms;
		asks = compiled.asks();
		this.table = table;
		this.warnings = warnings;
		this.source = source;
		var inFragment = weatherLine(table, uniforms, source.code(),
				source.sourceMap());
		weatherLine = inFragment != null ? inFragment : weatherLine(table,
				uniforms, source.vertexCode(), source.vertexSourceMap());
		fTimeMax = source.fTimeMax();
		changes = changes(table, uniforms, bindings, code(source),
				glesVersion);
	}

	@Nullable
	private static TextureKind tiles(@NonNull RenderPlan.Pass pass) {
		var mask = Tiles.of(pass);
		return mask != null ? mask.texture() : null;
	}

	@Nullable
	private static ProjectDiagnostic weatherLine(
			@NonNull List<UniformDef> table,
			@NonNull Map<String, GlUniform> uniforms,
			@NonNull String code,
			@Nullable SourceMap sourceMap) {
		int first = Integer.MAX_VALUE;
		for (var builtin : table) {
			var uniform = uniforms.get(builtin.getName());
			if (builtin.getSource() == WeatherSource.KEY && uniform != null &&
					builtin.fits(uniform)) {
				int line = UniformWarnings.declarationLine(code,
						builtin.getName());
				first = line > 0 ? Math.min(first, line) : first;
			}
		}
		return first < Integer.MAX_VALUE
				? UniformWarnings.locate("", first, sourceMap) : null;
	}

	// Both its shaders' code, where it has a vertex shader of its own.
	@NonNull
	private static String code(@NonNull PlanSource source) {
		return source.vertexCode().isEmpty()
				? source.code()
				: source.code() + "\n" + source.vertexCode();
	}

	@NonNull
	private static Set<Change> changes(
			@NonNull List<UniformDef> table,
			@NonNull Map<String, GlUniform> uniforms,
			@NonNull PlanBindings bindings,
			@NonNull String code,
			int glesVersion) {
		var changes = EnumSet.of(Change.BUILD);
		for (var builtin : table) {
			var uniform = uniforms.get(builtin.getName());
			if (uniform != null && builtin.fits(uniform)) {
				changes.add(builtin.change(code));
			}
		}
		for (var binding : bindings.passes) {
			// From OpenGL ES 3.0 on the engine sees when such a picture
			// stands (Rest).
			if (binding.frame() == Frame.PREVIOUS && glesVersion < 3) {
				changes.add(Change.ALWAYS);
			}
		}
		if (!bindings.sounds.isEmpty()) {
			// The newest samples in every frame: the picture never rests.
			changes.add(Change.ALWAYS);
		}
		return changes;
	}

	// Any thread with the context. Gives the program of a pass to the
	// driver. before are untuned passes of the build that draws, whose
	// programs are held for this one: that of one with the same text is
	// taken over with its hold, and the caller takes that pass, replaces(),
	// out of before, so that no two passes of a build write into one program.
	@NonNull
	static Making start(
			@NonNull GlDevice device,
			@NonNull RenderPlan plan,
			int index,
			int glesVersion,
			@NonNull List<Tuning> tunings,
			@NonNull List<PlanPass> before) {
		var pass = plan.passes().get(index);
		var compiled = plan.programs().get(pass.program());
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(compiled, CompiledSource.language(
				glesVersion, device.minorVersion()), tunings,
				Tiles.of(pass), errors);
		boolean tuned = source != null && names(code(source), tunings);
		var same = source == null || tuned ? null
				: findSame(before, compiled, tiles(pass));
		var started = source == null || same != null ? null
				: device.startProgram(source.vertex(),
						source.vertexSourceMap(), source.fragment(),
						source.sourceMap());
		return new Making(device, plan, index, glesVersion, source, tuned, same, started,
				errors);
	}

	// A pass whose program the driver may still be making.
	record Making(
			@NonNull GlDevice device,
			@NonNull RenderPlan plan,
			int index,
			int glesVersion,
			// Null when it cannot be compiled, as errors say.
			@Nullable PlanSource source,
			boolean tuned,
			@Nullable PlanPass replaces,
			@Nullable GlDevice.Started started,
			@NonNull List<ProjectDiagnostic> errors) {
		// Never waits. When it is, finish() does not either.
		boolean isMade() {
			return started == null || device.isMade(started);
		}

		// Instead of finish(), or once that ran out of memory.
		void drop() {
			if (started != null) {
				device.dropProgram(started);
			} else if (replaces != null && replaces.program.release()) {
				device.deleteProgram(replaces.program);
			}
		}
	}

	// The thread of start(), once. Returns null and adds why when it does
	// not link. textureFix is the fix its warnings name for a sampler
	// without an image.
	@Nullable
	static PlanPass finish(
			@NonNull Making making,
			@NonNull String textureFix,
			@NonNull List<Tuning> tunings,
			@NonNull List<ProjectDiagnostic> errors) {
		errors.addAll(making.errors());
		var device = making.device();
		var plan = making.plan();
		int index = making.index();
		var pass = plan.passes().get(index);
		var compiled = plan.programs().get(pass.program());
		var source = making.source();
		if (source == null) {
			return null;
		}
		var program = making.replaces() != null
				? making.replaces().program
				: program(device.finishProgram(making.started()), source,
						compiled, errors);
		if (program == null) {
			return null;
		}
		var bindings = PlanBindings.of(plan, index, program.getSamplers(),
				code(source));
		var uniforms = bindings.declared(program.getUniforms());
		var warnings = new ArrayList<>(source.warnings());
		var inputs = new HashSet<String>();
		for (var input : pass.inputs()) {
			inputs.add(input.uniform());
		}
		inputs.add(Tiles.AREA);
		// What the host sets is provided.
		for (var tuning : tunings) {
			inputs.add(tuning.name);
		}
		var table = AskedUniforms.table(compiled.asks(), pass.inputs(),
				uniforms);
		// Each at its declaration: one the fragment shader lacks in the
		// vertex shader.
		var fragment = new ArrayList<GlUniform>();
		var vertex = new ArrayList<GlUniform>();
		for (var uniform : uniforms.values()) {
			String name = uniform.name().replace("[0]", "");
			(source.vertexSourceMap() != null &&
					UniformWarnings.declarationLine(source.code(), name) == 0
					? vertex : fragment).add(uniform);
		}
		warnings.addAll(UniformWarnings.check(fragment, table, inputs,
				textureFix, source.code(), source.sourceMap()));
		warnings.addAll(UniformWarnings.check(vertex, table, inputs,
				textureFix, source.vertexCode(), source.vertexSourceMap()));
		return new PlanPass(device, pass, program, bindings, uniforms,
				table, warnings, source, compiled, making.tuned(),
				making.glesVersion());
	}

	// The pass with program, the look's own link of its vertex shader, which
	// is given the rows of table, the drawn pass's.
	@NonNull
	static PlanPass capture(
			@NonNull GlDevice device,
			@NonNull RenderPlan plan,
			int index,
			@NonNull List<UniformDef> table,
			@NonNull GlProgram program,
			@NonNull PlanSource source) {
		var pass = plan.passes().get(index);
		var bindings = PlanBindings.of(plan, index, program.getSamplers(),
				code(source));
		return new PlanPass(device, pass, program, bindings,
				bindings.declared(program.getUniforms()), table,
				new ArrayList<>(),
				source, plan.programs().get(pass.program()), false, 3);
	}

	// Returns null and adds why when it does not compile or link.
	@Nullable
	private static GlProgram program(
			@NonNull GlProgramBuildResult result,
			@NonNull PlanSource source,
			@NonNull RenderPlan.Program compiled,
			@NonNull List<ProjectDiagnostic> errors) {
		if (result.succeeded()) {
			return result.getProgram();
		}
		// A driver may name no line; the file it is about is still known.
		var file = result.failedInVertexShader() && compiled.vertex() != null
				? compiled.vertex().file() : compiled.file();
		for (var error : result.failedToLink() && compiled.vertex() != null
				? StageLink.place(source, compiled.vertex().file(),
						result.getInfoLog())
				: result.getInfoLog()) {
			errors.add(error.file() != null
					? error
					: new ProjectDiagnostic(error.severity(),
							error.message(), file, 0));
		}
		return null;
	}

	private static boolean names(@NonNull String code,
			@NonNull List<Tuning> tunings) {
		for (var tuning : tunings) {
			if (Word.find(code, tuning.name, 0) >= 0) {
				return true;
			}
		}
		return false;
	}

	// Without tunings, equal lines are compiled to the same text.
	@Nullable
	private static PlanPass findSame(@NonNull List<PlanPass> before,
			@NonNull RenderPlan.Program compiled,
			@Nullable TextureKind tiles) {
		for (var pass : before) {
			if (pass.tiles == tiles && sameText(pass.compiled, compiled)) {
				return pass;
			}
		}
		return null;
	}

	private static boolean sameText(@NonNull RenderPlan.Program a,
			@NonNull RenderPlan.Program b) {
		var vertex = a.vertex();
		var other = b.vertex();
		return a.head() == b.head() && a.lines().equals(b.lines()) &&
				(vertex == null || other == null
						? vertex == other
						: vertex.head() == other.head() &&
						vertex.lines().equals(other.lines()));
	}

	// Any thread with the context. A driver leaves some of its work to the
	// first draw with a program into targets of these formats, the ones at
	// the locations in read: here that is one pixel that nobody sees.
	void warmUp(int read, @NonNull HostDirective.Format[] formats,
			@NonNull TargetFormats context, @NonNull FullScreenQuad quad) {
		var framebuffer = device.createFramebuffer();
		var textures = new ArrayList<GlTexture2D>();
		String message = null;
		for (int at = 0; message == null && textures.size() < formats.length;
				++at) {
			if ((read & 1 << at) == 0) {
				continue;
			}
			var format = formats[textures.size()];
			var texture = device.createTexture2D();
			textures.add(texture);
			message = device.allocateTexture2D(texture, 1, 1,
					context.internalFormat(format), context.layout(format),
					context.type(format));
			if (message == null) {
				device.applySampling(texture, RenderPlan.Sampling.PASS);
				message = device.attachColor(framebuffer, texture, at, 0);
			}
		}
		if (message == null) {
			if (read != 1) {
				device.drawBuffers(framebuffer, read);
			}
			if (device.checkFramebufferStatus(framebuffer) ==
					GLES20.GL_FRAMEBUFFER_COMPLETE) {
				device.setViewport(0, 0, 1, 1);
				device.bindEmptyTextures(bindings.samplers);
				device.useProgram(program);
				var draw = pass.draw();
				if (tiles != null) {
					Tiles.warmUp(device, program);
				} else if (draw != null) {
					device.drawVertices(new HostDirective.Draw(draw.file(),
							draw.line(), draw.mode(),
							Math.min(draw.vertices(), 3), 1, draw.blend()));
				} else {
					device.draw(quad);
				}
			}
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
		for (var texture : textures) {
			device.deleteTexture(texture);
		}
	}

	// GL thread, once the build before draws no more: what that wrote last
	// into a program of both is gone.
	void begin() {
		device.clearUniforms(program);
	}

	// GL thread.
	void applyTuning(@NonNull List<Tuning> tunings) {
		for (var tuning : tunings) {
			var uniform = uniforms.get(tuning.name);
			if (uniform == null) {
				continue;
			}
			device.useProgram(program);
			double value = tuning.value();
			switch (tuning.type) {
				case FLOAT -> device.uniform1f(uniform.location(),
						(float) value);
				// Wrapped to 32 bits as the language wraps an int, never
				// clamped.
				case INT -> device.uniform1i(uniform.location(),
						(int) (long) value);
				// The bits of the unsigned value, as glUniform1ui takes
				// them.
				case UINT -> device.uniform1ui(uniform.location(),
						(int) (long) value);
				case VEC3 -> device.uniform3fv(uniform.location(), 1,
						tuning.colour());
			}
		}
	}

	// The uniforms that pass 32767 and may have 16 bits here, as the fragment
	// shader declares them without highp. runs is how often it is drawn in a
	// frame, 0 for one that is not, and world how long the world is in its
	// pixels: each is told of with what is known of it.
	@NonNull
	List<ProjectDiagnostic> withoutHighp(int runs, long world) {
		var warnings = new ArrayList<ProjectDiagnostic>();
		String code = source.code();
		for (var builtin : table) {
			String name = builtin.getName();
			var uniform = builtin.isLongNumber() ? uniforms.get(name) : null;
			boolean place = builtin.getType() == GlslType.IVEC2;
			if (uniform == null || !builtin.fits(uniform) ||
					(place ? world <= 32767 : name.equals("frame") && runs < 1) ||
					!UniformWarnings.lacksHighp(code, name)) {
				continue;
			}
			// What is compiled of it, once something may be wrong.
			var tree = ShaderTree.read(code);
			String compiles = UniformWarnings.compiled(code, tree.offLines());
			if (tree.isPrecisionByMacro() ||
					!UniformWarnings.lacksHighp(compiles, name)) {
				continue;
			}
			// The file a line at the top of cures it, as the fix adds one.
			String file = UniformWarnings.isNarrowByHand(compiles, name) ||
					!AddPrecision.takesInt(compiled.lines()) ? ""
					: compiled.file().toString();
			Said said = place ? Said.of(Said.Kind.WORLD_HIGHP, name, world, file)
					: name.equals("frame") && runs > 1
					? Said.of(Said.Kind.FRAME_HIGHP, runs, 32767 / (60 * runs),
					file)
					: Said.of(Said.Kind.LONG_HIGHP, name, file);
			warnings.add(UniformWarnings.locate(said,
					UniformWarnings.declarationLine(compiles, name),
					source.sourceMap()));
		}
		return warnings;
	}

	// What GL reads in a backbuffer that is not of the kind of numbers the
	// pass draws is undefined, and it says so to nobody. Null when it is.
	@Nullable
	ProjectDiagnostic wrongBackbuffer(boolean whole) {
		for (var binding : bindings.passes) {
			var sampler = binding.sampler();
			if (UniformTable.BACKBUFFER.equals(sampler.name()) &&
					(whole ? sampler.type() != GLES30.GL_UNSIGNED_INT_SAMPLER_2D
					: sampler.type() == GLES30.GL_UNSIGNED_INT_SAMPLER_2D ||
					sampler.type() == GLES30.GL_INT_SAMPLER_2D)) {
				return error(sampler.name(), Said.of(whole
						? Said.Kind.WHOLE_BACKBUFFER
						: Said.Kind.PLAIN_BACKBUFFER));
			}
		}
		return null;
	}

	// An error at the declaration of the uniform name that is compiled,
	// or in the pass's file where that is not to be found, as behind a
	// #define.
	@NonNull
	ProjectDiagnostic error(@NonNull String name, @NonNull Said message) {
		var code = source.code();
		var at = UniformWarnings.locate(message.english(),
				UniformWarnings.declarationLine(code, name,
						ShaderTree.read(code).offLines()),
				source.sourceMap());
		return at.file() != null
				? new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, at.file(), at.line())
				: new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, pass.target().file(), 0);
	}

	// A warning at the declaration of the uniform name.
	@NonNull
	ProjectDiagnostic warning(@NonNull String name, @NonNull Said message) {
		return UniformWarnings.locate(message,
				UniformWarnings.declarationLine(source.code(), name),
				source.sourceMap());
	}

	void forgetSource() {
		source = null;
	}

	// GL thread, GLES3 context only; why they could not be made, or null.
	@Nullable
	String createSamplers() {
		device.clearErrors();
		var images = bindings.images;
		samplers = new int[images.size()];
		for (int i = 0; i < samplers.length; ++i) {
			samplers[i] = device.createSampler(images.get(i).sampling());
		}
		var passes = bindings.passes;
		passSamplers = new int[passes.size()];
		for (int i = 0; i < passSamplers.length; ++i) {
			passSamplers[i] = device.createSampler(passes.get(i).sampling());
		}
		var drawn = bindings.drawn;
		drawnSamplers = new int[drawn.size()];
		for (int i = 0; i < drawnSamplers.length; ++i) {
			drawnSamplers[i] = device.createSampler(drawn.get(i).sampling());
		}
		var sounds = bindings.sounds;
		soundSamplers = new int[sounds.size()];
		for (int i = 0; i < soundSamplers.length; ++i) {
			soundSamplers[i] = device.createSampler(
					sounds.get(i).input().sampling());
		}
		for (int sampler : soundSamplers) {
			if (sampler == 0) {
				return "GL gave a sampler no name";
			}
		}
		for (int sampler : samplers) {
			if (sampler == 0) {
				return "GL gave a sampler no name";
			}
		}
		for (int sampler : passSamplers) {
			if (sampler == 0) {
				return "GL gave a sampler no name";
			}
		}
		return device.takeError("glGenSamplers");
	}

	// Unbound samplers read black.
	void bind(
			@NonNull Map<PlanBindings.Texture, GlTexture> textures,
			@Nullable CameraSource.Binding camera,
			@NonNull Map<String, SoundTexture> sounds,
			@NonNull Outputs outputs) {
		device.bindEmptyTextures(bindings.samplers);
		var images = bindings.images;
		for (int i = 0; i < images.size(); ++i) {
			var binding = images.get(i);
			var texture = textures.get(binding.texture());
			int unit = binding.sampler().unit();
			// As of a target, below.
			boolean base = binding.input().source().format() != null &&
					binding.sampling().mipmap() != Mipmap.NONE &&
					texture instanceof GlTexture2D it && !it.hasMipmaps();
			if (texture == null) {
				continue;
			} else if (samplers != null && !base) {
				device.bindTexture(unit, texture);
				device.bindSampler(unit, samplers[i]);
			} else {
				device.applySampling(unit, texture, base
						? binding.sampling().withoutMipmap()
						: binding.sampling());
			}
		}
		bind(bindings.passes, passSamplers, outputs);
		if (copies != null) {
			bind(bindings.drawn, drawnSamplers, (unit, pass, location, frame) ->
					copies.get(pass, location));
		}
		var heard = bindings.sounds;
		for (int i = 0; i < heard.size(); ++i) {
			var binding = heard.get(i);
			var sound = sounds.get(binding.input().source().word());
			int unit = binding.sampler().unit();
			if (sound == null) {
				continue;
			} else if (soundSamplers != null) {
				device.bindTexture(unit, sound.texture);
				device.bindSampler(unit, soundSamplers[i]);
			} else {
				device.applySampling(unit, sound.texture,
						binding.input().sampling());
			}
		}
		// Another program may read the camera with other settings.
		var sampler = bindings.camera;
		if (camera != null && sampler != null &&
				sampler.name().equals(camera.sampler())) {
			device.applySampling(sampler.unit(), camera.texture(),
					bindings.cameraSampling);
		}
		device.useProgram(program);
	}

	private void bind(@NonNull List<PlanBindings.PassBinding> passes,
			@Nullable int[] samplers, @NonNull Outputs outputs) {
		for (int i = 0; i < passes.size(); ++i) {
			var binding = passes.get(i);
			int unit = binding.sampler().unit();
			var texture = outputs.get(unit, binding.pass(),
					binding.location(), binding.frame());
			var sampling = binding.sampling();
			// A target without the mipmaps it is read with, where the
			// device cannot make them: its base filter, not black.
			boolean base = sampling.mipmap() != Mipmap.NONE &&
					texture != null && !texture.hasMipmaps();
			if (texture == null) {
				continue;
			} else if (samplers != null && !base) {
				device.bindTexture(unit, texture);
				device.bindSampler(unit, samplers[i]);
			} else {
				device.applySampling(unit, texture, base
						? sampling.withoutMipmap()
						: sampling);
			}
		}
	}

	// The pixel a probe of the fragment shader stands for (ValueProbe), once
	// bound; old as ValueBytes has it.
	void setPixel(int x, int y, boolean old) {
		var uniform = program.getUniforms().get(old ? "se_asked"
				: "se_pixel");
		if (uniform != null) {
			device.uniform4fv(uniform.location(), 1, old
					? new float[]{x, y, 1f, Float.MAX_VALUE}
					: new float[]{x, y, 0f, 0f});
		}
	}

	// After drawing, so the units sample by texture parameters again.
	void unbind() {
		if (samplers == null) {
			return;
		}
		for (var binding : bindings.images) {
			device.bindSampler(binding.sampler().unit(), 0);
		}
		for (var binding : bindings.passes) {
			device.bindSampler(binding.sampler().unit(), 0);
		}
		for (var binding : bindings.drawn) {
			device.bindSampler(binding.sampler().unit(), 0);
		}
		for (var binding : bindings.sounds) {
			device.bindSampler(binding.sampler().unit(), 0);
		}
	}

	void release() {
		if (program.release()) {
			device.deleteProgram(program);
		}
		if (samplers != null && passSamplers != null) {
			device.deleteSamplers(samplers);
			device.deleteSamplers(passSamplers);
		}
		if (soundSamplers != null) {
			device.deleteSamplers(soundSamplers);
		}
		if (drawnSamplers != null) {
			device.deleteSamplers(drawnSamplers);
		}
		drawnSamplers = null;
		samplers = null;
		passSamplers = null;
		soundSamplers = null;
	}

	void discard() {
		program.invalidate();
		drawnSamplers = null;
		samplers = null;
		passSamplers = null;
		soundSamplers = null;
	}
}
