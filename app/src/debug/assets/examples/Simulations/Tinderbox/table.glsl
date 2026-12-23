// Looking into table.frag. Whoever includes this declares `table` first.
const int LOOK = 0; // colour, glow
const int BODY = 1; // kind / 3, density / 255, runny
const int HEAT = 2; // conduct, capacity / 8, wire, spread
const int TURN = 3; // hotAt / HOT, hotTo / 255, coldAt / HOT, coldTo / 255
const int BURN = 4; // burnAt / HOT, root of fade, flame / HOT, ashes / 255
const int BREAK = 5; // strength, shards / 255, corrode, root of push
const int START = 6; // start / HOT

const float HOT = 4080.0; // kelvin at 1.0

vec4 about(int id, int row) {
	return texelFetch(table, ivec2(id, row), 0);
}

int whole(float byte) {
	return int(byte * 255.0 + 0.5);
}

bool isSolid(vec4 body) {
	return body.x > 0.9;
}

bool isPowder(vec4 body) {
	return body.x > 0.5 && body.x < 0.9;
}

bool isLiquid(vec4 body) {
	return body.x > 0.2 && body.x < 0.5;
}

bool isGas(vec4 body) {
	return body.x < 0.2;
}

// A gas that is drawn as a haze.
bool isHaze(int id) {
	return isGas(about(id, BODY)) && about(id, LOOK).w == 0.0 && id != 0; // 0 is the air
}
