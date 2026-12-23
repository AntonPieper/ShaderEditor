// Every material, and all that makes one different from another.
//
// To add one: give it a number, and a case below. The numbers 1 to 36 are
// the toolbox, six to a tab in this order; those after 36 only come about.
#include "letters.glsl"

const int AIR = 0;
const int SAND = 1, SALT = 2, SNOW = 3, COAL = 4, GUNPOWDER = 5, THERMITE = 6;
const int WATER = 7, OIL = 8, LAVA = 9, ACID = 10, MERCURY = 11, NITRO = 12;
const int FIRE = 13, STEAM = 14, SMOKE = 15, METHANE = 16, HYDROGEN = 17, FROST = 18;
const int STONE = 19, GLASS = 20, METAL = 21, WOOD = 22, ICE = 23, TNT = 24;
const int SPARK = 25, BATTERY = 26, LAMP = 27, HEATER = 28, COOLER = 29, FUSE = 30;
const int SEED = 31, PLANT = 32, SPRING = 33, DRAIN = 34, WARM = 35, CHILL = 36;
const int BRINE = 37, MOLTEN = 38, MELT = 39, ASH = 40, GRAVEL = 41, BLAST = 42;
const int EDGE = 63; // what is around the room

const int GAS = 0, LIQUID = 1, POWDER = 2, SOLID = 3;

struct Material {
	ivec4 name[3];
	vec3 colour;
	float glow; // how much light it gives by itself
	int kind;
	float density; // the heavier sinks: air has 20, water 100
	float runny; // how likely it moves in a step
	float conduct, capacity; // heat: how fast it passes, how much it takes
	float wire; // 1 carries a charge
	float hotAt, coldAt; // above and below these it turns
	int hotTo, coldTo; // into these
	float burnAt, spread, fade, flame; // lights at, catches from a flame, burns out, how hot
	int ashes; // what is left of it
	float strength; // breaks it, a share of the strongest pressure; 0 for never
	int shards; // into this
	float corrode; // how fast acid eats it
	float push; // the pressure it makes while it burns
	float start; // how hot it is when it is new
};

// The chances are for one of the 120 steps of react.glsl in a second. Heat
// is in kelvin: ice melts at 273, wood burns at 570, iron melts at 1800.
Material m;

void name(ivec4 a) { m.name[0] = a; }
void name(ivec4 a, ivec4 b) { m.name[0] = a; m.name[1] = b; }
void name(ivec4 a, ivec4 b, ivec4 c) { m.name[0] = a; m.name[1] = b; m.name[2] = c; }
void look(int rgb, float glow) {
	m.colour = vec3(rgb >> 16, rgb >> 8 & 255, rgb & 255) / 255.0;
	m.glow = glow;
}
void body(int kind, float density, float runny) {
	m.kind = kind;
	m.density = density;
	m.runny = runny;
}
void heat(float conduct, float capacity) { m.conduct = conduct; m.capacity = capacity; }
void above(float at, int to) { m.hotAt = at; m.hotTo = to; }
void below(float at, int to) { m.coldAt = at; m.coldTo = to; }
void burns(float at, float spread, float fade, float flame, int ashes) {
	m.burnAt = at;
	m.spread = spread;
	m.fade = fade;
	m.flame = flame;
	m.ashes = ashes;
}
void breaks(float strength, int shards) { m.strength = strength; m.shards = shards; }

Material material(int id) {
	ivec4 no = ivec4(0);
	m = Material(ivec4[3](no, no, no), vec3(0.0), 0.0, SOLID, 255.0, 1.0, 0.05, 1.0, 0.0,
		4080.0, 0.0, id, id, 0.0, 0.0, 0.0, 0.0, AIR, 0.0, AIR, 0.0, 0.0, 293.0);
	switch (id) {
	case AIR: name(ivec4(_A, _i, _r, 0)); look(0x0c181d, 0.0); body(GAS, 20.0, 1.0); heat(0.004, 1.0); break;

	case EDGE: heat(0.0, 1.0); break;

	// Powders
	case SAND: name(ivec4(_S, _a, _n, _d)); look(0xe2b866, 0.0); body(POWDER, 160.0, 0.9); above(1950.0, MELT); break;
	case SALT: name(ivec4(_S, _a, _l, _t)); look(0xe9e4dc, 0.0); body(POWDER, 145.0, 0.9); break;
	case SNOW: name(ivec4(_S, _n, _o, _w)); look(0xdcecf4, 0.0); body(POWDER, 60.0, 0.35); heat(0.04, 2.0); above(276.0, WATER); m.start = 256.0; break;
	case COAL: name(ivec4(_C, _o, _a, _l)); look(0x3b3a41, 0.0); body(POWDER, 120.0, 0.6); burns(700.0, 0.008, 0.0012, 1500.0, ASH); break;
	case GUNPOWDER: name(ivec4(_G, _u, _n, _p), ivec4(_o, _w, _d, _e), ivec4(_r, 0, 0, 0)); look(0x77716c, 0.0); body(POWDER, 130.0, 0.9); burns(450.0, 0.5, 0.15, 1900.0, FIRE); m.push = 0.08; break;
	case THERMITE: name(ivec4(_T, _h, _e, _r), ivec4(_m, _i, _t, _e)); look(0xa3563c, 0.0); body(POWDER, 190.0, 0.9); burns(800.0, 0.1, 0.02, 3400.0, MOLTEN); heat(0.15, 1.0); break;

	// Liquids
	case WATER: name(ivec4(_W, _a, _t, _e), ivec4(_r, 0, 0, 0)); look(0x2f7fc4, 0.0); body(LIQUID, 100.0, 1.0); heat(0.15, 3.0); above(374.0, STEAM); below(271.0, ICE); break;
	case OIL: name(ivec4(_O, _i, _l, 0)); look(0x8a5a2b, 0.0); body(LIQUID, 80.0, 0.7); burns(480.0, 0.06, 0.012, 1400.0, SMOKE); break;
	case LAVA: name(ivec4(_L, _a, _v, _a)); look(0xe5531f, 0.5); body(LIQUID, 200.0, 0.25); heat(0.06, 5.0); below(950.0, GRAVEL); m.start = 1700.0; break;
	case ACID: name(ivec4(_A, _c, _i, _d)); look(0x9ed62f, 0.12); body(LIQUID, 110.0, 1.0); heat(0.1, 2.0); above(400.0, SMOKE); break;
	case MERCURY: name(ivec4(_M, _e, _r, _c), ivec4(_u, _r, _y, 0)); look(0xb4bcc6, 0.0); body(LIQUID, 230.0, 1.0); heat(0.2, 1.0); m.wire = 1.0; break;
	case NITRO: name(ivec4(_N, _i, _t, _r), ivec4(_o, 0, 0, 0)); look(0xd6d27a, 0.0); body(LIQUID, 115.0, 0.8); burns(430.0, 1.0, 1.0, 3000.0, BLAST); breaks(0.06, BLAST); break;

	// Gases
	case FIRE: name(ivec4(_F, _i, _r, _e)); look(0xff8a2b, 1.0); body(GAS, 8.0, 1.0); heat(0.05, 1.0); m.start = 1500.0; break;
	case STEAM: name(ivec4(_S, _t, _e, _a), ivec4(_m, 0, 0, 0)); look(0xa9c6d4, 0.0); body(GAS, 12.0, 0.7); heat(0.008, 1.0); below(330.0, WATER); m.start = 420.0; m.push = 0.0006; break;
	case SMOKE: name(ivec4(_S, _m, _o, _k), ivec4(_e, 0, 0, 0)); look(0x6d6a72, 0.0); body(GAS, 15.0, 0.6); m.start = 400.0; break;
	case METHANE: name(ivec4(_M, _e, _t, _h), ivec4(_a, _n, _e, 0)); look(0x9c86c9, 0.0); body(GAS, 17.0, 0.7); burns(800.0, 0.5, 0.2, 1800.0, FIRE); m.push = 0.012; break;
	case HYDROGEN: name(ivec4(_H, _y, _d, _r), ivec4(_o, _g, _e, _n)); look(0xd58fa8, 0.0); body(GAS, 3.0, 1.0); burns(750.0, 1.0, 0.5, 2300.0, STEAM); m.push = 0.05; break;
	case FROST: name(ivec4(_F, _r, _o, _s), ivec4(_t, 0, 0, 0)); look(0x8fe3ea, 0.0); body(GAS, 34.0, 0.8); heat(0.15, 5.0); above(245.0, AIR); m.start = 70.0; break;

	// Solids
	case STONE: name(ivec4(_S, _t, _o, _n), ivec4(_e, 0, 0, 0)); look(0x6f7a80, 0.0); heat(0.04, 2.0); above(1600.0, LAVA); breaks(0.2, GRAVEL); m.corrode = 0.01; break;
	case GLASS: name(ivec4(_G, _l, _a, _s), ivec4(_s, 0, 0, 0)); look(0x8fc3c0, 0.0); heat(0.12, 1.0); above(1700.0, MELT); breaks(0.12, SAND); break;
	case METAL: name(ivec4(_M, _e, _t, _a), ivec4(_l, 0, 0, 0)); look(0x9a8f86, 0.0); heat(0.23, 1.0); m.wire = 1.0; above(1800.0, MOLTEN); m.corrode = 0.02; break;
	case WOOD: name(ivec4(_W, _o, _o, _d)); look(0x9b6a3f, 0.0); heat(0.02, 1.0); burns(570.0, 0.02, 0.004, 1300.0, ASH); breaks(0.15, ASH); m.corrode = 0.05; break;
	case ICE: name(ivec4(_I, _c, _e, 0)); look(0xa6d8ee, 0.0); heat(0.08, 3.0); above(276.0, WATER); breaks(0.12, SNOW); m.start = 240.0; break;
	case TNT: name(ivec4(_T, _N, _T, 0)); look(0xc4413a, 0.0); burns(520.0, 1.0, 1.0, 3000.0, BLAST); breaks(0.2, BLAST); break;

	// Power
	case SPARK: name(ivec4(_S, _p, _a, _r), ivec4(_k, 0, 0, 0)); look(0xffe27a, 1.0); body(GAS, 21.0, 1.0); m.start = 900.0; break;
	case BATTERY: name(ivec4(_B, _a, _t, _t), ivec4(_e, _r, _y, 0)); look(0x5d9c59, 0.0); m.wire = 1.0; break;
	case LAMP: name(ivec4(_L, _a, _m, _p)); look(0xcdb98a, 0.0); m.wire = 1.0; breaks(0.12, SAND); break;
	case HEATER: name(ivec4(_H, _e, _a, _t), ivec4(_e, _r, 0, 0)); look(0x8d4a3e, 0.0); heat(0.2, 1.0); m.wire = 1.0; break;
	case COOLER: name(ivec4(_C, _o, _o, _l), ivec4(_e, _r, 0, 0)); look(0x47709c, 0.0); heat(0.2, 1.0); m.wire = 1.0; break;
	case FUSE: name(ivec4(_F, _u, _s, _e)); look(0xb99b78, 0.0); burns(480.0, 0.12, 0.004, 1100.0, ASH); break;

	// Extras
	case SEED: name(ivec4(_S, _e, _e, _d)); look(0xc7a86b, 0.0); body(POWDER, 105.0, 0.9); burns(520.0, 0.05, 0.01, 1200.0, ASH); break;
	case PLANT: name(ivec4(_P, _l, _a, _n), ivec4(_t, 0, 0, 0)); look(0x4f9e4b, 0.0); heat(0.03, 2.0); burns(520.0, 0.03, 0.012, 1200.0, ASH); breaks(0.12, SEED); m.corrode = 0.08; break;
	case SPRING: name(ivec4(_S, _p, _r, _i), ivec4(_n, _g, 0, 0)); look(0xd9cfc0, 0.0); heat(0.0, 1.0); break;
	case DRAIN: name(ivec4(_D, _r, _a, _i), ivec4(_n, 0, 0, 0)); look(0x2a2430, 0.0); heat(0.0, 1.0); break;
	case WARM: name(ivec4(_W, _a, _r, _m)); look(0xf0793a, 0.0); break;
	case CHILL: name(ivec4(_C, _h, _i, _l), ivec4(_l, 0, 0, 0)); look(0x58b4e6, 0.0); break;

	// What only comes about
	case BRINE: name(ivec4(_B, _r, _i, _n), ivec4(_e, 0, 0, 0)); look(0x4c93b5, 0.0); body(LIQUID, 106.0, 1.0); heat(0.15, 3.0); m.wire = 1.0; above(380.0, STEAM); below(252.0, ICE); break;
	case MOLTEN: name(ivec4(_M, _o, _l, _t), ivec4(_e, _n, 0, 0)); look(0xd8703a, 0.3); body(LIQUID, 220.0, 0.5); heat(0.1, 3.0); m.wire = 1.0; below(1700.0, METAL); m.start = 2600.0; break;
	case MELT: name(ivec4(_M, _e, _l, _t)); look(0xe0a060, 0.2); body(LIQUID, 170.0, 0.2); below(1400.0, GLASS); m.start = 1950.0; break;
	case ASH: name(ivec4(_A, _s, _h, 0)); look(0x9c958f, 0.0); body(POWDER, 70.0, 0.4); m.start = 600.0; break;
	case GRAVEL: name(ivec4(_G, _r, _a, _v), ivec4(_e, _l, 0, 0)); look(0x84888a, 0.0); body(POWDER, 180.0, 0.8); above(1600.0, LAVA); m.corrode = 0.02; break;
	case BLAST: name(ivec4(_B, _l, _a, _s), ivec4(_t, 0, 0, 0)); look(0xfff0c0, 1.0); body(GAS, 20.0, 1.0); m.start = 3000.0; m.push = 1.0; break;
	}
	return m;
}
