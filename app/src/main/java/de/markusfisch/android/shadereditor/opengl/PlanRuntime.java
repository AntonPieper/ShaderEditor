package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executor;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.KeptStore;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Filter;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.HostDirective.Mipmap;
import de.markusfisch.android.shadereditor.project.HostDirective.Wrap;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectFiles;
import de.markusfisch.android.shadereditor.project.ProjectLimits;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.Said;

// A prepared plan linked in the current context. It is ready to draw
// once every image is uploaded, and fails as a whole when one cannot be;
// it owns its GL objects, its targets among them, and is built again
// from the plan in a new context.
final class PlanRuntime implements ShaderSwap.Build {
	// A thread for each build. A test may hold it back.
	static Executor decoder = run ->
			new Thread(run, "PlanImageDecoder").start();

	private final float quality;
	@NonNull
	final List<Tuning> tunings;
	// As they were when they were applied last.
	@NonNull
	List<Tuning> tuned = List.of();
	@NonNull
	private final GlDevice device;
	@NonNull
	private final Preparation preparation;
	@NonNull
	private final RenderPlan plan;
	// By the index of the pass in the plan.
	@NonNull
	private final List<PlanPass> passes;
	@NonNull
	private final PassSchedule schedule;
	@NonNull
	private final Sampling presentSampling;
	private final int glesVersion;
	@NonNull
	private final TargetFormats formats;
	private final FrameInputs passFrame = new FrameInputs();
	private final FullScreenQuad quad = new FullScreenQuad();
	// Told with the outcome, whatever it is.
	@NonNull
	private final List<ProjectDiagnostic> warnings = new ArrayList<>();
	private final List<ProjectDiagnostic> late = new ArrayList<>();
	private final Map<PlanBindings.Texture, GlTexture> textures =
			new HashMap<>();
	private final Map<PlanBindings.Texture, Long> imageBytes =
			new HashMap<>();
	private final TextureHandOver<DecodedImages> decoded =
			new TextureHandOver<>();
	// What the pass drawing reads: of itself what its target says, of
	// others the frame they drew before it or their previous one, on reset
	// what they start as.
	@NonNull
	private final PlanPass.Outputs outputs;
	private int drawing = -1;
	// The turn of its loop it is drawn in, 0 in none.
	private int turn;
	private boolean initializing;
	@Nullable
	private final CameraSource.Binding camera;
	// The samples each word that a pass reads names.
	@NonNull
	private final Map<RenderPlan.Source, SoundTexture> sounds = new HashMap<>();
	// Its keys, which a frame goes through without making anything.
	private final List<RenderPlan.Source> heardSources = new ArrayList<>();
	// What soundSamples reads, the shader's own.
	@Nullable
	private SoundTexture.Samples own;
	// By pass; null where the schedule needs none or before they are made.
	@NonNull
	private final PassTarget[] targets;
	// What the sound of this picture reads of it, else null. Another once
	// what is wrong with it changes, with which the sound is to be built.
	@Nullable
	private PassCopies handedOn;
	// That, and what the sounds before it read that may be heard still.
	private final List<PassCopies> readers = new ArrayList<>();
	private boolean room;
	// Of a sound: what it reads of the picture, else null.
	@Nullable
	private PassCopies copies;
	// By pass; null for one drawn once in every frame, as the running one
	// is when it has no steps=: the host asks for frames only as often as
	// its fps= says.
	@NonNull
	private final PassClock[] clocks;
	// As they were before the frame drawn last, and whether that goes
	// (drawAgain()).
	private final PassClock[] clocksBefore;
	private boolean goesBack;
	// By pass: how many turns its loop makes, null where that is fixed, and
	// each once.
	@NonNull
	private final TurnCount[] counts;
	private final List<TurnCount> turnCounts = new ArrayList<>();
	// When what the passes drawn in the frames read changes.
	private final EnumSet<Change> changes = EnumSet.noneOf(Change.class);
	// By pass: whether it draws the same picture in every frame, as it
	// reads nothing that changes and only passes that do so too.
	@NonNull
	private final boolean[] still;
	// Whether this build drew those since a reset.
	private boolean stillDrawn;
	// Whether its sound did not get the frame shown last.
	private boolean owes;
	private boolean same;
	// Whether a pass was held in the frame drawn last.
	private boolean holds;
	// The sizes of the targets, or null while there are none.
	@Nullable
	private RenderPlan.Size[] madeSizes;
	// Of the whole picture they were made for.
	private int madeWidth;
	private int madeHeight;
	@NonNull
	private int[] madeMipmaps = new int[0];
	// By pass and location: the last one that reads it in a frame, after
	// which its texture serves the next (TurnTextures); null where they are
	// its own.
	@NonNull
	private final int[][] until;
	// By pass: the input that says which of its tiles are drawn, or null,
	// and the program that keeps the others (Tiles), one for each kind.
	@NonNull
	private final RenderPlan.Input[] masks;
	private final Map<List<Object>, GlProgram> copiers = new HashMap<>();
	// Which passes would draw what is there; null when none can rest so.
	@Nullable
	private final Rest rest;
	// Whether each has its own after all, as somebody looks at them.
	private boolean apart;
	// Times the passes of the frames drawn, while somebody watches them.
	@Nullable
	private PassTimer timer;
	// Whether the device had no room to change that: it stays.
	private boolean crowded;
	// Why it can no longer draw, else null.
	@Nullable
	private List<ProjectDiagnostic> lost;
	// What the frame drawn last was drawn with, for redraw().
	@Nullable
	private FrameInputs lastFrame;
	@Nullable
	private ActiveBuiltins lastBuiltins;
	// By pass, whether that frame held it.
	@NonNull
	private final boolean[] held;
	// Where the passes of a world are in it, null without one.
	@Nullable
	private WorldWindow window;
	// Whether the targets were made since the last frame.
	private boolean reset;
	// By pass: the out variables, as bits, that an input reads with a
	// mipmap filter.
	@NonNull
	private final int[] mipmapped;
	@Nullable
	private RunningPasses running;
	@Nullable
	private List<Integer> rowOrder;
	// Whether the targets hold a frame drawn, its passes' frames their
	// completed ones; also when adopted with one.
	private boolean drawn;
	// Whether this draw is the paused frame once more.
	private boolean drawnAgain;
	private boolean firstRun;
	// The look at a vertex shader while one is shown, and its pass or -1.
	@Nullable
	private VertexLook look;
	private int lookPass = -1;
	// Whether the run being drawn is the one the look captures.
	private boolean capturing;
	// The value of a name while one is asked, or what there is to tell where
	// no pass has it.
	@Nullable
	private ValueLook value;
	@Nullable
	private ValueFacts unasked;
	@Nullable
	private ValueAsk valueAsked;
	private boolean probing;
	// Whether the frame drawn is one that no other follows.
	private boolean probeFresh;
	// The pass shown() found for shownFile last.
	@Nullable
	private ProjectPath shownFile;
	private int shownIndex;
	private int shownLocation;
	// Whether the running pass may draw into the screen itself: nothing
	// reads its texture as a pass, of this frame or the previous one, the
	// screen holds all it writes, and it is drawn anew in every frame.
	private final boolean direct;
	// Whether the frame drawn last is only on the screen. See keepPicture().
	private boolean onScreen;
	// Whether letGo() took what getBack() makes again.
	private boolean gone;
	// Whether their images are on their way.
	private boolean decoding;
	// What isExact() was before.
	private boolean exact;
	private boolean complete;
	private boolean failed;
	// What outlives the app of the outputs that say so, null where nothing
	// does; and whether one of them was drawn since it was looked at.
	@Nullable
	private Keep keep;
	private boolean drewKept;
	// The names of what the storage is asked for.
	@NonNull
	private Set<String> toLoad = Set.of();
	// Its files have the names of then: Keep.now().
	private int era;
	// Of what its textures hold: Keep.turn().
	private int stateTurn;
	// By pass, until its first frame: whether its target came with what is
	// kept in it.
	@NonNull
	private final boolean[] goesOn;

	PlanRuntime(
			@NonNull GlDevice device,
			@NonNull PlanShader shader,
			@NonNull RenderPlan plan,
			@NonNull List<PlanPass> passes,
			@NonNull TargetFormats formats) {
		this.device = device;
		this.preparation = shader.preparation();
		this.quality = shader.quality();
		this.tunings = shader.tunings();
		this.plan = plan;
		this.passes = passes;
		this.formats = formats;
		glesVersion = formats.glesVersion();
		var targets = this.targets = new PassTarget[passes.size()];
		outputs = (unit, pass, location, frame) -> targets[pass] == null
				? null
				: pass == drawing
						? targets[pass].own(unit, location, frame)
						: !initializing && frame == Frame.PREVIOUS &&
						plan.passes().get(pass).takesTurnsWith(
								plan.passes().get(drawing))
						? targets[pass].before(location, turn)
						: initializing || frame == Frame.PREVIOUS
								? targets[pass].completed(location)
								: targets[pass].drawn(location);
		clocks = new PassClock[passes.size()];
		clocksBefore = new PassClock[passes.size()];
		counts = new TurnCount[passes.size()];
		goesOn = new boolean[passes.size()];
		for (int i = 0; i < clocks.length; ++i) {
			var target = plan.passes().get(i).target();
			// The running pass is paced by the host, not held.
			int fps = i != plan.output() ? target.fps() : 0;
			int runs = plan.passes().get(i).runs();
			var loop = plan.passes().get(i).loop();
			if (loop != null && loop.isCounted()) {
				clocks[i] = new PassClock(fps, runs);
				if (i > 0 && plan.passes().get(i).takesTurnsWith(
						plan.passes().get(i - 1))) {
					counts[i] = counts[i - 1];
				} else {
					turnCounts.add(counts[i] = new TurnCount(device, loop));
				}
			} else if (fps > 0 || runs > 1) {
				clocks[i] = new PassClock(fps, runs);
			}
		}
		var mipmapped = this.mipmapped = new int[passes.size()];
		// Whether a pass reads the running one, in whichever frame.
		boolean outputRead = false;
		// The running pass first: its camera opens.
		var bindings = new ArrayList<PlanBindings>();
		bindings.add(passes.get(plan.output()).bindings);
		warnings.addAll(preparation.diagnostics());
		for (int i = 0; i < passes.size(); ++i) {
			var linked = passes.get(i);
			for (var binding : linked.bindings.passes) {
				outputRead |= binding.pass() == plan.output();
				if (binding.sampling().mipmap() != Mipmap.NONE) {
					mipmapped[binding.pass()] |= 1 << binding.location();
				}
			}
			warnings.addAll(linked.warnings);
			if (i != plan.output()) {
				bindings.add(linked.bindings);
			}
		}
		schedule = PassSchedule.of(plan);
		window = plan.world() != null ? new WorldWindow(device, plan, layers())
				: null;
		for (int pass : schedule.frame) {
			changes.addAll(passes.get(pass).changes);
		}
		still = new boolean[passes.size()];
		for (int pass : schedule.frame) {
			var linked = passes.get(pass);
			// One whose previous frame is read has two to fill.
			boolean stands = linked.changes.equals(EnumSet.of(Change.BUILD)) &&
					!schedule.keepsHistory(pass);
			for (var binding : linked.bindings.passes) {
				stands &= binding.pass() == pass || still[binding.pass()];
			}
			still[pass] = stands;
		}
		held = new boolean[passes.size()];
		masks = new RenderPlan.Input[passes.size()];
		for (int i = 0; i < masks.length; ++i) {
			masks[i] = Tiles.of(plan.passes().get(i));
		}
		rest = Rest.of(device, new Rest.Graph(passes, schedule, masks,
				clocks), quad, glesVersion);
		until = new int[passes.size()][];
		for (int i = 0; i < until.length; ++i) {
			until[i] = still[i] || rest != null && rest.keeps(i) ? null
					: schedule.until(i);
		}
		int output = plan.output();
		var heard = plan.sound() != null ? plan.sound().reads()
				: List.<RenderPlan.Drawn>of();
		for (var read : heard) {
			outputRead |= read.pass() == output;
		}
		handedOn = heard.isEmpty() ? null
				: new PassCopies(device, plan, formats);
		if (handedOn != null) {
			readers.add(handedOn);
		}
		// Location 0, the one the screen is, is always among them.
		direct = !outputRead && schedule.locations(output) == 1 &&
				plan.format(output, 0) == HostDirective.Format.RGBA8 &&
				plan.passes().get(output).target().levels() == 1 &&
				clocks[output] == null && !still[output] &&
				masks[output] == null;
		presentSampling = sampling(
				plan.passes().get(plan.output()).target().present());
		checkInitial(plan, schedule, warnings);
		// Only what is drawn hears: an initial shader nobody reads opens
		// and starts nothing.
		for (int i = 0; i < passes.size(); ++i) {
			if (!schedule.draws(i)) {
				continue;
			}
			for (var binding : passes.get(i).bindings.sounds) {
				var source = binding.input().source();
				if (!sounds.containsKey(source)) {
					heardSources.add(source);
					sounds.put(source, new SoundTexture(device, formats,
							source.form()));
				}
			}
		}
		checkSteps(plan, passes, warnings);
		for (int pass = 0; pass < passes.size(); ++pass) {
			warnings.addAll(passes.get(pass).withoutHighp(
					plan.passes().get(pass).perFrame()
							? plan.passes().get(pass).runs() : 0,
					window != null ? window.length(pass) : 0));
		}
		var open = PlanBindings.openCamera(bindings);
		camera = open != null
				? new CameraSource.Binding(open, device.createExternalTexture())
				: null;
		for (var linked : passes) {
			var other = linked.bindings.camera;
			if (open != null && other != null && !other.name().equals(open)) {
				warnings.add(linked.warning(other.name(), Said.of(
						Said.Kind.CAMERA_ONE, other.name(), open)));
			}
		}
	}

	// What of a world is kept where the window is not.
	@NonNull
	private List<WorldPages.Layer> layers() {
		var layers = new ArrayList<WorldPages.Layer>();
		for (int pass = 0; pass < targets.length; ++pass) {
			var unit = plan.world().units().get(pass);
			var keep = plan.passes().get(pass).keep();
			int kept = unit.width() > 0 && keep != null && schedule.keepsHistory(pass)
					? keep.locations() & schedule.locations(pass) : 0;
			for (int at = 0; kept >> at != 0; ++at) {
				if ((kept & 1 << at) != 0) {
					layers.add(new WorldPages.Layer(pass, at,
							plan.format(pass, at), unit));
				}
			}
		}
		return layers;
	}

	/** How the running file wants the screen held, null for any way. */
	@Nullable
	HostDirective.Orientation orientation() {
		return plan.orientation();
	}

	// Of a target as its filter= says.
	@NonNull
	private static Sampling sampling(@NonNull Filter filter) {
		return new Sampling(filter, filter, Mipmap.NONE, Wrap.CLAMP,
				Wrap.CLAMP);
	}

	// Initial content that nothing reads has no effect. Preparation warns
	// when the text cannot read the previous frame; whether a backbuffer
	// in it is used is only known now.
	static void checkInitial(
			@NonNull RenderPlan plan,
			@NonNull PassSchedule schedule,
			@NonNull List<ProjectDiagnostic> warnings) {
		for (int i = 0; i < plan.passes().size(); ++i) {
			var pass = plan.passes().get(i);
			if (pass.starts().isEmpty() || schedule.isInitialized(i)) {
				continue;
			}
			var start = pass.starts().get(0);
			var warning = Preparation.initialWithoutEffect(
					plan.programs().get(pass.program()).file(), start.file(),
					start.line());
			if (!warnings.contains(warning)) {
				warnings.add(warning);
			}
		}
	}

	// A pass that runs several times a frame is for one that reads what
	// its run before drew.
	private static void checkSteps(
			@NonNull RenderPlan plan,
			@NonNull List<PlanPass> passes,
			@NonNull List<ProjectDiagnostic> warnings) {
		for (int i = 0; i < passes.size(); ++i) {
			var target = plan.passes().get(i).target();
			int runs = plan.passes().get(i).runs();
			if (runs < 2 || !plan.passes().get(i).perFrame()) {
				continue;
			}
			boolean itself = false;
			for (var binding : passes.get(i).bindings.passes) {
				itself |= binding.pass() == i;
			}
			if (target.steps() > 1 && !itself) {
				warnings.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING,
						Said.of(Said.Kind.STEPS_UNREAD, target.steps()),
						target.file(), target.line()));
			}
		}
	}

	// PlanLink at once, on this thread.
	@Nullable
	static PlanRuntime link(
			@NonNull GlDevice device,
			@NonNull PlanShader shader,
			@Nullable PlanRuntime before,
			@NonNull TargetFormats formats,
			@NonNull PlanLink.Replaced replaced,
			@NonNull List<ProjectDiagnostic> errors) {
		var link = new PlanLink(device, shader, before, formats, replaced);
		link.run(false);
		return link.end(errors);
	}

	// Before loadTextures(). keep is of the shader that runs; before draws
	// until then: what both keep goes from texture to texture.
	void setKeep(@NonNull Keep keep, @Nullable PlanRuntime before) {
		this.keep = keep;
		if (window != null) {
			window.keepIn(keep);
		}
		era = keep.era();
		stateTurn = keep.turn();
		if (before != null) {
			arrange(before.worldName());
		}
		toLoad = keptNames();
		if (toLoad.isEmpty()) {
			this.keep = null;
			return;
		}
		if (before != null && before.keep == keep && before.stateTurn == stateTurn &&
				before.hasTargets()) {
			toLoad.removeAll(before.keptNames());
		}
		keep.need();
	}

	// GL thread. What looksAt() gave was not read.
	void missedKept() {
		drewKept = true;
	}

	@Nullable
	Keep keep() {
		return keep;
	}

	int stateTurn() {
		return stateTurn;
	}

	// Whether another state is to run than the one its textures are of.
	boolean isOfAnotherState() {
		return keep != null && stateTurn != keep.turn();
	}

	// The outputs of pass that are kept, as bits. Of a world that would be
	// what its window shows only.
	private int keeps(int pass) {
		var keep = plan.passes().get(pass).keep();
		return keep != null && (window == null || !window.has(pass)) &&
				schedule.hasTarget(pass) &&
				(schedule.keepsHistory(pass) || masks[pass] != null)
				? keep.locations() & schedule.locations(pass) : 0;
	}

	// GL thread. Whether what is kept may have changed since looksAt().
	boolean drewKept() {
		return drewKept;
	}

	// GL thread. What is kept of the frame drawn last, to be read.
	@NonNull
	List<KeepLook.Part> looksAt() {
		drewKept = false;
		var parts = new ArrayList<KeepLook.Part>();
		for (int pass : schedule.frame) {
			if (keeps(pass) != 0 && holdsKept(pass)) {
				parts.addAll(partsOf(pass));
			}
		}
		return parts;
	}

	// Whether the target of pass has what is kept, not only room for it.
	private boolean holdsKept(int pass) {
		return targets[pass] != null &&
				(goesOn[pass] || drawn && !reset);
	}

	// GL thread, after looksAt(). The world of the frame drawn last, or null
	// where nothing of one is kept.
	@Nullable
	KeepLook.World looksAtWorld() {
		var name = worldName();
		if (name == null) {
			return null;
		}
		for (var layer : window.layers()) {
			if (!holdsKept(layer.pass())) {
				return null;
			}
		}
		return new KeepLook.World(name, window, layer ->
				targets[layer.pass()].completed(layer.location()));
	}

	// Whether from draws the world this one keeps, which then need not come
	// from the storage: ShaderEngine looks at it once more before it goes.
	private boolean hasWorldOf(@NonNull PlanRuntime from) {
		var name = worldName();
		var other = from.worldName();
		return name != null && other != null && keep == from.keep &&
				!keep.isReadOnly() && stateTurn == from.stateTurn &&
				KeptWorld.isSame(name, other) && from.looksAtWorld() != null;
	}

	// GL thread. Whether it is to be looked at before its time; again: also
	// where the last look asked for that is not written, or could not be.
	boolean isUrgent(boolean again) {
		return worldName() != null && window.isUrgent(again);
	}

	private boolean isKeptInWorld(int pass) {
		if (window != null) {
			for (var layer : window.layers()) {
				if (layer.pass() == pass) {
					return true;
				}
			}
		}
		return false;
	}

	// What the world is kept under: all outputs of it that are kept
	// together, as a page has a part of each. Null without one.
	@Nullable
	private String worldName() {
		if (window == null || keep == null || window.layers().isEmpty()) {
			return null;
		}
		var world = plan.world();
		var size = plan.passes().get(world.pass()).target()
				.size(new RenderPlan.Size(1, 1));
		var said = new StringBuilder();
		said.append(size.width()).append('x').append(size.height())
				.append(" of ").append(world.size().width()).append('x')
				.append(world.size().height()).append(' ')
				.append(world.step());
		for (var layer : window.layers()) {
			said.append(nameOf(layer));
		}
		return KeptWorld.name(keep.now(fileOf(world.pass()), era).toString(),
				said.toString());
	}

	@NonNull
	private String nameOf(@NonNull WorldPages.Layer layer) {
		var unit = layer.unit();
		return "\n" + keep.now(fileOf(layer.pass()), era) + "\n" +
				outputName(layer.pass(), layer.location()) + " " +
				layer.format() + " " + (unit.width() == unit.height() ? ""
				: unit.width() + "x") + unit.height();
	}

	// The pages have the outputs in the order their name was given, which a
	// renamed pass or another way to read them does not change. name: of the
	// world that is there, or null.
	private void arrange(@Nullable String name) {
		var own = worldName();
		if (own == null || name == null || own.equals(name) ||
				!KeptWorld.isSame(own, name)) {
			return;
		}
		var layers = new ArrayList<>(window.layers());
		String said = name + "\n";
		Collections.sort(layers, (a, b) -> Integer.compare(
				said.indexOf(nameOf(a) + "\n"),
				said.indexOf(nameOf(b) + "\n")));
		window.arrange(layers);
	}

	// Where the window goes on with a world that is kept.
	private boolean open(@NonNull String world) {
		var there = keep.named(world);
		arrange(there.name());
		return window.open(there.bytes(), Map.of());
	}

	@NonNull
	private String outputName(int pass, int location) {
		String name = "";
		for (var output : plan.programs().get(
				plan.passes().get(pass).program()).outputs()) {
			name = Math.max(0, output.location()) == location ? output.name()
					: name;
		}
		return name;
	}

	// The outputs and levels kept of pass, in the frame completed last.
	@NonNull
	private List<KeepLook.Part> partsOf(int pass) {
		var target = targets[pass];
		var names = names(pass);
		var parts = new ArrayList<KeepLook.Part>();
		for (int at = 0; at < Integer.SIZE; ++at) {
			for (int level = 0; (keeps(pass) & 1 << at) != 0 &&
					level < target.levels(); ++level) {
				var size = target.size().level(level);
				parts.add(new KeepLook.Part(names.get(parts.size()),
						fileOf(pass), at, target.format(at),
						target.completed(at), level, size.width(),
						size.height()));
			}
		}
		return parts;
	}

	// What partsOf() is kept under, also before there is a target: the
	// file and what that calls the output, so that it may go to another
	// location, with its size and format, as only that fits.
	@NonNull
	private List<String> names(int pass) {
		var target = plan.passes().get(pass).target();
		var names = new ArrayList<String>();
		var file = keep != null ? keep.now(fileOf(pass), era) : fileOf(pass);
		var kept = plan.passes().get(pass).keep();
		int shared = kept != null ? kept.shared() : 0;
		for (int at = 0; at < Integer.SIZE; ++at) {
			if ((keeps(pass) & 1 << at) == 0) {
				continue;
			}
			String name = outputName(pass, at);
			// The same on every screen.
			var size = target.size(new RenderPlan.Size(1, 1));
			for (int level = 0; level < target.levels(size); ++level) {
				names.add(file + "\n" + name + " " + size.width() +
						"x" + size.height() + " " + plan.format(pass, at) +
						(level > 0 ? " " + level : "") +
						((shared & 1 << at) != 0 ? KeptStore.SHARED : ""));
			}
		}
		return names;
	}

	// Of all it keeps.
	@NonNull
	Set<String> keptNames() {
		var names = new LinkedHashSet<String>();
		for (int pass : schedule.frame) {
			names.addAll(names(pass));
		}
		var world = worldName();
		if (world != null) {
			names.add(world);
		}
		return names;
	}

	// GL thread. What there is to tell of what it keeps, at the first line
	// that says so; or null.
	@Nullable
	ProjectDiagnostic keepProblem() {
		var said = keep != null ? keep.problem() : null;
		for (int i = 0; said != null && i < passes.size(); ++i) {
			var kept = plan.passes().get(i).keep();
			if ((keeps(i) != 0 || isKeptInWorld(i)) && kept != null) {
				return new ProjectDiagnostic(ProjectDiagnostic.Severity
						.WARNING, said, kept.file(), kept.line());
			}
		}
		return null;
	}

	// GL thread. Whether other draws into all that this one keeps, so that
	// nothing of it has to be read before this one goes.
	boolean handsOnKept(@NonNull PlanRuntime other) {
		if (worldName() != null && window != other.window) {
			return false;
		}
		for (int pass : schedule.frame) {
			if (keeps(pass) != 0 && targets[pass] != null &&
					!Arrays.asList(other.targets).contains(targets[pass])) {
				return false;
			}
		}
		return true;
	}

	// GL thread. The same of its own targets, once they are made anew.
	boolean staysKept() {
		for (int pass : schedule.frame) {
			if (keeps(pass) != 0 && !isWhollyKept(pass)) {
				return false;
			}
		}
		return true;
	}

	private boolean isWhollyKept(int pass) {
		return keeps(pass) == schedule.locations(pass) && !takesTurns(pass);
	}

	// By pass, the target of from that has what this one keeps there and is
	// the one it would make, shared; else null.
	@NonNull
	private PassTarget[] shareKept(@NonNull PlanRuntime from,
			@NonNull RenderPlan.Size[] sizes, @NonNull int[] mipmaps) {
		var shared = new PassTarget[targets.length];
		for (int i = 0; keep != null && keep == from.keep &&
				from.stateTurn == stateTurn &&
				i < shared.length; ++i) {
			if (keeps(i) == 0 || !isWhollyKept(i)) {
				continue;
			}
			for (int j = 0; j < from.targets.length; ++j) {
				var target = from.targets[j];
				if (target != null && from.keeps(j) != 0 && from.isWhollyKept(j) &&
						from.holdsKept(j) && from.names(j).equals(names(i)) &&
						target.fits(plan.passes().get(i).target(), sizes[i],
								schedule.textures(i), schedule.keepsHistory(i),
								schedule.locations(i), mipmaps[i],
								plan.formats(i, schedule.locations(i))) &&
						(target.tiles() != null) == (masks[i] != null)) {
					shared[i] = target.share();
					drewKept |= from.drewKept;
				}
			}
		}
		// Of a world its own only, as when the phone is turned: its sizes
		// stay whatever the screen's are.
		for (int i = 0; from == this && i < shared.length; ++i) {
			if (isKeptInWorld(i) && holdsKept(i)) {
				shared[i] = targets[i].share();
			}
		}
		return shared;
	}

	// GL thread. Puts picture, by the names of the store, into what is
	// kept, as the next frame is to go on from it.
	void showKept(@NonNull Map<String, byte[]> picture) {
		var world = worldName();
		for (var name : world != null ? picture.keySet() : Set.<String>of()) {
			if (KeptWorld.isSame(name, world)) {
				arrange(name);
				world = name;
				break;
			}
		}
		if (world != null && window.open(picture.get(world), picture)) {
			for (int pass : schedule.frame) {
				putFound(pass);
			}
			window.takeFound();
		}
		for (int pass : schedule.frame) {
			if (keeps(pass) != 0 && holdsKept(pass)) {
				put(pass, picture::get);
			}
		}
		if (rest != null) {
			rest.wake();
		}
	}

	private interface Texels {
		@Nullable
		byte[] of(@NonNull String name);
	}

	// Of pass, in place of what it starts as.
	private void putKept(int pass) {
		putFound(pass);
		if (keep == null || keeps(pass) == 0) {
			return;
		} else if (goesOn[pass]) {
			targets[pass].goOnFromKept();
		} else {
			put(pass, keep::get);
		}
	}

	private void put(int pass, @NonNull Texels kept) {
		boolean put = false;
		for (var part : partsOf(pass)) {
			var texels = kept.of(part.name());
			put |= texels != null && ShaderState.write(device, part.texture(),
					part.level(), texels, part.format(),
					formats.layout(part.format()),
					formats.type(part.format()));
		}
		if (put) {
			targets[pass].goOnFromKept();
		}
	}

	// Once every error and warning that needs a source line is told.
	void forgetSources() {
		for (var pass : passes) {
			pass.forgetSource();
		}
	}

	// GL thread, once it replaced the build before and draws no frame yet.
	void begin() {
		for (var pass : passes) {
			pass.begin();
		}
		// Its first frame shows the numbers as they are now.
		applyTuning();
	}

	// GL thread.
	void applyTuning() {
		applyTuning(Tuning.copies(tunings));
	}

	// GL thread. To the values these have.
	void applyTuning(@NonNull List<Tuning> tuned) {
		if (tunings.isEmpty()) {
			return;
		}
		this.tuned = tuned;
		stillDrawn = false;
		drawAll();
		for (var pass : passes) {
			pass.applyTuning(tuned);
		}
		if (look != null) {
			look.applyTuning(tuned);
		}
		if (value != null) {
			value.applyTuning(tuned);
		}
	}

	// What is quiet in a pass drawn in tiles was drawn by other numbers, by
	// another build or before a reset; nothing rests. A test calls it
	// before every frame, for a picture that never does.
	void drawAll() {
		if (rest != null) {
			rest.wake();
		}
		for (var target : targets) {
			if (target != null) {
				target.drawAll();
			}
		}
		for (var count : turnCounts) {
			count.drawAll();
		}
	}

	@NonNull
	RunningPasses running() {
		if (running == null) {
			running = RunningPasses.of(plan, schedule, warnings,
					(int) device.getMaxPointSize());
		}
		return running;
	}

	// The passes whose builtins it reads, by their index in the plan.
	@NonNull
	List<PlanPass> passes() {
		return passes;
	}

	// Whether the pass is drawn at all; what one that is not reads is
	// never read.
	boolean draws(int pass) {
		return schedule.draws(pass);
	}

	float quality() {
		return quality;
	}

	// At each input that reads what the phone plays, for a host that
	// cannot give it: it reads silence there.
	@NonNull
	List<ProjectDiagnostic> withoutPlayback() {
		var found = new ArrayList<ProjectDiagnostic>();
		for (var linked : passes) {
			for (var binding : linked.bindings.sounds) {
				if (HostDirective.PLAYBACK.equals(
						binding.input().source().word())) {
					found.add(new ProjectDiagnostic(
							ProjectDiagnostic.Severity.WARNING,
							Said.of(Said.Kind.PLAYBACK_NOT_HERE,
									binding.input().uniform()),
							binding.input().file(), binding.input().line()));
				}
			}
		}
		return found;
	}

	// Whether a pass reads the shader's own sound.
	boolean readsOwnSound() {
		for (var source : heardSources) {
			if (HostDirective.SOUND.equals(source.word())) {
				return true;
			}
		}
		return false;
	}

	// GL thread. Whether what it draws may be made of the room.
	void setRoom(boolean room) {
		this.room = room;
	}

	void setOwnSound(@NonNull SoundTexture.Samples own) {
		this.own = own;
	}

	@Nullable
	PassCopies handedOn() {
		return handedOn;
	}

	@Nullable
	PassCopies copies() {
		return copies;
	}

	void setCopies(@Nullable PassCopies copies) {
		this.copies = passes.get(0).copies = copies;
	}

	// GL thread, once this build has targets and draws in the place of
	// before, whose sound is heard until that of this one is built, and on
	// where it has a mistake.
	void handOnAsBefore(@NonNull PlanRuntime before) {
		for (var each : before.readers) {
			if (!each.isLeft() && madeSizes != null) {
				each.follow(plan, schedule, madeSizes);
				readers.add(each);
			}
		}
	}

	// GL thread, before draw(). Whether it is the frame before, drawn again
	// only because its sound did not have it.
	void drawSame(boolean same) {
		this.same = same;
	}

	// GL thread, after the passes drew and before their frame is swapped, or
	// with swapped after it. False when it is to be tried again.
	boolean handOn(boolean swapped) {
		boolean all = true;
		for (var each : readers) {
			all &= each.offer((pass, output) -> {
				var target = targets[pass];
				return target == null || !target.has(output) ||
						takesTurns(pass) ? null
						: swapped ? target.completed(output)
						: target.drawn(output);
			}, same && !swapped, room);
		}
		return all;
	}

	@NonNull
	String soundText() {
		var sound = plan.sound();
		return sound != null && sound.plan() != null
				? sound.plan().programs().get(0).text() : "";
	}

	@NonNull
	Set<Change> changes() {
		return changes;
	}

	// Whether the frame drawn last is not the whole answer to what it came
	// for: a pass with fps= was not due, or drew rows that are in no other.
	boolean holds() {
		return holds;
	}

	// Whether another frame is needed for the sound to have this one.
	boolean owes() {
		return owes;
	}

	float fTimeMax() {
		return passes.get(plan.output()).fTimeMax;
	}

	// Decodes its images off the GL thread from the bytes the preparation
	// captured; until upload() took them, it is not complete.
	void loadTextures(@Nullable Runnable onDecoded) {
		decode(keep, onDecoded);
	}

	private void decode(@Nullable Keep keep, @Nullable Runnable onDecoded) {
		var files = imageFiles();
		int generation = decoded.begin();
		if (files.isEmpty() && (keep == null || keep.isLoaded(toLoad))) {
			decoded.deliver(generation, decodeImages(files, () -> true));
			return;
		}
		decoder.execute(() -> {
			if (keep != null) {
				keep.load(toLoad);
			}
			// A build that was released, with its view perhaps, asks for no
			// frame.
			if (decoded.deliver(generation,
					decodeImages(files, () -> decoded.awaits(generation))) &&
					onDecoded != null) {
				onDecoded.run();
			}
		});
	}

	@NonNull
	private static DecodedImages decodeImages(
			@NonNull Map<ProjectPath, ProjectFiles.Content> files,
			@NonNull DecodedImages.Waiting waiting) {
		return DecodedImages.decode(files, ProjectLimits.DEFAULT.imagePixels(),
				waiting);
	}

	@NonNull
	private Map<ProjectPath, ProjectFiles.Content> imageFiles() {
		var paths = new LinkedHashSet<ProjectPath>();
		for (var linked : passes) {
			paths.addAll(linked.bindings.imagePaths());
		}
		for (int pass : schedule.reset) {
			for (var start : plan.passes().get(pass).starts()) {
				if (start.source().kind() == RenderPlan.Source.Kind.IMAGE) {
					paths.add(start.source().image());
				}
			}
		}
		var files = new HashMap<ProjectPath, ProjectFiles.Content>();
		for (var path : paths) {
			var content = preparation.files().get(path);
			if (content != null) {
				files.put(path, content);
			}
		}
		return files;
	}

	// GL thread. Does nothing until the images are decoded; fails when one
	// cannot be used, and adds what the host should be told.
	void upload(@NonNull List<ProjectDiagnostic> diagnostics) {
		var images = decoded.take();
		if (images == null) {
			return;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		for (var problem : images.problems.entrySet()) {
			errors.add(locate(problem.getKey(), problem.getValue()));
		}
		int maxSize = device.getMaxTextureSize();
		for (int i = 0; i < passes.size(); ++i) {
			var bindings = passes.get(i).bindings;
			errors.addAll(bindings.check(images.sizes(), glesVersion,
					maxSize, device.getMaxCubemapSize()));
			if (schedule.isDrawnOnReset(i)) {
				errors.addAll(bindings.checkOnReset(glesVersion));
			}
		}
		var keys = new LinkedHashSet<PlanBindings.Texture>();
		for (var linked : passes) {
			for (var binding : linked.bindings.images) {
				keys.add(binding.texture());
			}
		}
		for (int pass : schedule.reset) {
			for (var start : plan.passes().get(pass).starts()) {
				var path = start.source().image();
				var seed = path != null ? images.images.get(path) : null;
				if (seed != null && keys.add(new PlanBindings.Texture(path,
						false)) && (seed.width() > maxSize ||
						seed.height() > maxSize)) {
					errors.add(locate(path, Said.of(Said.Kind.IMAGE_TOO_LARGE,
							path.toString(),
							seed.width() + "x" + seed.height(), maxSize)));
				}
			}
		}
		if (errors.isEmpty()) {
			upload(images, keys, errors);
		}
		images.recycle();
		if (camera != null && !camera.texture().isValid()) {
			errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
					Said.of(Said.Kind.CAMERA_TEXTURE, camera.sampler(),
							Said.of(Said.Kind.GL_NO_NAME)), null, 0));
		}
		for (var sound : sounds.entrySet()) {
			var problem = errors.isEmpty()
					? sound.getValue().make(maxSize)
					: null;
			if (problem != null) {
				errors.add(soundError(sound.getKey(), problem));
			}
		}
		for (int i = 0; errors.isEmpty() && i < masks.length; ++i) {
			var result = masks[i] == null || !schedule.hasTarget(i) ||
					copiers.containsKey(kind(i)) ? null
					: device.createProgram(Tiles.copyVertex(masks[i].texture()),
							Tiles.copyFragment(schedule.locations(i),
									plan.formats(i, schedule.locations(i))),
							null);
			if (result == null) {
				continue;
			} else if (result.getProgram() != null) {
				copiers.put(kind(i), result.getProgram());
				continue;
			}
			for (var problem : result.getInfoLog()) {
				errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						Said.of(Said.Kind.TILES_NOT_KEPT,
								problem.said() != null ? problem.said()
										: Said.reason(problem.message())),
						masks[i].file(), masks[i].line()));
			}
		}
		for (int i = 0; glesVersion >= 3 && errors.isEmpty() &&
				i < passes.size(); ++i) {
			var linked = passes.get(i);
			var message = linked.createSamplers();
			if (message != null) {
				errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						Said.of(Said.Kind.SAMPLERS_NOT_MADE,
								GlDevice.said(message)),
						linked.pass.target().file(), 0));
			}
		}
		diagnostics.addAll(warnings);
		diagnostics.addAll(errors);
		if (!errors.isEmpty()) {
			failed = true;
			return;
		}
		complete = true;
	}

	private void upload(@NonNull DecodedImages images,
			@NonNull Collection<PlanBindings.Texture> keys,
			@NonNull List<ProjectDiagnostic> errors) {
		for (var key : keys) {
			var image = images.images.get(key.image());
			if (image == null) {
				continue;
			}
			GlTexture texture;
			String message;
			boolean mipmaps = needsMipmaps(key);
			if (key.cubemap()) {
				var cubemap = device.createCubemap();
				texture = cubemap;
				message = uploadCubemap(cubemap, image);
			} else if (image.format() != null) {
				var texture2D = device.createTexture2D();
				texture = texture2D;
				message = device.uploadExact(texture2D, image.width(),
						image.height(), formats.internalFormat(image.format()),
						formats.layout(image.format()),
						formats.type(image.format()), image.data());
				texture2D.setWhole(image.format().whole);
				var why = mipmaps ? formats.noFileMipmaps(image.format())
						: null;
				mipmaps &= why == null;
				texture2D.setMipmaps(mipmaps);
				for (int i = 0; why != null && i < passes.size(); ++i) {
					passes.get(i).bindings.checkMipmaps(key, why, warnings);
				}
			} else {
				var texture2D = device.createTexture2D();
				texture = texture2D;
				message = image.whole() > 0
						? device.uploadWholeTexture2D(texture2D,
						image.width(), image.height(), image.whole(),
						image.data())
						: device.uploadTexture2D(texture2D, image.width(),
						image.height(), image.data());
			}
			textures.put(key, texture);
			if (message == null && mipmaps) {
				message = device.generateMipmap(texture);
			}
			if (message != null) {
				errors.add(locate(key.image(), Said.of(Said.Kind.NAMED,
						key.image().toString(), GlDevice.said(message))));
			}
			imageBytes.put(key, PassMemory.bytes(texture.getWidth(),
					texture.getHeight(), mipmaps ? Integer.SIZE : 1,
					key.cubemap() ? 4 * CubemapStrip.FACES : image.texel()));
		}
	}

	// GL thread, out of sight: frees the images, and the targets of passes
	// without a past, until getBack(). The picture of the running pass and
	// of the one shown stay, for present() until then. Not where the frame
	// drawn last could not be drawn again: before the first, or of a camera.
	void letGo(int shown) {
		if (gone) {
			// Left again before it was back.
			decoded.cancel();
			decoding = false;
			return;
		}
		if (lastFrame == null || needsFrame() || camera != null ||
				!hasTargets()) {
			return;
		}
		if (until[shown] != null) {
			keepPictures();
		} else {
			keepPicture();
		}
		if (lost != null) {
			return;
		}
		exact = isExact();
		gone = true;
		for (var texture : textures.values()) {
			device.deleteTexture(texture);
		}
		for (int pass : schedule.frame) {
			if (pass != shown && isMadeAgain(pass)) {
				targets[pass].release();
				targets[pass] = null;
			}
		}
	}

	// Whether redraw() gives pass, which is not the running one, the picture
	// it has.
	private boolean isMadeAgain(int pass) {
		return pass != plan.output() && schedule.until(pass) != null &&
				(rest == null || !rest.keeps(pass));
	}

	// GL thread, before a frame or, where it has to wait for that, before its
	// targets change: all is as it was before letGo(). False while the images
	// are decoded off this thread, after which onDecoded runs. Where there is
	// no room for it, it is lost().
	boolean getBack(boolean wait, @Nullable Runnable onDecoded) {
		if (!gone) {
			return true;
		}
		if (wait) {
			decoded.cancel();
		} else if (!decoding) {
			decoding = true;
			decode(null, onDecoded);
			if (!textures.isEmpty()) {
				return false;
			}
		}
		var images = wait ? decodeImages(imageFiles(), () -> true)
				: decoded.take();
		if (images == null) {
			return false;
		}
		gone = false;
		decoding = false;
		var errors = new ArrayList<ProjectDiagnostic>();
		for (var problem : images.problems.entrySet()) {
			errors.add(locate(problem.getKey(), problem.getValue()));
		}
		upload(images, textures.keySet(), errors);
		images.recycle();
		var turns = new TurnTextures();
		var again = new boolean[targets.length];
		for (int pass : schedule.frame) {
			if (errors.isEmpty() && targets[pass] == null) {
				targets[pass] = target(pass, turns, errors);
				again[pass] = true;
				if (rest != null) {
					rest.lost(pass);
				}
			}
		}
		if (errors.isEmpty()) {
			redraw(again);
		} else {
			releaseTargets();
			lost = errors;
		}
		return true;
	}

	// What the tiles of pass that rest are copied with depends on this alone.
	@NonNull
	private List<Object> kind(int pass) {
		return List.of(masks[pass].texture(), schedule.locations(pass),
				List.of(plan.formats(pass, schedule.locations(pass))));
	}

	// It can never complete, so it must not replace the current build.
	boolean hasFailed() {
		return failed;
	}

	@Nullable
	CameraSource.Binding getCameraBinding() {
		return camera;
	}

	// GL thread, before it replaces the current build and whenever the
	// render size changed. Targets that keep their sizes keep what they
	// hold. Adds why when it cannot; it has nothing to draw into then.
	@NonNull
	ShaderSwap.Allocation createTargets(
			int width,
			int height,
			@NonNull List<ProjectDiagnostic> errors) {
		return createTargets(width, height, null, this, null, errors);
	}

	// Whether no picture that is read later changes its size there, so what
	// it draws goes on.
	boolean goesOnAt(int width, int height) {
		var sizes = targetSizes(plan, schedule, width, height,
				device.getMaxTextureSize(), new ArrayList<>());
		if (sizes == null || madeSizes == null) {
			return false;
		}
		for (int pass : schedule.frame) {
			if ((schedule.carries(pass) || keeps(pass) != 0) &&
					!Objects.equals(sizes[pass], madeSizes[pass])) {
				return false;
			}
		}
		return true;
	}

	// As above, but what the targets hold goes on: one of another size
	// starts with it stretched, by pipeline. With no frame drawn since a
	// reset there is nothing to go on from.
	@NonNull
	ShaderSwap.Allocation resizeTargets(
			int width,
			int height,
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull List<ProjectDiagnostic> errors) {
		return createTargets(width, height, null, this,
				needsFrame() ? null : pipeline, errors);
	}

	// For a build that goes on from from, which draws: when every target
	// of from is the one this build would make, it draws into those and
	// its passes' previous frames go on; else its own start again.
	@NonNull
	ShaderSwap.Allocation createTargets(
			int width,
			int height,
			@Nullable PlanRuntime from,
			@NonNull List<ProjectDiagnostic> errors) {
		return createTargets(width, height, from, null, errors);
	}

	// As above, but what this build keeps and kept has goes on in any case.
	@NonNull
	ShaderSwap.Allocation createTargets(
			int width,
			int height,
			@Nullable PlanRuntime from,
			@Nullable PlanRuntime kept,
			@NonNull List<ProjectDiagnostic> errors) {
		return createTargets(width, height, from, kept, null, errors);
	}

	// With stretcher, the targets go on as resizeTargets() says.
	@NonNull
	private ShaderSwap.Allocation createTargets(
			int width,
			int height,
			@Nullable PlanRuntime from,
			@Nullable PlanRuntime kept,
			@Nullable ShaderRenderPipeline stretcher,
			@NonNull List<ProjectDiagnostic> errors) {
		var invalid = new ArrayList<ProjectDiagnostic>();
		var sizes = targetSizes(plan, schedule, width, height,
				device.getMaxTextureSize(), invalid);
		for (int i = 0; sizes != null && i < sizes.length &&
				invalid.isEmpty(); ++i) {
			if (sizes[i] != null) {
				invalid.addAll(passes.get(i).bindings.checkPasses(sizes,
						glesVersion));
			}
		}
		if (sizes == null || !invalid.isEmpty()) {
			releaseTargets();
			errors.addAll(invalid);
			return ShaderSwap.Allocation.INVALID;
		}
		// The targets read with mipmaps that can have them; the inputs
		// of the others read them with their base filter, and say why.
		var why = new Said[sizes.length][];
		var mipmaps = new int[sizes.length];
		for (int i = 0; i < sizes.length; ++i) {
			// One that draws its levels itself has them.
			if (mipmapped[i] != 0 && sizes[i] != null &&
					plan.passes().get(i).target().levels() == 1) {
				why[i] = new Said[Integer.SIZE];
				for (int at = 0; at < Integer.SIZE; ++at) {
					if ((mipmapped[i] & 1 << at) != 0) {
						why[i][at] = formats.noMipmaps(plan.format(i, at),
								sizes[i].width(), sizes[i].height());
						mipmaps[i] |= why[i][at] == null ? 1 << at : 0;
					}
				}
			}
		}
		for (var linked : passes) {
			errors.addAll(linked.bindings.checkMipmaps(why));
		}
		// What stands may read the size of the whole picture, also where no
		// target goes by it.
		stillDrawn &= width == madeWidth && height == madeHeight;
		madeWidth = width;
		madeHeight = height;
		if (Arrays.equals(sizes, madeSizes)) {
			return ShaderSwap.Allocation.KEPT;
		}
		if (stretcher == null) {
			var shared = kept != null ? shareKept(kept, sizes, mipmaps)
					: new PassTarget[targets.length];
			releaseTargets();
			for (int i = 0; i < shared.length; ++i) {
				targets[i] = shared[i];
				goesOn[i] = shared[i] != null;
			}
		}
		if (handedOn != null) {
			var problems = handedOn.problems();
			handedOn.setSizes(sizes);
			if (!handedOn.problems().equals(problems)) {
				for (int i = readers.size() - 1; i >= 0; --i) {
					if (readers.get(i).isLeft()) {
						readers.remove(i).release();
					}
				}
				handedOn = new PassCopies(device, plan, formats);
				readers.add(handedOn);
			}
		}
		for (var each : readers) {
			each.setSizes(sizes);
		}
		madeSizes = sizes;
		madeMipmaps = mipmaps;
		crowded = false;
		onScreen = false;
		if (!apart) {
			// Drawn anew before it is read.
			releaseTurns();
		}
		apart = from != null ? from.apart : apart;
		boolean adopted = from != null && adopt(from, sizes, mipmaps);
		if (!adopted && kept != null && kept != this && hasWorldOf(kept)) {
			arrange(kept.worldName());
			window.follow(kept.window);
		}
		var turns = new TurnTextures();
		for (int i = 0; i < targets.length; ++i) {
			// Only what goes on is still there. Whether a pass has a target
			// is its plan's (schedule.hasTarget), so one without a size
			// never had one to release.
			var before = targets[i];
			if (sizes[i] == null ||
					(before != null && before.size().equals(sizes[i]))) {
				continue;
			}
			targets[i] = target(i, turns, errors);
			if (targets[i] != null && before != null) {
				targets[i].goOnFrom(before, stretcher, sampling(
						plan.passes().get(i).target().present()), formats);
			}
			if (before != null) {
				before.release();
			}
			if (targets[i] == null) {
				releaseTargets();
				return ShaderSwap.Allocation.FAILED;
			}
		}
		// What is read may have another size, and the shaders may be others.
		drawAll();
		if (adopted) {
			reset = from.reset;
			return ShaderSwap.Allocation.MADE;
		}
		reset = stretcher == null;
		// What stands is drawn again, at its new size. Without stretcher
		// the reset does that too: the new targets are empty.
		stillDrawn = false;
		return ShaderSwap.Allocation.MADE;
	}

	private boolean takesTurns(int pass) {
		return !apart && until[pass] != null;
	}

	@Nullable
	private PassTarget target(int pass, @NonNull TurnTextures turns,
			@NonNull List<ProjectDiagnostic> errors) {
		turns.next(pass, until[pass]);
		var target = PassTarget.create(device, plan.passes().get(pass).target(),
				madeSizes[pass], schedule.textures(pass),
				schedule.keepsHistory(pass), schedule.locations(pass),
				madeMipmaps[pass],
				plan.formats(pass, schedule.locations(pass)), formats,
				takesTurns(pass) ? turns : null, errors);
		if (target != null && masks[pass] != null) {
			target.setTiled();
		}
		return target;
	}

	// The targets of the passes that can take turns; false when none can.
	private boolean releaseTurns() {
		boolean any = false;
		for (int i = 0; i < targets.length; ++i) {
			if (targets[i] != null && until[i] != null) {
				targets[i].release();
				targets[i] = null;
				any = true;
			}
		}
		return any;
	}

	// Gives the passes that take turns textures of their own, or takes
	// them back; true when what they drew has to be drawn again. Without
	// room for that they go on as they were: in turns they show no
	// picture. Without room for either, it is lost().
	boolean arrange(boolean apart) {
		if (this.apart == apart || crowded || madeSizes == null ||
				!releaseTurns()) {
			return false;
		}
		var errors = new ArrayList<ProjectDiagnostic>();
		if (makeTurns(apart, errors)) {
			return true;
		}
		crowded = true;
		errors.clear();
		if (!makeTurns(!apart, errors)) {
			releaseTargets();
			lost = errors;
		}
		return false;
	}

	private boolean makeTurns(boolean apart,
			@NonNull List<ProjectDiagnostic> errors) {
		this.apart = apart;
		var turns = new TurnTextures();
		for (int pass : schedule.frame) {
			if (until[pass] != null &&
					(targets[pass] = target(pass, turns, errors)) == null) {
				releaseTurns();
				return false;
			}
			if (until[pass] != null && rest != null) {
				rest.lost(pass);
			}
		}
		return true;
	}

	// GL thread. Why no texture is left to draw into, else null.
	@Nullable
	List<ProjectDiagnostic> lost() {
		return lost;
	}

	// GL thread, before the picture of a pass that takes turns is read. What
	// took turns in the frame drawn last is drawn again, as keepPicture()
	// does.
	private void keepPictures() {
		getBack(true, null);
		keepPicture();
		if (lastFrame != null && !needsFrame() && arrange(true)) {
			var turns = new boolean[targets.length];
			for (int pass : schedule.frame) {
				turns[pass] = until[pass] != null;
			}
			redraw(turns);
		}
	}

	// Draws these passes as in the frame drawn last, between the same swaps:
	// one that was held changed only when it was its turn (drawTurns), so
	// who came before it read its newest picture.
	private void redraw(@NonNull boolean[] passes) {
		// A list has the rows it had then, as what is new was told.
		drawnAgain = true;
		for (int pass : schedule.frame) {
			if (!held[pass] && targets[pass] != null) {
				targets[pass].swap();
			}
		}
		for (int pass : schedule.frame) {
			if (held[pass]) {
				targets[pass].swap();
			}
			if (passes[pass]) {
				drawPass(pass, 0, Objects.requireNonNull(lastBuiltins),
						Objects.requireNonNull(lastFrame));
			}
		}
		swapFrame();
	}

	// Shares all targets of from or none, but for those that take turns
	// otherwise than there.
	private boolean adopt(@NonNull PlanRuntime from,
			@NonNull RenderPlan.Size[] sizes, @NonNull int[] mipmaps) {
		if (!Arrays.equals(from.madeSizes, sizes) ||
				!Objects.equals(from.plan.world(), plan.world())) {
			return false;
		}
		var world = worldName();
		if (world != null && from.window != null &&
				!window.isLike(from.window) && keep.has(world)) {
			// The text keeps again what it did before: all of that.
			return false;
		}
		for (int i = 0; i < targets.length; ++i) {
			var target = from.targets[i];
			var pass = plan.passes().get(i).target();
			if ((target == null) != (sizes[i] == null) ||
					(target != null && (!target.fits(pass, sizes[i],
							schedule.textures(i), schedule.keepsHistory(i),
							schedule.locations(i), mipmaps[i],
							plan.formats(i, schedule.locations(i))) ||
							!pass.file().equals(from.plan.passes().get(i)
									.target().file())))) {
				return false;
			}
		}
		boolean alike = Arrays.deepEquals(until, from.until);
		// What was shared of from as kept is among them.
		releaseTargets();
		madeSizes = sizes;
		for (int i = 0; i < targets.length; ++i) {
			var target = from.targets[i];
			targets[i] = target != null && (alike || !takesTurns(i) &&
					!from.takesTurns(i)) ? target.share() : null;
			if (targets[i] != null && masks[i] != null &&
					targets[i].tiles() == null) {
				targets[i].setTiled();
			}
			// With its picture goes when that was drawn.
			var clock = from.clocks[i];
			if (clock != null && clocks[i] != null &&
					clock.fps == clocks[i].fps &&
					clock.runs == clocks[i].runs) {
				clocks[i] = clock;
			}
		}
		if (window != null && from.window != null) {
			// One that keeps other outputs goes on at the same place.
			if (window.isLike(from.window)) {
				window.release();
				window = from.window.share();
			} else {
				window.goOn(from.window.keep());
			}
		}
		System.arraycopy(from.goesOn, 0, goesOn, 0, goesOn.length);
		drewKept = from.drewKept;
		// They hold the frame from drew last, if it drew one.
		drawn = from.drawn && !from.reset;
		return true;
	}

	// width and height are already scaled by the quality. By pass, null
	// for a pass without a target; null and adds why when one cannot be
	// made with textures of at most maxSize.
	@Nullable
	static RenderPlan.Size[] targetSizes(
			@NonNull RenderPlan plan,
			@NonNull PassSchedule schedule,
			int width,
			int height,
			int maxSize,
			@NonNull List<ProjectDiagnostic> errors) {
		// Only targets are allocated: a render size larger than a texture
		// is fine while every target fits.
		var project = RenderPlan.Size.project(width, height, 1,
				Integer.MAX_VALUE);
		if (!project.isSuccess()) {
			errors.add(project.diagnostic());
			return null;
		}
		var sizes = new RenderPlan.Size[plan.passes().size()];
		for (int i = 0; i < sizes.length; ++i) {
			if (!schedule.hasTarget(i)) {
				continue;
			}
			var size = plan.passes().get(i).target().size(project.value(),
					maxSize);
			if (!size.isSuccess()) {
				errors.add(size.diagnostic());
				return null;
			}
			sizes[i] = size.value();
		}
		for (int i = 0; i < sizes.length; ++i) {
			var mask = Tiles.of(plan.passes().get(i));
			var tiles = mask != null ? sizes[mask.source().pass()] : null;
			if (tiles != null && (long) tiles.width() * tiles.height() >
					Tiles.MAX) {
				errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						Said.of(Said.Kind.TILES_TOO_MANY, plan.programs()
								.get(mask.source().pass()).file().toString(),
								tiles.width() + "x" + tiles.height(),
								Tiles.MAX),
						mask.file(), mask.line()));
				return null;
			}
		}
		return sizes;
	}

	boolean hasTargets() {
		return targets[plan.output()] != null;
	}

	// GL thread. Each pass draws into its target cleared to opaque black.
	void draw(
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame) {
		draw(pipeline, builtins, frame, plan.output());
	}

	// Presents pass shown, as shown() finds it; the running one stays what
	// a thumbnail is of.
	void draw(
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			int shown) {
		draw(pipeline, builtins, frame, shown, Playback.Draw.STEP, false);
	}

	// With AGAIN, the frame drawn last is drawn again in its place: the
	// passes read the histories that frame read, and what they draw
	// replaces it, so the next frame goes on from what is shown. A pass held
	// in that frame is drawn again too, at the time it was drawn.
	// With FRAME, the next frame follows by itself: unless the passes are
	// watched, and where the screen can take the running pass as it is, it
	// draws there and not into its texture. keepPicture() fills that for
	// whoever reads it after all.
	void draw(
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			int shown,
			@NonNull Playback.Draw how,
			boolean watched) {
		// A step or the frame drawn again is the one looked at: its value
		// is taken whatever the time of the last.
		probeFresh = how != Playback.Draw.FRAME;
		for (var each : readers) {
			// It may read what this build's own sound does not.
			watched |= each != handedOn && !each.isLeft();
		}
		boolean looked = watched || until[shown] != null;
		if (looked || how == Playback.Draw.FRAME) {
			arrange(looked);
		}
		var output = targets[plan.output()];
		if (output == null) {
			return;
		}
		lastFrame = frame;
		lastBuiltins = builtins;
		onScreen = how == Playback.Draw.FRAME && !watched && direct &&
				look == null &&
				pipeline.showsAsDrawn() && shown == plan.output() &&
				output.size().width() == frame.surfaceWidth &&
				output.size().height() == frame.surfaceHeight;
		drawPasses(pipeline, builtins, frame, how == Playback.Draw.AGAIN);
		// Before the screen is drawn into: a tiler would load it again.
		owes = !handOn(false);
		var picture = output.drawn(0);
		if (onScreen) {
			pipeline.shown(picture);
			drawn = true;
			stillDrawn = true;
			swapFrame();
			return;
		}
		device.applySampling(picture, presentSampling);
		var texture = picture;
		if ((shown != plan.output() || shownLocation != 0) &&
				targets[shown] != null) {
			// With its own pixels, as a pass reads another.
			texture = takesTurns(shown) ? null : targets[shown].drawn(
					targets[shown].orFirst(shownLocation));
			if (texture != null) {
				device.applySampling(texture, Sampling.PASS);
			}
		}
		pipeline.present(texture, picture, frame.surfaceWidth,
				frame.surfaceHeight);
		drawn = true;
		stillDrawn = true;
		swapFrame();
	}

	// GL thread. The next frames are timed by timer, by none with null.
	void timeWith(@Nullable PassTimer timer) {
		this.timer = timer;
	}

	// GL thread. What timer found, of the passes drawn in the frames.
	@NonNull
	PassTimes times(@NonNull PassTimer timer) {
		if (!timer.isAvailable()) {
			return PassTimes.UNAVAILABLE;
		}
		var found = timer.costs();
		if (found == null) {
			return PassTimes.NONE;
		}
		var costs = new HashMap<ProjectPath, Long>();
		long sum = 0;
		for (int pass : schedule.frame) {
			// One that stands or rests is not drawn again.
			long cost = still[pass] || rests(pass) ? 0 : found[pass];
			if (cost == PassTimer.PENDING) {
				return PassTimes.NONE;
			}
			costs.put(fileOf(pass), cost);
			sum += Math.max(0, cost);
		}
		return new PassTimes(true, costs, sum);
	}

	// GL thread. What the textures take. They are apart while somebody looks
	// at the passes, so that the turns are taken here once more.
	@NonNull
	PassMemory memory() {
		var files = new HashMap<ProjectPath, Long>();
		long sum = 0;
		var turns = new TurnTextures();
		for (int pass = 0; pass < targets.length; ++pass) {
			if (targets[pass] != null) {
				files.put(fileOf(pass), targets[pass].bytes(
						new TurnTextures()));
				turns.next(pass, until[pass]);
				sum += targets[pass].bytes(until[pass] != null ? turns
						: new TurnTextures());
			}
		}
		for (var image : imageBytes.entrySet()) {
			// One may be read as a picture and as a cube.
			Long other = files.get(image.getKey().image());
			files.put(image.getKey().image(), image.getValue() +
					(other != null ? other : 0));
			sum += image.getValue();
		}
		return new PassMemory(files, sum);
	}

	// GL thread, before the texture of the running pass is read. A frame
	// that went to the screen is drawn again, into the texture: with the
	// same inputs, between the same swaps, so it is the frame seen.
	void keepPicture() {
		if (!onScreen) {
			return;
		}
		onScreen = false;
		var running = new boolean[targets.length];
		running[plan.output()] = true;
		redraw(running);
		// As present() samples it: a thumbnail shrinks it so.
		device.applySampling(targets[plan.output()].completed(0),
				presentSampling);
	}

	// GL thread, GLES3. The small picture of an earlier state. Only a frame
	// drawn straight to the screen is read there: the screen has also what
	// is not the shader's, the limit behind the code and a fit.
	@Nullable
	GlTexture2D shootSmall(@NonNull ShaderRenderPipeline pipeline,
			int width, int height) {
		return onScreen ? pipeline.shootScreen(width, height)
				: pipeline.shoot(picture());
	}

	// GL thread. What the running pass drew last.
	@Nullable
	GlTexture2D picture() {
		keepPicture();
		return last(plan.output());
	}

	// GL thread of a sound, whose plan is one pass without initial content.
	// Draws a block, with again in place of the one drawn last, and reads
	// its pixels. Returns why it could not, or null.
	@Nullable
	String drawBlock(@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame, boolean again,
			@NonNull Buffer pixels) {
		// Also one that is always the same: its target is bound to be read.
		stillDrawn = false;
		if (rest != null) {
			rest.wake();
		}
		if (copies != null) {
			copies.take(device);
		}
		drawPasses(null, builtins, frame, again);
		drawn = true;
		swapFrame();
		return device.readFloats(RenderPlan.SOUND_BLOCK, 1, pixels);
	}

	private void drawPasses(
			@Nullable ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			boolean again) {
		drawnAgain = again;
		boolean redraws = again && drawn && !reset;
		if (redraws) {
			swapFrame();
		}
		// Once for the frame, whatever passes read them, an initial shader
		// too.
		update(HostDirective.MICROPHONE, builtins.microphone());
		update(HostDirective.PLAYBACK, builtins.playback());
		update(HostDirective.SOUND, own);
		if (reset) {
			reset = false;
			stillDrawn = false;
			for (var clock : clocks) {
				if (clock != null) {
					clock.restart();
				}
			}
			for (var count : turnCounts) {
				count.restart();
			}
			initialize(pipeline, builtins, frame, true);
		} else if (window != null && !again && window.move()) {
			moveWindow(pipeline, builtins, frame);
		}
		holds = passFrame.listed = false;
		Arrays.fill(held, false);
		if (rest != null) {
			if (again) {
				rest.wake();
			}
			rest.begin();
			for (int pass : schedule.frame) {
				if (rest.watches(pass)) {
					scale(frame, pass, targets[pass].width(),
							targets[pass].height());
					passFrame.level = 0;
					passFrame.again = again;
					passFrame.first = true;
					passFrame.begins = false;
					passFrame.fTimeMax = passes.get(pass).fTimeMax;
					passFrame.listed = false;
					builtins.write(pass, passFrame, rest.values(pass));
					if (passFrame.listed) {
						// New ones, also where they say the same as the last.
						rest.changed(pass);
					}
				}
			}
			passFrame.listed = false;
			rest.decide();
		}
		countTurns(redraws);
		var order = schedule.frame;
		for (int from = 0, to; from < order.length; from = to) {
			// The files of a loop are side by side; any other is alone.
			var first = plan.passes().get(order[from]);
			for (to = from + 1; to < order.length && first.takesTurnsWith(
					plan.passes().get(order[to])); ) {
				++to;
			}
			var count = counts[order[from]];
			drawTurns(Arrays.copyOfRange(order, from, to), count != null
							? count.turns() : first.turns(),
					builtins, frame, again, redraws);
		}
		holds |= passFrame.listed;
		for (var count : turnCounts) {
			count.look(targets[count.loop.count()].drawn(
					count.loop.output()));
			holds |= count.isBusy();
		}
		if (window != null) {
			window.look(targets[plan.world().window()].drawn(
					plan.world().output()));
			holds |= window.isBusy();
			int full = window.takeFull();
			if (full > 0) {
				warnWorld(Said.of(Said.Kind.WORLD_FULL, full));
			}
			if (window.takeNoRoom()) {
				warnWorld(Said.of(Said.Kind.WORLD_NO_ROOM));
			}
		}
		if (look != null && !look.isHeld() &&
				!plan.passes().get(lookPass).perFrame()) {
			// Drawn on reset only, before the look: captured as there, and
			// not drawn, so its picture stays.
			initializing = true;
			drawing = lookPass;
			scale(frame, lookPass, targets[lookPass].size().width(),
					targets[lookPass].size().height());
			passFrame.level = 0;
			passFrame.fTimeMax = passes.get(lookPass).fTimeMax;
			passFrame.time = 0;
			passFrame.frame = 0;
			device.bindFramebuffer(null);
			look.capture(builtins, passFrame, textures, camera, sounds,
					outputs);
			drawing = -1;
			initializing = false;
		}
		if (value != null && !value.isHeld() &&
				!plan.passes().get(value.pass).perFrame()) {
			// As the look above.
			initializing = true;
			drawing = value.pass;
			var size = targets[value.pass].size();
			scale(frame, value.pass, size.width(), size.height());
			passFrame.level = 0;
			passFrame.fTimeMax = passes.get(value.pass).fTimeMax;
			passFrame.time = 0;
			passFrame.frame = 0;
			device.bindFramebuffer(null);
			value.capture(builtins, passFrame, textures, camera, sounds,
					outputs, quad, size.width(), size.height(), false);
			drawing = -1;
			initializing = false;
		}
	}

	private void warnWorld(@NonNull Said why) {
		var said = passes.get(plan.world().pass()).pass.target();
		late.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.WARNING,
				why, said.file(), said.line()));
	}

	// How many turns the loops make in this frame, before any is drawn.
	private void countTurns(boolean redraws) {
		for (var count : turnCounts) {
			// A value is told by a draw alone.
			boolean asked = value != null && counts[value.pass] == count &&
					lacksValue(value.pass) && (redraws || value.isDue());
			boolean changed = !redraws && count.take(asked);
			for (int pass = 0; pass < counts.length; ++pass) {
				if (counts[pass] != count) {
					continue;
				} else if (redraws && !still[pass]) {
					// The clock of one that stands stopped at its only draw.
					int steps = plan.passes().get(pass).target().steps();
					count.again(Math.min(count.loop.turns(),
							(clocks[pass].drew() + steps - 1) / steps), asked);
				} else if (changed && rest != null) {
					rest.changed(pass);
				}
			}
		}
	}

	private void scale(@NonNull FrameInputs frame, int pass, int width,
			int height) {
		passFrame.scale(frame, width, height);
		if (window != null) {
			window.place(passFrame, pass, initializing);
		}
	}

	// Once the window went on: what each pass of the world goes on from is
	// moved, and what comes into the window is what left it, or it starts
	// there, by its initial shader. The others of the world are drawn all over in this frame.
	private void moveWindow(
			@Nullable ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame) {
		var window = Objects.requireNonNull(this.window);
		window.leave(layer -> targets[layer.pass()].completed(
				layer.location()));
		int outputs = 0;
		for (int pass = 0; pass < targets.length; ++pass) {
			if (moves(pass)) {
				outputs += Integer.bitCount(schedule.locations(pass));
				targets[pass].move(window.pixelsX(pass),
						window.pixelsY(pass), isHeldByFps(pass));
				if (rest != null) {
					// And who reads it.
					rest.changed(pass);
				}
			} else if (targets[pass] != null) {
				targets[pass].drawAll();
				if (window.has(pass) && counts[pass] != null) {
					counts[pass].drawAll();
				}
				if (window.has(pass) && clocks[pass] != null) {
					clocks[pass].dueNow();
				}
			}
		}
		boolean starts = !window.foundAll() ||
				outputs != window.layers().size();
		for (var part : starts ? window.arrived()
				: List.<WorldWindow.Part>of()) {
			for (int pass = 0; pass < targets.length; ++pass) {
				if (moves(pass)) {
					beginPart(part, pass);
					clear(pass, true, false);
				}
			}
			start(pipeline, builtins, frame, part);
			device.endPart();
		}
		putFound(window.takeFound(), -1);
		for (var part : window.arrived()) {
			for (int pass = 0; pass < targets.length; ++pass) {
				if (moves(pass) && isHeldByFps(pass)) {
					var filled = window.inPixels(part, pass);
					targets[pass].fillBoth(filled.x(), filled.y(),
							filled.width(), filled.height());
				}
			}
		}
		for (int pass = 0; pass < targets.length; ++pass) {
			if (moves(pass)) {
				targets[pass].moved();
			}
		}
	}

	// What the window found, for pass, that goes on from it.
	private void putFound(int pass) {
		if (isKeptInWorld(pass) && putFound(window.found(), pass)) {
			targets[pass].goOnFromKept();
		}
	}

	private boolean putFound(@NonNull List<WorldPages.Piece> found, int pass) {
		var window = Objects.requireNonNull(this.window);
		for (var piece : found) {
			for (int i = 0; i < piece.texels().size(); ++i) {
				var layer = window.layers().get(i);
				if (pass >= 0 && layer.pass() != pass) {
					continue;
				}
				var at = window.inPixels(piece.at(), layer.pass());
				device.writeTexels(targets[layer.pass()].completed(
								layer.location()), 0, at.x(), at.y(),
						at.width(), at.height(), formats.layout(layer.format()),
						formats.type(layer.format()), piece.texels().get(i));
			}
		}
		return !found.isEmpty();
	}

	// Whether the picture of pass before goes along with the window.
	private boolean moves(int pass) {
		return window != null && window.has(pass) && targets[pass] != null &&
				schedule.keepsHistory(pass);
	}

	private boolean isHeldByFps(int pass) {
		return clocks[pass] != null && clocks[pass].fps > 0;
	}

	private void beginPart(@NonNull WorldWindow.Part part, int pass) {
		var pixels = Objects.requireNonNull(window).inPixels(part, pass);
		device.beginPart(pixels.x(), pixels.y(), pixels.width(),
				pixels.height());
	}

	// GL thread. Where the pasts are in their world, null without one.
	@Nullable
	WorldWindow.Kept keepWindow() {
		return window != null ? window.keep() : null;
	}

	// The passes of a loop one after the other, turns times, which may be
	// none, or one pass once: all are drawn in this frame or held.
	private void drawTurns(
			@NonNull int[] members,
			int turns,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			boolean again,
			boolean redraws) {
		boolean due = false;
		// A loop rests as a whole.
		boolean rests = !again;
		for (int pass : members) {
			var clock = clocks[pass];
			due |= !stands(pass, again) && (clock == null ||
					redraws && clock.hasDrawn() || clock.isDue(frame));
			rests &= stands(pass, again) || rests(pass);
		}
		if (due && counts[members[0]] != null) {
			counts[members[0]].made();
		}
		due &= !rests && turns > 0;
		for (int pass : members) {
			var clock = clocks[pass];
			int steps = plan.passes().get(pass).target().steps();
			if (stands(pass, again)) {
				if (rest != null) {
					rest.stood(pass);
				}
				continue;
			} else if (clock != null && !(redraws && clock.hasDrawn())) {
				if (window != null) {
					clock.went(window.pixelsX(pass), window.pixelsY(pass));
				}
				clock.advance(frame, turns * steps);
				// Once more without it, also where the picture rests.
				boolean late = turns > 0 && clock.isLate();
				holds |= !rests && late;
				if (rest != null && late) {
					rest.changed(pass);
				}
			} else if (clock != null && turns > 0 && clock.drew() == 0) {
				// It made no turn when the frame was drawn first.
				clock.draw(frame, turns * steps);
			}
			if (turns == 0) {
				targets[pass].stay();
				held[pass] = true;
				if (rest != null) {
					rest.stayed(pass);
				}
				continue;
			}
			if (redraws && !targets[pass].hasStayed()) {
				targets[pass].again();
			}
			targets[pass].begin(due);
			if (rests) {
				// The picture it would draw is there; its clock went on.
				targets[pass].swap();
				held[pass] = true;
			} else if (!due) {
				// Held: who reads it gets the picture it drew last, and as
				// its previous one the picture before that.
				targets[pass].swap();
				holds = held[pass] = true;
			}
		}
		for (int turn = 0; due && turn < turns; ++turn) {
			for (int pass : members) {
				if (stands(pass, again)) {
					continue;
				}
				// One that stands is drawn this once: no frame pays for it.
				var timer = still[pass] ? null : this.timer;
				if (timer != null) {
					timer.begin(pass);
				}
				drawPass(pass, turn, builtins, frame);
				if (timer != null) {
					timer.end();
				}
			}
		}
		for (int i = 0; due && rest != null && i < members.length; ++i) {
			if (!stands(members[i], again)) {
				rest.drawn(members[i], targets[members[i]]);
			}
		}
	}

	// Whether pass is not drawn, as it would draw what is there. One that
	// shares its textures, or draws into the screen, is drawn all the same.
	private boolean rests(int pass) {
		return rest != null && rest.isStill(pass) && !takesTurns(pass) &&
				!(direct && pass == plan.output()) && !lacksValue(pass);
	}

	// Whether the value asked of pass is not yet of its newest picture, so
	// that it is drawn until it is.
	private boolean lacksValue(int pass) {
		return value != null && value.pass == pass && value.isBehind() &&
				!still[pass] && plan.passes().get(pass).perFrame();
	}

	// GL thread, after a frame. Whether every picture that goes on from the
	// one before stands, so that the next frame draws what is there, but
	// for what the frame's inputs change.
	boolean isStill() {
		if (value != null && lacksValue(value.pass)) {
			return false;
		} else if (glesVersion < 3) {
			// Its past counts as what changes in every frame (PlanPass).
			return true;
		} else if (rest != null) {
			return rest.isStill();
		}
		for (int pass : schedule.frame) {
			if (schedule.keepsHistory(pass) && schedule.carries(pass)) {
				return false;
			}
		}
		return true;
	}

	// Whether its picture is there and stays the same.
	private boolean stands(int pass, boolean again) {
		return still[pass] && stillDrawn && !again;
	}

	private void update(@NonNull String word,
			@Nullable SoundTexture.Samples samples) {
		for (int i = 0; i < heardSources.size(); ++i) {
			var source = heardSources.get(i);
			var problem = word.equals(source.word())
					? sounds.get(source).update(samples) : null;
			if (problem != null) {
				late.add(soundError(source, problem));
			}
		}
	}

	// What each pass drew becomes its previous frame, or, again, the
	// frame before it. Only what is drawn every frame moves: a first
	// frame keeps the texture it was drawn into, to be shown.
	private void swapFrame() {
		for (int pass : schedule.frame) {
			if (targets[pass] != null) {
				targets[pass].swap();
			}
		}
	}

	// Whether what it draws is made of nothing but the frame's numbers and
	// its past: not of pages from the storage, nor of turns that the GPU
	// tells some frames late, nor of tiles, which a state has all drawn.
	boolean canDrawAgain() {
		return window == null && turnCounts.isEmpty() &&
				Arrays.equals(masks, new Object[masks.length]);
	}

	// GL thread, before the first frame of a play: that draws each pass, but
	// for one with a past that fps= holds, and says what it read.
	void beginPlay() {
		if (rest != null) {
			rest.wake();
		}
		for (int pass : schedule.frame) {
			if (clocks[pass] != null && !schedule.carries(pass)) {
				clocks[pass].dueNow();
			}
		}
	}

	// GL thread, before a frame of a film of what was played. Where stays is
	// false the next one is drawn in its place, from the same past.
	void drawAgain(boolean stays) {
		if (goesBack) {
			for (int pass : schedule.frame) {
				if (!held[pass]) {
					targets[pass].swap();
					targets[pass].again();
				}
			}
		}
		for (int pass : schedule.frame) {
			if (clocks[pass] != null && goesBack) {
				clocks[pass] = clocksBefore[pass];
			}
			clocksBefore[pass] = clocks[pass] != null ? clocks[pass].copy()
					: null;
		}
		goesBack = !stays;
		if (rest != null) {
			// What it knows is of the picture that went.
			rest.wake();
		}
	}

	// GL thread. Draws no pass, as while paused.
	void present(
			@NonNull ShaderRenderPipeline pipeline,
			int surfaceWidth,
			int surfaceHeight,
			int shown) {
		if (gone) {
			shown = targets[shown] != null ? shown : plan.output();
		} else if (until[shown] != null) {
			keepPictures();
		} else {
			keepPicture();
		}
		owes = !gone && drawn && !handOn(true);
		var picture = last(plan.output());
		if (picture == null) {
			return;
		}
		device.applySampling(picture, presentSampling);
		var texture = picture;
		if (shown != plan.output() || shownLocation != 0) {
			texture = last(shown, targets[shown].orFirst(shownLocation));
			if (texture != null) {
				device.applySampling(texture, Sampling.PASS);
			}
		}
		pipeline.present(texture, picture, surfaceWidth, surfaceHeight);
	}

	// GL thread. The target with the picture drawn last, which stays after
	// this build is released, until the caller releases it.
	@NonNull
	PassTarget keepOutput() {
		keepPicture();
		return targets[plan.output()].share();
	}

	// GL thread. Presents what keepOutput() gave.
	void presentKept(
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull PassTarget kept,
			int surfaceWidth,
			int surfaceHeight) {
		var picture = kept.completed(0);
		device.applySampling(picture, presentSampling);
		pipeline.present(picture, picture, surfaceWidth, surfaceHeight);
	}

	// GL thread. In the order of running()'s rows, for pictures of them.
	void lastFrames(@NonNull PassInspector.Sources sources) {
		keepPictures();
		sources.clear();
		if (rowOrder == null) {
			rowOrder = RunningPasses.order(plan, schedule);
		}
		for (int pass : rowOrder) {
			for (int location = 0; location < Integer.SIZE; ++location) {
				var texture = last(pass, location);
				if (texture != null) {
					var size = targets[pass].size();
					sources.add(fileOf(pass), location, texture,
							size.width(), size.height(),
							targets[pass].format(location));
				}
			}
		}
	}

	// Whether a pass holds more than the 8 bits of a picture.
	boolean isExact() {
		if (gone) {
			return exact;
		}
		for (int i = 0; i < targets.length; ++i) {
			for (var format : schedule.draws(i) && targets[i] != null
					? targets[i].formats() : List.<HostDirective.Format>of()) {
				if (format.bits > 8) {
					return true;
				}
			}
		}
		return false;
	}

	// GL thread. The numbers of pass as the frame drawn last left them, or
	// of the only one that is exact; of several, null gives none.
	@NonNull
	PassValues exactValues(@Nullable PassValues.Pass pass) {
		var sources = new PassInspector.Sources();
		lastFrames(sources);
		var exact = new ArrayList<PassValues.Pass>();
		PassInspector.Source found = null;
		PassValues.Pass of = null;
		for (int i = 0; i < sources.size(); ++i) {
			var source = sources.get(i);
			if (source.format.bits > 8) {
				var each = new PassValues.Pass(source.file, source.location,
						running().outputName(source.file, source.location),
						source.width, source.height);
				exact.add(each);
				// By its name: its size may be another than when it was asked.
				if (pass == null || each.file().equals(pass.file()) &&
						each.location() == pass.location()) {
					found = source;
					of = each;
				}
			}
		}
		if (pass == null && exact.size() > 1) {
			return new PassValues(exact, null, null, null, null);
		} else if (found == null) {
			return PassValues.notRead(Said.Kind.FILE_CHANGED);
		}
		try {
			var texels = ShaderState.read(device, found.texture, 0,
					found.format);
			return texels == null
					? PassValues.notRead(Said.Kind.VALUES_NOT_READ)
					: new PassValues(exact, of, found.format, texels, null);
		} catch (ArithmeticException | OutOfMemoryError e) {
			// More bytes than an array has, or than there is room for.
			return PassValues.notRead(Said.Kind.OUT_OF_MEMORY);
		}
	}

	// GL thread. The pasts of the frame drawn last, none for a shader
	// without; null when this device cannot read one back. Paused, the
	// pictures of the passes that cannot be drawn again the same too: what
	// they were drawn from may be gone when they are shown again, as a
	// camera's frame is.
	@Nullable
	List<ShaderState.Past> capturePasts(boolean paused) {
		if (paused) {
			keepPicture();
		}
		var pasts = new ArrayList<ShaderState.Past>();
		for (int pass : schedule.frame) {
			boolean carried = schedule.carries(pass);
			if (!carried && !(paused && !redraws(pass))) {
				continue;
			}
			var target = targets[pass];
			var completed = target.read(true);
			boolean held = carried && (paused ||
					clocks[pass] != null && clocks[pass].fps > 0);
			var older = held && completed != null ? target.read(false) : null;
			if (completed != null && (!held || older != null)) {
				pasts.add(new ShaderState.Past(fileOf(pass), target.size(),
						target.formats(), target.read(), completed, older,
						carried));
			} else if (carried) {
				return null;
			}
		}
		return pasts;
	}

	// Whether the pass, drawn again with the clock put back, is the same
	// picture: it reads nothing else that moves on, and holds no older frame.
	private boolean redraws(int pass) {
		for (var binding : passes.get(pass).bindings.passes) {
			// Also from OpenGL ES 3.0 on, where changes does not say it.
			if (binding.frame() == Frame.PREVIOUS) {
				return false;
			}
		}
		return clocks[pass] == null && EnumSet.of(Change.BUILD, Change.CLOCK,
				Change.PICTURE_SECOND).containsAll(passes.get(pass).changes);
	}

	// The clocks as they are.
	@NonNull
	Map<ProjectPath, PassClock> copyClocks() {
		var copies = new HashMap<ProjectPath, PassClock>();
		for (int pass : schedule.frame) {
			if (clocks[pass] != null) {
				copies.put(fileOf(pass), clocks[pass].copy());
			}
		}
		return copies;
	}

	// Whether every pass with a past is one of pasts, as large and in the
	// same format as it was: all of them, or none goes on. Of a camera's
	// shader under a pause the size may differ: what it was drawn from is
	// gone, so its pictures are stretched into the new ones.
	boolean fits(@NonNull List<ShaderState.Past> pasts, boolean paused) {
		var left = new HashMap<ProjectPath, ShaderState.Past>();
		for (var past : pasts) {
			if (past.carried()) {
				left.put(past.file(), past);
			}
		}
		for (int pass : schedule.frame) {
			if (schedule.carries(pass) && !isOf(left.remove(fileOf(pass)),
					targets[pass], paused && camera != null)) {
				return false;
			}
		}
		return left.isEmpty();
	}

	// Whether past is in the format of target and as large, unless its
	// picture is to be stretched.
	private static boolean isOf(@Nullable ShaderState.Past past,
			@Nullable PassTarget target, boolean anySize) {
		return past != null && target != null &&
				past.formats().equals(target.formats()) &&
				past.locations() == target.read() &&
				(anySize || past.size().equals(target.size()) &&
						past.levels() == target.levels());
	}

	// GL thread, for a build that takes the state and drew no frame since
	// its reset. It starts as after a reset, then takes the pasts and the
	// clocks; the next frame goes on from them. While paused no frame
	// does, so the pictures of the other passes are put back too, and those
	// that were not taken are drawn here, at the time of frame, to be
	// presented. False when one cannot be written: it starts anew then.
	boolean resume(
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			@NonNull ShaderState state,
			boolean paused) {
		var pasts = Objects.requireNonNull(state.pasts());
		update(HostDirective.MICROPHONE, builtins.microphone());
		update(HostDirective.PLAYBACK, builtins.playback());
		update(HostDirective.SOUND, own);
		if (window != null && !window.goOn(state.window)) {
			reset = true;
			return false;
		}
		for (var each : readers) {
			each.restart();
		}
		initialize(pipeline, builtins, frame, false);
		var passes = new HashMap<ProjectPath, Integer>();
		for (int pass : schedule.frame) {
			passes.put(fileOf(pass), pass);
		}
		var written = new boolean[targets.length];
		for (var past : pasts) {
			var pass = passes.get(past.file());
			if (!past.carried() && !(paused && pass != null &&
					isOf(past, targets[pass], camera != null))) {
				continue;
			}
			int at = Objects.requireNonNull(pass);
			written[at] = true;
			var target = targets[at];
			// One of another size is filled at its own, then stretched.
			var into = past.size().equals(target.size()) ? target
					: PassTarget.create(device,
					plan.passes().get(at).target(), past.size(),
					schedule.textures(at), schedule.keepsHistory(at),
					past.locations(), madeMipmaps[at],
					plan.formats(at, past.locations()), formats,
					null, new ArrayList<>());
			// As a frame leaves them before swapFrame().
			boolean put = into != null &&
					into.write(past.completed(), false, formats) &&
					into.write(past.older() != null ? past.older()
							: past.completed(), true, formats);
			if (into != null && into != target) {
				if (put) {
					target.goOnFrom(into, pipeline, sampling(plan.passes()
							.get(at).target().present()), formats);
				}
				into.release();
			}
			if (!put) {
				reset = true;
				return false;
			}
		}
		for (int pass : schedule.frame) {
			if (clocks[pass] != null) {
				clocks[pass] = PassClock.goOn(clocks[pass],
						state.clocks.get(fileOf(pass)),
						state.clock);
				if (!schedule.carries(pass)) {
					clocks[pass].dueNow();
				}
			}
		}
		for (int pass : schedule.frame) {
			// What it marks while the other is held nobody would see. The
			// running pass has no clock: the host paces it.
			var mask = masks[pass] != null
					? clocks[masks[pass].source().pass()] : null;
			if (mask != null && clocks[pass] != null &&
					clocks[pass].fps > 0) {
				mask.keepStepWith(clocks[pass]);
			}
		}
		reset = false;
		drawn = true;
		drewKept = keep != null;
		stillDrawn = false;
		lastFrame = paused ? frame : null;
		Arrays.fill(held, false);
		lastBuiltins = builtins;
		if (paused) {
			for (int pass : schedule.frame) {
				if (!written[pass]) {
					// All of it, and so in the frame after.
					targets[pass].begin(true);
					drawPass(pass, 0, builtins, frame);
					targets[pass].drawAll();
				}
			}
			stillDrawn = true;
		}
		swapFrame();
		return true;
	}

	// Whether a picture goes on from the one before, as a simulation's.
	boolean hasPast() {
		for (int pass : schedule.frame) {
			if (schedule.carries(pass)) {
				return true;
			}
		}
		return false;
	}

	// Whether a picture needs none of those before it, not even to know how
	// much was heard since, or which of its passes are due.
	boolean standsAlone() {
		for (int pass : schedule.frame) {
			if (schedule.keepsHistory(pass) || schedule.carries(pass) ||
					clocks[pass] != null) {
				return false;
			}
		}
		return sounds.isEmpty();
	}

	// Whether present() has nothing to show: no frame was drawn since
	// the targets were made, or a restart asks for its first frame.
	boolean needsFrame() {
		return !drawn || reset;
	}

	// Whether the frame before of the running pass is read.
	boolean readsItself() {
		return schedule.keepsHistory(plan.output());
	}

	// GL thread. Clears the histories and draws the first frames again
	// with the next frame.
	void restart() {
		if (keep != null) {
			stateTurn = keep.turn();
		}
		for (var each : readers) {
			each.restart();
		}
		if (madeSizes != null) {
			reset = true;
			Arrays.fill(goesOn, false);
			drewKept = false;
			if (window != null) {
				window.follow(null);
			}
		}
	}

	// What pass drew in the frame drawn last.
	@Nullable
	private GlTexture2D last(int pass) {
		return last(pass, 0);
	}

	// What the out variable at location drew, null where it has no texture.
	@Nullable
	private GlTexture2D last(int pass, int location) {
		var target = targets[pass];
		if (target == null || !drawn || !target.has(location) ||
				takesTurns(pass)) {
			return null;
		}
		return passes.get(pass).pass.perFrame()
				? target.completed(location)
				: target.drawn(location);
	}

	@NonNull
	ProjectPath fileOf(int pass) {
		return plan.programs().get(plan.passes().get(pass).program()).file();
	}

	// GL thread. What the pass of file drew in the frame drawn last, for a
	// file whose pass is not the running one; else null.
	@Nullable
	GlTexture2D lastOf(@NonNull ProjectPath file) {
		int pass = shown(file);
		if (until[pass] != null) {
			keepPictures();
		}
		var texture = pass != plan.output() ? last(pass) : null;
		if (texture != null) {
			device.applySampling(texture, Sampling.PASS);
		}
		return texture;
	}

	// The pass of file to present: one drawn every frame, or a first
	// frame that was drawn; else, and for null, the running one.
	// GL thread. Which out variable of the pass shown is shown, 0 for the
	// first; where it has no texture, the first.
	void showOutput(int location) {
		shownLocation = location;
	}

	// GL thread, before a frame: looks at the vertex shader of file, if one
	// of the passes has it, and no longer at any other. True when a look
	// began: what a pass drew before it was not captured.
	boolean lookAt(@Nullable ProjectPath file) {
		int pass = VertexLook.passOf(plan, schedule, file);
		if (pass == lookPass) {
			return false;
		}
		releaseLook();
		lookPass = pass;
		if (pass < 0) {
			return false;
		}
		look = new VertexLook(device, plan, pass,
				passes.get(pass).table, glesVersion, tunings);
		// Also one that stands or sleeps.
		stillDrawn = false;
		drawAll();
		return true;
	}

	// GL thread, after the screen was drawn: the net over it.
	void showLook(int surfaceWidth, int surfaceHeight,
			@NonNull float[] view) {
		if (look != null && targets[lookPass] != null) {
			look.show(surfaceWidth, surfaceHeight,
					targets[lookPass].size().width(), view);
		}
	}

	// GL thread. What a watcher is to be told of the vertices, or null.
	@Nullable
	VertexFacts vertexFacts(long now, int chosen, @Nullable float[] pick,
			boolean last, boolean all) {
		return look != null
				? look.facts(now, chosen, pick, last, all)
				: null;
	}

	// GL thread, before a frame: takes the value ask names from the pass
	// that compiles it, with null none. at is the pixel a fragment shader is
	// asked about, 0 to 1 from the bottom left, chosen the vertex of one.
	// now is the frame's. True when a probe began or moved: what a pass drew
	// before was not captured.
	boolean askValue(@Nullable ValueAsk ask, @NonNull float[] at,
			int chosen, long now) {
		if (Objects.equals(ask, valueAsked)) {
			if (value == null) {
				return false;
			}
			value.begin(now);
			value.choose(chosen);
			if (!value.move(at)) {
				return false;
			}
			stillDrawn = false;
			drawAll();
			return true;
		}
		releaseValue();
		valueAsked = ask;
		if (ask == null) {
			return false;
		}
		var spot = glesVersion >= 3 ? ValueLook.find(plan,
				CompiledSource.language(glesVersion, device.minorVersion()),
				tunings, ask, schedule) : null;
		if (spot == null) {
			unasked = ValueFacts.none(ask);
			return false;
		}
		value = new ValueLook(device, plan, spot,
				passes.get(spot.pass()).table, ask, tunings, at, chosen);
		value.begin(now);
		stillDrawn = false;
		drawAll();
		return true;
	}

	// GL thread, after a frame. What there is to tell of the value, or null.
	@Nullable
	ValueFacts valueFacts() {
		if (value != null) {
			return value.facts();
		}
		var none = unasked;
		unasked = null;
		return none;
	}

	private void releaseValue() {
		if (value != null) {
			value.release();
			value = null;
		}
		valueAsked = null;
		unasked = null;
	}

	private void releaseLook() {
		if (look != null) {
			look.release();
			look = null;
		}
		lookPass = -1;
	}

	int shown(@Nullable ProjectPath file) {
		if (file == null) {
			return plan.output();
		}
		if (file.equals(shownFile)) {
			return shownIndex;
		}
		int index = plan.output();
		for (int i = 0; i < passes.size(); ++i) {
			var pass = plan.passes().get(i);
			if (file.equals(plan.programs().get(pass.program()).file()) &&
					(pass.perFrame() || schedule.isDrawnOnReset(i)) &&
					schedule.hasTarget(i)) {
				index = i;
				break;
			}
		}
		shownFile = file;
		shownIndex = index;
		return index;
	}

	@Override
	public boolean isComplete() {
		return complete;
	}

	@Override
	public void release() {
		decoded.cancel();
		releaseLook();
		releaseValue();
		for (var each : readers) {
			// Its sound may be heard until the next is built.
			each.release();
		}
		if (copies != null) {
			copies.leave(device);
		}
		for (var linked : passes) {
			linked.release();
		}
		for (var texture : textures.values()) {
			device.deleteTexture(texture);
		}
		textures.clear();
		for (var copier : copiers.values()) {
			device.deleteProgram(copier);
		}
		copiers.clear();
		if (rest != null) {
			rest.release();
		}
		if (window != null) {
			window.release();
		}
		for (var count : turnCounts) {
			count.release();
		}
		if (camera != null) {
			device.deleteTexture(camera.texture());
		}
		for (var sound : sounds.values()) {
			device.deleteTexture(sound.texture);
		}
		releaseTargets();
	}

	@Override
	public void discard() {
		decoded.cancel();
		for (var each : readers) {
			each.discard();
		}
		if (look != null) {
			look.discard();
			look = null;
			lookPass = -1;
		}
		if (value != null) {
			value.discard();
			value = null;
		}
		valueAsked = null;
		for (var linked : passes) {
			linked.discard();
		}
		for (var texture : textures.values()) {
			texture.invalidate();
		}
		textures.clear();
		copiers.clear();
		if (rest != null) {
			rest.discard();
		}
		if (window != null) {
			window.discard();
		}
		for (var count : turnCounts) {
			count.discard();
		}
		if (camera != null) {
			camera.texture().invalidate();
		}
		for (var sound : sounds.values()) {
			sound.texture.invalidate();
		}
		for (int i = 0; i < targets.length; ++i) {
			if (targets[i] != null) {
				targets[i].discard();
				targets[i] = null;
			}
		}
		madeSizes = null;
	}

	// GL thread. False when it had no targets.
	boolean releaseTargets() {
		madeSizes = null;
		boolean had = false;
		for (int i = 0; i < targets.length; ++i) {
			if (targets[i] != null) {
				targets[i].release();
				targets[i] = null;
				had = true;
			}
		}
		return had;
	}

	// placed: the window of a world goes where its pass says that it starts,
	// unless what it keeps goes on.
	private void initialize(
			@Nullable ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			boolean placed) {
		for (int pass = 0; pass < targets.length; ++pass) {
			if (targets[pass] != null && !goesOn[pass]) {
				clear(pass, true, false);
				targets[pass].updateHistoryMipmaps();
			}
		}
		drawAll();
		boolean stays = false;
		for (int pass = 0; pass < targets.length; ++pass) {
			stays |= goesOn[pass] && window != null && window.has(pass);
		}
		var world = placed && !stays ? worldName() : null;
		boolean opened = world != null &&
				(window.openBefore() || open(world));
		for (int pass : schedule.frame) {
			putKept(pass);
		}
		if (window != null && placed && stays) {
			window.stay();
		} else if (window != null && placed && !opened) {
			int said = plan.world().window();
			start(said, pipeline, builtins, frame,
					new boolean[targets.length]);
			initializing = true;
			drawPass(said, 0, builtins, frame);
			initializing = false;
			window.start(targets[said].drawn(plan.world().output()));
		}
		start(pipeline, builtins, frame, null);
		if (opened) {
			window.takeFound();
		}
		Arrays.fill(goesOn, false);
	}

	// What a pass starts as is an image, or what a pass draws at its own
	// size, stretched. With part only there, of those that move.
	private void start(
			@Nullable ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			@Nullable WorldWindow.Part part) {
		// A shader is drawn once for all that start as it.
		var drawn = new boolean[targets.length];
		for (int pass : schedule.reset) {
			if (part != null && moves(pass)) {
				beginPart(part, pass);
			}
			if (part == null ? !goesOn[pass] : moves(pass)) {
				start(pass, pipeline, builtins, frame, drawn);
				if (part == null) {
					putKept(pass);
				}
			}
		}
	}

	private void start(
			int pass,
			@Nullable ShaderRenderPipeline pipeline,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			@NonNull boolean[] drawn) {
		if (schedule.isInitialized(pass)) {
			for (var start : plan.passes().get(pass).starts()) {
				var source = start.source();
				GlTexture picture;
				if (source.kind() == RenderPlan.Source.Kind.PASS) {
					if (!drawn[source.pass()]) {
						drawn[source.pass()] = true;
						initializing = true;
						drawPass(source.pass(), 0, builtins, frame);
						initializing = false;
					}
					picture = targets[source.pass()].drawn(source.output());
				} else {
					picture = textures.get(new PlanBindings.Texture(
							source.image(), false));
				}
				if (picture instanceof GlTexture2D texture &&
						pipeline != null) {
					// Of a world the same size, pixel on pixel, and exact
					// numbers stay what they are.
					device.applySampling(texture, source.format() != null ||
							window != null && window.has(pass)
							? Sampling.PASS : Sampling.IMAGE);
					targets[pass].seed(pipeline, texture, start.location());
				}
			}
			// Before the next one is drawn, which may read it.
			targets[pass].updateHistoryMipmaps();
		}
	}

	// Every level of its target, each as many times as steps= says. On
	// reset once, and so is a picture that stands, which is the same after
	// any run, unless one goes on from the run before.
	private void drawPass(
			int pass,
			int turn,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame) {
		var target = targets[pass];
		int runs = initializing || still[pass] && schedule.textures(pass) == 1
				? 1 : plan.passes().get(pass).target().steps();
		drewKept |= keep != null && !initializing &&
				(keeps(pass) != 0 || isKeptInWorld(pass));
		if (window != null && !initializing && pass == plan.world().window()) {
			window.ask();
		}
		for (var count : turnCounts) {
			if (!initializing && count.loop.count() == pass) {
				count.ask();
			}
		}
		int last = (counts[pass] != null ? counts[pass].turns()
				: plan.passes().get(pass).turns()) - 1;
		drawing = pass;
		this.turn = turn;
		target.turn(turn, schedule.keepsTurn(pass),
				schedule.alternates(pass) && !initializing);
		for (int at = 0; at < target.levels(); ++at) {
			for (int run = 0; run < runs; ++run) {
				target.start(at, run, runs);
				// The finest level's last run, of a loop's last turn: what
				// the picture was drawn with last.
				capturing = pass == lookPass && target.level() == 0 &&
						run == runs - 1 &&
						turn == last;
				probing = value != null && pass == value.pass &&
						target.level() == 0 && run == runs - 1 &&
						turn == last;
				firstRun = turn == 0 && at == 0 && run == 0;
				drawRun(pass, builtins, frame, turn * runs + run);
			}
		}
		drawing = -1;
		target.finish();
	}

	// With resolution and pixel positions in the size of the level, and on
	// reset with time and frame at zero.
	private void drawRun(
			int pass,
			@NonNull ActiveBuiltins builtins,
			@NonNull FrameInputs frame,
			int run) {
		var target = targets[pass];
		var linked = passes.get(pass);
		boolean screen = onScreen && pass == plan.output() &&
				!initializing;
		if (screen) {
			device.bindFramebuffer(null);
			device.setViewport(0, 0, target.size().width(),
					target.size().height());
		}
		// Null where all is drawn.
		var mask = masks[pass] == null || initializing ||
				targets[pass].tiles().all() ? null : Tiles.Mask.of(mask(pass));
		if (mask == null) {
			clear(pass, false, screen);
		} else {
			target.openTiles(mask, copiers.get(kind(pass)), linked.discards);
		}
		scale(frame, pass, target.width(), target.height());
		passFrame.level = target.level();
		passFrame.again = drawnAgain;
		passFrame.first = firstRun;
		passFrame.begins = initializing;
		passFrame.fTimeMax = linked.fTimeMax;
		if (initializing) {
			passFrame.time = 0;
			passFrame.frame = 0;
		} else if (clocks[pass] != null) {
			clocks[pass].write(passFrame, run);
		}
		builtins.write(pass, passFrame);
		if (capturing) {
			// First, as it binds units the pass binds anew.
			look.capture(builtins, passFrame, textures, camera, sounds,
					outputs);
		}
		if (probing) {
			value.capture(builtins, passFrame, textures, camera, sounds,
					outputs, quad, target.width(), target.height(), probeFresh);
		}
		linked.bind(textures, camera, sounds, outputs);
		var draw = linked.pass.draw();
		if (masks[pass] != null) {
			// All runs of a frame draw the same tiles.
			boolean asks = mask != null && rest != null &&
					rest.askTiles(pass);
			Tiles.draw(device, linked.program, target.width(),
					target.height(), mask != null ? 1 : 0,
					mask != null ? mask.texture() : null);
			if (asks) {
				rest.endTiles();
			}
		} else if (draw != null) {
			device.drawVertices(draw);
		} else {
			device.draw(quad);
		}
		linked.unbind();
		if (!screen) {
			target.drew(mask);
		}
	}

	// The picture that says which tiles of pass are drawn, in this turn.
	@NonNull
	private GlTexture2D mask(int pass) {
		var source = masks[pass].source();
		return targets[source.pass()].drawn(source.output());
	}

	// Its target, its history or the screen, which is bound; to (0,0,0,0)
	// where a vertex shader draws, so its alpha says where it drew.
	private void clear(int pass, boolean history, boolean screen) {
		boolean clear = plan.passes().get(pass).draw() != null;
		if (clear) {
			device.setClearColor(0f, 0f, 0f, 0f);
		}
		if (screen) {
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		} else if (history) {
			targets[pass].clearHistory();
		} else {
			targets[pass].clear();
		}
		if (clear) {
			device.setClearColor(0f, 0f, 0f, 1f);
		}
	}

	private boolean needsMipmaps(@NonNull PlanBindings.Texture texture) {
		for (var linked : passes) {
			if (linked.bindings.needsMipmaps(texture)) {
				return true;
			}
		}
		return false;
	}

	// GL thread. The problems that came up while it drew, each once.
	@NonNull
	List<ProjectDiagnostic> takeLate() {
		if (late.isEmpty()) {
			// Once a frame: nothing is made for nothing.
			return List.of();
		}
		var taken = new ArrayList<>(late);
		late.clear();
		return taken;
	}

	// A problem with the samples of source, at the first input that reads
	// them in a pass that is drawn.
	@NonNull
	private ProjectDiagnostic soundError(@NonNull RenderPlan.Source source,
			@NonNull Said problem) {
		for (int i = 0; i < passes.size(); ++i) {
			if (!schedule.draws(i)) {
				continue;
			}
			for (var binding : passes.get(i).bindings.sounds) {
				var input = binding.input();
				if (!source.equals(input.source())) {
					continue;
				}
				return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						Said.of(Said.Kind.SOUND_OF, input.uniform(), problem),
						input.file(),
						input.line());
			}
		}
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				problem, null, 0);
	}

	// A problem with an image, at the first input that reads it, or else
	// at an output that starts from it.
	@NonNull
	private ProjectDiagnostic locate(
			@NonNull ProjectPath image,
			@NonNull Said message) {
		for (var linked : passes) {
			if (linked.bindings.imagePaths().contains(image)) {
				return linked.bindings.locate(image, message);
			}
		}
		for (var pass : plan.passes()) {
			for (var start : pass.starts()) {
				if (image.equals(start.source().image())) {
					return new ProjectDiagnostic(
							ProjectDiagnostic.Severity.ERROR, message,
							start.file(), start.line());
				}
			}
		}
		return new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
				message, null, 0);
	}

	// One face at a time, so only one face is copied at once.
	@Nullable
	private String uploadCubemap(@NonNull GlCubemap cubemap,
			@NonNull DecodedImages.Image image) {
		int side = image.height();
		var strip = image.data().asIntBuffer();
		var face = ByteBuffer.allocateDirect(side * side * 4)
				.order(ByteOrder.nativeOrder());
		for (int i = 0; i < CubemapStrip.FACES; ++i) {
			CubemapStrip.cut(strip, side, i, face.asIntBuffer());
			var message = device.uploadCubemapFace(cubemap, i, side, face);
			if (message != null) {
				return message;
			}
		}
		return null;
	}
}
