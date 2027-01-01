package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Source;

// What the frames of a plan draw, decided once after linking. A reset,
// on the first frame after the targets were made, clears every history
// to opaque black and draws the initial content of the passes in reset
// over it, in that order: an image, or a pass drawn with time and frame
// at zero that reads the other passes as they start, drawn once for all
// passes that start as it. Every frame then draws the passes in frame,
// presents the running one, and only then makes what each pass drew its
// previous frame, so all reads of a previous frame in one frame see the
// same frame.
final class PassSchedule {
	// Drawn every frame, each after the passes whose current frame it
	// reads.
	@NonNull
	final int[] frame;
	// Whose history a reset initializes, in this order.
	@NonNull
	final int[] reset;
	// By pass.
	@NonNull
	private final boolean[] target;
	@NonNull
	private final boolean[] history;
	// By pass: whether its history is read by a shader, and not only to know
	// which tiles another drew (Tiles).
	@NonNull
	private final boolean[] past;
	@NonNull
	private final boolean[] initialized;
	@NonNull
	private final boolean[] drawnOnReset;
	// Whether it is drawn at all, in every frame or on reset.
	@NonNull
	private final boolean[] drawing;
	// By pass: how many textures each output of its target has.
	@NonNull
	private final int[] textures;
	// By pass: whether its turn before is read in its loop, and so must
	// stay while it draws the next.
	@NonNull
	private final boolean[] turns;
	@NonNull
	private final boolean[] looped;
	// By pass: whether its runs of a turn read one another.
	@NonNull
	private final boolean[] alternates;
	// By pass: the locations of its out variables that are read, as bits.
	@NonNull
	private final int[] locations;
	// By pass and location: the last pass of a frame that reads it, as an
	// index of the plan; null for one that keeps its picture.
	@NonNull
	private final int[][] until;

	private PassSchedule(
			@NonNull int[] frame,
			@NonNull int[] reset,
			@NonNull boolean[] target,
			@NonNull boolean[] history,
			@NonNull boolean[] past,
			@NonNull boolean[] initialized,
			@NonNull boolean[] drawnOnReset,
			@NonNull boolean[] drawing,
			@NonNull int[] textures,
			@NonNull boolean[] turns,
			@NonNull boolean[] looped,
			@NonNull boolean[] alternates,
			@NonNull int[] locations,
			@NonNull int[][] until) {
		this.frame = frame;
		this.reset = reset;
		this.target = target;
		this.history = history;
		this.past = past;
		this.initialized = initialized;
		this.drawnOnReset = drawnOnReset;
		this.drawing = drawing;
		this.textures = textures;
		this.turns = turns;
		this.looped = looped;
		this.alternates = alternates;
		this.locations = locations;
		this.until = until;
	}

	// A plan that lists a pass before one whose current
	// frame it reads, as a cycle would need, is a mistake of its maker.
	@NonNull
	static PassSchedule of(@NonNull RenderPlan plan) {
		var passes = plan.passes();
		int count = passes.size();
		// Whose previous frame a pass drawn every frame reads.
		var read = new boolean[count];
		// Whether a pass reads its own last frame, which a pass of several
		// runs reads as the run before.
		var itself = new boolean[count];
		// Whether it reads what its run just before drew, without frame=.
		var before = new boolean[count];
		// Whether its loop reads its turn before, and one drawn after it.
		var turns = new boolean[count];
		var later = new boolean[count];
		for (int i = 0; i < count; ++i) {
			var pass = passes.get(i);
			if (!pass.perFrame()) {
				continue;
			}
			for (var input : pass.inputs()) {
				int producer = producer(input);
				if (producer > -1 && input.frame() == Frame.PREVIOUS) {
					read[producer] = true;
					itself[i] |= producer == i;
					if (pass.takesTurnsWith(passes.get(producer))) {
						turns[producer] = true;
						later[producer] |= i > producer;
					}
				}
				before[i] |= producer == i && input.frame() == Frame.CURRENT;
			}
		}
		var past = read.clone();
		// A target with two textures lacks in one what was drawn into the
		// other, and the mask before says where that is. From the last, as
		// a mask may have tiles too.
		for (int i = count - 1; i >= 0; --i) {
			var tiles = Tiles.of(passes.get(i));
			if (tiles != null && passes.get(i).perFrame() && (read[i] ||
					(itself[i] || before[i]) &&
							passes.get(i).target().steps() > 1)) {
				int mask = producer(tiles);
				read[mask] = true;
				turns[mask] |= passes.get(i).takesTurnsWith(passes.get(mask));
			}
		}
		// From the last initialized to the first, so a pass is known to
		// be read on reset before its own turn: an initial shader that is
		// drawn reads what other passes start as.
		var initialized = new boolean[count];
		var drawnOnReset = new boolean[count];
		var readOnReset = new boolean[count];
		var resets = plan.reset();
		int initializedCount = 0;
		for (int i = resets.size() - 1; i >= 0; --i) {
			int pass = resets.get(i);
			initialized[pass] = read[pass] || readOnReset[pass];
			if (!initialized[pass]) {
				continue;
			}
			++initializedCount;
			for (var start : passes.get(pass).starts()) {
				if (start.source().kind() != Source.Kind.PASS) {
					continue;
				}
				int shader = start.source().pass();
				drawnOnReset[shader] = true;
				for (var input : passes.get(shader).inputs()) {
					int producer = producer(input);
					if (producer > -1 && (producer != shader ||
							input.frame() == Frame.PREVIOUS)) {
						readOnReset[producer] = true;
					}
				}
			}
		}
		var reset = new int[initializedCount];
		int r = 0;
		for (int pass : resets) {
			if (initialized[pass]) {
				reset[r++] = pass;
			}
		}
		var target = new boolean[count];
		var history = new boolean[count];
		var textures = new int[count];
		var alternates = new boolean[count];
		var looped = new boolean[count];
		var drawing = new boolean[count];
		var locations = new int[count];
		for (int i = 0; i < count; ++i) {
			drawing[i] = passes.get(i).perFrame() || drawnOnReset[i];
			// Only what is read or starts as something gets a texture: the
			// running picture is location 0, and so is what a pass with one
			// out variable, or none, writes.
			locations[i] |= plan.programs().get(passes.get(i).program()).outputs()
							.size() < 2 ? 1 : 0;
			for (var input : passes.get(i).inputs()) {
				if (producer(input) > -1) {
					locations[producer(input)] |= 1 << input.source()
							.output();
				}
			}
			for (var start : passes.get(i).starts()) {
				locations[i] |= 1 << start.location();
				if (start.source().kind() == Source.Kind.PASS) {
					locations[start.source().pass()] |=
							1 << start.source().output();
				}
			}
			// One of points read on reset reads as it starts, (0,0,0,0),
			// and not as no texture.
			target[i] = passes.get(i).perFrame() || drawnOnReset[i] ||
					initialized[i] ||
					(readOnReset[i] && passes.get(i).draw() != null);
			// A pass drawn on reset must not draw over what it starts as
			// while another reads that.
			boolean startsApart = drawnOnReset[i] && readOnReset[i];
			boolean moves = plan.world() != null &&
					plan.world().has(i);
			history[i] = read[i] || startsApart || moves && initialized[i];
			past[i] |= startsApart;
			// Runs that read one another take turns in two textures, and
			// the frame before is not lost to them. Nor is the turn before,
			// whose texture serves the runs once the first has read it,
			// unless a later pass of the loop still reads it, or that run
			// a level of it beside the level just drawn: which levels are
			// read is the texture's, not the reader's.
			alternates[i] = (itself[i] || before[i]) &&
					passes.get(i).target().steps() > 1;
			looped[i] = passes.get(i).loop() != null &&
					passes.get(i).perFrame();
			textures[i] = (history[i] ? 2 : 1) +
					(alternates[i] || turns[i] ? 1 : 0) +
					(alternates[i] && (later[i] || turns[i] && itself[i] &&
							before[i] && passes.get(i).target()
							.levels() > 1) ? 1 : 0);
			// One that fps= holds shows two pictures meanwhile, and both
			// move into another texture (PassTarget.move).
			if (moves && history[i] && textures[i] == 2 && i != plan.output() &&
					passes.get(i).target().fps() > 0) {
				textures[i] = 3;
			}
		}
		locations[plan.output()] |= 1;
		if (plan.world() != null) {
			locations[plan.world().window()] |= 1 << plan.world().output();
		}
		for (var pass : passes) {
			if (pass.isCounted()) {
				locations[pass.loop().count()] |= 1 << pass.loop().output();
			}
		}
		for (var heard : ofSound(plan)) {
			locations[heard.pass()] |= 1 << heard.output();
		}
		// The running file with several out variables keeps each of them:
		// the sheet shows what it writes, also what nothing reads.
		var written = plan.programs().get(passes.get(plan.output())
				.program()).outputs();
		for (var output : written) {
			if (written.size() > 1 && output.location() >= 0) {
				locations[plan.output()] |= 1 << output.location();
			}
		}
		return new PassSchedule(order(passes), reset, target, history,
				past, initialized, drawnOnReset, drawing, textures, turns,
				looped, alternates, locations,
				until(plan, history, drawnOnReset, readOnReset, locations));
	}

	// What is drawn in tiles, a past, what a reset draws or reads, what is
	// held by fps=, and a loop, whose picture goes along with the state, are
	// kept, and so are the running picture, those that say where a window
	// is and how many turns a loop makes, and what a sound reads. What the
	// running reads
	// stays to the end of the frame: it may be drawn once more
	// (PlanRuntime.keepPicture).
	@NonNull
	private static int[][] until(@NonNull RenderPlan plan,
			@NonNull boolean[] history, @NonNull boolean[] drawnOnReset,
			@NonNull boolean[] readOnReset, @NonNull int[] locations) {
		var passes = plan.passes();
		var until = new int[passes.size()][];
		for (int i = 0; i < until.length; ++i) {
			var pass = passes.get(i);
			if (pass.perFrame() && !history[i] && !drawnOnReset[i] &&
					!readOnReset[i] && Tiles.of(pass) == null &&
					pass.loop() == null &&
					pass.target().fps() == 0 && i != plan.output() &&
					(plan.world() == null || i != plan.world().window())) {
				until[i] = new int[Integer.SIZE -
						Integer.numberOfLeadingZeros(locations[i])];
				Arrays.fill(until[i], i);
			}
		}
		for (var pass : passes) {
			if (pass.isCounted()) {
				// Read after the frame.
				until[pass.loop().count()] = null;
			}
			for (var input : pass.inputs()) {
				if (HostDirective.DUE.equals(input.uniform())) {
					until[input.source().pass()] = null;
				}
			}
		}
		for (var read : ofSound(plan)) {
			until[read.pass()] = null;
		}
		for (int i = 0; i < until.length; ++i) {
			// A loop reads it in every turn.
			int last = i == plan.output() ? until.length : i;
			while (last + 1 < until.length && passes.get(i).takesTurnsWith(
					passes.get(last + 1))) {
				++last;
			}
			for (var input : passes.get(i).inputs()) {
				int producer = producer(input);
				if (producer > -1 && until[producer] != null) {
					int location = input.source().output();
					until[producer][location] = Math.max(
							until[producer][location], last);
				}
			}
		}
		return until;
	}

	// By location, the last pass of a frame that reads the one at pass, or
	// null where its picture is kept.
	@Nullable
	int[] until(int pass) {
		return until[pass];
	}

	// Drawn as an initial shader, which reads every pass as it starts: its
	// current and its previous frame are then the same texture.
	boolean isDrawnOnReset(int pass) {
		return drawnOnReset[pass];
	}

	// Whether its shader is drawn at all: an initial shader that nothing
	// reads never is.
	boolean draws(int pass) {
		return drawing[pass];
	}

	// Whether the pass draws, or holds what it starts as.
	boolean hasTarget(int pass) {
		return target[pass];
	}

	boolean keepsHistory(int pass) {
		return history[pass];
	}

	// How many textures the target of the pass has.
	int textures(int pass) {
		return textures[pass];
	}

	// Whether its picture goes along with the state: a past, or one that a
	// loop drew, whose turns before the last are gone. Not that of a mask as
	// such: what goes on from a state draws all its tiles first.
	boolean carries(int pass) {
		return past[pass] || looped[pass];
	}

	boolean keepsTurn(int pass) {
		return turns[pass];
	}

	boolean alternates(int pass) {
		return alternates[pass];
	}

	// The locations of the out variables of the pass that are read, as bits.
	int locations(int pass) {
		return locations[pass];
	}

	// Whether its initial content is drawn on reset; initial content
	// that nothing reads has no effect.
	boolean isInitialized(int pass) {
		return initialized[pass];
	}

	// The plan lists every pass after the passes whose current frame it
	// reads, ties in the order of their paths.
	@NonNull
	private static int[] order(@NonNull List<RenderPlan.Pass> passes) {
		var order = new int[passes.size()];
		var placed = new boolean[passes.size()];
		int count = 0;
		for (int i = 0; i < passes.size(); ++i) {
			var pass = passes.get(i);
			if (!pass.perFrame()) {
				continue;
			}
			for (var input : pass.inputs()) {
				int producer = producer(input);
				if (producer > -1 && producer != i &&
						input.frame() == Frame.CURRENT && !placed[producer]) {
					throw new IllegalArgumentException("Pass " + i +
							" reads the current frame of pass " + producer +
							" before it is drawn");
				}
			}
			placed[i] = true;
			order[count++] = i;
		}
		return Arrays.copyOf(order, count);
	}

	@NonNull
	private static List<RenderPlan.Drawn> ofSound(@NonNull RenderPlan plan) {
		return plan.sound() != null ? plan.sound().reads() : List.of();
	}

	private static int producer(@NonNull RenderPlan.Input input) {
		var source = input.source();
		return source.kind() == Source.Kind.PASS ? source.pass() : -1;
	}
}
