package de.markusfisch.android.shadereditor.opengl;

import android.opengl.GLES20;
import android.opengl.GLES30;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.HostDirective.Frame;
import de.markusfisch.android.shadereditor.project.RenderPlan;

// Which passes need no draw, as they would draw what is there (SPEC 7): the
// last two pictures of every file a pass reads, itself among them, are
// equal and no value it or they read changed.
//
// What a frame draws from is the pictures of the passes with a past and the
// values of the uniforms. So once every such picture is equal to the one
// before and no value changed since, every later frame draws the same, bit
// by bit. Whether a picture is equal the GPU says: a program that discards
// where the two are, inside an occlusion query, so nothing is read back.
// What it draws elsewhere goes into a target that nobody reads.
// Its answer comes some frames late and is never waited for.
//
// A pass drawn in tiles that reads what never rests, such as the frame, may
// rest all the same: with no tile busy its picture stays, so it goes by its
// mask alone, and the query round its tiles answers for it.
//
// A pass that reads the clock, the frame, a motion sensor, the camera or a
// sound never rests, and costs nothing here. One with fps= that was told of
// a frame before its own is drawn once more. A pass whose picture never is
// equal is asked less and less often.
final class Rest {
	// The most frames between two looks at pictures that keep moving.
	static final int LONGEST_WAIT = 64;

	private static final String VERTEX = """
			#version 300 es
			in vec2 position;
			void main() {
				gl_Position = vec4(position, 0.0, 1.0);
			}
			""";

	// A query on its way: of a pass.
	private record Asked(int pass, int query) {
	}

	@NonNull
	private final GlDevice device;
	@NonNull
	private final Graph plan;
	// By pass: the passes whose pictures say what it draws.
	@NonNull
	private final int[][] reads;
	// By pass: all it reads and they read, itself too.
	@NonNull
	private final boolean[][] closure;
	// By pass: whether it and all it reads may rest.
	@NonNull
	private final boolean[] can;
	// By pass: it rests only by having no tile busy.
	@NonNull
	private final boolean[] byTiles;
	// By pass: whether it goes on from its own picture, so that only two
	// equal ones say that it stands.
	@NonNull
	private final boolean[] past;
	// By pass with values to watch.
	@NonNull
	private final Values[] values;
	// By pass: it would draw what is there.
	@NonNull
	private final boolean[] still;
	// The window: whom the pictures are asked of, until all have answered,
	// who has drawn and been asked, and who was equal.
	@NonNull
	private final boolean[] member;
	@NonNull
	private final boolean[] asked;
	@NonNull
	private final boolean[] equal;
	@NonNull
	private final boolean[] answered;
	private boolean open;
	private int wait = 1;
	private long quiet;
	private long frame;
	private final ArrayDeque<Asked> flying = new ArrayDeque<>();
	private final ArrayDeque<Integer> free = new ArrayDeque<>();
	// What the pictures are compared into, without a write.
	@Nullable
	private GlTexture2D scratch;
	@Nullable
	private GlFramebuffer scratchBuffer;
	private int scratchWidth;
	private int scratchHeight;
	// By whole numbers or not.
	private final GlProgram[] programs = new GlProgram[2];
	private final boolean[] failed = new boolean[2];
	@NonNull
	private final FullScreenQuad quad;

	// What of a plan this asks.
	record Graph(@NonNull List<PlanPass> passes,
			@NonNull PassSchedule schedule,
			@NonNull RenderPlan.Input[] masks,
			@NonNull PassClock[] clocks) {
	}

	private Rest(@NonNull GlDevice device, @NonNull Graph plan,
			@NonNull FullScreenQuad quad) {
		this.device = device;
		this.plan = plan;
		this.quad = quad;
		int count = plan.passes.size();
		reads = new int[count][];
		closure = new boolean[count][count];
		can = new boolean[count];
		byTiles = new boolean[count];
		past = new boolean[count];
		values = new Values[count];
		still = new boolean[count];
		member = new boolean[count];
		asked = new boolean[count];
		equal = new boolean[count];
		answered = new boolean[count];
		for (int pass = 0; pass < count; ++pass) {
			var mask = plan.masks[pass];
			// No sample is drawn in a busy tile that discards all of it, nor
			// says one turn of a loop what is busy in the next. And a list
			// or a count tells what came since the last draw, be a tile busy
			// or not: a file that reads one has a table of its own.
			byTiles[pass] = mask != null && !mayRest(pass) &&
					!plan.passes.get(pass).discards &&
					plan.passes.get(pass).table == UniformTable.BUILTINS &&
					plan.passes.get(pass).pass.loop() == null;
			var bindings = plan.passes.get(pass).bindings.passes;
			if (byTiles[pass]) {
				reads[pass] = new int[]{mask.source().pass()};
			} else {
				var loop = plan.passes.get(pass).pass.isCounted()
						? plan.passes.get(pass).pass.loop() : null;
				reads[pass] = new int[bindings.size() + (loop != null ? 1 : 0)];
				if (loop != null) {
					// What it draws is by the number of turns too.
					reads[pass][bindings.size()] = loop.count();
				}
				for (int i = 0; i < bindings.size(); ++i) {
					reads[pass][i] = bindings.get(i).pass();
				}
			}
		}
		for (int pass : plan.schedule.frame) {
			gather(pass, closure[pass]);
			past[pass] = byTiles[pass] || plan.schedule.keepsHistory(pass) &&
					plan.schedule.carries(pass);
		}
		for (int pass : plan.schedule.frame) {
			boolean all = true;
			for (int of : plan.schedule.frame) {
				all &= !closure[pass][of] || byTiles[of] || mayRest(of);
			}
			can[pass] = all;
		}
		for (int pass : plan.schedule.frame) {
			if (can[pass] && !byTiles[pass]) {
				values[pass] = new Values(plan.passes.get(pass));
			}
		}
		for (int pass = 0; pass < count; ++pass) {
			still[pass] = true;
		}
		for (int pass : plan.schedule.frame) {
			still[pass] = false;
		}
	}

	// Null where nothing of the plan can rest.
	@Nullable
	static Rest of(@NonNull GlDevice device, @NonNull Graph plan,
			@NonNull FullScreenQuad quad, int glesVersion) {
		if (glesVersion < 3) {
			return null;
		}
		var rest = new Rest(device, plan, quad);
		for (int pass : plan.schedule.frame) {
			if (rest.can[pass]) {
				return rest;
			}
		}
		return null;
	}

	private void gather(int pass, @NonNull boolean[] into) {
		if (into[pass]) {
			return;
		}
		into[pass] = true;
		for (int read : reads[pass]) {
			gather(read, into);
		}
	}

	private boolean mayRest(int pass) {
		var changes = plan.passes.get(pass).changes;
		for (var read : plan.passes.get(pass).bindings.passes) {
			var other = plan.clocks[read.pass()];
			// Between two draws of a file with fps= its picture before is an
			// older one: it becomes another when that file is drawn, also
			// where it draws what is there.
			if (read.frame() == Frame.PREVIOUS && read.pass() != pass &&
					other != null && other.fps > 0) {
				return false;
			}
		}
		return !changes.contains(Change.ALWAYS) &&
				!changes.contains(Change.CLOCK);
	}

	// Whether pass has to keep its picture: what a pass in tiles that may
	// rest reads must not serve another meanwhile, so that it is left out
	// with it.
	boolean keeps(int pass) {
		for (int of : plan.schedule.frame) {
			if (can[of] && plan.masks[of] != null && closure[of][pass]) {
				return true;
			}
		}
		return false;
	}

	// Whether the values of pass are asked for.
	boolean watches(int pass) {
		return values[pass] != null;
	}

	// Nothing seen says anything of what comes: all is drawn anew.
	void wake() {
		// But what no frame draws is what it is.
		Arrays.fill(still, true);
		for (int pass : plan.schedule.frame) {
			still[pass] = false;
		}
		drop();
		wait = 1;
		quiet = frame + 1;
	}

	private void drop() {
		for (var of : flying) {
			device.deleteQuery(of.query);
		}
		flying.clear();
		open = false;
	}

	// Before a frame. Between it and decide() the values of each pass that
	// watches() are written into values().
	void begin() {
		++frame;
		while (!flying.isEmpty()) {
			int drew = device.queryResult(flying.peek().query);
			if (drew < 0) {
				break;
			}
			var answer = flying.remove();
			free.add(answer.query);
			if (open && member[answer.pass]) {
				answered[answer.pass] = true;
				equal[answer.pass] = drew == 0;
			}
		}
		if (open) {
			conclude();
		}
	}

	@NonNull
	ActiveBuiltins.Output values(int pass) {
		values[pass].begin();
		return values[pass];
	}

	void decide() {
		for (int pass : plan.schedule.frame) {
			if (values[pass] != null && values[pass].changed()) {
				changed(pass);
			}
		}
		if (!open && frame - quiet >= wait) {
			open();
		}
	}

	// What reads pass is not what it was.
	void changed(int pass) {
		quiet = frame;
		wait = 1;
		boolean dropped = false;
		for (int of : plan.schedule.frame) {
			if (closure[of][pass]) {
				still[of] = false;
				dropped |= open && member[of];
			}
		}
		if (dropped) {
			drop();
		}
	}

	private void open() {
		Arrays.fill(member, false);
		for (int pass : plan.schedule.frame) {
			if (can[pass] && past[pass] && !still[pass]) {
				member[pass] = open = true;
			}
		}
		Arrays.fill(asked, false);
		Arrays.fill(answered, false);
		Arrays.fill(equal, false);
	}

	// Once every member has answered, those that read only equal pictures
	// rest.
	private void conclude() {
		for (int pass : plan.schedule.frame) {
			if (member[pass] && !answered[pass]) {
				return;
			}
		}
		open = false;
		quiet = frame;
		boolean all = true;
		for (int pass : plan.schedule.frame) {
			if (!member[pass]) {
				continue;
			}
			boolean stands = true;
			for (int of : plan.schedule.frame) {
				// One that its fps= holds may have a change yet to draw.
				stands &= !closure[pass][of] || still[of] ||
						(past[of] ? member[of] && equal[of] : !isHeldByFps(of));
			}
			still[pass] = stands;
			all &= equal[pass];
		}
		wait = all ? 1 : Math.min(LONGEST_WAIT, wait * 2);
	}

	// The texture of pass is a new one, without its picture.
	void lost(int pass) {
		still[pass] = false;
	}

	// Whether pass is not drawn in this frame.
	boolean isStill(int pass) {
		return still[pass];
	}

	// Whether every picture that goes on from the one before stands, so
	// that the next frame draws what is there.
	boolean isStill() {
		for (int pass : plan.schedule.frame) {
			if (past[pass] && !still[pass]) {
				return false;
			}
		}
		return true;
	}

	// After pass was drawn, all turns and runs, before the frame is swapped.
	void drawn(int pass, @NonNull PassTarget target) {
		if (past[pass]) {
			if (!open || !member[pass]) {
				return;
			}
			if (byTiles[pass]) {
				// All of it was drawn, not its tiles: that says nothing.
				answered[pass] |= !asked[pass];
				asked[pass] = true;
			} else if (!asked[pass]) {
				asked[pass] = true;
				compare(pass, target);
			}
		} else if (can[pass] && !still[pass] && (plan.clocks[pass] == null ||
				!plan.clocks[pass].isLate())) {
			// Drawn from what it reads, so it stands once that does.
			boolean stands = true;
			for (int read : reads[pass]) {
				stands &= read == pass || still[read];
			}
			if (stands && isHeldByFps(pass)) {
				// Who reads it was equal while it was held, which says
				// nothing of the picture it has now.
				changed(pass);
			}
			still[pass] = stands;
		}
	}

	private boolean isHeldByFps(int pass) {
		return plan.clocks[pass] != null && plan.clocks[pass].fps > 0;
	}

	// Its loop made no turn in this frame, as in the one before: that is what
	// it drew twice. changed() is told when it makes one.
	void stayed(int pass) {
		if (!past[pass]) {
			boolean stands = can[pass];
			for (int read : reads[pass]) {
				stands &= read == pass || still[read];
			}
			still[pass] = stands;
		} else if (open && member[pass] && !asked[pass]) {
			asked[pass] = answered[pass] = equal[pass] = true;
		}
	}

	// A pass that is drawn once and then stands.
	void stood(int pass) {
		still[pass] |= can[pass] && !past[pass];
	}

	// Around the draw of the tiles of pass, once a frame. True when
	// endTiles() has to follow.
	boolean askTiles(int pass) {
		if (!byTiles[pass] || !open || !member[pass] || asked[pass]) {
			return false;
		}
		asked[pass] = true;
		int query = query();
		if (query == 0) {
			answered[pass] = true;
			return false;
		}
		flying.add(new Asked(pass, query));
		device.beginQuery(query);
		return true;
	}

	void endTiles() {
		device.endQuery();
	}

	private int query() {
		return !free.isEmpty() ? free.remove() : device.createQuery();
	}

	// One query round every out variable and level of pass: any sample
	// drawn says it is not what it was.
	private void compare(int pass, @NonNull PassTarget target) {
		int levels = target.levels();
		int read = target.read();
		var size = target.size();
		var program = new GlProgram[Integer.SIZE];
		for (int at = 0; at < Integer.SIZE; ++at) {
			if ((read & 1 << at) != 0) {
				program[at] = program(target.format(at).whole);
				if (program[at] == null) {
					answered[pass] = true;
					return;
				}
			}
		}
		int query = scratch(size.width(), size.height()) ? query() : 0;
		if (query == 0) {
			answered[pass] = true;
			return;
		}
		device.bindFramebuffer(scratchBuffer);
		device.clear(GLES20.GL_COLOR_BUFFER_BIT);
		device.beginQuery(query);
		for (int at = 0; at < Integer.SIZE; ++at) {
			if ((read & 1 << at) == 0) {
				continue;
			}
			var now = target.drawn(at);
			var was = target.completed(at);
			for (int level = 0; level < levels; ++level) {
				var at0 = size.level(level);
				device.setViewport(0, 0, at0.width(), at0.height());
				int nowUnit = program[at].getTextureUnit("se_now");
				int wasUnit = program[at].getTextureUnit("se_was");
				device.readLevels(nowUnit, now, level, level);
				device.readLevels(wasUnit, was, level, level);
				device.applySampling(nowUnit, now, RenderPlan.Sampling.PASS);
				device.applySampling(wasUnit, was, RenderPlan.Sampling.PASS);
				device.useProgram(program[at]);
				device.draw(quad);
			}
			device.readLevels(0, now, 0, levels - 1);
			device.readLevels(0, was, 0, levels - 1);
		}
		device.endQuery();
		device.bindFramebuffer(null);
		flying.add(new Asked(pass, query));
	}

	@Nullable
	private GlProgram program(boolean whole) {
		int kind = whole ? 1 : 0;
		if (programs[kind] == null && !failed[kind]) {
			String sampler = whole ? "usampler2D" : "sampler2D";
			String now = "texelFetch(se_now, at, 0)";
			String was = "texelFetch(se_was, at, 0)";
			var result = device.createProgram(VERTEX, "#version 300 es\n" +
					"precision highp float;\nprecision highp int;\n" +
					"uniform highp " + sampler + " se_now;\n" +
					"uniform highp " + sampler + " se_was;\n" +
					"out vec4 color;\nvoid main() {\n" +
					"\tivec2 at = ivec2(gl_FragCoord.xy);\n" +
					"\tif (" + (whole ? now + " == " + was
					: "floatBitsToUint(" + now + ") == floatBitsToUint(" +
					was + ")") + ") {\n\t\tdiscard;\n\t}\n" +
					"\tcolor = vec4(1.0);\n}\n", null);
			programs[kind] = result.getProgram();
			failed[kind] = programs[kind] == null;
		}
		return programs[kind];
	}

	// A framebuffer at least this large; false when there is none.
	private boolean scratch(int width, int height) {
		if (scratch != null && width <= scratchWidth &&
				height <= scratchHeight) {
			return true;
		}
		int wide = Math.max(width, scratchWidth);
		int high = Math.max(height, scratchHeight);
		releaseScratch();
		var texture = device.createTexture2D();
		var framebuffer = device.createFramebuffer();
		if (device.allocateTexture2D(texture, wide, high, GLES30.GL_R8,
				GLES30.GL_RED, GLES20.GL_UNSIGNED_BYTE) != null ||
				device.attachColor(framebuffer, texture) != null) {
			device.deleteFramebuffer(framebuffer);
			device.deleteTexture(texture);
			return false;
		}
		scratch = texture;
		scratchBuffer = framebuffer;
		scratchWidth = wide;
		scratchHeight = high;
		return true;
	}

	private void releaseScratch() {
		device.deleteFramebuffer(scratchBuffer);
		device.deleteTexture(scratch);
		scratchBuffer = null;
		scratch = null;
		scratchWidth = scratchHeight = 0;
	}

	// With its context.
	void discard() {
		flying.clear();
		free.clear();
		open = false;
		scratch = null;
		scratchBuffer = null;
		scratchWidth = scratchHeight = 0;
		Arrays.fill(programs, null);
		Arrays.fill(failed, false);
	}

	void release() {
		drop();
		while (!free.isEmpty()) {
			device.deleteQuery(free.remove());
		}
		releaseScratch();
		for (var program : programs) {
			if (program != null) {
				device.deleteProgram(program);
			}
		}
		Arrays.fill(programs, null);
	}

	// The values of the uniforms of a pass, bit by bit, against those of
	// the frame before.
	static final class Values implements ActiveBuiltins.Output {
		private int[] bits = new int[16];
		private int size = -1;
		private int at;
		private boolean changed;
		// Where date is read without its last component, which goes on in
		// every frame (Change.CLOCK_SECOND); else -1.
		private final int date;
		private final Lists lists;
		private int location;

		// Of a single uniform.
		Values(@NonNull Lists lists) {
			this.lists = lists;
			date = -1;
		}

		@NonNull
		int[] bits() {
			return Arrays.copyOf(bits, at);
		}

		private Values(@NonNull PlanPass pass) {
			lists = Lists.LOOK;
			var uniform = pass.program.getUniforms().get("date");
			date = uniform != null && !pass.changes.contains(Change.ALWAYS)
					? uniform.location() : -1;
		}

		@Override
		public void begin() {
			at = 0;
			changed = false;
		}

		private boolean changed() {
			changed |= at != size;
			size = at;
			return changed;
		}

		@Override
		public void setLocation(int location) {
			this.location = location;
			setInt(location);
		}

		@Override
		public void setInt(int value) {
			if (at == bits.length) {
				bits = Arrays.copyOf(bits, at * 2);
			}
			changed |= bits[at] != value;
			bits[at++] = value;
		}

		@Override
		public void setIvec2(int x, int y) {
			setInt(x);
			setInt(y);
		}

		@Override
		public void setFloat(float value) {
			setInt(Float.floatToRawIntBits(value));
		}

		@Override
		public void setVec2(float x, float y) {
			setFloat(x);
			setFloat(y);
		}

		@Override
		public void setVec3(float x, float y, float z) {
			setVec2(x, y);
			setFloat(z);
		}

		@Override
		public void setVec4(float x, float y, float z, float w) {
			setVec2(x, y);
			setVec2(z, location == date ? 0 : w);
		}

		@Override
		public void setVec3Array(@NonNull float[] values, int count) {
			setInt(count);
			for (int i = 0; i < count * 3; ++i) {
				setFloat(values[i]);
			}
		}

		@Override
		public void setVec4Array(@NonNull float[] values, int count) {
			setInt(count);
			for (int i = 0; i < count * 4; ++i) {
				setFloat(values[i]);
			}
		}

		@Override
		public Lists lists() {
			return lists;
		}

		@Override
		public void setMat2(@NonNull float[] values) {
			for (float value : values) {
				setFloat(value);
			}
		}

		@Override
		public void setMat3(@NonNull float[] values) {
			setMat2(values);
		}
	}
}
