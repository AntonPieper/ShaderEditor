// Rows of houses with windows that know what time it is. `hour` is 0..24
// everywhere. Needs <noise/noise.glsl>.

// A lamp behind a window.
#pragma se control "Lamp colour"
const vec3 LIT = vec3(1.0, 0.72, 0.38);
// The share of the windows that stay lit all night.
#pragma se control "Night owls" min=0.0 max=0.5
const float OWLS = 0.06;

// 1 while the light in a window is on; `id` is any number of its own.
float lamp(vec2 id, float hour) {
	if (hash21(id + 3.0) < OWLS) {
		return hour < 7.5 || hour > 17.0 ? 1.0 : 0.0;
	}
	// On between 16:30 and 21, off between 20 and 2; nobody home in a third.
	float on = 16.5 + 4.5 * hash21(id + 11.0);
	float off = 20.0 + 6.0 * hash21(id + 29.0);
	float now = hour < 6.0 ? hour + 24.0 : hour;
	float evening = step(on, now) * step(now, off);
	float early = 5.0 + 2.0 * hash21(id + 41.0);
	float morning = step(early, hour) * step(hour, 8.2) * step(0.75, hash21(id + 47.0));
	return max(evening, morning) * step(0.35, hash21(id + 53.0));
}

// One row of houses: the colour, and in alpha 1 where a house is. `wide` is the width of a house,
// `high` the height of the tallest; `haze` is the air in front, 0..1.
vec4 row(vec2 p, float seed, float wide, float high, float haze,
		vec3 wall, vec3 air, float hour, float px) {
	if (p.y > 1.25 * high) { // over the highest mast
		return vec4(0.0);
	}
	// The borders between the houses are pushed about, so widths differ.
	float x = p.x / wide + 100.0;
	float n = floor(x);
	n -= step(x, n + 0.5 * hash21(vec2(n, seed)));
	float left = n + 0.5 * hash21(vec2(n, seed));
	float right = n + 1.0 + 0.5 * hash21(vec2(n + 1.0, seed));
	float w = (right - left) * wide;
	float u = (x - left) * wide; // from the left wall of this house
	float mid = u - 0.5 * w;

	// Tallest near the middle of the picture, as a town has a centre.
	float at = (0.5 * (left + right) - 100.0) * wide;
	float h1 = hash21(vec2(n, seed + 7.0));
	float h2 = hash21(vec2(n, seed + 13.0));
	float tall = high * (0.3 + 0.7 * h1) * (0.5 + 0.5 * exp(-5.0 * (at - 0.12) * (at - 0.12)));
	float roof = tall;
	if (h2 > 0.45) { // a narrower top storey
		roof -= step(0.32 * w, abs(mid)) * 0.14 * tall;
	}
	if (h2 > 0.75) { // and a mast
		roof += step(abs(mid), 0.0016) * 0.25 * tall;
	}
	float inside = 1.0 - smoothstep(-px, px, p.y - roof);
	if (inside <= 0.0) {
		return vec4(0.0);
	}

	// Windows: whole columns in each house, a margin at the walls.
	float size = 0.0125 * (0.8 + 0.6 * h2) * (1.1 - 0.3 * haze);
	float columns = max(floor(w / size - 0.6), 1.0);
	vec2 grid = vec2((mid * columns / (w - 0.5 * size)) + 0.5 * columns, (tall - p.y) / (1.5 * size));
	vec2 cell = floor(grid);
	vec2 f = abs(fract(grid) - 0.5);
	float soft = 1.2 * px / size;
	vec2 pane = h1 > 0.6 ? vec2(0.42, 0.24) : vec2(0.27, 0.30); // an office or flats
	vec2 open = 1.0 - smoothstep(pane - soft, pane + soft, f);
	float glass = open.x * open.y;
	glass *= step(0.0, cell.x) * step(cell.x, columns - 1.0) * step(0.0, grid.y);
	vec2 id = cell + vec2(37.0 * n, 91.0 * seed);

	vec3 color = wall * (0.8 + 0.4 * h1);
	// The sun is in the east before noon: one face of a house is in shade.
	float shade = smoothstep(-px, px, (mid + (h2 - 0.5) * 0.5 * w) * (hour < 12.0 ? -1.0 : 1.0));
	color *= 0.75 + 0.5 * shade * vec3(1.15, 1.0, 0.85);
	color = mix(color, mix(color, air, 0.3), glass); // glass mirrors the sky
	color = mix(color, air, haze * (1.0 - 0.25 * smoothstep(0.0, 0.5 * high, p.y)));
	vec3 light = mix(LIT, vec3(0.95, 0.88, 0.75), step(0.8, hash21(id + 61.0)));
	color = mix(color, light * (0.55 + 0.45 * hash21(id + 71.0)), glass * lamp(id, hour) * (1.0 - 0.6 * haze));
	return vec4(color, inside);
}
