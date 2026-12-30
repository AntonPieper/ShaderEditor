package de.markusfisch.android.shadereditor.opengl;

import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import de.markusfisch.android.shadereditor.project.HostDirective;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.RenderPlan.Sampling;
import de.markusfisch.android.shadereditor.project.Said;

// What a sound reads of the picture. The two are drawn on threads of
// their own, in contexts that share nothing, and neither waits for the
// other. After a frame the picture asks for the texels of the passes the
// sound names, all of one frame together (ReadBack); in a later frame it
// lays them down as bytes. Before a block the sound takes the newest bytes
// into textures of its own.
//
// Bytes and not shared textures: with contexts that share, a slow picture
// held up the sound, and the sound the picture (ENGINE.md).
final class PassCopies {
	// Of all a sound reads in one frame. To map a megabyte cost a phone up
	// to 11 ms a frame, though its fence had passed.
	static final int MOST = 1 << 16;
	// Frames the GPU may be behind; one more is not asked for.
	private static final int UNDER_WAY = 3;

	private record Level(int read, int level, int width, int height,
			int offset) {
	}

	// room: whether the room may be in them, as offer() was told.
	private record Texels(@Nullable ByteBuffer bytes,
			@NonNull List<Level> levels, boolean room) {
	}

	// Of a picture that begins anew.
	private static final Texels NONE = new Texels(null, List.of(), false);

	// What the picture drew into an output of a pass last, or null.
	interface Drawn {
		@Nullable
		GlTexture2D of(int pass, int output);
	}

	@NonNull
	private final GlDevice device;
	@NonNull
	private final RenderPlan plan;
	@NonNull
	private final List<RenderPlan.Drawn> reads;
	@NonNull
	private final TargetFormats formats;
	// Null where the device hands nothing on.
	@Nullable
	private final ReadBack back;
	private volatile boolean wanted;
	private volatile boolean left;
	private volatile List<ProjectDiagnostic> problems = List.of();
	@Nullable
	private volatile Runnable onWanted;
	// The picture's: where the passes read are in the plan that draws, -1
	// where one is gone; what is read of a frame, and which textures were
	// asked for last, with the picture each held.
	@NonNull
	private final int[] passes;
	private List<Level> levels = List.of();
	private long size;
	@NonNull
	private final GlTexture2D[] sources;
	@NonNull
	private final int[] sent;
	// Whether a picture offered so far may have the room in it.
	private boolean room;
	// Whether the frame offered last was asked for.
	private boolean asked;
	// The newest the sound has not taken, and bytes to write into again.
	private final AtomicReference<Texels> newest = new AtomicReference<>();
	private final AtomicReference<ByteBuffer> spare = new AtomicReference<>();
	// The sound's, and whether they hold a picture.
	@NonNull
	private final GlTexture2D[] textures;
	private List<Level> made = List.of();
	private boolean holds;
	private boolean tookRoom;

	PassCopies(@NonNull GlDevice device, @NonNull RenderPlan plan,
			@NonNull TargetFormats formats) {
		this.device = device;
		this.plan = plan;
		this.formats = formats;
		reads = plan.sound().reads();
		sources = new GlTexture2D[reads.size()];
		sent = new int[2 * reads.size()];
		passes = new int[reads.size()];
		for (int i = 0; i < passes.length; ++i) {
			passes[i] = reads.get(i).pass();
		}
		textures = new GlTexture2D[reads.size()];
		back = formats.glesVersion() >= 3 && device.copiesTexels()
				? new ReadBack(device) : null;
		if (back == null) {
			problems = said(ProjectDiagnostic.Severity.WARNING, reads,
					Said.Kind.SOUND_READS_BLACK);
		}
	}

	// At each line of the sound that reads one of those.
	@NonNull
	private List<ProjectDiagnostic> said(
			@NonNull ProjectDiagnostic.Severity severity,
			@NonNull List<RenderPlan.Drawn> which, @NonNull Said.Kind kind,
			@NonNull Object... sizes) {
		var all = new ArrayList<ProjectDiagnostic>();
		for (var input : plan.sound().plan().passes().get(0).inputs()) {
			var source = input.source();
			for (var read : which) {
				if (source.kind() == RenderPlan.Source.Kind.DRAWN &&
						source.pass() == read.pass() &&
						source.output() == read.output()) {
					var values = new ArrayList<Object>(Arrays.asList(sizes));
					values.add(0, source.image().toString());
					all.add(new ProjectDiagnostic(severity,
							Said.of(kind, values.toArray()), input.file(),
							input.line()));
				}
			}
		}
		return all;
	}

	// Before the sound knows it: run on the sound's thread when it begins
	// to want copies, as the picture may rest.
	void setOnWanted(@NonNull Runnable onWanted) {
		this.onWanted = onWanted;
	}

	// The sound's thread. While it is neither heard nor read there are
	// none, and the picture does nothing for it.
	void want(boolean wanted) {
		boolean begins = wanted && !this.wanted;
		this.wanted = wanted;
		var onWanted = this.onWanted;
		if (begins && onWanted != null) {
			onWanted.run();
		}
	}

	// Why it reads nothing: errors, or warnings that it reads black.
	@NonNull
	List<ProjectDiagnostic> problems() {
		return problems;
	}

	// Whether no sound reads them any more.
	boolean isLeft() {
		return left;
	}

	// The picture's thread: another build draws now, for a sound that is not
	// this one. Where a pass is gone, of another format, or without the
	// output, as nobody else reads it, it reads black.
	void follow(@NonNull RenderPlan next, @NonNull PassSchedule schedule,
			@NonNull RenderPlan.Size[] sizes) {
		for (int i = 0; i < passes.length; ++i) {
			passes[i] = -1;
			for (int pass = 0; pass < next.passes().size(); ++pass) {
				if (isSame(reads.get(i), next, pass) &&
						(schedule.locations(pass) >> reads.get(i).output() &
								1) == 1) {
					passes[i] = pass;
				}
			}
		}
		setSizes(sizes);
	}

	private boolean isSame(@NonNull RenderPlan.Drawn read,
			@NonNull RenderPlan next, int pass) {
		var was = plan.passes().get(read.pass());
		var is = next.passes().get(pass);
		var before = plan.programs().get(was.program());
		var now = next.programs().get(is.program());
		return now.file().equals(before.file()) &&
				now.outputs().size() == before.outputs().size() &&
				is.perFrame() == was.perFrame() &&
				is.target().levels() == was.target().levels() &&
				next.format(pass, read.output()) ==
						plan.format(read.pass(), read.output());
	}

	// The picture's thread: its targets, by pass, are others now.
	void setSizes(@NonNull RenderPlan.Size[] sizes) {
		if (back == null) {
			return;
		}
		forget();
		var levels = new ArrayList<Level>();
		long all = 0;
		long most = 0;
		int largest = 0;
		for (int i = 0; i < reads.size(); ++i) {
			var whole = passes[i] < 0 ? null : sizes[passes[i]];
			if (whole == null) {
				continue;
			}
			long before = all;
			for (int level = 0; level < target(i).levels(whole); ++level) {
				int width = Math.max(1, whole.width() >> level);
				int height = Math.max(1, whole.height() >> level);
				levels.add(new Level(i, level, width, height, (int) all));
				all += ReadBack.Part.size(width, height, format(i));
			}
			if (all - before > most) {
				most = all - before;
				largest = i;
			}
		}
		this.levels = levels;
		size = all;
		if (levels.isEmpty() || size > MOST) {
			// It reads none, and not for ever the one before.
			newest.set(NONE);
		}
		problems = size <= MOST ? List.of()
				: said(ProjectDiagnostic.Severity.ERROR,
						reads.subList(largest, largest + 1),
						Said.Kind.SOUND_READS_LARGE, kilobytes(most),
						kilobytes(all), kilobytes(MOST));
	}

	private static long kilobytes(long bytes) {
		return (bytes + 1023) / 1024;
	}

	// The picture's thread, after a frame drew; same: what was offered last,
	// drawn again. False when the sound does not have that frame yet, and it
	// is to be offered again. room: whether the picture may be made of what
	// the microphone or other apps say.
	boolean offer(@NonNull Drawn drawn, boolean same, boolean room) {
		// Before what is under way is laid down.
		this.room |= room;
		if (back == null || levels.isEmpty()) {
			return true;
		} else if (!wanted || !problems.isEmpty()) {
			forget();
			return true;
		}
		collect();
		boolean known = true;
		for (int i = 0; i < sources.length; ++i) {
			if (passes[i] < 0) {
				continue;
			}
			var source = drawn.of(passes[i], reads.get(i).output());
			if (source == null || !source.isValid()) {
				return true;
			}
			sources[i] = source;
			known &= sent[2 * i] == source.getId() &&
					sent[2 * i + 1] == source.picture();
		}
		if (known || same && asked) {
			// Not noted as sent: if something changed within that frame after
			// all, the next one offered finds another picture.
			return back.underWay() == 0;
		}
		asked = false;
		if (back.underWay() < UNDER_WAY && device.copiesTexels()) {
			ask();
			asked = true;
		}
		return false;
	}

	@RequiresApi(Build.VERSION_CODES.N)
	private void ask() {
		var parts = new ArrayList<ReadBack.Part>();
		for (var level : levels) {
			parts.add(new ReadBack.Part(sources[level.read], level.level, 0, 0,
					level.width, level.height, format(level.read)));
		}
		back.ask(parts);
		for (int i = 0; i < sources.length; ++i) {
			if (passes[i] >= 0) {
				sent[2 * i] = sources[i].getId();
				sent[2 * i + 1] = sources[i].picture();
			}
		}
	}

	// The next frame is asked for whatever it holds.
	private void unsend() {
		Arrays.fill(sent, 0);
		asked = false;
	}

	// Lays down the newest that is there.
	private void collect() {
		while (back.isThere()) {
			var bytes = spare.getAndSet(null);
			if (bytes == null || bytes.capacity() < size) {
				bytes = ByteBuffer.allocateDirect((int) size)
						.order(ByteOrder.nativeOrder());
			}
			var mapped = back.map();
			if (mapped != null) {
				bytes.clear();
				bytes.put(mapped);
			}
			var texels = new Texels(bytes, levels, room);
			if (back.done(mapped != null)) {
				texels = newest.getAndSet(texels);
			} else {
				unsend();
			}
			spare.set(texels != null ? texels.bytes : null);
		}
	}

	// What is under way is not taken.
	private void forget() {
		back.drop();
		unsend();
	}

	// The picture begins anew: until its first frame the sound reads black.
	void restart() {
		release();
		newest.set(NONE);
	}

	// The sound keeps what it has.
	void release() {
		if (back != null) {
			forget();
		}
	}

	// After the picture's context was lost with its objects.
	void discard() {
		if (back != null) {
			back.discard();
		}
		newest.set(NONE);
	}

	// The sound's thread, before a block: takes the newest that is there.
	void take(@NonNull GlDevice device) {
		var texels = newest.getAndSet(null);
		if (texels == NONE) {
			holds = false;
		} else if (texels != null) {
			if (texels.levels.equals(made) || make(device, texels.levels)) {
				upload(device, texels);
				holds = true;
				tookRoom |= texels.room;
			}
			spare.set(texels.bytes);
		}
	}

	private void upload(@NonNull GlDevice device, @NonNull Texels texels) {
		for (var level : texels.levels) {
			var format = format(level.read);
			var bytes = texels.bytes.duplicate();
			bytes.position(level.offset);
			device.writeTexels(textures[level.read], level.level, 0, 0,
					level.width, level.height, ShaderState.layout(format),
					ShaderState.type(format),
					bytes.slice().order(ByteOrder.nativeOrder()));
		}
		for (int i = 0; i < textures.length; ++i) {
			if (textures[i] != null && generates(i)) {
				device.updateMipmap(textures[i]);
			}
		}
	}

	// The sound's thread. Whether there is a picture to read, or never
	// will be. One that no longer fits is offered anew.
	boolean hasArrived(@NonNull GlDevice device) {
		take(device);
		return holds || back == null;
	}

	// The sound's thread. Whether anything it was ever given to read may
	// have the room in it.
	boolean tookRoom() {
		return tookRoom;
	}

	// The sound's thread. Null, which reads black, before the first.
	@Nullable
	GlTexture2D get(int pass, int output) {
		for (int i = 0; holds && i < reads.size(); ++i) {
			var read = reads.get(i);
			if (read.pass() == pass && read.output() == output) {
				return textures[i];
			}
		}
		return null;
	}

	// The sound's thread, which reads them no more.
	void leave(@NonNull GlDevice device) {
		wanted = false;
		left = true;
		drop(device);
	}

	private void drop(@NonNull GlDevice device) {
		for (int i = 0; i < textures.length; ++i) {
			device.deleteTexture(textures[i]);
			textures[i] = null;
		}
		made = List.of();
		holds = false;
	}

	// The sound's textures, as large as the passes. False, and the sound
	// reads black, while the device has no room.
	private boolean make(@NonNull GlDevice device,
			@NonNull List<Level> levels) {
		drop(device);
		String problem = null;
		for (var level : levels) {
			if (level.level > 0) {
				continue;
			}
			int i = level.read;
			var format = format(i);
			var texture = textures[i] = device.createTexture2D();
			int count = target(i).levels(
					new RenderPlan.Size(level.width, level.height));
			var refused = count > 1
					? device.allocateLevels(texture, level.width, level.height,
							count, formats.internalFormat(format))
					: device.allocateTexture2D(texture, level.width,
							level.height, formats.internalFormat(format),
							formats.layout(format), formats.type(format));
			problem = problem != null ? problem : refused;
			texture.setWhole(format.whole);
			texture.setMipmaps(count > 1 || generates(i));
			device.applySampling(texture, Sampling.PASS);
		}
		if (problem != null) {
			drop(device);
			return false;
		}
		made = levels;
		return true;
	}

	@NonNull
	private RenderPlan.Target target(int i) {
		return plan.passes().get(reads.get(i).pass()).target();
	}

	private boolean generates(int i) {
		return reads.get(i).mipmaps() && target(i).levels() == 1 &&
				formats.noMipmaps(format(i), 1, 1) == null;
	}

	// Of four channels, as texels are read back: what a shader reads of
	// those a pass has not is in them.
	@NonNull
	private HostDirective.Format format(int i) {
		var format = plan.format(reads.get(i).pass(), reads.get(i).output());
		for (var four : HostDirective.Format.values()) {
			if (four.channels == 4 && four.bits == format.bits &&
					four.whole == format.whole) {
				return four;
			}
		}
		throw new IllegalStateException(format.name());
	}
}
