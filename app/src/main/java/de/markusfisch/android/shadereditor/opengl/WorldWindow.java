package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.project.RenderPlan;

// Where the window of a world is (world=, SPEC 5). The pass that says it is
// read behind its frame and never waited for, so the window follows two or
// three frames later; it moves between two frames, by whole steps, in which
// all is counted here. PlanRuntime moves the pictures. GL thread only.
final class WorldWindow {
	// A part of the window, from its lower left corner.
	record Part(int x, int y, int width, int height) {
	}

	// What a state holds of it.
	record Kept(@NonNull RenderPlan.World world, int x, int y, int movedX,
			int movedY) {
	}

	private record Look(int buffer, long fence) {
	}

	// Four whole numbers.
	private static final int PIXEL = 16;
	// Looks at most on their way.
	private static final int LOOKS = 3;

	@NonNull
	final RenderPlan.World world;
	@NonNull
	private final GlDevice device;
	private final int width;
	private final int height;
	private final ArrayDeque<Look> looks = new ArrayDeque<>();
	private int x;
	private int y;
	private int movedX;
	private int movedY;
	private int wishX;
	private int wishY;
	// Whether the pass was drawn since it was looked at.
	private boolean asked;
	// The builds that draw through it, as those of a PassTarget.
	private int owners = 1;

	WorldWindow(@NonNull GlDevice device, @NonNull RenderPlan plan) {
		this.device = device;
		world = plan.world();
		var size = plan.passes().get(world.pass()).target()
				.size(new RenderPlan.Size(1, 1));
		width = size.width() / world.step();
		height = size.height() / world.step();
	}

	@NonNull
	WorldWindow share() {
		++owners;
		return this;
	}

	// Whether pass moves with the window.
	boolean has(int pass) {
		return world.units().get(pass) > 0;
	}

	// Pixels a step of pass has; of one outside, those of the pass that
	// says world=.
	private int unit(int pass) {
		return world.units().get(has(pass) ? pass : world.pass());
	}

	// Tells the frame of pass where it is; starts: it draws new land.
	void place(@NonNull FrameInputs frame, int pass, boolean starts) {
		int unit = unit(pass);
		frame.originX = x * unit;
		frame.originY = y * unit;
		frame.movedX = starts ? 0 : movedX * unit;
		frame.movedY = starts ? 0 : movedY * unit;
	}

	@NonNull
	Part inPixels(@NonNull Part part, int pass) {
		int unit = unit(pass);
		return new Part(part.x * unit, part.y * unit, part.width * unit,
				part.height * unit);
	}

	// How far pass went in the last move, in its pixels.
	int pixelsX(int pass) {
		return movedX * unit(pass);
	}

	int pixelsY(int pass) {
		return movedY * unit(pass);
	}

	// A reset: at what the pass that says it starts with, for which this
	// one time is waited, as the first picture is drawn there.
	void start(@NonNull GlTexture2D said) {
		dropLooks();
		asked = false;
		x = y = movedX = movedY = 0;
		wish(said);
		x = wishX;
		y = wishY;
	}

	// The pass that says it was drawn.
	void ask() {
		asked = true;
	}

	// After a frame, with the picture that says it.
	void look(@NonNull GlTexture2D said) {
		if (!asked || looks.size() == LOOKS) {
			return;
		}
		asked = false;
		if (!device.copiesTexels()) {
			wish(said);
			return;
		}
		int buffer = device.createReadBuffer(PIXEL);
		device.copyTexels(said, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
				GLES20.GL_UNSIGNED_INT, buffer, 0);
		looks.add(new Look(buffer, device.createFence()));
	}

	private void wish(@NonNull GlTexture2D said) {
		var pixel = ByteBuffer.allocateDirect(PIXEL)
				.order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		if (device.attachColor(framebuffer, said) == null &&
				device.readTexels(1, 0, 1, GLES30.GL_RGBA_INTEGER,
						GLES20.GL_UNSIGNED_INT, pixel) == null) {
			wish(pixel);
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
	}

	private void wish(@NonNull ByteBuffer pixel) {
		wishX = inside(pixel.getInt(0), world.size().width(), width);
		wishY = inside(pixel.getInt(4), world.size().height(), height);
	}

	// What a shader made of a place below 0 is a very large number.
	private int inside(int said, int whole, int own) {
		return Math.max(0, Math.min(said / world.step(),
				whole / world.step() - own));
	}

	// Before a frame. Whether it moves.
	boolean move() {
		while (!looks.isEmpty() && device.hasPassed(looks.peek().fence)) {
			var look = looks.remove();
			device.deleteFence(look.fence);
			var pixel = device.mapBuffer(look.buffer, PIXEL);
			if (pixel != null) {
				wish(pixel.order(ByteOrder.nativeOrder()));
			}
			// Which unmaps it.
			device.deleteReadBuffer(look.buffer);
		}
		movedX = wishX - x;
		movedY = wishY - y;
		x = wishX;
		y = wishY;
		return (movedX | movedY) != 0;
	}

	// Whether another frame is to come, whatever the picture does.
	boolean isBusy() {
		return asked || !looks.isEmpty() || wishX != x || wishY != y ||
				(movedX | movedY) != 0;
	}

	// What of the window came into it with the last move.
	@NonNull
	List<Part> arrived() {
		return beyond(movedX, movedY);
	}

	// The parts of the window that no part of it, moved by x and y, covers.
	@NonNull
	private List<Part> beyond(int x, int y) {
		int stayX = width - Math.abs(x);
		int stayY = height - Math.abs(y);
		if (stayX <= 0 || stayY <= 0) {
			return List.of(new Part(0, 0, width, height));
		}
		var parts = new ArrayList<Part>();
		if (x != 0) {
			parts.add(new Part(x > 0 ? stayX : 0, 0, width - stayX, height));
		}
		if (y != 0) {
			parts.add(new Part(x > 0 ? 0 : width - stayX, y > 0 ? stayY : 0,
					stayX, height - stayY));
		}
		return parts;
	}

	@NonNull
	Kept keep() {
		return new Kept(world, x, y, movedX, movedY);
	}

	// False where kept is of no such world.
	boolean goOn(@Nullable Kept kept) {
		if (kept == null || !kept.world.equals(world)) {
			return false;
		}
		dropLooks();
		asked = false;
		x = wishX = kept.x;
		y = wishY = kept.y;
		movedX = kept.movedX;
		movedY = kept.movedY;
		return true;
	}

	private void dropLooks() {
		for (var look : looks) {
			device.deleteFence(look.fence);
			device.deleteReadBuffer(look.buffer);
		}
		looks.clear();
	}

	void release() {
		if (--owners == 0) {
			dropLooks();
		}
	}

	// After the context was lost with what it had.
	void discard() {
		looks.clear();
	}
}
