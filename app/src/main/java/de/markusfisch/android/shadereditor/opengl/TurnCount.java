package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;

import de.markusfisch.android.shadereditor.project.RenderPlan;

// How many turns a loop with turns= makes (SPEC 5): what the pass of one
// pixel says that it names. That is read behind its frame and never waited
// for, so a number holds two or three frames later, and until the next is
// there. Of several that arrive together the greatest is made once, so that
// what is wished for in one frame alone is not lost, and then the last holds.
// GL thread only.
final class TurnCount {
	private record Look(int buffer, long fence) {
	}

	// Four whole numbers.
	private static final int PIXEL = 16;

	@NonNull
	final RenderPlan.Loop loop;
	@NonNull
	private final GlDevice device;
	private final ArrayDeque<Look> looks = new ArrayDeque<>();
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
		this.device = device;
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
		while (!looks.isEmpty() && device.hasPassed(looks.peek().fence)) {
			var look = looks.remove();
			device.deleteFence(look.fence);
			var pixel = device.mapBuffer(look.buffer, PIXEL);
			if (pixel != null) {
				last = read(pixel.order(ByteOrder.nativeOrder()));
				most = Math.max(most, last);
			}
			// Which unmaps it.
			device.deleteReadBuffer(look.buffer);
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
		if (device.copiesTexels()) {
			int buffer = device.createReadBuffer(PIXEL);
			device.copyTexels(pixel, 0, 0, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
					GLES20.GL_UNSIGNED_INT, buffer, 0);
			looks.add(new Look(buffer, device.createFence()));
			return;
		}
		// Android 6 has to wait for it.
		var texel = ByteBuffer.allocateDirect(PIXEL)
				.order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		if (device.attachColor(framebuffer, pixel) == null &&
				device.readTexels(0, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
						GLES20.GL_UNSIGNED_INT, texel) == null) {
			last = read(texel);
			said = made ? last : Math.max(said, last);
			made = false;
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
	}

	// What a shader made of a number below 0 is a very large one.
	private int read(@NonNull ByteBuffer pixel) {
		int number = pixel.getInt(0);
		return number < 0 ? loop.turns() : Math.min(number, loop.turns());
	}

	// Whether another frame is to come to make what was said.
	boolean isBusy() {
		return !looks.isEmpty() || said != turns || said != last;
	}

	private void drop() {
		for (var look : looks) {
			device.deleteFence(look.fence);
			device.deleteReadBuffer(look.buffer);
		}
		looks.clear();
		asked = false;
	}

	void release() {
		drop();
	}

	// After the context was lost with what it had.
	void discard() {
		looks.clear();
	}
}
