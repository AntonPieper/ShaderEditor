#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
// The whole sky around you, unrolled, with the sun and the moon where they
// stand now. What has set is seen through the sea. The line below is today,
// bright from sunrise to sunset; the dot is now.
#include <sky/sky.glsl>
uniform vec2 resolution;
uniform vec4 date; // year, month from 0, day, seconds since midnight
uniform highp int utcOffset; // seconds ahead of UTC
uniform vec3 location; // latitude, longitude, 1 if a place is set

// How much of a pixel lies inside a shape that is d away.
float fill(float d) {
	return clamp(0.5 - d * min(resolution.x, resolution.y), 0.0, 1.0);
}

// Where on the screen a direction is: all around from left to right, in the
// middle where the sun is highest, south in Europe and north in Australia.
vec2 placeOf(vec3 v, vec2 size, float sea) {
	float ahead = location.x < 0.0 ? 1.0 : -1.0;
	float across = atan(v.x * ahead, v.y * ahead + 1.0e-9) / 6.28319;
	float height = asin(clamp(v.z, -1.0, 1.0)) / 1.5708;
	return vec2((across + 0.5) * size.x, sea + height * (height > 0.0 ? size.y - sea - 0.08 : sea - 0.16));
}

// From p to the place at, the short way around.
vec2 from(vec2 at, vec2 p, float wide) {
	vec2 q = p - at;
	return vec2(mod(q.x + 0.5 * wide, wide) - 0.5 * wide, q.y);
}

void main(void) {
	float side = min(resolution.x, resolution.y);
	vec2 size = resolution / side, p = gl_FragCoord.xy / side;
	float sea = 0.38 * size.y;
	vec3 sun = sunDirection(date, utcOffset, location);
	vec3 moon = moonDirection(date, utcOffset, location);
	vec2 toSun = from(placeOf(sun, size, sea), p, size.x);
	vec2 toMoon = from(placeOf(moon, size, sea), p, size.x);

	// The sky: blue by day, warm at the horizon near a low sun.
	float day = smoothstep(-0.2, 0.25, sun.z), low = exp(-sun.z * sun.z / 0.025);
	float up = abs(p.y - sea) / (size.y - sea);
	vec3 color = mix(mix(vec3(0.11, 0.15, 0.29), vec3(0.62, 0.79, 0.90), day),
			mix(vec3(0.03, 0.05, 0.14), vec3(0.16, 0.40, 0.72), day), pow(up, 0.6));
	float near = 0.5 + 0.5 * cos(6.28319 * toSun.x / size.x);
	float warm = low * exp(-5.0 * up) * (0.3 + 0.7 * near * near);
	color = mix(color, vec3(0.98, 0.56, 0.33), 0.85 * warm);

	// The sea, a darker mirror of it.
	float under = fill(p.y - sea), seen = mix(1.0, 0.3, under);
	color = mix(color, color * vec3(0.42, 0.50, 0.60), under);

	float far = length(toSun);
	vec3 light = mix(vec3(1.0, 0.72, 0.42), vec3(1.0, 0.95, 0.80), smoothstep(0.0, 0.4, sun.z));
	color += light * 0.35 * exp(-9.0 * far) * (1.0 - under) * day;
	color = mix(color, light, seen * fill(far - 0.055));

	// The moon: to the lit side the light reaches the edge, and the shadow's
	// edge is half an ellipse.
	vec4 lit = moonLit(sun, moon);
	vec3 right = normalize(cross(moon, vec3(0.0, 1.0e-6, 1.0)));
	vec2 way = vec2(dot(lit.xyz, right), dot(lit.xyz, cross(right, moon)));
	vec2 q = vec2(dot(toMoon, way), dot(toMoon, vec2(-way.y, way.x))) / 0.05;
	float shadow = (1.0 - 2.0 * lit.w) * sqrt(max(1.0 - q.y * q.y, 0.0));
	float disc = seen * fill(length(toMoon) - 0.05);
	color += vec3(0.55, 0.65, 0.85) * 0.16 * lit.w * exp(-11.0 * length(toMoon)) * (1.0 - under) * (1.0 - day);
	color = mix(color, color + vec3(0.06, 0.07, 0.10), disc * (1.0 - day));
	color = mix(color, vec3(0.94, 0.94, 0.90), disc * fill((shadow - q.x) * 0.05));

	// Today, from 0 to 24 hours.
	vec2 hours = sunHours(date, utcOffset, location);
	float wide = size.x - 0.2, along = clamp((p.x - 0.1) / wide, 0.0, 1.0);
	float line = length(p - vec2(0.1 + along * wide, 0.08));
	float awake = step(mod(24.0 * along - hours.x, 24.0), hours.y - hours.x);
	color = mix(color, mix(vec3(0.35, 0.42, 0.58), vec3(1.0, 0.86, 0.58), awake), fill(line - 0.006));
	color = mix(color, vec3(1.0), fill(length(p - vec2(0.1 + date.w / 86400.0 * wide, 0.08)) - 0.02));
	gl_FragColor = vec4(color, 1.0);
}
