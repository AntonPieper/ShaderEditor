#version 300 es
precision highp float;

/// A planet of your own, with seas, ice and clouds.
///
/// Drag to turn it, and open Adjust to make its climate: raise the sea and
/// only islands are left; make it colder and the ice comes down from the
/// poles. map.frag draws the land once.
///
/// #3D #raymarching #space #sea #water #clouds

#pragma se control "Sea level" min=0 max=1
const float SEA = 0.50;
#pragma se control "Warmth" min=0 max=1
const float WARMTH = 0.52;
#pragma se control "Air"
const vec3 AIR = vec3(0.30, 0.56, 1.0);

#pragma se input "map.frag" filter=linear mipmap=linear wrap=repeat,clamp
uniform sampler2D map;
#pragma se input "hand.frag"
uniform sampler2D hand;

#include <drag/read.glsl>
#include <noise/noise.glsl>

const float SIZE = 0.42; // of the planet, 0.5 touches the screen's sides
const vec3 SUN = vec3(-0.64, 0.42, 0.643); // where it stands; length 1
const vec3 LAMPS = vec3(1.0, 0.62, 0.25); // towns at night

uniform vec2 resolution; // size of the picture in pixels
uniform float time; // seconds since load
out vec4 color;

// Where on the map a point of the sphere lies.
vec2 place(vec3 n) {
	return vec2(atan(n.z, n.x) / 6.2831853, 0.5 + asin(clamp(n.y, -1.0, 1.0)) / 3.1415927);
}

void main() {
	float unit = min(resolution.x, resolution.y);
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / (unit * SIZE);
	float far = length(p); // 1 at the planet's edge
	float day = dot(normalize(vec3(p, 0.35)), SUN); // which side is lit

	// The sky: stars, and air that shines around the lit side.
	vec2 cell = floor(gl_FragCoord.xy / unit * 150.0);
	float star = hash21(cell);
	float spark = 1.0 - smoothstep(0.0, 0.3, length(fract(gl_FragCoord.xy / unit * 150.0) - 0.5));
	vec3 sky = vec3(0.005, 0.008, 0.02) + spark * smoothstep(0.985, 1.0, star) * (0.3 + 0.7 * hash21(cell + 9.0));
	sky += AIR * exp(-14.0 * max(far - 1.0, 0.0)) * smoothstep(-0.3, 0.9, day) * 0.75;
	color = vec4(sky, 1.0);
	float px = 1.5 / (unit * SIZE);
	if (far > 1.0) {
		return;
	}

	// The point one sees, and the same point on the turned map.
	vec3 n = vec3(p, sqrt(1.0 - far * far));
	vec2 turned = dragged(hand);
	float tip = 2.4 * (turned.y - 0.5);
	vec3 m = vec3(n.x, n.y * cos(tip) + n.z * sin(tip), n.z * cos(tip) - n.y * sin(tip));
	vec2 at = place(m);
	at.x -= turned.x + 0.004 * time;
	// Towards the edge the map is seen aslant: a smaller one of it does.
	float less = log2(float(textureSize(map, 0).x) / (6.2831853 * unit * SIZE * (n.z + 0.02)));

	vec3 ground = textureLod(map, at, less).rgb;
	float high = ground.r - SEA; // above the sea
	float cold = abs(2.0 * at.y - 1.0); // 0 at the equator, 1 at the poles
	float warm = 2.4 * WARMTH - 0.35 - 1.25 * cold * cold - 0.9 * max(high, 0.0) + 0.25 * (ground.g - 0.5);
	float ice = 1.0 - smoothstep(-0.03, 0.02, warm);

	// Light on slopes: is the land higher a little way towards the sun?
	float rise = textureLod(map, at + vec2(0.0025, 0.0), less).r - textureLod(map, at - vec2(0.0, 0.004), less).r;
	float lit = max(dot(n, SUN), 0.0);
	vec3 paint;
	float shine = 0.0;
	if (high < 0.0 && ice < 0.5) {
		paint = mix(vec3(0.03, 0.24, 0.33), vec3(0.008, 0.045, 0.14), 1.0 - smoothstep(-0.16, 0.0, high));
		paint = mix(vec3(0.20, 0.42, 0.40), paint, 1.0 - smoothstep(-0.012, 0.0, high)); // surf
		shine = pow(max(dot(n, normalize(SUN + vec3(0.0, 0.0, 1.0))), 0.0), 260.0);
	} else {
		vec3 green = mix(vec3(0.16, 0.26, 0.07), vec3(0.04, 0.16, 0.05), ground.g);
		vec3 desert = vec3(0.60, 0.42, 0.22);
		paint = mix(green, desert, smoothstep(0.35, 0.75, warm - 0.9 * ground.g + 0.25));
		paint = mix(paint, vec3(0.30, 0.25, 0.21), smoothstep(0.18, 0.34, high));
		paint = mix(paint, vec3(0.86, 0.92, 0.97), ice);
		lit *= clamp(1.0 - 5.0 * rise * step(0.0, high), 0.35, 1.7);
	}

	// Two sheets of clouds drift past each other, so they never repeat.
	float cloud = textureLod(map, at + vec2(0.006 * time, 0.0), less).b;
	cloud *= 0.45 + 0.9 * textureLod(map, vec2(0.37 - at.x + 0.003 * time, at.y), less).b;
	cloud = min(cloud * smoothstep(-0.1, 0.5, WARMTH), 0.9);
	paint = mix(paint, vec3(0.95), cloud);

	color.rgb = paint * (1.35 * lit + 0.012) + shine * (1.0 - cloud) * vec3(1.0, 0.85, 0.6);
	// Towns, on low land that is neither ice nor desert.
	vec2 field = vec2(fract(at.x), at.y) * vec2(420.0, 210.0);
	float town = step(0.70, hash21(floor(field))) * smoothstep(0.3, 0.7, ground.g);
	town *= 1.0 - smoothstep(0.1, 0.55, length(fract(field) - 0.5));
	town *= step(0.0, high) * step(high, 0.12) * (1.0 - ice) * (1.0 - cloud);
	color.rgb += LAMPS * town * (1.0 - smoothstep(-0.12, 0.02, dot(n, SUN)));
	// Towards the edge one looks through more and more air; it is red where
	// the sun is just setting.
	float haze = pow(1.0 - n.z, 2.5);
	vec3 air = mix(AIR, vec3(1.0, 0.40, 0.15), 0.6 * exp(-40.0 * dot(n, SUN) * dot(n, SUN)));
	color.rgb += air * haze * smoothstep(-0.25, 0.5, dot(n, SUN)) * 1.1;
	color.rgb = mix(color.rgb, sky, smoothstep(1.0 - px, 1.0, far));
	color.rgb = pow(color.rgb / (1.0 + 0.18 * color.rgb), vec3(0.80)); // bright parts roll off
}
