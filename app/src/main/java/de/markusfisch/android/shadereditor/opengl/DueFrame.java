package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Whether the running picture is drawn in a frame, by the number its where=
// names. While every frame is drawn the number is read late, and a few frames
// too many are drawn. Once one was not due, the number of each frame is waited
// for, which takes short as the GPU has little else to do: a picture that
// starts to move is never late. GL thread only.
final class DueFrame {
	final int pass;
	final int output;
	@NonNull
	private final ReadBack looks;
	// By pass: goes on in every frame, also where the picture is not drawn:
	// the number, each past, what has a where= of its own, as its tiles are
	// those of one frame, what a sound reads, and all these read.
	@NonNull
	private final boolean[] first;
	// How many numbers in a row said that it is due. Up to EVERY of them it
	// may be one that is drawn in every second frame or every fourth.
	private int dueInRow = EVERY;
	private static final int EVERY = 8;
	private boolean begun;

	private DueFrame(@NonNull GlDevice device, @NonNull RenderPlan.Input number,
			@NonNull boolean[] first) {
		looks = new ReadBack(device);
		pass = number.source().pass();
		output = number.source().output();
		this.first = first;
	}

	// Null without such a number, and where the running picture goes on from
	// its own, which every frame adds to.
	@Nullable
	static DueFrame of(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull PassSchedule schedule) {
		RenderPlan.Input number = null;
		for (var input : plan.passes().get(plan.output()).inputs()) {
			if (HostDirective.DUE.equals(input.uniform())) {
				number = input;
			}
		}
		if (number == null) {
			return null;
		}
		var first = new boolean[plan.passes().size()];
		gather(plan, number.source().pass(), first);
		for (int pass : schedule.frame) {
			var loop = plan.passes().get(pass).loop();
			if (schedule.keepsHistory(pass) || loop != null ||
					Tiles.of(plan.passes().get(pass)) != null) {
				gather(plan, pass, first);
			}
			if (loop != null && loop.isCounted()) {
				gather(plan, loop.count(), first);
			}
		}
		if (plan.sound() != null) {
			for (var read : plan.sound().reads()) {
				gather(plan, read.pass(), first);
			}
		}
		return first[plan.output()] ? null
				: new DueFrame(device, number, first);
	}

	private static void gather(@NonNull RenderPlan plan, int pass,
			@NonNull boolean[] into) {
		if (into[pass]) {
			return;
		}
		into[pass] = true;
		for (var input : plan.passes().get(pass).inputs()) {
			if (input.source().kind() == RenderPlan.Source.Kind.PASS) {
				gather(plan, input.source().pass(), into);
			}
		}
	}

	boolean isFirst(int pass) {
		return first[pass];
	}

	boolean isQuiet() {
		return dueInRow < EVERY;
	}

	private void said(@Nullable int[] number) {
		dueInRow = number != null && number[0] == 0 ? 0 : dueInRow + 1;
	}

	boolean hasBegun() {
		return begun;
	}

	// Of a frame begun: waits for the number.
	boolean isDue(@NonNull GlTexture2D number) {
		// Older ones say nothing more.
		looks.drop();
		said(looks.readPixel(number));
		begun = dueInRow > 0;
		return begun;
	}

	// The picture was drawn, with the number of that frame, or null where that
	// says nothing of the next.
	void drew(@Nullable GlTexture2D number) {
		if (number == null) {
			begun = false;
			dueInRow = EVERY;
			looks.drop();
			return;
		} else if (begun) {
			begun = false;
			return;
		}
		for (int[] pixel; (pixel = looks.takePixel()) != null; ) {
			said(pixel);
		}
		var now = looks.askPixel(number);
		if (now != null) {
			said(now);
		}
	}

	void release() {
		looks.drop();
	}

	void discard() {
		looks.discard();
	}
}
