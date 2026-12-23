// What a cell holds, and how it fits into the four bytes of a pixel.
#ifndef CELL_GLSL
#define CELL_GLSL

struct Cell {
	int id; // which material: a number of materials.glsl
	int heat; // in kelvin, 0..4095
	int shade; // 0..15, the look of a grain; its lowest bit is where a liquid heads
	int data; // what the material makes of it: a charge, what a spring gives, LIT ...
};

const int LIT = 128; // data of something that burns

Cell unpack(vec4 pixel) {
	ivec4 b = ivec4(pixel * 255.0 + 0.5);
	return Cell(b.r, b.g + (b.b & 15) * 256, b.b >> 4, b.a);
}

vec4 pack(Cell c) {
	return vec4(c.id, c.heat & 255, c.heat >> 8 | c.shade << 4, c.data) / 255.0;
}

// Four dice, 0..1. The same place at the same moment always throws the same.
vec4 roll(ivec2 at, int moment) {
	uint h = uint(at.x) * 0x9e3779b1u ^ uint(at.y) * 0x85ebca6bu ^ uint(moment) * 0xc2b2ae35u;
	h = (h ^ h >> 15) * 0x2c1b3c6du;
	h = (h ^ h >> 12) * 0x297a2d39u;
	h ^= h >> 15;
	uint g = (h ^ h >> 14) * 0x68e31da5u;
	g ^= g >> 13;
	return vec4(h & 65535u, h >> 16, g & 65535u, g >> 16) / 65536.0;
}

#endif
