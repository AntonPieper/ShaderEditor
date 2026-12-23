package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;

// What a pass draws into: one texture, or two when its previous frame is
// read, which change roles at swap(). A pass that runs several times in a
// frame and reads its own last run has a third: the runs take turns in
// two, and the previous frame stays what it was, for the passes that read
// it and to draw the frame again. When an input reads it with a mipmap
// filter, its textures have mipmaps, made again after every draw. A pass
// that writes several out variables has such textures for each one that
// is read, drawn into together, the one at a location in the attachment
// of that number; they always belong to the same frame and run.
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
	@NonNull
	private final GlFramebuffer[] framebuffers;
	@NonNull
	private final HostDirective.Format format;
	// The out variables with mipmaps, as bits; only what is read with
	// them costs a call.
	private int mipmaps;
	private int current;
	// Of completed(), and of what holds the run before in a frame of
	// several runs; the same as current without a second texture, and
	// spare is -1 without a third.
	private int previous;
	private int spare = -1;
	// The builds that draw into it: the one it was made for, and the
	// build that goes on from that one, until either is released.
	private int owners = 1;

	private PassTarget(
			@NonNull GlDevice device,
			@NonNull RenderPlan.Size size,
			@NonNull HostDirective.Format format,
			int count,
			int read) {
		this.device = device;
		this.size = size;
		this.format = format;
		this.read = read;
		locations = new int[Integer.bitCount(read)];
		for (int slot = 0, at = 0; slot < locations.length; ++at) {
			if ((read & 1 << at) != 0) {
				locations[slot++] = at;
			}
		}
		textures = new GlTexture2D[locations.length][count];
		framebuffers = new GlFramebuffer[count];
		previous = count > 1 ? 1 : 0;
		spare = count > 2 ? 2 : -1;
	}

	// Returns null and adds why when it cannot be drawn into. Where the
	// device cannot make mipmaps, it warns why and has none.
	@Nullable
	static PassTarget create(
			@NonNull GlDevice device,
			@NonNull RenderPlan.Target target,
			@NonNull RenderPlan.Size size,
			int count,
			int read,
			int mipmaps,
			@NonNull TargetFormats formats,
			@NonNull List<ProjectDiagnostic> errors) {
		var format = target.format();
		var pass = new PassTarget(device, size, format, count, read);
		pass.mipmaps = mipmaps;
		for (int i = 0; i < count; ++i) {
			String message = null;
			for (int slot = 0; slot < pass.locations.length; ++slot) {
				var texture = pass.textures[slot][i] = device.createTexture2D();
				var made = device.allocateTexture2D(texture, size.width(),
						size.height(), formats.internalFormat(format),
						formats.layout(format), formats.type(format));
				message = message != null ? message : made;
				device.applySampling(texture, Sampling.PASS);
			}
			var framebuffer = pass.framebuffers[i] = device.createFramebuffer();
			for (int slot = 0; message == null &&
					slot < pass.locations.length; ++slot) {
				message = device.attachColor(framebuffer,
						pass.textures[slot][i], pass.locations[slot]);
			}
			if (message == null && read != 1) {
				device.drawBuffers(framebuffer, read);
			}
			int status = device.checkFramebufferStatus(framebuffer);
			if (message != null || status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
				device.bindFramebuffer(null);
				pass.release();
				errors.add(new ProjectDiagnostic(ProjectDiagnostic.Severity.ERROR,
						"Cannot draw into a target of " + size.width() + "x" +
								size.height() + " in format=" +
								TargetFormats.name(format) + ", " +
								(message != null
										? message
										: "framebuffer incomplete: 0x" +
										Integer.toHexString(status)),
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
						"Cannot make mipmaps of a target of " + size.width() +
								"x" + size.height() + " in format=" +
								TargetFormats.name(format) + ", " + message +
								"; it is read with its base filter",
						target.file(), target.line()));
			}
		}
		for (int i = 0; i < pass.textures.length; ++i) {
			for (var texture : pass.textures[i]) {
				texture.setMipmaps(pass.mipmapped(i));
			}
		}
		return pass;
	}

	@NonNull
	RenderPlan.Size size() {
		return size;
	}

	@NonNull
	HostDirective.Format format() {
		return format;
	}

	// A pass whose out variables read are not the same is made again with
	// all of them, so that they never belong to different runs.
	boolean fits(@NonNull RenderPlan.Target target,
			@NonNull RenderPlan.Size size, int count, int read,
			int mipmaps) {
		return this.size.equals(size) && format == target.format() &&
				framebuffers.length == count && this.read == read &&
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
	// the pass goes on from them at this size. A pass of several outputs
	// goes on in each of them, through a framebuffer of that texture only.
	void goOnFrom(@NonNull PassTarget from,
			@NonNull ShaderRenderPipeline pipeline,
			@NonNull Sampling sampling) {
		for (int slot = 0; slot < textures.length; ++slot) {
			int before = from.has(locations[slot])
					? from.slot(locations[slot]) : -1;
			for (int i = 0; before >= 0 && i < textures[slot].length; ++i) {
				device.applySampling(from.textures[before][i], sampling);
				if (read == 1) {
					pipeline.stretch(from.textures[before][i],
							framebuffers[i]);
				} else {
					stretchInto(pipeline, from.textures[before][i],
							textures[slot][i]);
				}
				if (mipmapped(slot)) {
					device.generateMipmap(textures[slot][i]);
				}
			}
		}
		current = from.current;
		previous = from.previous;
		spare = from.spare;
	}

	// What picture shows, stretched into texture alone.
	private void stretchInto(@NonNull ShaderRenderPipeline pipeline,
			@NonNull GlTexture2D picture, @NonNull GlTexture2D texture) {
		var framebuffer = device.createFramebuffer();
		if (device.attachColor(framebuffer, texture) == null) {
			pipeline.stretch(picture, framebuffer);
		}
		device.bindFramebuffer(null);
		device.deleteFramebuffer(framebuffer);
	}

	// What the pass draws into, and until swap() the frame it drew.
	@NonNull
	GlTexture2D drawn() {
		return drawn(0);
	}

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

	// What holds the previous frame until swap().
	@NonNull
	GlFramebuffer history() {
		return framebuffers[previous];
	}

	// Before each run of a frame but the first: the run drawn last stays
	// to be read, lastRun(), and the next draws into the texture the run
	// before it drew into.
	void nextRun() {
		if (spare >= 0) {
			int run = current;
			current = spare;
			spare = run;
		}
	}

	// What the run before drew, after nextRun().
	@NonNull
	GlTexture2D lastRun(int location) {
		return textures[slot(location)][spare];
	}

	// An initial picture is drawn by a shader of one output, which writes
	// attachment 0 alone. With several outputs it is drawn into the
	// history texture of the one at location, through a framebuffer of
	// that texture only, made for it.
	void seed(@NonNull ShaderRenderPipeline pipeline,
			@NonNull GlTexture2D picture, int location) {
		if (read == 1) {
			pipeline.stretch(picture, history());
			return;
		}
		stretchInto(pipeline, picture, textures[slot(location)][previous]);
	}

	// The texels of the frame completed last, or before it of the one
	// drawn into next, by out variable read; null when one cannot be read.
	@Nullable
	byte[][] read(boolean completed) {
		var texels = new byte[locations.length][];
		for (int slot = 0; slot < locations.length; ++slot) {
			texels[slot] = ShaderState.read(device,
					textures[slot][completed ? previous : current], format);
			if (texels[slot] == null) {
				return null;
			}
		}
		return texels;
	}

	// Puts what read() gave back, mipmaps made again. False when it cannot.
	boolean write(@NonNull byte[][] texels, boolean completed,
			@NonNull TargetFormats formats) {
		for (int slot = 0; slot < locations.length; ++slot) {
			if (!ShaderState.write(device,
					textures[slot][completed ? previous : current],
					texels[slot], format, formats.layout(format),
					formats.type(format))) {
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
		bind(history());
	}

	void clear() {
		bind(framebuffers[current]);
	}

	// After the pass drew into drawn().
	void updateMipmaps() {
		for (int i = 0; mipmaps != 0 && i < locations.length; ++i) {
			if (mipmapped(i)) {
				device.generateMipmap(textures[i][current]);
			}
		}
	}

	// After a reset cleared the history or drew into it.
	void updateHistoryMipmaps() {
		for (int i = 0; mipmaps != 0 && i < locations.length; ++i) {
			if (mipmapped(i)) {
				device.generateMipmap(textures[i][previous]);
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
			device.deleteFramebuffer(framebuffers[i]);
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
			framebuffers[i].invalidate();
			for (var slot : textures) {
				slot[i].invalidate();
			}
		}
	}

	private void bind(@NonNull GlFramebuffer framebuffer) {
		device.bindFramebuffer(framebuffer);
		device.setViewport(0, 0, size.width(), size.height());
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
	}
}
