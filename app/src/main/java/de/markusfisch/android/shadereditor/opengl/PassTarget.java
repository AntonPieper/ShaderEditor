package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.Said;

// What a pass draws into: one texture, or two when its previous frame is
// read, which change roles at swap(). A pass that runs several times in a
// frame and reads its own last run has a third: the runs take turns in
// two, and the previous frame stays what it was, for the passes that read
// it and to draw the frame again. In a loop the turn before is kept in the
// same way for as long as somebody reads it (turn()). When an input reads it with a mipmap
// filter, its textures have mipmaps, made again after every draw. A pass
// that writes several out variables has such textures for each one that
// is read, drawn into together, the one at a location in the attachment
// of that number; they always belong to the same frame and run.
//
// With levels= each texture has mip levels, all drawn by the pass, steps=
// times each; a pass without is one of one level. What such a pass reads
// of itself is one level, which GL keeps with the texture (readLevels), so it
// never reads the level it draws into. Who else reads it sees them all.
final class PassTarget {
	@NonNull
	private final GlDevice device;
	@NonNull
	private final RenderPlan.Size size;
	// By slot, one for each location read, then by texture.
	@NonNull
	private final GlTexture2D[][] textures;
	// The location of each slot, ascending, and as bits.
	@NonNull
	private final int[] locations;
	private final int read;
	// By texture, then by level.
	@NonNull
	private final GlFramebuffer[][] framebuffers;
	private final boolean up;
	// By slot.
	@NonNull
	private final HostDirective.Format[] formats;
	private final boolean whole;
	// By slot: what each of its textures takes.
	@NonNull
	private final long[] bytes;
	// The out variables with mipmaps, as bits; only what is read with
	// them costs a call.
	private int mipmaps;
	private int current;
	// Of completed(), the same as current without a history, and of the
	// texture the runs of a frame take turns with, -1 where they do not.
	private int previous;
	private int spare;
	// The turn it was drawn in last in this frame, -1 before the first, and
	// the texture of the turn before that, or of the frame before.
	private int turn = -1;
	// What current was before stay(), else -1.
	private int stayed = -1;
	private int before;
	// What start() was told: the level drawn into, and the texture and
	// level of the run just before, -1 for none in this frame.
	private int level;
	private int ran = -1;
	private int ranLevel;
	private boolean again;
	private final boolean history;
	// Whether every frame has to end in the first texture, as the second
	// serves the next pass.
	private boolean lent;
	// What is kept of its textures where only some of it is drawn, else null.
	@Nullable
	private Tiles tiles;
	// The builds that draw into it: the one it was made for, and the
	// build that goes on from that one, until either is released.
	private int owners = 1;

	private PassTarget(
			@NonNull GlDevice device,
			@NonNull RenderPlan.Size size,
			@NonNull RenderPlan.Target target,
			int count,
			boolean history,
			int read,
			@NonNull HostDirective.Format[] formats) {
		this.device = device;
		this.size = size;
		this.formats = formats;
		boolean whole = false;
		for (var format : formats) {
			whole |= format.whole;
		}
		this.whole = whole;
		this.history = history;
		this.read = read;
		up = target.order() == HostDirective.Order.UP;
		locations = new int[Integer.bitCount(read)];
		for (int slot = 0, at = 0; slot < locations.length; ++at) {
			if ((read & 1 << at) != 0) {
				locations[slot++] = at;
			}
		}
		bytes = new long[locations.length];
		textures = new GlTexture2D[locations.length][count];
		framebuffers = new GlFramebuffer[count][target.levels(size)];
		previous = history ? 1 : 0;
		spare = count > previous + 1 ? previous + 1 : -1;
	}

	// Returns null and adds why when it cannot be drawn into. Where the
	// device cannot make mipmaps, it warns why and has none. With turns, it
	// draws into textures of those where one is free.
	@Nullable
	static PassTarget create(
			@NonNull GlDevice device,
			@NonNull RenderPlan.Target target,
			@NonNull RenderPlan.Size size,
			int count,
			boolean history,
			int read,
			int mipmaps,
			@NonNull HostDirective.Format[] kinds,
			@NonNull TargetFormats formats,
			@Nullable TurnTextures turns,
			@NonNull List<ProjectDiagnostic> errors) {
		var pass = new PassTarget(device, size, target, count, history,
				read, kinds);
		int levels = pass.levels();
		pass.mipmaps = mipmaps;
		pass.lent = turns != null;
		for (int i = 0; i < count; ++i) {
			String message = null;
			for (int slot = 0; slot < pass.locations.length; ++slot) {
				var format = kinds[slot];
				var kind = pass.kind(slot);
				// Its runs end in the first texture (start()).
				int location = i == 0 ? pass.locations[slot] : -1;
				var free = turns != null ? turns.take(kind, location) : null;
				if (free != null) {
					pass.textures[slot][i] = free;
					continue;
				}
				var texture = pass.textures[slot][i] = device.createTexture2D();
				if (turns != null) {
					turns.add(kind, location, texture);
				}
				var made = levels > 1
						? device.allocateLevels(texture, size.width(),
								size.height(), levels,
								formats.internalFormat(format))
						: device.allocateTexture2D(texture, size.width(),
								size.height(), formats.internalFormat(format),
								formats.layout(format), formats.type(format));
				message = message != null ? message : made;
				texture.setWhole(format.whole);
				device.applySampling(texture, Sampling.PASS);
			}
			int status = GLES20.GL_FRAMEBUFFER_COMPLETE;
			for (int level = 0; level < levels && message == null &&
					status == GLES20.GL_FRAMEBUFFER_COMPLETE; ++level) {
				var framebuffer = pass.framebuffers[i][level] =
						device.createFramebuffer();
				for (int slot = 0; message == null &&
						slot < pass.locations.length; ++slot) {
					message = device.attachColor(framebuffer,
							pass.textures[slot][i], pass.locations[slot],
							level);
				}
				if (message == null && read != 1) {
					device.drawBuffers(framebuffer, read);
				}
				status = device.checkFramebufferStatus(framebuffer);
			}
			if (message != null || status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
				device.bindFramebuffer(null);
				pass.release();
				errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						Said.of(Said.Kind.TARGET_NOT_DRAWN,
								size.width() + "x" + size.height(),
								names(kinds), message != null
										? GlDevice.said(message)
										: Said.of(Said.Kind.GL_INCOMPLETE, "0x" +
										Integer.toHexString(status))),
						target.file(), target.line()));
				return null;
			}
		}
		device.bindFramebuffer(null);
		for (int i = 0; pass.mipmaps != 0 && i < count * pass.locations.length;
				++i) {
			if (!pass.mipmapped(i / count)) {
				continue;
			}
			var message = device.generateMipmap(
					pass.textures[i / count][i % count]);
			if (message != null) {
				pass.mipmaps = 0;
				errors.add(new ProjectDiagnostic(
						ProjectDiagnostic.Severity.WARNING,
						Said.of(Said.Kind.TARGET_NO_MIPMAPS,
								size.width() + "x" + size.height(),
								names(kinds), GlDevice.said(message)),
						target.file(), target.line()));
			}
		}
		for (int i = 0; i < pass.textures.length; ++i) {
			pass.bytes[i] = PassMemory.bytes(size.width(), size.height(),
					pass.mipmapped(i) ? Integer.SIZE : levels,
					formats.pixelBytes(kinds[i]));
			for (var texture : pass.textures[i]) {
				texture.setMipmaps(levels > 1 || pass.mipmapped(i));
			}
		}
		return pass;
	}

	@NonNull
	private TurnTextures.Kind kind(int slot) {
		return new TurnTextures.Kind(size, formats[slot], levels(),
				mipmapped(slot));
	}

	// What its textures take, without those create() would take from turns.
	long bytes(@NonNull TurnTextures turns) {
		long sum = 0;
		for (int i = 0; i < framebuffers.length; ++i) {
			for (int slot = 0; slot < locations.length; ++slot) {
				int location = i == 0 ? locations[slot] : -1;
				if (turns.take(kind(slot), location) == null) {
					turns.add(kind(slot), location, textures[slot][i]);
					sum += bytes[slot];
				}
			}
		}
		return sum;
	}

	@NonNull
	RenderPlan.Size size() {
		return size;
	}

	// From now on only the tiles of it are drawn that its pass says.
	void setTiled() {
		tiles = new Tiles(framebuffers.length);
	}

	@Nullable
	Tiles tiles() {
		return tiles;
	}

	// The next frame draws all of it.
	void drawAll() {
		if (tiles != null) {
			tiles.drawAll();
		}
	}

	// What was kept is the frame completed last.
	void goOnFromKept() {
		if (tiles != null) {
			tiles.goOn(previous);
		}
		updateHistoryMipmaps();
	}

	// What it shows is x and y pixels further on in its world: the frame
	// completed last, and with both also the one before, which who reads a
	// held pass sees. Where none of it was is to be filled.
	void move(int x, int y, boolean both) {
		part();
		int free = current;
		if (both) {
			free = 0;
			while (free == previous || free == current) {
				++free;
			}
			move(x, y, current, free);
			int was = current;
			current = free;
			free = was;
		}
		move(x, y, previous, free);
		int was = previous;
		previous = free;
		current = both ? current : was;
	}

	private void move(int x, int y, int from, int into) {
		int width = size.width() - Math.abs(x);
		int height = size.height() - Math.abs(y);
		for (var slot : textures) {
			slot[into].newPicture();
			if (width > 0 && height > 0) {
				device.copyPart(slot[from], Math.max(0, x), Math.max(0, y),
						slot[into], Math.max(0, -x), Math.max(0, -y),
						width, height);
			}
		}
	}

	// After a move() with both, once this part was filled: in the frame
	// before the last too.
	void fillBoth(int x, int y, int width, int height) {
		for (var slot : textures) {
			device.copyPart(slot[previous], x, y, slot[current], x, y,
					width, height);
		}
	}

	// After a move, once all of it was filled.
	void moved() {
		if (tiles != null) {
			tiles.moved(previous);
		}
		updateHistoryMipmaps();
		updateMipmaps();
	}

	// Before the frame drawn last is drawn again.
	void again() {
		if (tiles != null) {
			tiles.again(previous);
		}
	}

	// Of one drawn in tiles, before those of mask are drawn: binds what is
	// drawn into as it is, and gives it with copier what it lacks. With
	// blank, the tiles are black first.
	void openTiles(@NonNull Tiles.Mask mask, @NonNull GlProgram copier,
			boolean blank) {
		var tiles = Objects.requireNonNull(this.tiles);
		var framebuffer = framebuffers[current][level];
		device.bindFramebuffer(framebuffer);
		device.setViewport(0, 0, framebuffer.getWidth(),
				framebuffer.getHeight());
		int copies = tiles.copies(current, mask) + (blank ? Tiles.BLANK : 0);
		if (copies == 0) {
			return;
		}
		var from = new GlTexture2D[textures.length];
		for (int slot = 0; slot < from.length; ++slot) {
			from[slot] = textures[slot][tiles.last()];
		}
		Tiles.copy(device, copier, width(), height(), copies,
				Objects.requireNonNull(mask.texture()),
				tiles.before(current), from);
	}

	@NonNull
	HostDirective.Format format(int location) {
		return formats[slot(location)];
	}

	// By out variable read.
	@NonNull
	List<HostDirective.Format> formats() {
		return List.of(formats);
	}

	@NonNull
	private static String names(@NonNull HostDirective.Format[] formats) {
		var names = new LinkedHashSet<String>();
		for (var format : formats) {
			names.add(TargetFormats.name(format));
		}
		return String.join(", ", names);
	}

	// A pass whose out variables read are not the same is made again with
	// all of them, so that they never belong to different runs.
	boolean fits(@NonNull RenderPlan.Target target,
			@NonNull RenderPlan.Size size, int count, boolean history,
			int read, int mipmaps,
			@NonNull HostDirective.Format[] formats) {
		return this.size.equals(size) && Arrays.equals(this.formats, formats) &&
				levels() == target.levels(size) &&
				up == (target.order() == HostDirective.Order.UP) &&
				framebuffers.length == count && this.history == history &&
				this.read == read &&
				this.mipmaps == mipmaps;
	}

	private boolean mipmapped(int slot) {
		return (mipmaps & 1 << locations[slot]) != 0;
	}

	// Whether the out variable at location has a texture.
	boolean has(int location) {
		return (read & 1 << location) != 0;
	}

	// The location if it has a texture, else the first that has.
	int orFirst(int location) {
		return has(location) ? location : locations[0];
	}

	private int slot(int location) {
		return Arrays.binarySearch(locations, location);
	}

	// One more build draws into it, as the one that has it did, and
	// what it holds goes on; each releases it.
	@NonNull
	PassTarget share() {
		++owners;
		return this;
	}

	// Every texture of from, which has as many, stretched into its own:
	// the pass goes on from them at this size, in each output and level.
	void goOnFrom(@NonNull PassTarget from,
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull Sampling sampling, @NonNull TargetFormats context) {
		for (int slot = 0; slot < textures.length; ++slot) {
			int before = from.has(locations[slot])
					? from.slot(locations[slot]) : -1;
			for (int i = 0; before >= 0 && i < textures[slot].length; ++i) {
				var picture = from.textures[before][i];
				for (int l = 0; l < levels(); ++l) {
					int read = Math.min(l, from.levels() - 1);
					device.readLevels(0, picture, read, read);
					device.applySampling(picture,
							context.filters(formats[slot]) ? sampling
									: Sampling.PASS);
					stretchInto(pipeline, picture, slot, i, l);
				}
				if (mipmapped(slot)) {
					device.updateMipmap(textures[slot][i]);
				}
			}
		}
		current = from.current;
		previous = from.previous;
		spare = from.spare;
		stayed = from.stayed;
		from.finish();
	}

	// What picture shows, stretched into a level of one texture: of several
	// outputs through a framebuffer of that texture only.
	private void stretchInto(@NonNull ShaderRenderPipeline pipeline,
			@NonNull GlTexture2D picture, int slot, int i, int level) {
		if (read == 1) {
			pipeline.stretch(picture, framebuffers[i][level]);
			return;
		}
		var framebuffer = device.createFramebuffer();
		if (device.attachColor(framebuffer, textures[slot][i], 0, level) ==
				null) {
			pipeline.stretch(picture, framebuffer);
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
	}

	// What the pass draws into, and until swap() the frame it drew.
	@NonNull
	GlTexture2D drawn(int location) {
		return textures[slot(location)][current];
	}

	// The frame completed last: before swap() the previous one.
	@NonNull
	GlTexture2D completed() {
		return completed(0);
	}

	@NonNull
	GlTexture2D completed(int location) {
		return textures[slot(location)][previous];
	}

	@NonNull
	GlFramebuffer completedFramebuffer() {
		return framebuffers[previous][0];
	}

	int levels() {
		return framebuffers[0].length;
	}

	// Before the first turn of a frame, which draws it or not.
	void begin(boolean draws) {
		turn = -1;
		if (draws) {
			part();
		}
		if (draws && tiles != null) {
			tiles.begin();
		}
	}

	// Its loop makes no turn in this frame: what it drew last is its picture,
	// and that of the frame before too, until it is drawn or moved.
	void stay() {
		if (stayed < 0) {
			stayed = current;
			current = previous;
		}
	}

	boolean hasStayed() {
		return stayed >= 0;
	}

	private void part() {
		current = stayed >= 0 ? stayed : current;
		stayed = -1;
	}

	// Before each turn of a frame, the only one of a pass in no loop. keeps:
	// the turn before is read in its loop; alternates: its runs read one
	// another. A free texture is one that holds neither the frame nor the
	// turn before; without a second one the runs take turns with that of
	// the turn before, which the first run alone reads.
	void turn(int turn, boolean keeps, boolean alternates) {
		this.turn = turn;
		before = turn > 0 ? current : previous;
		current = keeps && turn > 0 ? free(-1) : current;
		int other = alternates ? free(current) : -1;
		spare = alternates && other < 0 ? before : other;
	}

	private int free(int but) {
		for (int i = 0; i < framebuffers.length; ++i) {
			if (i != previous && i != before && i != but) {
				return i;
			}
		}
		return -1;
	}

	// What the pass drew in the turn before turn, in the first turn in the
	// frame before.
	@NonNull
	GlTexture2D before(int location, int turn) {
		return textures[slot(location)][this.turn == turn ? before
				: turn > 0 ? current : previous];
	}

	// Before each run of a turn: at counts the levels as they are drawn,
	// run the runs of each. Runs that read one another take turns in two
	// textures, so that every level ends in the same one: with an even
	// number of runs its first begins in the other again.
	void start(int at, int run, int runs) {
		boolean first = at == 0 && run == 0;
		if (first && lent && spare >= 0) {
			current = previous = 1 - runs % 2;
			spare = runs % 2;
		}
		ran = first ? -1 : current;
		ranLevel = level;
		again = run > 0;
		level = up ? levels() - 1 - at : at;
		if (spare >= 0 && !first && (again || runs % 2 == 0)) {
			current = spare;
			spare = ran;
			previous = history ? previous : current;
		}
	}

	// The level drawn into, and its size.
	int level() {
		return level;
	}

	int width() {
		return framebuffers[current][level].getWidth();
	}

	int height() {
		return framebuffers[current][level].getHeight();
	}

	// After the last run, for who else reads it.
	void finish() {
		for (var slot : textures) {
			for (var texture : slot) {
				device.readLevels(0, texture, 0, levels() - 1);
			}
		}
	}

	// What the pass itself reads between start() and finish(), one level:
	// for the current frame what the run before drew, null before the first
	// of a turn; else the level it draws, of its run before or, in the
	// first, of the turn or the frame before.
	@Nullable
	GlTexture2D own(int unit, int location,
			@NonNull HostDirective.Frame frame) {
		boolean previousFrame = frame == HostDirective.Frame.PREVIOUS &&
				!again;
		if (!previousFrame && ran < 0) {
			return null;
		}
		var texture = textures[slot(location)][previousFrame ? before : ran];
		int read = previousFrame ? level : ranLevel;
		device.readLevels(unit, texture, read, read);
		return texture;
	}

	// Draws an initial picture into the history of the output at location,
	// into each level of it.
	void seed(@NonNull ShaderRenderPipeline pipeline,
			@NonNull GlTexture2D picture, int location) {
		for (int l = 0; l < levels(); ++l) {
			stretchInto(pipeline, picture, slot(location), previous, l);
		}
	}

	// The texels of the frame completed last, or before it of the one
	// drawn into next, by out variable read and level; null when one cannot
	// be read.
	@Nullable
	byte[][] read(boolean completed) {
		int levels = levels();
		var texels = new byte[locations.length * levels][];
		for (int i = 0; i < texels.length; ++i) {
			texels[i] = ShaderState.read(device, textures[i / levels]
					[completed ? previous : current], i % levels,
					formats[i / levels]);
			if (texels[i] == null) {
				return null;
			}
		}
		return texels;
	}

	// Puts what read() gave back, mipmaps made again. False when it cannot.
	boolean write(@NonNull byte[][] texels, boolean completed,
			@NonNull TargetFormats context) {
		int levels = levels();
		for (int i = 0; i < texels.length; ++i) {
			var format = formats[i / levels];
			if (!ShaderState.write(device, textures[i / levels]
							[completed ? previous : current], i % levels,
					texels[i], format, context.layout(format),
					context.type(format))) {
				return false;
			}
		}
		if (completed) {
			updateHistoryMipmaps();
		} else {
			updateMipmaps();
		}
		return true;
	}

	// The out variables read, as bits.
	int read() {
		return read;
	}

	void clearHistory() {
		for (var framebuffer : framebuffers[previous]) {
			bind(framebuffer);
		}
	}

	void clear() {
		bind(framebuffers[current][level]);
	}

	// After the pass drew into drawn(): all of it or, not null, the tiles
	// of mask.
	void drew(@Nullable Tiles.Mask mask) {
		for (var slot : textures) {
			slot[current].newPicture();
		}
		if (tiles != null) {
			tiles.drew(current, mask);
		}
		updateMipmaps();
	}

	private void updateMipmaps() {
		for (int i = 0; mipmaps != 0 && i < locations.length; ++i) {
			if (mipmapped(i)) {
				device.updateMipmap(textures[i][current]);
			}
		}
	}

	// After a reset cleared the history or drew into it.
	void updateHistoryMipmaps() {
		for (int i = 0; mipmaps != 0 && i < locations.length; ++i) {
			if (mipmapped(i)) {
				device.updateMipmap(textures[i][previous]);
			}
		}
	}

	void swap() {
		int drawn = current;
		current = previous;
		previous = drawn;
	}

	void release() {
		if (--owners > 0) {
			return;
		}
		for (int i = 0; i < framebuffers.length; ++i) {
			for (var framebuffer : framebuffers[i]) {
				device.deleteFramebuffer(framebuffer);
			}
			for (var slot : textures) {
				device.deleteTexture(slot[i]);
			}
		}
	}

	// After the context was lost with its objects.
	void discard() {
		if (--owners > 0) {
			return;
		}
		for (int i = 0; i < framebuffers.length; ++i) {
			for (var framebuffer : framebuffers[i]) {
				framebuffer.invalidate();
			}
			for (var slot : textures) {
				slot[i].invalidate();
			}
		}
	}

	private void bind(@NonNull GlFramebuffer framebuffer) {
		device.bindFramebuffer(framebuffer);
		device.setViewport(0, 0, framebuffer.getWidth(),
				framebuffer.getHeight());
		if (!whole) {
			device.clear(GLES20.GL_COLOR_BUFFER_BIT);
			return;
		}
		for (int slot = 0; slot < locations.length; ++slot) {
			if (formats[slot].whole) {
				device.clearWhole(locations[slot]);
			} else {
				device.clearColor(locations[slot]);
			}
		}
	}
}
