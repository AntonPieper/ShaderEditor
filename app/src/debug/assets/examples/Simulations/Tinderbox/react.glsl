// What a cell becomes: heat, fire, breaking, charges, growing. Each cell
// looks at its four neighbours and changes only itself.

const ivec2 NEXT[4] = ivec2[4](ivec2(0, -1), ivec2(-1, 0), ivec2(1, 0), ivec2(0, 1));

// The number of a fresh charge in a wire; it counts down to 0, and only
// then the wire takes the next. So a charge runs on and never back.
int charge(int id) {
	return id == LAMP ? 60 : 6;
}

// What a cell sees around it.
struct Around {
	float warmth; // what flows in, in kelvin
	float flames; // how many neighbours burn
	float fuel; // and how many of them feed a flame
	int spring; // what a spring beside it gives
	int root; // the most strength of a plant beside it
	int guest; // something loose, for a spring to take
	bool wet, soil, salt, plant, acid, drain, charged;
};

Around lookAround(ivec2 at, Cell c) {
	Around a = Around(0.0, 0.0, 0.0, 0, 0, 0, false, false, false, false, false, false, false);
	float conduct = about(c.id, HEAT).x;
	for (int i = 0; i < 4; ++i) {
		Cell b = cellAt(at + NEXT[i]);
		vec4 heat = about(b.id, HEAT);
		a.warmth += min(conduct, heat.x) * float(b.heat - c.heat);
		if (b.data >= LIT) {
			a.fuel += 1.0;
			a.flames += 1.0;
		}
		// Every 20th of a second a battery gives a charge.
		if (heat.z > 0.0 && b.id != BATTERY && b.data == charge(b.id) || b.id == BATTERY && frame / 3 % 10 == 0) {
			a.charged = true;
		}
		switch (b.id) {
		case FIRE: case BLAST: a.flames += 1.0; break;
		case SPARK: a.flames += 1.0; a.charged = true; break;
		case WATER: a.wet = true; break;
		case BRINE: a.wet = true; break;
		case SALT: a.salt = true; break;
		case ACID: a.acid = true; break;
		case DRAIN: a.drain = true; break;
		case SPRING: a.spring = max(a.spring, b.data); break;
		case PLANT:
			a.plant = true;
			// Up is easy, down hardly.
			if (b.data < LIT && (i == 0 || (b.shade & 3) == i)) a.root = max(a.root, b.data);
			break;
		case SAND: case ASH: case GRAVEL: a.soil = a.soil || i == 0; break;
		}
		if (b.id != AIR && b.id != FIRE && b.id < SPARK || b.id > CHILL && b.id < BLAST) {
			if (!isSolid(about(b.id, BODY))) a.guest = b.id;
		}
	}
	return a;
}

// Turn into something else and stay as hot, or as hot as it is by nature
// if that is hotter.
Cell turned(Cell c, int id, float luck) {
	Cell next = fresh(id, luck);
	next.heat = max(c.heat, id == AIR || id == SMOKE ? 0 : next.heat);
	return next;
}

Cell react(ivec2 at) {
	Cell c = cellAt(at);
	vec4 dice = roll(at, frame), luck = roll(at + 4096, frame);
	vec4 body = about(c.id, BODY), heat = about(c.id, HEAT), turn = about(c.id, TURN), burn = about(c.id, BURN);
	Around a = lookAround(at, c);

	// Heat flows to where there is less. What a kelvin is split into the
	// dice decide, so that a small flow counts too.
	c.heat = clamp(int(float(c.heat) + a.warmth / (heat.y * 8.0) + dice.w), 0, 4095);

	if (a.drain && !isSolid(body)) {
		return fresh(AIR, 0.0);
	}
	if (float(c.heat) > turn.x * HOT) {
		if (dice.x < 0.1) {
			return turned(c, c.id == BRINE && luck.y < 0.3 ? SALT : whole(turn.y), luck.x);
		}
		c.heat = int(turn.x * HOT) + 1; // boiling takes heat
	}
	if (float(c.heat) < turn.z * HOT && dice.x < 0.1) {
		Cell next = fresh(whole(turn.w), luck.x);
		next.heat = c.heat;
		return next;
	}

	vec4 stress = about(c.id, BREAK);
	if (stress.x > 0.0) {
		// Inside a wall there is no air: ask where it is thin.
		ivec2 from = at + ivec2(luck.xy * 9.0) - 4;
		vec4 there = texelFetch(air, clamp(from, room.xy, room.zw - 1) * textureSize(air, 0) / textureSize(cells, 0), 0);
		if (there != vec4(0.0) && pressureOf(there) > STORM * stress.x * (0.7 + luck.z)) {
			return turned(c, whole(stress.y), luck.w);
		}
	}
	if (a.acid && luck.z < stress.z) {
		return fresh(c.id == METAL ? HYDROGEN : AIR, luck.x);
	}

	if (burn.x > 0.0) {
		float fade = burn.y * burn.y;
		if (c.data < LIT) {
			if (float(c.heat) > burn.x * HOT || a.charged || a.flames > 0.0 && luck.x < heat.w * a.flames) {
				c.data = LIT;
			}
		} else if (a.wet && luck.x < 0.2) {
			c.data = 0;
			c.heat = min(c.heat, 350);
		} else if (luck.y < fade) {
			Cell left = turned(c, whole(burn.w), luck.z);
			return left;
		} else {
			c.heat += int(0.08 * (burn.z * HOT - float(c.heat)));
		}
		if (c.data >= LIT) {
			return c;
		}
	}

	if (heat.z > 0.0 && c.id != BATTERY) {
		bool takes = a.charged && c.data <= (c.id == LAMP ? 30 : 0);
		c.data = takes ? charge(c.id) : max(c.data - 1, 0);
		if (takes && c.id == HEATER) c.heat = min(c.heat + 60, max(c.heat, 900));
		if (takes && c.id == COOLER) c.heat = max(c.heat - 60, min(c.heat, 90));
	}

	switch (c.id) {
	case AIR:
		c.heat += int(0.004 * float(293 - c.heat) + sign(float(293 - c.heat)) * dice.x);
		if (a.spring > 0 && dice.y < 0.05) return fresh(a.spring, luck.x);
		if (luck.x < 0.2 * a.fuel) return fresh(FIRE, luck.y);
		if (a.root > 1 && luck.z < 0.03) return Cell(PLANT, 293, int(luck.w * 16.0), a.root - 1);
		break;
	case FIRE:
		if (a.wet || c.heat < 650 || luck.x < 0.055) return turned(c, luck.y < 0.12 ? SMOKE : AIR, luck.z);
		break;
	case SMOKE:
		if (luck.x < 0.004) return turned(c, AIR, 0.0);
		break;
	case BLAST:
		if (luck.x < 0.05) return turned(c, luck.y < 0.5 ? FIRE : SMOKE, luck.z);
		break;
	case SPARK:
		if (luck.x < 0.1) return fresh(AIR, 0.0);
		break;
	case WATER:
		if (a.salt && luck.x < 0.04) return turned(c, BRINE, luck.y);
		if (a.plant && luck.x < 0.002) return fresh(AIR, 0.0); // it was drunk
		break;
	case SALT:
		if (a.wet && luck.x < 0.04) return turned(c, BRINE, luck.y);
		break;
	case BRINE:
		if (c.data == charge(BRINE) && luck.x < 0.02) return fresh(HYDROGEN, luck.y);
		break;
	case ACID:
		for (int i = 0; i < 4; ++i) {
			if (luck.x < about(cellAt(at + NEXT[i]).id, BREAK).z) return fresh(AIR, 0.0);
		}
		break;
	case PLANT:
		if (a.wet && luck.x < 0.05) c.data = 14;
		else if (c.data > 1 && luck.x < 0.02) c.data = 1; // it has done growing
		break;
	case SEED:
		if (a.wet && luck.x < 0.02 || a.soil && luck.x < 0.003) return Cell(PLANT, c.heat, c.shade, 18);
		break;
	case SPRING:
		if (c.data == 0) c.data = a.spring > 0 ? a.spring : a.guest;
		break;
	}
	return c;
}
