package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;

import de.markusfisch.android.shadereditor.project.RenderPlan;

// How many turns a loop with turns= makes (SPEC 5): what the pass of one
// pixel says that it names. That is read behind its frame and never waited
// for, so a number holds two or three frames later, and until the next is
// there. Of several that arrive together the greatest is made once, so that
// what is wished for in one frame alone is not lost, and then the last holds.
// GL thread only.
final class TurnCount {
	@NonNull
	final RenderPlan.Loop loop;
	@NonNull
	private final ReadBack looks;
	// What the loop makes next, and what the pass said last.
	private int said;
	private int last;
	// Whether the loop made them, which one with fps= does only when due.
	private boolean made = true;
	// Whether the loop makes the most once, whatever was said: its picture
	// was drawn by other numbers or is gone.
	private boolean all = true;
	// Whether the pass was drawn since it was looked at.
	private boolean asked;
	// Of the frame being drawn, and of the one before.
	private int turns;

	TurnCount(@NonNull GlDevice device, @NonNull RenderPlan.Loop loop) {
		looks = new ReadBack(device);
		this.loop = loop;
		said = turns = last = loop.turns();
	}

	void drawAll() {
		all = true;
	}

	// A reset: nothing was said yet.
	void restart() {
		drop();
		said = last = loop.turns();
		all = made = true;
	}

	// Before a new frame, which draws at least once where a value is asked of
	// it. Whether it makes another number than the last.
	boolean take(boolean asked) {
		int most = -1;
		for (int[] pixel; (pixel = looks.takePixel()) != null; ) {
			last = read(pixel[0]);
			most = Math.max(most, last);
		}
		if (most >= 0) {
			said = made ? most : Math.max(said, most);
			made = false;
		} else if (made && said != last) {
			said = last;
			made = false;
		}
		int was = turns;
		turns = all || asked && said == 0 ? loop.turns() : said;
		return turns != was;
	}

	// Before the last frame is drawn again, in which the loop made made
	// turns: as many, but where it made none and is to be drawn after all.
	void again(int made, boolean asked) {
		turns = made > 0 || !all && !asked ? made : loop.turns();
	}

	int turns() {
		return turns;
	}

	// The loop makes them in this frame.
	void made() {
		all = false;
		made = true;
	}

	// The pass that says it was drawn.
	void ask() {
		asked = true;
	}

	// After a frame, with the picture of that pass.
	void look(@NonNull GlTexture2D pixel) {
		if (!asked) {
			return;
		}
		asked = false;
		var now = looks.askPixel(pixel);
		if (now != null) {
			last = read(now[0]);
			said = made ? last : Math.max(said, last);
			made = false;
		}
	}

	// What a shader made of a number below 0 is a very large one.
	private int read(int number) {
		return number < 0 ? loop.turns() : Math.min(number, loop.turns());
	}

	// Whether another frame is to come to make what was said.
	boolean isBusy() {
		return looks.underWay() > 0 || said != turns || said != last;
	}

	private void drop() {
		looks.drop();
		asked = false;
	}

	void release() {
		drop();
	}

	// After the context was lost with what it had.
	void discard() {
		looks.discard();
	}
}
