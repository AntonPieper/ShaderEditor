package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.HostDirective.Mode;
import de.markusfisch.android.shadereditor.project.PreprocessorScan;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.SourceText;
import de.markusfisch.android.shadereditor.project.VertexOutputs;

// GL thread. The look at the vertex shader of one pass, while it is shown:
// its text linked a second time with an empty fragment shader, so that
// transform feedback writes what it hands on into a buffer, one record a
// vertex in GL's order; the facts and the net come from that buffer. The
// pass draws as ever. Nothing of this exists while nobody looks.
final class VertexLook {
	// The most that is captured: the GL thread reads it all for the facts,
	// and stands still meanwhile.
	private static final int MAX_BYTES = 8 << 20;
	private static final int MAX_VERTICES = 1 << 18;
	// The largest copy whose places are handed out to be marked.
	private static final int MAX_COPY = 1024;
	private static final long READ_NS = 1000000000L;

	@NonNull
	private final GlDevice device;
	@NonNull
	private final ProjectPath file;
	@NonNull
	private final Draw draw;
	// Null once the device refused.
	@Nullable
	private PlanPass capture;
	private List<VertexOutputs.Out> outs = new ArrayList<>();
	private final List<String> hidden = new ArrayList<>();
	// Floats of a record.
	private int stride;
	private int records;
	private int buffer;
	private VertexNet net;
	@Nullable
	private VertexFacts facts;
	// Whether the buffer holds a capture, and whether facts are behind.
	private boolean held;
	private boolean unread;
	private long readAt;
	private int chosen = -1;

	// The pass that is looked at for the vertex shader file: the first that
	// has it, or -1.
	static int passOf(@NonNull RenderPlan plan, @NonNull PassSchedule schedule,
			@Nullable ProjectPath file) {
		for (int i = 0; file != null && i < plan.passes().size(); ++i) {
			var vertex = plan.programs().get(plan.passes().get(i).program())
					.vertex();
			if (vertex != null && file.equals(vertex.file()) &&
					schedule.hasTarget(i)) {
				return i;
			}
		}
		return -1;
	}

	// Says in facts() where it cannot be made.
	VertexLook(
			@NonNull GlDevice device,
			@NonNull RenderPlan plan,
			int pass,
			@NonNull List<UniformDef> table,
			int glesVersion,
			@NonNull List<Tuning> tunings) {
		this.device = device;
		var program = plan.programs().get(plan.passes().get(pass).program());
		file = program.vertex().file();
		draw = plan.passes().get(pass).draw();
		var source = PlanSource.of(program, CompiledSource.language(
				glesVersion, device.minorVersion()), tunings, null,
				new ArrayList<>());
		if (source == null || !link(plan, pass, table, source)) {
			refuse();
			return;
		}
		capture.applyTuning(tunings);
		records = Math.min((int) Math.min((long) draw.vertices() *
				draw.copies(), MAX_VERTICES), MAX_BYTES / (stride * 4));
		if (records > draw.vertices()) {
			// Whole copies only.
			records -= records % draw.vertices();
		}
		device.clearErrors();
		buffer = device.createBuffer(records * stride * 4, null);
		net = new VertexNet(device, draw, records, buffer, stride,
				isSized());
		if (device.takeError("glBufferData") != null) {
			refuse();
		}
	}

	private boolean link(@NonNull RenderPlan plan, int pass,
			@NonNull List<UniformDef> table, @NonNull PlanSource source) {
		var listed = VertexOutputs.of(source.vertex());
		hidden.addAll(listed.hidden());
		for (var out : listed.outs()) {
			if (stride + out.size() > device.getMaxCapturedComponents()) {
				hidden.add(out.name());
			} else {
				outs.add(out);
				stride += out.size();
			}
		}
		var program = link(source);
		while (program == null && outs.size() > 1) {
			// One name the driver does not know refuses all, as one that
			// nothing writes yet or that is under an #if only the compiler
			// decides: then those of GL alone, at last the position.
			int kept = isSized() && outs.size() > 2 ? 2 : 1;
			for (var out : outs.subList(kept, outs.size())) {
				hidden.add(out.name());
				stride -= out.size();
			}
			outs = outs.subList(0, kept);
			program = link(source);
		}
		if (program == null) {
			return false;
		}
		capture = PlanPass.capture(device, plan, pass, table, program,
				source);
		return capture.createSamplers() == null;
	}

	private boolean isSized() {
		return outs.size() > 1 && outs.get(1).name().equals("gl_PointSize");
	}

	@Nullable
	private GlProgram link(@NonNull PlanSource source) {
		var names = new String[outs.size()];
		for (int i = 0; i < names.length; ++i) {
			names[i] = outs.get(i).name();
		}
		int version = CompiledSource.version(PreprocessorScan.scan(
				SourceText.lines(source.vertex()), null));
		return device.createCaptureProgram(source.vertex(),
				source.vertexSourceMap(), "#version " + version +
						" es\nvoid main() {}\n", names).getProgram();
	}

	private void refuse() {
		release();
		facts = VertexFacts.refusal(file);
		unread = true;
	}

	void applyTuning(@NonNull List<Tuning> tunings) {
		if (capture != null) {
			capture.applyTuning(tunings);
		}
	}

	// Whether there is nothing left to capture for a first net.
	boolean isHeld() {
		return held || capture == null;
	}

	// Under a framebuffer that holds no input of the pass. Leaves the
	// units and the program for the pass to bind.
	void capture(@NonNull ActiveBuiltins builtins, @NonNull FrameInputs frame,
			@NonNull Map<PlanBindings.Texture, GlTexture> textures,
			@Nullable CameraSource.Binding camera,
			@NonNull Map<RenderPlan.Source, SoundTexture> sounds,
			@NonNull PlanPass.Outputs outputs) {
		if (capture == null) {
			return;
		}
		builtins.write(frame, device, capture);
		capture.bind(textures, camera, sounds, outputs);
		if (!held) {
			device.clearErrors();
		}
		// Whole copies, so gl_InstanceID stays the same; else a part of one.
		device.capture(buffer, Math.min(records, draw.vertices()),
				Math.max(1, records / draw.vertices()));
		capture.unbind();
		// Once: a refusal leaves the buffer as it was without a word.
		if (!held && device.takeError("glDrawArraysInstanced") != null) {
			refuse();
			return;
		}
		held = unread = true;
	}

	// The net over the whole screen; width is the pass's, whose pixels its
	// points are of. Refused, the picture stays.
	void show(int surfaceWidth, int surfaceHeight, int width,
			@NonNull float[] view) {
		if (capture != null) {
			net.draw(surfaceWidth, surfaceHeight, width, held, view);
		}
	}

	// What to tell a watcher now, or null for nothing new: facts are read
	// at most once a second, but at once for a newly chosen vertex and when
	// no frame follows. all: tell what there is, new or not.
	// pick asks for the vertex nearest to {x, y, radiusX, radiusY} in place
	// of chosen; none near chooses none.
	@Nullable
	VertexFacts facts(long now, int chosen, @Nullable float[] pick,
			boolean last, boolean all) {
		if (!(held && (chosen != this.chosen || pick != null)) &&
				!(unread && (last ||
				facts == null || capture == null ||
				now - readAt >= READ_NS))) {
			return all ? facts : null;
		}
		this.chosen = chosen;
		unread = false;
		readAt = now;
		if (capture != null) {
			// A new copy each time: the emulator maps a buffer once.
			int size = records * stride * 4;
			int copy = device.copyBuffer(buffer, size);
			var bytes = device.mapBuffer(copy, size);
			if (bytes != null) {
				bytes.order(ByteOrder.nativeOrder());
				if (pick != null) {
					this.chosen = chosen = nearest(bytes, records, stride,
							pick);
				}
				facts = facts(bytes, file, draw, records, stride, outs, hidden,
						chosen);
				device.unmapBuffer(copy);
			}
			device.deleteReadBuffer(copy);
		}
		return facts;
	}

	// The vertex nearest to pick among those in front of the camera, or -1;
	// of two at one place the later, which lies on top.
	static int nearest(@NonNull ByteBuffer data, int records, int stride,
			@NonNull float[] pick) {
		int best = -1;
		float closest = 1f;
		for (int i = 0; i < records; ++i) {
			int at = i * stride * 4;
			float w = data.getFloat(at + 12);
			if (!(w > 0)) {
				continue;
			}
			float x = (data.getFloat(at) / w - pick[0]) / pick[2];
			float y = (data.getFloat(at + 4) / w - pick[1]) / pick[3];
			float distance = x * x + y * y;
			if (distance <= closest) {
				closest = distance;
				best = i;
			}
		}
		return best;
	}

	// x and y over w of every vertex of the copy of chosen.
	@NonNull
	private static float[] copyOf(@NonNull ByteBuffer data,
			@NonNull Draw draw, int records, int stride, int chosen) {
		int n = draw.vertices();
		if (draw.mode() == Mode.POINTS || n > MAX_COPY) {
			return new float[0];
		}
		int start = chosen - chosen % n;
		var copy = new float[2 * Math.min(n, records - start)];
		for (int i = 0; i < copy.length / 2; ++i) {
			int at = (start + i) * stride * 4;
			float w = data.getFloat(at + 12);
			float x = data.getFloat(at) / w;
			float y = data.getFloat(at + 4) / w;
			boolean drawn = w > 0 && Math.abs(x) <= Float.MAX_VALUE &&
					Math.abs(y) <= Float.MAX_VALUE;
			copy[2 * i] = drawn ? x : Float.NaN;
			copy[2 * i + 1] = drawn ? y : Float.NaN;
		}
		return copy;
	}

	@NonNull
	static VertexFacts facts(
			@NonNull ByteBuffer data,
			@NonNull ProjectPath file,
			@NonNull Draw draw,
			int records,
			int stride,
			@NonNull List<VertexOutputs.Out> outs,
			@NonNull List<String> hidden,
			int chosen) {
		// Which components are floats: the others cannot be NaN.
		var isFloat = new boolean[stride];
		int at = 0;
		for (var out : outs) {
			for (int i = 0; i < out.size(); ++i) {
				isFloat[at++] = !out.isWhole();
			}
		}
		var floats = data.asFloatBuffer();
		var count = new int[4];
		var first = new int[]{-1, -1, -1, -1};
		boolean onePlace = true;
		var v = new float[stride];
		var start = new float[4];
		for (int i = 0; i < records; ++i) {
			floats.get(v);
			boolean bad = false;
			for (int k = 0; k < stride; ++k) {
				bad |= isFloat[k] && !(Math.abs(v[k]) <= Float.MAX_VALUE);
			}
			if (i == 0) {
				System.arraycopy(v, 0, start, 0, 4);
			}
			for (int k = 0; k < 4; ++k) {
				onePlace &= v[k] == start[k];
			}
			float w = v[3];
			int kind = bad ? 0 : w <= 0 ? 1 : Math.abs(v[2]) > w ? 2
					: Math.abs(v[0]) > w || Math.abs(v[1]) > w ? 3 : -1;
			if (kind >= 0 && count[kind]++ == 0) {
				first[kind] = i;
			}
		}
		VertexFacts.Vertex vertex = null;
		if (chosen >= 0 && chosen < records) {
			var values = new ArrayList<VertexFacts.Value>();
			int a = chosen * stride * 4;
			for (var out : outs) {
				var read = new double[out.size()];
				for (int i = 0; i < read.length; ++i, a += 4) {
					read[i] = !out.isWhole() ? data.getFloat(a)
							: out.type().startsWith("u")
									? data.getInt(a) & 0xffffffffL
									: data.getInt(a);
				}
				values.add(new VertexFacts.Value(out.name(), out.type(), read));
			}
			vertex = new VertexFacts.Vertex(chosen, values,
					copyOf(data, draw, records, stride, chosen));
		}
		return new VertexFacts(file, false, draw.vertices(), draw.copies(),
				records, count[0], count[1], count[2], count[3], first,
				onePlace, List.copyOf(hidden), vertex);
	}

	void release() {
		if (capture != null) {
			capture.release();
			capture = null;
		}
		if (net != null) {
			net.release();
			net = null;
		}
		if (buffer != 0) {
			device.deleteBuffer(buffer);
			buffer = 0;
		}
		held = false;
	}

	// After the context was lost with its objects.
	void discard() {
		if (capture != null) {
			capture.discard();
		}
	}
}
