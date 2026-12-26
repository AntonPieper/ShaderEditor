package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.CompiledSource;
import de.markusfisch.android.shadereditor.project.HostDirective.Draw;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.RenderPlan;
import de.markusfisch.android.shadereditor.project.VertexOutputs;

// GL thread. The look at the vertex shader of one pass, while it is shown:
// its text linked a second time with an empty fragment shader, so that
// transform feedback writes what it hands on into a buffer, one record a
// vertex in GL's order; the facts and the net come from that buffer. The
// pass draws as ever. Nothing of this exists while nobody looks.
final class VertexLook {
	// The most that is captured: its bytes, and vertices, as the net's
	// lines take 24 bytes a vertex on top.
	static final int MAX_BYTES = 32 << 20;
	static final int MAX_VERTICES = 1 << 20;
	private static final long READ_NS = 1000000000L;
	private static final Pattern VERSION =
			Pattern.compile("#\\s*version\\s+(\\d+)");

	@NonNull
	private final GlDevice device;
	@NonNull
	private final ProjectPath file;
	@NonNull
	private final Draw draw;
	@Nullable
	private PlanPass capture;
	private List<VertexOutputs.Out> outs = List.of();
	private final List<String> hidden = new ArrayList<>();
	private int stride;
	private int records;
	private int buffer;
	@Nullable
	private VertexNet net;
	@Nullable
	private VertexFacts facts;
	// Whether the first capture was asked whether GL took it.
	private boolean checked;
	// Whether the buffer holds a capture, and one not read yet.
	private boolean held;
	private boolean unread;
	// Whether a refusal was told.
	private boolean told;
	private long readAt;
	private int chosen = -1;

	// Says in facts() where it cannot be made.
	VertexLook(
			@NonNull GlDevice device,
			@NonNull RenderPlan plan,
			int pass,
			int glesVersion,
			@NonNull List<Tuning> tunings,
			@NonNull TargetFormats formats) {
		this.device = device;
		var vertex = plan.programs().get(plan.passes().get(pass).program())
				.vertex();
		file = vertex.file();
		draw = plan.passes().get(pass).draw();
		if (!make(plan, pass, glesVersion, tunings, formats)) {
			refuse();
		}
	}

	private void refuse() {
		release();
		facts = VertexFacts.refusal(file);
	}

	private boolean make(@NonNull RenderPlan plan, int pass, int glesVersion,
			@NonNull List<Tuning> tunings, @NonNull TargetFormats formats) {
		var errors = new ArrayList<ProjectDiagnostic>();
		var source = PlanSource.of(plan.programs().get(
				plan.passes().get(pass).program()), CompiledSource.language(
				glesVersion, device.minorVersion()), tunings, null, errors);
		if (source == null) {
			return false;
		}
		var listed = VertexOutputs.of(source.vertex());
		hidden.addAll(listed.hidden());
		var taken = new ArrayList<VertexOutputs.Out>();
		for (var out : listed.outs()) {
			if (stride + out.size() > device.getMaxCapturedComponents()) {
				hidden.add(out.name());
			} else {
				taken.add(out);
				stride += out.size();
			}
		}
		outs = taken;
		var names = new String[outs.size()];
		for (int i = 0; i < names.length; ++i) {
			names[i] = outs.get(i).name();
		}
		Matcher version = VERSION.matcher(source.vertex());
		var nothing = "#version " + (version.find() ? version.group(1) : "300") +
				" es\nvoid main() {}\n";
		var built = device.createCaptureProgram(source.vertex(),
				source.vertexSourceMap(), nothing, names);
		if (built.getProgram() == null) {
			return false;
		}
		capture = PlanPass.capture(device, plan, pass, built.getProgram(),
				source);
		if (capture.createSamplers() != null) {
			return false;
		}
		capture.applyTuning(tunings);
		records = (int) Math.min(Math.min(
				(long) draw.vertices() * draw.copies(), MAX_VERTICES),
				MAX_BYTES / (stride * 4));
		if (records > draw.vertices()) {
			// Whole copies only.
			records -= records % draw.vertices();
		}
		device.clearErrors();
		buffer = device.createBuffer(records * stride * 4);
		if (device.takeError("glBufferData") != null) {
			return false;
		}
		net = new VertexNet(device, draw, records, buffer, stride,
				pointSizeAt(), formats);
		return net.isMade();
	}

	// The offset of gl_PointSize in a record, or -1.
	private int pointSizeAt() {
		return outs.size() > 1 && outs.get(1).name().equals("gl_PointSize")
				? 4 : -1;
	}

	// Null when there is nothing to capture with.
	@Nullable
	PlanPass program() {
		return isRefused() ? null : capture;
	}

	@NonNull
	Map<String, GlUniform> uniforms() {
		return capture.uniforms;
	}

	void applyTuning(@NonNull List<Tuning> tunings) {
		if (capture != null) {
			capture.applyTuning(tunings);
		}
	}

	// With capture's inputs bound and its uniforms written, under the
	// framebuffer of the pass, which reads nothing of its own inputs.
	void capture() {
		if (!checked) {
			device.clearErrors();
		}
		// Whole copies, so gl_InstanceID stays the same; else a part of one.
		device.capture(buffer, Math.min(records, draw.vertices()),
				Math.max(1, records / draw.vertices()));
		// Once: a refusal leaves the buffer as it was without a word.
		if (!checked && device.takeError("glDrawArraysInstanced") != null) {
			// Its objects go with the look: this pass is still bound.
			facts = VertexFacts.refusal(file);
			return;
		}
		checked = true;
		held = unread = true;
	}

	// The net over the whole screen; width is the pass's, whose pixels its
	// points are of.
	void show(int surfaceWidth, int surfaceHeight, int width) {
		// Refused, the picture stays.
		if (net != null && !isRefused()) {
			device.bindFramebuffer(null);
			net.draw(surfaceWidth, surfaceHeight, width, held);
		}
	}

	private boolean isRefused() {
		return facts != null && facts.refused();
	}

	// What to tell a watcher now, or null for nothing new: facts are read
	// at most once a second, but at once for a newly chosen vertex and when
	// no frame follows. all: tell what there is, new or not.
	@Nullable
	VertexFacts facts(long now, int chosen, boolean last, boolean all) {
		if (held && (facts == null || chosen != this.chosen ||
				unread && (last || now - readAt >= READ_NS))) {
			this.chosen = chosen;
			unread = false;
			readAt = now;
			facts = read(chosen);
			return facts;
		}
		if (isRefused() && !told) {
			told = true;
			return facts;
		}
		return all ? facts : null;
	}

	@Nullable
	private VertexFacts read(int chosen) {
		var bytes = device.mapCopy(buffer, records * stride * 4);
		if (bytes == null) {
			device.unmapCopy();
			return VertexFacts.refusal(file);
		}
		var floats = bytes.order(ByteOrder.nativeOrder()).asFloatBuffer();
		var result = facts(floats, file, draw, records, stride, outs, hidden,
				net != null && net.countsOverlaps(), chosen);
		device.unmapCopy();
		return result;
	}

	@NonNull
	static VertexFacts facts(
			@NonNull FloatBuffer data,
			@NonNull ProjectPath file,
			@NonNull Draw draw,
			int records,
			int stride,
			@NonNull List<VertexOutputs.Out> outs,
			@NonNull List<String> hidden,
			boolean overlaps,
			int chosen) {
		// Which components are floats: the others cannot be NaN.
		var isFloat = new boolean[stride];
		int at = 0;
		for (var out : outs) {
			boolean whole = out.type().startsWith("i") ||
					out.type().startsWith("u");
			for (int i = 0; i < out.size(); ++i) {
				isFloat[at++] = !whole;
			}
		}
		var count = new int[4];
		var first = new int[]{-1, -1, -1, -1};
		boolean onePlace = true;
		float x0 = data.get(0), y0 = data.get(1), z0 = data.get(2),
				w0 = data.get(3);
		for (int i = 0, a = 0; i < records; ++i, a += stride) {
			boolean bad = false;
			for (int k = 0; k < stride && !bad; ++k) {
				if (isFloat[k]) {
					float v = data.get(a + k);
					bad = Float.isNaN(v) || Float.isInfinite(v);
				}
			}
			float x = data.get(a), y = data.get(a + 1), z = data.get(a + 2),
					w = data.get(a + 3);
			onePlace &= x == x0 && y == y0 && z == z0 && w == w0;
			int kind = bad ? 0 : w <= 0 ? 1 : Math.abs(z) > w ? 2
					: Math.abs(x) > w || Math.abs(y) > w ? 3 : -1;
			if (kind >= 0 && count[kind]++ == 0) {
				first[kind] = i;
			}
		}
		VertexFacts.Vertex vertex = null;
		if (chosen >= 0 && chosen < records) {
			var values = new ArrayList<VertexFacts.Value>();
			int a = chosen * stride;
			for (var out : outs) {
				var read = new double[out.size()];
				for (int i = 0; i < read.length; ++i, ++a) {
					int bits = Float.floatToRawIntBits(data.get(a));
					read[i] = out.type().startsWith("u")
							? bits & 0xffffffffL
							: out.type().startsWith("i")
									? bits
									: Float.intBitsToFloat(bits);
				}
				values.add(new VertexFacts.Value(out.name(), out.type(), read));
			}
			vertex = new VertexFacts.Vertex(chosen, values);
		}
		return new VertexFacts(file, false, draw.vertices(), draw.copies(),
				records, count[0], count[1], count[2], count[3], first,
				onePlace, overlaps, List.copyOf(hidden), vertex);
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
		held = unread = false;
	}

	// After the context was lost with its objects.
	void discard() {
		if (capture != null) {
			capture.discard();
			capture = null;
		}
		net = null;
		buffer = 0;
		held = unread = false;
	}
}
