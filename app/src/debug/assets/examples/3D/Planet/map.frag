#version 300 es
precision highp float;

/// The map of the planet, all around: x is the longitude, y the latitude.
/// It reads nothing that changes, so it is drawn once and then kept, and may
/// cost what it likes. r: how high the land is, g: how damp, b: clouds.
/// Change SEED for another world.

#pragma se pass size=2048x1024

const float SEED = 3.0;

uniform vec2 resolution; // size of the map in pixels
out vec4 map;

float hash(vec3 p) {
	p = fract(p * 0.1031);
	p += dot(p, p.zyx + 31.32);
	return fract((p.x + p.y) * p.z);
}

// Noise in space, so that the map has no seam and no pinched poles.
float noise(vec3 p) {
	vec3 i = floor(p), f = fract(p);
	f = f * f * (3.0 - 2.0 * f);
	vec2 e = vec2(0.0, 1.0);
	return mix(
		mix(mix(hash(i), hash(i + e.yxx), f.x), mix(hash(i + e.xyx), hash(i + e.yyx), f.x), f.y),
		mix(mix(hash(i + e.xxy), hash(i + e.yxy), f.x), mix(hash(i + e.xyy), hash(i + 1.0), f.x), f.y),
		f.z);
}

float layers(vec3 p) {
	float sum = 0.0, part = 0.5;
	for (int i = 0; i < 7; ++i) {
		sum += part * noise(p);
		p = 2.03 * p + 7.7;
		part *= 0.5;
	}
	return sum;
}

void main() {
	vec2 at = gl_FragCoord.xy / resolution;
	float round = 6.2831853 * at.x, up = 3.1415927 * (at.y - 0.5);
	vec3 p = vec3(cos(up) * cos(round), sin(up), cos(up) * sin(round)) + 10.0 * SEED;

	// Bent by another noise, coasts get bays and the clouds get swirls.
	vec3 bent = vec3(layers(2.0 * p), layers(2.0 * p + 20.0), layers(2.0 * p + 40.0));
	float land = layers(1.6 * p + 1.1 * bent);
	float ridge = 1.0 - abs(2.0 * layers(4.0 * p + bent) - 1.0);
	float high = land + 0.28 * (ridge - 0.75) * smoothstep(0.45, 0.65, land);
	float damp = layers(2.5 * p + 60.0);
	float cloud = layers(vec3(2.5, 5.0, 2.5) * p + 2.4 * bent + 80.0);
	map = vec4(smoothstep(0.25, 0.80, high), smoothstep(0.25, 0.75, damp),
		smoothstep(0.42, 0.72, cloud), 1.0);
}
