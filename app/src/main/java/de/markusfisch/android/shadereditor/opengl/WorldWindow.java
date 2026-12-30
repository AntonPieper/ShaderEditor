package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import de.markusfisch.android.shadereditor.opengl.WorldPages.Layer;
import de.markusfisch.android.shadereditor.project.KeptWorld;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Where the window of a world is (world=, SPEC 5). The pass that says it is
// read behind its frame and never waited for, so the window follows two or
// three frames later. It stands until what is kept of where it goes is there
// (WorldPages), then it moves between two frames, by whole steps, in which
// all is counted here. PlanRuntime moves the pictures. GL thread only.
final class WorldWindow {
	// A part of the window, from its lower left corner.
	record Part(int x, int y, int width, int height) {
		// The same in pixels, of which a step has unit.
		@NonNull
		Part in(@NonNull RenderPlan.Size unit) {
			return new Part(x * unit.width(), y * unit.height(),
					width * unit.width(), height * unit.height());
		}
	}

	// What a state holds of it.
	record Kept(@NonNull RenderPlan.World world, int x, int y, int movedX,
			int movedY, @NonNull List<Layer> layers, @NonNull WorldPages pages) {
		long bytes() {
			return pages.bytes();
		}
	}

	interface Pictures {
		// The picture of a layer completed last.
		@NonNull
		GlTexture2D of(@NonNull Layer layer);
	}

	// What left with a move, or of a look all that is there, by its place in
	// the world, on its way from the GPU: in buffer, of which the first at
	// bytes are in raw.
	private static final class Strip {
		private final Part part;
		private final int size;
		private int buffer;
		private long fence;
		private ByteBuffer mapped;
		private byte[] raw;
		private int at;
		// Of a look, and whether it is all of it.
		private boolean seen;
		private boolean last;

		private Strip(@NonNull Part part, int size) {
			this.part = part;
			this.size = size;
		}
	}

	private record Look(int buffer, long fence) {
	}

	// Four whole numbers.
	private static final int PIXEL = 16;
	// Looks at most on their way.
	private static final int LOOKS = 3;
	// Bytes one frame takes out of a buffer, a few milliseconds.
	private static final int SLICE = 4 * WorldPages.MEGABYTE;
	// Bytes on their way into the pages from which on the window stands,
	// and most that leave in one piece.
	private static final int MOST = 32 * WorldPages.MEGABYTE;
	private static final int ALL = Integer.MAX_VALUE;
	private static final int LARGEST = 256 * WorldPages.MEGABYTE;

	@NonNull
	final RenderPlan.World world;
	@NonNull
	private final GlDevice device;
	private final int width;
	private final int height;
	// What of the world is kept, nothing if there are none, in the order a
	// page has them.
	@NonNull
	private List<Layer> layers;
	@NonNull
	private WorldPages pages;
	private final ArrayDeque<Strip> strips = new ArrayDeque<>();
	private final AtomicLong inHand = new AtomicLong();
	// What was asked of the pages to go to goX, goY, or null, and what the
	// last move found.
	@Nullable
	private WorldPages.Found asking;
	private int goX;
	private int goY;
	@Nullable
	private WorldPages.Found found;
	// The window of the build before, whose world this one goes on with.
	@Nullable
	private Kept before;
	private boolean told;
	// Null where nothing outlives the shader.
	@Nullable
	private Keep keep;
	// The place it may not go to now, and whether that is to be told.
	private boolean stands;
	private boolean noRoom;
	private boolean toldRoom;
	// While a look is under way: whether it came to nothing, and where the
	// window was. Then what is saved of it.
	private boolean looking;
	private boolean lookFailed;
	private int lookX;
	private int lookY;
	@Nullable
	private WorldPages.Save save;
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

	WorldWindow(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull List<Layer> layers) {
		this.device = device;
		this.layers = layers;
		world = plan.world();
		var size = plan.passes().get(world.pass()).target()
				.size(new RenderPlan.Size(1, 1));
		width = size.width() / world.step();
		height = size.height() / world.step();
		pages = noPages();
	}

	@NonNull
	private WorldPages noPages() {
		// A phone with little memory has less for one app than that.
		return new WorldPages(layers, world.step(), Math.min(
				64 * WorldPages.MEGABYTE, Runtime.getRuntime().maxMemory() / 4),
				keep);
	}

	// Before it starts: from now on keep has the storage for it.
	void keepIn(@NonNull Keep keep) {
		this.keep = keep;
		pages = noPages();
	}

	// Whether other has the same pictures and keeps the same of them.
	boolean isLike(@NonNull WorldWindow other) {
		return world.equals(other.world) && layers.equals(other.layers) &&
				keep == other.keep;
	}

	// Before it opens anything: has the pages lie as others do.
	void arrange(@NonNull List<Layer> layers) {
		this.layers = layers;
		pages = noPages();
	}

	@NonNull
	WorldWindow share() {
		++owners;
		return this;
	}

	// Whether pass moves with the window.
	boolean has(int pass) {
		return world.has(pass);
	}

	// Pixels a step of pass has; of one outside, those of the pass that
	// says world=.
	@NonNull
	private RenderPlan.Size unit(int pass) {
		return world.units().get(has(pass) ? pass : world.pass());
	}

	// Tells the frame of pass where it is; starts: it draws new land.
	void place(@NonNull FrameInputs frame, int pass, boolean starts) {
		var unit = unit(pass);
		frame.originX = x * unit.width();
		frame.originY = y * unit.height();
		frame.movedX = starts ? 0 : movedX * unit.width();
		frame.movedY = starts ? 0 : movedY * unit.height();
	}

	@NonNull
	Part inPixels(@NonNull Part part, int pass) {
		return part.in(unit(pass));
	}

	// How long the world is in pixels of pass.
	long length(int pass) {
		var unit = unit(pass);
		return Math.max((long) world.size().width() / world.step() *
				unit.width(), (long) world.size().height() / world.step() *
				unit.height());
	}

	// How far pass went in the last move, in its pixels.
	int pixelsX(int pass) {
		return movedX * unit(pass).width();
	}

	int pixelsY(int pass) {
		return movedY * unit(pass).height();
	}

	// A reset: at what the pass that says it starts with, for which this
	// one time is waited, as the first picture is drawn there.
	void start(@NonNull GlTexture2D said) {
		drop();
		pages = noPages();
		told = false;
		x = y = movedX = movedY = 0;
		wish(said);
		x = wishX;
		y = wishY;
	}

	// A reset, or a look back: all as it was kept, and the window where it
	// was; takeFound() has what it shows. texels as WorldPages.open(). False
	// where nothing that fits is kept.
	boolean open(@Nullable byte[] kept, @NonNull Map<String, byte[]> texels) {
		var was = KeptWorld.parse(kept);
		if (was == null) {
			return false;
		}
		// A reset lets the old pages go first: memory may be what is short.
		if (texels.isEmpty()) {
			drop();
			pages = noPages();
		}
		var next = noPages();
		int across = world.size().width() / world.step();
		int up = world.size().height() / world.step();
		if (was.width() != width || was.height() != height ||
				was.x() > across - width || was.y() > up - height ||
				!next.open(was, across, up, texels)) {
			Objects.requireNonNull(keep).damaged();
			drop();
			pages = noPages();
			return false;
		}
		var read = next.findNow(new Part(was.x(), was.y(), width, height));
		// A look back, which brings pages along, shows nothing then: only a
		// reset goes without what is kept.
		if (read.unread && !texels.isEmpty()) {
			return false;
		}
		drop();
		pages = next;
		told = false;
		x = wishX = was.x();
		y = wishY = was.y();
		movedX = movedY = 0;
		found = read;
		return hasRead();
	}

	// Else what is there stays as it is, and this starts without it.
	private boolean hasRead() {
		if (!found.unread) {
			return true;
		}
		Objects.requireNonNull(keep).unreadable();
		found = null;
		pages = noPages();
		return false;
	}

	// An edit that only gave the passes other places: the next reset goes on
	// with what other has by then in memory, null for none.
	void follow(@Nullable WorldWindow other) {
		before = other == null ? null : new Kept(world, other.x, other.y, 0,
				0, layers, other.pages);
	}

	// A reset, as open(). Waits until all that left other is in its pages.
	boolean openBefore() {
		var was = before;
		if (!goOn(was)) {
			return false;
		}
		told = false;
		try {
			found = pages.findLast(new Part(x, y, width, height));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
		return hasRead();
	}

	// A reset that leaves the world as it is.
	void stay() {
		movedX = movedY = 0;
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
		device.copyTexels(said, 0, 0, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
				GLES20.GL_UNSIGNED_INT, buffer, 0);
		looks.add(new Look(buffer, device.createFence()));
	}

	private void wish(@NonNull GlTexture2D said) {
		var pixel = ByteBuffer.allocateDirect(PIXEL)
				.order(ByteOrder.nativeOrder());
		var framebuffer = device.createFramebuffer();
		if (device.attachColor(framebuffer, said) == null &&
				device.readTexels(0, 0, 1, 1, GLES30.GL_RGBA_INTEGER,
						GLES20.GL_UNSIGNED_INT, pixel) == null) {
			wish(pixel);
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
	}

	private void wish(@NonNull ByteBuffer pixel) {
		int x = wishX;
		int y = wishY;
		wishX = inside(pixel.getInt(0), world.size().width(), width);
		wishY = inside(pixel.getInt(4), world.size().height(), height);
		stands &= wishX == x && wishY == y;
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
		land(SLICE);
		movedX = movedY = 0;
		if (asking == null && (wishX != x || wishY != y) && !stands &&
				inHand.get() <= MOST && !pages.isBehind()) {
			goX = wishX;
			goY = wishY;
			var parts = new ArrayList<Part>();
			for (var part : beyond(goX - x, goY - y)) {
				parts.add(at(part, goX, goY));
			}
			if (!isOnItsWay(parts)) {
				asking = pages.find(parts);
			}
		}
		if (asking == null || !asking.isDone()) {
			return false;
		}
		if (keep != null) {
			keep.pageRead(!asking.unread);
		}
		if (asking.refused) {
			stands = goX == wishX && goY == wishY;
			noRoom |= asking.noRoom;
			asking = null;
			return false;
		}
		found = asking;
		asking = null;
		// There was room again.
		toldRoom &= found.whole;
		movedX = goX - x;
		movedY = goY - y;
		x = goX;
		y = goY;
		return true;
	}

	// A part of the window by its place in the world, were it at x and y.
	@NonNull
	private static Part at(@NonNull Part part, int x, int y) {
		return new Part(part.x + x, part.y + y, part.width, part.height);
	}

	private boolean isOnItsWay(@NonNull List<Part> parts) {
		for (var strip : strips) {
			var a = strip.part;
			for (var b : parts) {
				if (a.x < b.x + b.width && b.x < a.x + a.width &&
						a.y < b.y + b.height && b.y < a.y + a.height) {
					return true;
				}
			}
		}
		return false;
	}

	// After move(), before the pictures are: has the GPU copy what of them
	// leaves the window.
	void leave(@NonNull Pictures pictures) {
		for (var part : beyond(-movedX, -movedY)) {
			long size = 0;
			for (var layer : layers) {
				size += size(part, layer);
			}
			var place = at(part, x - movedX, y - movedY);
			if (size == 0) {
				continue;
			} else if (size > LARGEST) {
				pages.put(place, null, () -> { });
				continue;
			}
			var strip = new Strip(place, (int) size);
			inHand.addAndGet(size);
			strips.add(strip);
			if (device.copiesTexels()) {
				copy(strip, part, pictures);
				continue;
			}
			try {
				read(strip, part, pictures);
			} catch (OutOfMemoryError e) {
				// It is forgotten.
			}
			put(strip);
		}
	}

	// After a frame: all of the window as it is now is on its way into the
	// pages, which are saved then. Only where the GPU copies behind it.
	@RequiresApi(Build.VERSION_CODES.N)
	void look(@NonNull Pictures pictures) {
		for (var strip : beginLook()) {
			strips.add(strip);
			copy(strip, at(strip.part, -x, -y), pictures);
		}
	}

	// The same at once, waiting for the GPU. Null where it cannot be read.
	@Nullable
	WorldPages.Save lookNow(@NonNull Pictures pictures) {
		land(ALL);
		for (var strip : beginLook()) {
			try {
				read(strip, at(strip.part, -x, -y), pictures);
			} catch (OutOfMemoryError e) {
				// It is not saved.
			}
			inHand.addAndGet(strip.size);
			put(strip);
		}
		return takeSave();
	}

	// A look at all that is kept begins: where that gives nothing, the next
	// one waits for its time.
	void beginsLook() {
		pages.ask();
	}

	// In strips across the window, so that no piece of memory is large.
	@NonNull
	private List<Strip> beginLook() {
		// What is still on its way of a look that was dropped ends nothing.
		for (var strip : strips) {
			strip.last = false;
		}
		looking = true;
		lookFailed = false;
		save = null;
		lookX = x;
		lookY = y;
		// Perhaps there is room by now.
		stands = false;
		long row = 0;
		for (var layer : layers) {
			row += size(new Part(0, 0, width, 1), layer);
		}
		int rows = (int) Math.max(1, SLICE / row);
		var look = new ArrayList<Strip>();
		for (int v = 0; v < height; v += rows) {
			int count = Math.min(rows, height - v);
			var strip = new Strip(new Part(x, y + v, width, count),
					(int) (row * count));
			strip.seen = true;
			strip.last = v + count == height;
			look.add(strip);
		}
		return look;
	}

	// Takes a slice more of the look; whether there is more.
	boolean isLooking() {
		land(SLICE);
		return looking;
	}

	// What the look saves, or null where it came to nothing.
	@Nullable
	WorldPages.Save takeSave() {
		var save = this.save;
		this.save = null;
		return save;
	}

	// Whether the pages are to be looked at and written before their time.
	boolean isUrgent(boolean again) {
		return pages.isUrgent(again);
	}

	@RequiresApi(Build.VERSION_CODES.N)
	private void copy(@NonNull Strip strip, @NonNull Part part,
			@NonNull Pictures pictures) {
		strip.buffer = device.createReadBuffer(strip.size);
		int offset = 0;
		for (var layer : layers) {
			var from = part.in(layer.unit());
			device.copyTexels(pictures.of(layer), 0, from.x, from.y,
					from.width, from.height,
					ShaderState.layout(layer.format()),
					ShaderState.type(layer.format()), strip.buffer, offset);
			offset += (int) size(part, layer);
		}
		strip.fence = device.createFence();
	}

	private static long size(@NonNull Part part, @NonNull Layer layer) {
		return (long) part.width * part.height * layer.unit().width() *
				layer.unit().height() * layer.raw();
	}

	// The same at once, where nothing else is there.
	private void read(@NonNull Strip strip, @NonNull Part part,
			@NonNull Pictures pictures) {
		var raw = new byte[strip.size];
		int offset = 0;
		for (var layer : layers) {
			var from = part.in(layer.unit());
			int size = (int) size(part, layer);
			var texels = ByteBuffer.allocateDirect(size)
					.order(ByteOrder.nativeOrder());
			var framebuffer = device.createFramebuffer();
			boolean read = device.attachColor(framebuffer,
					pictures.of(layer)) == null &&
					device.readTexels(from.x, from.y, from.width,
							from.height,
							ShaderState.layout(layer.format()),
							ShaderState.type(layer.format()), texels) == null;
			device.bindFramebuffer(null);
			device.deleteFramebuffer(framebuffer);
			if (!read) {
				return;
			}
			texels.position(0);
			texels.get(raw, offset, size);
			offset += size;
		}
		strip.raw = raw;
	}

	// Takes most bytes of the strips out of their buffers, once the GPU has
	// written them; with ALL it waits for that.
	private void land(int most) {
		for (int left = most; left > 0 && !strips.isEmpty(); ) {
			var strip = strips.element();
			if (strip.mapped == null) {
				if (most != ALL && (!device.hasPassed(strip.fence) ||
						strip.seen && inPages() > MOST)) {
					return;
				} else if (strip.seen) {
					inHand.addAndGet(strip.size);
				}
				device.deleteFence(strip.fence);
				strip.mapped = device.mapBuffer(strip.buffer, strip.size);
				try {
					strip.raw = strip.mapped != null ? new byte[strip.size]
							: null;
				} catch (OutOfMemoryError e) {
					// It is forgotten.
				}
			}
			if (strip.raw != null) {
				int count = Math.min(left, strip.size - strip.at);
				strip.mapped.get(strip.raw, strip.at, count);
				strip.at += count;
				left -= count;
				if (strip.at < strip.size) {
					return;
				}
			}
			if (strip.mapped != null && !device.unmapBuffer(strip.buffer)) {
				strip.raw = null;
			}
			device.deleteReadBuffer(strip.buffer);
			put(strip);
		}
	}

	// Of what is in hand, the bytes the pages have not taken in yet: what
	// left waits here in its buffer, perhaps behind a look.
	private long inPages() {
		long bytes = inHand.get();
		for (var strip : strips) {
			bytes -= strip.seen ? 0 : strip.size;
		}
		return bytes;
	}

	private void put(@NonNull Strip strip) {
		strips.remove(strip);
		Runnable stored = () -> inHand.addAndGet(-strip.size);
		if (!strip.seen) {
			pages.put(strip.part, strip.raw, stored);
			return;
		}
		if (strip.raw != null) {
			pages.put(strip.part, strip.raw, true, stored);
		} else {
			lookFailed = true;
			stored.run();
		}
		if (strip.last && looking) {
			looking = false;
			save = lookFailed ? null
					: pages.save(lookX, lookY, width, height);
		}
	}

	// What the last move found, by its place in the window; once.
	@NonNull
	List<WorldPages.Piece> takeFound() {
		var pieces = found();
		found = null;
		return pieces;
	}

	@NonNull
	List<WorldPages.Piece> found() {
		var pieces = new ArrayList<WorldPages.Piece>();
		if (found != null) {
			for (var piece : found.pieces) {
				pieces.add(new WorldPages.Piece(at(piece.at(), -x, -y),
						piece.texels()));
			}
		}
		return pieces;
	}

	// Whether that is all of where the window went.
	boolean foundAll() {
		return found != null && found.whole;
	}

	@NonNull
	List<Layer> layers() {
		return layers;
	}

	// The megabytes that were too few, once, else 0.
	int takeFull() {
		if (told || !pages.isFull()) {
			return 0;
		}
		told = true;
		return pages.megabytes();
	}

	// Whether it is to be told, once, that the phone is too full for new
	// land.
	boolean takeNoRoom() {
		boolean tell = noRoom && !toldRoom;
		toldRoom |= noRoom;
		noRoom = false;
		return tell;
	}

	// Whether another frame is to come, whatever the picture does.
	boolean isBusy() {
		return asked || !looks.isEmpty() ||
				(wishX != x || wishY != y) && !stands ||
				(movedX | movedY) != 0 || asking != null ||
				!strips.isEmpty();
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

	// Waits for what is on its way into the pages.
	@NonNull
	Kept keep() {
		land(ALL);
		return new Kept(world, x, y, movedX, movedY, layers, pages);
	}

	// False where kept is of no such world.
	boolean goOn(@Nullable Kept kept) {
		if (kept == null || !kept.world.equals(world)) {
			return false;
		}
		drop();
		// Each is another output, so none is there twice.
		if (kept.layers.size() == layers.size() &&
				kept.layers.containsAll(layers)) {
			layers = kept.layers;
			pages = kept.pages;
		} else {
			pages = noPages();
		}
		x = wishX = kept.x;
		y = wishY = kept.y;
		movedX = kept.movedX;
		movedY = kept.movedY;
		return true;
	}

	private void drop() {
		before = null;
		asked = stands = looking = false;
		save = null;
		asking = found = null;
		for (var look : looks) {
			device.deleteFence(look.fence);
			device.deleteReadBuffer(look.buffer);
		}
		looks.clear();
		for (var strip : strips) {
			if (!strip.seen || strip.mapped != null) {
				inHand.addAndGet(-strip.size);
			}
			if (strip.mapped == null) {
				device.deleteFence(strip.fence);
			}
			// Which unmaps it.
			device.deleteReadBuffer(strip.buffer);
		}
		strips.clear();
	}

	void release() {
		if (--owners == 0) {
			drop();
		}
	}

	// After the context was lost with what it had.
	void discard() {
		looking = false;
		looks.clear();
		strips.clear();
	}
}
