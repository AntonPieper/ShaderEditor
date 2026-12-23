// How matter moves. The cells are cut into blocks of 2 x 2, and in a step
// the four of a block only change places. All four look at the same four
// and throw the same dice, so they agree on who goes where, and nothing is
// ever made or lost. In the next step the blocks lie one cell further.
// This is called a Margolus neighbourhood.

// Where down is, as long as the sine of the tilt.
vec2 downhill(bool tilts) {
	if (!tilts || dot(gravity, gravity) < 1.0) {
		return vec2(0.0, -1.0);
	}
	vec2 up = gravity.xy / 9.81;
	if (room.z - room.x > room.w - room.y) { // landscape: which edge points up?
		up = (up.x < 0.0 ? -1.0 : 1.0) * vec2(-up.y, up.x);
	}
	return -up;
}

// Does `a`, which lies above, change places with `b`?
bool sinks(vec4 a, vec4 b, float dice) {
	if (isSolid(a) || isSolid(b) || isPowder(a) && isPowder(b) || a.y <= b.y) {
		return false;
	}
	float ease = isGas(a) ? a.z * b.z * min(1.0, 12.0 * (a.y - b.y) + 0.1) // both are gases
		: isGas(b) ? (isLiquid(a) ? 1.0 : a.z) // lava creeps, but it falls like water
		: 0.5 * a.z * b.z;
	return dice < ease;
}

// Does the wind carry `a` into the place of `b`?
bool carried(vec4 a, vec4 b, float dice) {
	return !isSolid(a) && isGas(b) && a.y != b.y && dice > 0.6 * a.y;
}

// A liquid pushes aside gases, lighter liquids and what floats on it.
bool flowsInto(vec4 a, vec4 b) {
	return isGas(b) || !isSolid(b) && b.y < a.y;
}

// Do two that lie side by side change places? A liquid keeps its heading
// (the lowest bit of its shade) until something is in its way; that lets
// it find its level fast. Gases mix.
bool spreads(Cell l, Cell r, vec4 a, vec4 b, float dice) {
	if (isGas(a) && isGas(b)) {
		return l.id != r.id && dice < 0.35;
	}
	float ease = isGas(a) || isGas(b) ? 1.0 : 0.6;
	return isLiquid(a) && flowsInto(a, b) && (l.shade & 1) == 1 && dice < ease * a.z
		|| isLiquid(b) && flowsInto(b, a) && (r.shade & 1) == 0 && dice < ease * b.z;
}

Cell move(ivec2 at, bool tilts) {
	int shift = frame % 3;
	ivec2 origin = (at + shift) / 2 * 2 - shift;
	vec4 dice = roll(origin, frame);
	vec4 luck = roll(origin + 4096, frame);

	// What pulls: the weight, or now and then the wind, as often as it is strong.
	vec2 wind = windOf(texelFetch(air, (origin + 1) * textureSize(air, 0) / textureSize(cells, 0), 0));
	bool blown = dice.x < 4.0 * length(wind) - 0.12;
	vec2 pull = blown ? wind : downhill(tilts);
	vec2 share = abs(pull);
	if (!blown) {
		if (dice.w > 3.0 * (share.x + share.y)) {
			return cellAt(at); // flat on a table nothing falls
		}
		share = max(share - 0.3 * share.yx, 0.0); // a small slant moves no heap
	}
	ivec2 low = dice.y * (share.x + share.y) < share.x
		? ivec2(pull.x < 0.0 ? -1 : 1, 0) : ivec2(0, pull.y < 0.0 ? -1 : 1);
	ivec2 side = ivec2(abs(low.y), abs(low.x));

	// The four: 0 and 1 above, 2 and 3 below them.
	Cell four[4];
	vec4 body[4];
	int me = 0;
	for (int i = 0; i < 4; ++i) {
		ivec2 place = origin + (low * ((i & 2) - 1) + side * ((i & 1) * 2 - 1) + 1) / 2;
		four[i] = cellAt(place);
		body[i] = about(four[i].id, BODY);
		if (place == at) {
			me = i;
		}
	}

	ivec4 from = ivec4(0, 1, 2, 3); // who goes where
	if (blown) {
		if (carried(body[0], body[2], luck.x)) from.xz = from.zx;
		if (carried(body[1], body[3], luck.y)) from.yw = from.wy;
		return four[from[me]];
	}
	bool left = sinks(body[0], body[2], luck.x);
	bool right = sinks(body[1], body[3], luck.y);
	if (left) from.xz = from.zx;
	if (right) from.yw = from.wy;
	if (left || right) {
		return four[from[me]];
	}
	// Nobody could fall: slide off to the side.
	if (dice.z < 0.8) {
		left = !isGas(body[1]) && !isSolid(body[0]) && !isGas(body[3]) && sinks(body[1], body[2], luck.w);
		right = !isGas(body[0]) && !isSolid(body[1]) && !isGas(body[2]) && sinks(body[0], body[3], luck.z);
		if (left && (!right || dice.z < 0.4)) {
			from.yz = from.zy;
			return four[from[me]];
		}
		if (right) {
			from.xw = from.wx;
			return four[from[me]];
		}
	}
	if (spreads(four[0], four[1], body[0], body[1], luck.x)) from.xy = from.yx;
	if (spreads(four[2], four[3], body[2], body[3], luck.y)) from.zw = from.wz;
	Cell cell = four[from[me]];

	// A liquid that heads for something it cannot pass turns round.
	bool isRight = (me & 1) == 1;
	if (from[me] == me && isLiquid(body[me]) && (cell.shade & 1) == (isRight ? 0 : 1) && !flowsInto(body[me], body[me ^ 1])) {
		cell.shade ^= 1;
	}
	return cell;
}
