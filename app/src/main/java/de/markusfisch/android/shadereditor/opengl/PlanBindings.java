package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES11Ext;
import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.TextureKind;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;
import de.markusfisch.android.shadereditor.project.Said;
import de.markusfisch.android.shadereditor.project.ShaderLanguage;
import de.markusfisch.android.shadereditor.project.Word;

// What each active sampler of a pass reads, decided once after linking
// from the pass's inputs and the samplers the program reflects. A sampler
// without an input or an engine provider keeps the empty texture.
final class PlanBindings {
	private static final String EXTERNAL = "samplerExternalOES";

	// The texture made from an image: 2D, or a cubemap cut from a strip.
	record Texture(@NonNull ProjectPath image, boolean cubemap) {
	}

	record ImageBinding(@NonNull GlUniform sampler, @NonNull RenderPlan.Input input) {
		@NonNull
		ProjectPath image() {
			return input.source().image();
		}

		@NonNull
		Texture texture() {
			return new Texture(image(), input.texture() == TextureKind.CUBE);
		}

		@NonNull
		Sampling sampling() {
			return input.sampling();
		}
	}

	// An input that reads what the engine makes of a word, samples.
	record SoundBinding(@NonNull GlUniform sampler, @NonNull RenderPlan.Input input) {
	}

	// An input that reads a frame of a pass, its own included. file is the
	// pass file of that pass.
	record PassBinding(
			@NonNull GlUniform sampler,
			@NonNull Sampling sampling,
			@NonNull RenderPlan.Input input,
			int pass,
			int location,
			@NonNull Frame frame,
			@NonNull ProjectPath file) {
		// The texture it reads in a frame.
		@NonNull
		String output() {
			return pass + (location == 0 ? "" : ":" + location) + " " + frame;
		}
	}

	// The active samplers as the text declares them, in unit order.
	@NonNull
	final List<GlUniform> samplers;
	@NonNull
	final List<ImageBinding> images;
	@NonNull
	final List<PassBinding> passes;
	@NonNull
	final List<SoundBinding> sounds;
	// What a sound reads of the picture's passes: pass is of that plan.
	@NonNull
	final List<PassBinding> drawn;
	// The active camera sampler declared first, or null.
	@Nullable
	final GlUniform camera;
	@NonNull
	final Sampling cameraSampling;
	// Annotated inputs the compiler optimized away.
	@NonNull
	final List<ProjectDiagnostic> warnings;
	// What the text declares as samplerExternalOES, in order.
	@NonNull
	private final Set<String> external;

	private PlanBindings(
			@NonNull List<GlUniform> samplers,
			@NonNull Set<String> external,
			@NonNull List<ImageBinding> images,
			@NonNull List<PassBinding> passes,
			@NonNull List<SoundBinding> sounds,
			@NonNull List<PassBinding> drawn,
			@Nullable GlUniform camera,
			@NonNull Sampling cameraSampling,
			@NonNull List<ProjectDiagnostic> warnings) {
		this.samplers = List.copyOf(samplers);
		this.external = external;
		this.images = List.copyOf(images);
		this.passes = List.copyOf(passes);
		this.sounds = List.copyOf(sounds);
		this.drawn = List.copyOf(drawn);
		this.camera = camera;
		this.cameraSampling = cameraSampling;
		this.warnings = List.copyOf(warnings);
	}

	// self is the index of the pass in its plan, code what its program
	// compiles with its comments blanked (PlanSource.code).
	@NonNull
	static PlanBindings of(
			@NonNull RenderPlan plan,
			int self,
			@NonNull List<GlUniform> reflected,
			@NonNull String code) {
		var active = new HashMap<String, GlUniform>();
		var external = externalSamplers(code);
		var samplers = new ArrayList<GlUniform>();
		for (var sampler : reflected) {
			var declared = declared(sampler, external);
			samplers.add(declared);
			active.put(declared.name(), declared);
		}
		var camera = camera(external, samplers, active);
		var images = new ArrayList<ImageBinding>();
		var passes = new ArrayList<PassBinding>();
		var sounds = new ArrayList<SoundBinding>();
		var drawn = new ArrayList<PassBinding>();
		var declared = new HashSet<String>();
		var warnings = new ArrayList<ProjectDiagnostic>();
		var cameraSampling = Sampling.CAMERA;
		for (var input : plan.passes().get(self).inputs()) {
			declared.add(input.uniform());
			var source = input.source();
			var sampler = active.get(input.uniform());
			if (input.line() == 0 && (sampler == null ||
					sampler.textureTarget() != GLES20.GL_TEXTURE_2D)) {
				// The text only seemed to have a backbuffer.
				declared.remove(input.uniform());
			} else if (sampler == null &&
					input.uniform().equals(input.source().word())) {
				// Said by its name and not read by this program.
				continue;
			} else if (sampler == null &&
					Word.find(code, input.uniform(), Word.find(code,
							input.uniform(), 0) + 1) >= 0) {
				// Read where a constant says no, as a choice of controls
				// does: it is not bound, and nobody forgot it.
				continue;
			} else if (sampler == null && isIncluded(plan, self, input)) {
				// A library is included before it is used, or for another
				// of its functions.
				continue;
			} else if (sampler == null) {
				warnings.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING,
						Said.of(Said.Kind.INPUT_UNUSED, input.uniform()),
						input.file(), input.line()));
			} else if (source.kind() == Source.Kind.IMAGE) {
				images.add(new ImageBinding(sampler, input));
			} else if (source.kind() == Source.Kind.WORD) {
				sounds.add(new SoundBinding(sampler, input));
			} else if (source.kind() == Source.Kind.DRAWN) {
				drawn.add(new PassBinding(sampler, input.sampling(), input,
						source.pass(), source.output(), input.frame(),
						source.image()));
			} else if (source.kind() == Source.Kind.PASS) {
				passes.add(new PassBinding(sampler, input.sampling(), input,
						source.pass(), source.output(), input.frame(),
						file(plan, source.pass())));
			} else if (sampler == camera) {
				cameraSampling = input.sampling();
			}
		}
		return new PlanBindings(samplers, external, images, passes, sounds,
				drawn, camera, cameraSampling, warnings);
	}

	// Whether an active input reads this word.
	boolean reads(@NonNull String word) {
		for (var sound : sounds) {
			if (word.equals(sound.input().source().word())) {
				return true;
			}
		}
		return false;
	}

	// The uniforms of the program as the text declares them, so a camera
	// the driver reports as sampler2D is still the camera for the
	// sources it needs and for the warnings about it.
	@NonNull
	Map<String, GlUniform> declared(@NonNull Map<String, GlUniform> uniforms) {
		var declared = new HashMap<String, GlUniform>();
		for (var entry : uniforms.entrySet()) {
			declared.put(entry.getKey(), declared(entry.getValue(), external));
		}
		return declared;
	}

	// The camera that opens for passes that read different ones: that of
	// the first pass, the running one, that reads one. Only one camera can
	// be open.
	@Nullable
	static String openCamera(@NonNull List<PlanBindings> passes) {
		for (var bindings : passes) {
			if (bindings.camera != null) {
				return bindings.camera.name();
			}
		}
		return null;
	}

	// Whether it has the backbuffer that no line says.
	boolean readsBackbuffer() {
		return !passes.isEmpty() && passes.get(0).input().line() == 0;
	}

	@NonNull
	Set<ProjectPath> imagePaths() {
		var paths = new LinkedHashSet<ProjectPath>();
		for (var binding : images) {
			paths.add(binding.image());
		}
		return paths;
	}

	// Mipmaps are generated once at upload when one input asks for them.
	boolean needsMipmaps(@NonNull Texture texture) {
		for (var binding : images) {
			if (binding.texture().equals(texture) &&
					binding.sampling().mipmap() != Mipmap.NONE) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	List<ProjectDiagnostic> check(
			@NonNull Map<ProjectPath, RenderPlan.Size> sizes,
			int glesVersion,
			int maxTextureSize,
			int maxCubemapSize) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var first = new HashMap<Texture, ImageBinding>();
		for (var binding : images) {
			var image = binding.image();
			var size = sizes.get(image);
			if (size == null) {
				continue;
			}
			var texture = binding.texture();
			// A cubemap is as large as one of its faces.
			var side = texture.cubemap()
					? new RenderPlan.Size(size.height(), size.height())
					: size;
			int max = texture.cubemap() ? maxCubemapSize : maxTextureSize;
			Said invalid = null;
			// Whole numbers of a picture's input are a text.
			boolean text = binding.input().texture() == TextureKind.WHOLE;
			if (text && (side.width() > max || side.height() > max ||
					(long) side.width() * side.height() >
							ProjectLimits.DEFAULT.imagePixels())) {
				if (first.put(texture, binding) == null) {
					var input = binding.input();
					errors.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.ERROR, Said.of(
							Said.Kind.TEXT_PAST_DEVICE, image.toString(),
							String.valueOf(side.height()),
							String.valueOf(side.width()), String.valueOf(max),
							String.valueOf(ProjectLimits.DEFAULT
									.imagePixels())),
							input.file(), input.line()));
				}
				continue;
			} else if (texture.cubemap() &&
					!CubemapStrip.isStrip(size.width(), size.height())) {
				invalid = Said.of(Said.Kind.NOT_A_STRIP, image.toString(),
						describe(size));
			} else if (side.width() > max || side.height() > max) {
				invalid = Said.of(texture.cubemap()
						? Said.Kind.FACES_TOO_LARGE : Said.Kind.IMAGE_TOO_LARGE,
						binding.image().toString(), describe(side), max);
			}
			var earlier = first.get(texture);
			if (earlier == null) {
				first.put(texture, binding);
				if (invalid != null) {
					errors.add(error(binding, invalid));
				}
			}
			if (invalid != null || glesVersion >= 3) {
				continue;
			}
			if (earlier != null && !earlier.sampling().equals(binding.sampling())) {
				errors.add(error(binding, Said.of(Said.Kind.IMAGE_SETTINGS,
						earlier.input().uniform(), earlier.input().file() +
						":" + earlier.input().line(),
						binding.input().uniform(), image.toString())));
			}
			var sampling = binding.sampling();
			if (!(isPowerOfTwo(side.width()) && isPowerOfTwo(side.height())) &&
					(sampling.wrapS() != Wrap.CLAMP ||
							sampling.wrapT() != Wrap.CLAMP ||
							sampling.mipmap() != Mipmap.NONE)) {
				errors.add(error(binding, Said.of(texture.cubemap()
						? Said.Kind.FACES_NOT_POW2 : Said.Kind.NOT_POW2,
						binding.image().toString(), describe(side),
						binding.input().uniform())));
			}
		}
		var heard = new HashMap<String, SoundBinding>();
		for (var binding : sounds) {
			var input = binding.input();
			var word = input.source().word();
			var earlier = heard.get(word);
			if (earlier == null) {
				heard.put(word, binding);
			}
			if (glesVersion < 3 && earlier != null &&
					!earlier.input().sampling().equals(input.sampling())) {
				var other = earlier.input();
				errors.add(error(input, Said.of(Said.Kind.SOUND_SETTINGS,
						other.uniform(), other.file() + ":" + other.line(),
						input.uniform(), word)));
			}
		}
		var outputs = new HashMap<String, PassBinding>();
		for (var binding : passes) {
			var earlier = outputs.get(binding.output());
			var input = binding.input();
			if (earlier == null) {
				outputs.put(binding.output(), binding);
			} else if (glesVersion < 3 &&
					!earlier.sampling().equals(binding.sampling())) {
				errors.add(error(input, Said.of(Said.Kind.PASS_SETTINGS,
						describe(earlier), input.uniform(), read(binding))));
			}
		}
		return errors;
	}

	// When a reset draws this pass, the current and previous frame of a
	// pass are one texture, which OpenGL ES 2.0 samples with one setting.
	@NonNull
	List<ProjectDiagnostic> checkOnReset(int glesVersion) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var first = new HashMap<Integer, PassBinding>();
		for (var binding : passes) {
			var earlier = first.get(binding.pass() * 32 + binding.location());
			var input = binding.input();
			if (earlier == null) {
				first.put(binding.pass() * 32 + binding.location(), binding);
			} else if (glesVersion < 3 &&
					earlier.frame() != binding.frame() &&
					!earlier.sampling().equals(binding.sampling())) {
				errors.add(error(input, Said.of(Said.Kind.RESET_SETTINGS,
						describe(earlier), input.uniform(),
						binding.file().toString(), input.file().toString())));
			}
		}
		return errors;
	}

	// sizes by pass, null where a pass has none. OpenGL ES 2.0 wraps a
	// texture that is not a power of two only by clamping.
	@NonNull
	List<ProjectDiagnostic> checkPasses(
			@NonNull RenderPlan.Size[] sizes,
			int glesVersion) {
		var errors = new ArrayList<ProjectDiagnostic>();
		for (var binding : passes) {
			var input = binding.input();
			var size = sizes[binding.pass()];
			var sampling = binding.sampling();
			if (glesVersion < 3 && size != null &&
					!(isPowerOfTwo(size.width()) &&
							isPowerOfTwo(size.height())) &&
					(sampling.wrapS() != Wrap.CLAMP ||
							sampling.wrapT() != Wrap.CLAMP)) {
				errors.add(error(input, readsOwnHistory(binding)
						? Said.of(Said.Kind.NPOT_TARGET_OWN, input.uniform(),
						describe(size))
						: Said.of(Said.Kind.NPOT_TARGET, input.uniform(),
						read(binding), describe(size))));
			}
		}
		return errors;
	}

	// why[pass] says why its target has no mipmaps, null where it has them;
	// an input that reads it with them reads its base filter instead.
	@NonNull
	List<ProjectDiagnostic> checkMipmaps(@NonNull Said[][] why) {
		var warnings = new ArrayList<ProjectDiagnostic>();
		for (var binding : passes) {
			var input = binding.input();
			var sampling = binding.sampling();
			if (sampling.mipmap() != Mipmap.NONE &&
					why[binding.pass()] != null &&
					why[binding.pass()][binding.location()] != null) {
				warnings.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING,
						Said.of(Said.Kind.NO_MIPMAPS_INPUT, input.uniform(),
								read(binding), sampling.min().name()
								.toLowerCase(Locale.ROOT),
								why[binding.pass()][binding.location()]),
						input.file(), input.line()));
			}
		}
		return warnings;
	}

	// A problem with an image, located at the first input that reads it.
	@NonNull
	ProjectDiagnostic locate(@NonNull ProjectPath image, @NonNull Said message) {
		for (var binding : images) {
			if (binding.image().equals(image)) {
				return error(binding, message);
			}
		}
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, null, 0);
	}

	// Some drivers, the emulator's among them, report a samplerExternalOES
	// as a sampler2D; its declaration tells the two apart then.
	@NonNull
	private static GlUniform declared(
			@NonNull GlUniform uniform,
			@NonNull Set<String> external) {
		return uniform.type() == GLES20.GL_SAMPLER_2D &&
				external.contains(uniform.name())
				? new GlUniform(uniform.name(),
						GLES11Ext.GL_SAMPLER_EXTERNAL_OES, uniform.size(),
						uniform.location(), uniform.unit())
				: uniform;
	}

	// The camera the text declares first, as the old renderer chose
	// between two, or else the first one reflected.
	@Nullable
	private static GlUniform camera(
			@NonNull Set<String> external,
			@NonNull List<GlUniform> samplers,
			@NonNull Map<String, GlUniform> active) {
		for (var name : external) {
			var sampler = active.get(name);
			if (sampler != null && isCamera(sampler)) {
				return sampler;
			}
		}
		for (var sampler : samplers) {
			if (isCamera(sampler)) {
				return sampler;
			}
		}
		return null;
	}

	private static boolean isCamera(@NonNull GlUniform sampler) {
		return (UniformTable.CAMERA_BACK.equals(sampler.name()) ||
				UniformTable.CAMERA_FRONT.equals(sampler.name())) &&
				sampler.textureTarget() == GLES11Ext.GL_TEXTURE_EXTERNAL_OES;
	}

	// code has no comments; in the order declared.
	@NonNull
	static Set<String> externalSamplers(@NonNull String code) {
		var names = new LinkedHashSet<String>();
		// The word behind each samplerExternalOES.
		for (int at = 0; (at = Word.find(code, EXTERNAL, at)) >= 0; ) {
			int name = Word.skipSpace(code, at + EXTERNAL.length());
			at = Word.end(code, name);
			if (at > name) {
				names.add(code.substring(name, at));
			}
		}
		return names;
	}

	private static boolean isPowerOfTwo(int n) {
		return n > 0 && (n & (n - 1)) == 0;
	}

	@NonNull
	private static String describe(@NonNull RenderPlan.Size size) {
		return size.width() + "x" + size.height();
	}

	@NonNull
	private static String describe(@NonNull PassBinding binding) {
		var input = binding.input();
		return input.line() == 0 ? input.uniform()
				: input.uniform() + " (" + input.file() + ":" + input.line() + ")";
	}

	@NonNull
	private static Said read(@NonNull PassBinding binding) {
		if (readsOwnHistory(binding)) {
			return Said.of(Said.Kind.PREVIOUS_FRAME);
		}
		return binding.frame() == Frame.PREVIOUS
				? Said.of(Said.Kind.PREVIOUS_FRAME_OF,
						binding.file().toString())
				: Said.reason(binding.file().toString());
	}

	// An input is in the file of its pass.
	private static boolean readsOwnHistory(@NonNull PassBinding binding) {
		var input = binding.input();
		return binding.frame() == Frame.PREVIOUS &&
				binding.file().equals(input.file());
	}

	@NonNull
	private static ProjectPath file(@NonNull RenderPlan plan, int pass) {
		return plan.programs().get(plan.passes().get(pass).program()).file();
	}

	// Whether an included file says input, not one of the pass's own two.
	private static boolean isIncluded(@NonNull RenderPlan plan, int pass,
			@NonNull RenderPlan.Input input) {
		String own = file(plan, pass).toString();
		String file = input.file().toString();
		return !file.equals(own) &&
				!file.equals(ShaderLanguage.vertexOf(own));
	}

	@NonNull
	private static ProjectDiagnostic error(
			@NonNull ImageBinding binding,
			@NonNull Said message) {
		return error(binding.input(), message);
	}

	@NonNull
	private static ProjectDiagnostic error(
			@NonNull RenderPlan.Input input,
			@NonNull Said message) {
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR, message,
				input.file(), input.line());
	}
}
