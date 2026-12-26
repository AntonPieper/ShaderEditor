package de.markusfisch.android.shadereditor.opengl;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

import de.markusfisch.android.shadereditor.project.RenderPlan;

// Which passes drawn in tiles need no draw at all, since a render pass that
// draws nothing still loads and stores its target on some GPUs.
//
// The proof: the group of such a pass is what its mask is made of. Of a
// member drawn in tiles that is its mask only, as its picture stays while no
// tile is busy; of any other all it reads, and the values of its uniforms.
// If no tile of the group was busy and no value changed for more frames than
// it has members, each picture was drawn from pictures that stand, the past
// ones too. The next frame would draw the same from the same: it is left
// out, until a value changes. Whether a tile was busy an occlusion query
// says, some frames late and without waiting for it. Where that cannot be
// said of a pass it has no group and is always drawn.
final class Sleep {
	// Queries in flight for a pass; with none left, a frame is unknown.
	private static final int MOST = 8;

	private record Asked(int query, long frame) {
	}

	@NonNull
	private final GlDevice device;
	// By pass: its group, itself among it, or null.
	@NonNull
	private final int[][] groups;
	@NonNull
	private final boolean[] tiled;
	// By pass that is in a group and not drawn in tiles: its values.
	@NonNull
	private final Values[] values;
	// By pass: the last frame with a busy tile or another value, and up to
	// which it is known that there was none since.
	@NonNull
	private final long[] moved;
	@NonNull
	private final long[] known;
	@NonNull
	private final boolean[] asleep;
	@NonNull
	private final ArrayDeque<Asked>[] asked;
	private final ArrayDeque<Integer> free = new ArrayDeque<>();
	private long frame;

	@SuppressWarnings("unchecked")
	private Sleep(@NonNull GlDevice device, @NonNull int[][] groups,
			@NonNull boolean[] tiled) {
		this.device = device;
		this.groups = groups;
		this.tiled = tiled;
		int count = groups.length;
		values = new Values[count];
		moved = new long[count];
		known = new long[count];
		asleep = new boolean[count];
		asked = new ArrayDeque[count];
		for (var group : groups) {
			for (int pass : group != null ? group : new int[0]) {
				if (tiled[pass]) {
					asked[pass] = new ArrayDeque<>();
				} else {
					values[pass] = new Values();
				}
			}
		}
	}

	// Null when no pass can sleep.
	@Nullable
	static Sleep of(@NonNull GlDevice device,
			@NonNull List<RenderPlan.Pass> plan,
			@NonNull List<PlanPass> passes, @NonNull PassClock[] clocks) {
		int count = plan.size();
		var groups = new int[count][];
		var tiled = new boolean[count];
		boolean any = false;
		for (int i = 0; i < count; ++i) {
			tiled[i] = Tiles.of(plan.get(i)) != null;
		}
		for (int i = 0; i < count; ++i) {
			var state = new int[count];
			if (tiled[i] && plan.get(i).perFrame() &&
					gather(i, plan, passes, clocks, tiled, state)) {
				int size = 0;
				var group = new int[count];
				for (int pass = 0; pass < count; ++pass) {
					if (state[pass] != 0) {
						group[size++] = pass;
					}
				}
				groups[i] = Arrays.copyOf(group, size);
				any = true;
			}
		}
		return any ? new Sleep(device, groups, tiled) : null;
	}

	// Marks what is in the group with pass in state: 1 while what it reads
	// is looked at, 2 after. False when it can have none: a past that goes
	// on without tiles moves by itself.
	private static boolean gather(int pass,
			@NonNull List<RenderPlan.Pass> plan,
			@NonNull List<PlanPass> passes, @NonNull PassClock[] clocks,
			@NonNull boolean[] tiled, @NonNull int[] state) {
		if (state[pass] != 0) {
			return state[pass] == 2 || tiled[pass];
		}
		state[pass] = 1;
		var said = plan.get(pass);
		var linked = passes.get(pass);
		if (said.loop() != null || (tiled[pass]
				? said.target().fps() > 0 || linked.discards
				: clocks[pass] != null || said.target().levels() > 1 ||
						linked.bindings.camera != null ||
						!linked.bindings.sounds.isEmpty())) {
			return false;
		}
		if (tiled[pass]) {
			int mask = Tiles.of(said).source().pass();
			if (!gather(mask, plan, passes, clocks, tiled, state)) {
				return false;
			}
		} else {
			for (var binding : linked.bindings.passes) {
				if (!gather(binding.pass(), plan, passes, clocks, tiled,
						state)) {
					return false;
				}
			}
		}
		state[pass] = 2;
		return true;
	}

	// Whether pass is one whose values are asked for, and which has to
	// keep its picture.
	boolean watches(int pass) {
		return values[pass] != null;
	}

	// What was seen says nothing of what comes: all is drawn anew.
	void wake() {
		Arrays.fill(moved, frame + 1);
	}

	// Before a frame. Between it and decide() the values of each pass that
	// watches() are written into values().
	void begin() {
		++frame;
		for (int pass = 0; pass < asked.length; ++pass) {
			for (var of = asked[pass]; of != null && !of.isEmpty(); ) {
				int drew = device.queryResult(of.peek().query());
				if (drew < 0) {
					break;
				}
				var answer = of.remove();
				free.add(answer.query());
				known[pass] = Math.max(known[pass], answer.frame());
				if (drew > 0) {
					moved[pass] = Math.max(moved[pass], answer.frame());
				}
			}
		}
	}

	@NonNull
	ActiveBuiltins.Output values(int pass) {
		values[pass].begin();
		return values[pass];
	}

	void decide() {
		Arrays.fill(asleep, false);
		for (int pass = 0; pass < values.length; ++pass) {
			if (values[pass] != null && values[pass].changed()) {
				moved[pass] = frame;
			}
		}
		for (var group : groups) {
			if (group == null || !stands(group)) {
				continue;
			}
			for (int pass : group) {
				asleep[pass] = true;
			}
		}
	}

	private boolean stands(@NonNull int[] group) {
		long last = 0;
		long until = frame - 1;
		for (int pass : group) {
			last = Math.max(last, moved[pass]);
			until = tiled[pass] ? Math.min(until, known[pass]) : until;
		}
		return until - last > group.length + 1;
	}

	// Whether pass is not drawn in this frame, where it would draw what is
	// there.
	boolean isAsleep(int pass) {
		if (asleep[pass]) {
			known[pass] = frame;
		}
		return asleep[pass];
	}

	// The same, where nothing is to be drawn.
	boolean sleeps(int pass) {
		return asleep[pass];
	}

	// Around the draw of the tiles of pass, once a frame. True when end()
	// has to follow.
	boolean ask(int pass) {
		if (asked[pass] == null) {
			return false;
		}
		int query = !free.isEmpty() ? free.remove()
				: asked[pass].size() < MOST ? device.createQuery() : 0;
		if (query == 0) {
			moved[pass] = frame;
			return false;
		}
		asked[pass].add(new Asked(query, frame));
		device.beginQuery(query);
		return true;
	}

	void end() {
		device.endQuery();
	}

	// All of pass was drawn.
	void moved(int pass) {
		moved[pass] = frame;
	}

	// With its context.
	void discard() {
		for (var of : asked) {
			if (of != null) {
				of.clear();
			}
		}
		free.clear();
	}

	void release() {
		for (var of : asked) {
			while (of != null && !of.isEmpty()) {
				device.deleteQuery(of.remove().query());
			}
		}
		while (!free.isEmpty()) {
			device.deleteQuery(free.remove());
		}
	}

	// The values of the uniforms of a pass, bit by bit, against those of
	// the frame before.
	private static final class Values implements ActiveBuiltins.Output {
		private int[] bits = new int[16];
		private int size = -1;
		private int at;
		private boolean changed;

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
			setVec2(z, w);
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
			return Lists.LOOK;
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
