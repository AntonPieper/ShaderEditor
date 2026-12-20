// The near side of the moon: n is a point on a ball of radius 1 with
// x to the right, y north and z towards the earth. Needs lib/noise.glsl.

// The point at a longitude (east is right) and a latitude, in degrees.
vec3 place(float lon, float lat) {
	vec2 a = radians(vec2(lon, lat));
	return vec3(sin(a.x) * cos(a.y), sin(a.y), cos(a.x) * cos(a.y));
}

// A basin of lava: 1 in its middle, 0.5 at `size` degrees from it. Where
// two are close, the sum passes 0.5 between them and the seas join.
float sea(vec3 n, float lon, float lat, float size) {
	float away = degrees(distance(n, place(lon, lat))) / size;
	return exp2(-away * away);
}

// 1 on a dark sea, 0 on the bright land.
float seas(vec3 n) {
	float s = sea(n, -18.0, 35.0, 15.5); // Imbrium
	s += sea(n, 19.0, 27.0, 9.0); // Serenitatis
	s += sea(n, 24.0, 8.0, 7.5) + sea(n, 36.0, 10.0, 7.0); // Tranquillitatis
	s += sea(n, 59.0, 17.0, 7.5); // Crisium
	s += sea(n, 48.0, -2.0, 6.5) + 0.8 * sea(n, 54.0, -11.0, 6.0); // Fecunditatis
	s += sea(n, 34.5, -15.5, 5.3); // Nectaris
	s += sea(n, -48.0, 33.0, 8.0) + sea(n, -55.0, 16.0, 12.0) + sea(n, -45.0, 0.0, 11.0); // Procellarum
	s += 0.8 * sea(n, -27.0, 4.0, 7.0); // Insularum
	s += sea(n, -23.0, -10.0, 6.0) + sea(n, -15.0, -20.0, 8.5); // Cognitum, Nubium
	s += sea(n, -39.0, -24.0, 5.8); // Humorum
	s += 0.6 * sea(n, 4.0, 13.0, 4.0) + 0.5 * sea(n, 0.0, 2.0, 4.0); // Vaporum, Medii
	s += 0.8 * (sea(n, -25.0, 57.0, 4.0) + sea(n, -7.0, 59.0, 4.0) + sea(n, 10.0, 58.0, 4.0) + sea(n, 26.0, 56.0, 4.0)); // Frigoris
	// No shore is a circle: noise pushes it in and out.
	s += 0.8 * (fbm(5.0 * n.xy + 20.0) - 0.5) + 0.35 * (fbm(31.0 * n.xy + 70.0) - 0.5);
	return smoothstep(0.46, 0.72, s);
}

// A young crater: a bright spot, and rays thrown far over the land.
float rays(vec3 n, float lon, float lat, float size, float reach) {
	vec3 c = place(lon, lat);
	vec3 d = n - c;
	float away = degrees(length(d));
	vec3 east = normalize(cross(vec3(0.0, 1.0, 0.0), c));
	float turn = atan(dot(d, cross(c, east)), dot(d, east) + 1e-5);
	// The noise goes round in a circle, so no seam is left at half a turn.
	vec2 ring = vec2(cos(turn), sin(turn));
	float beam = (0.45 + 0.55 * valueNoise(3.0 * ring + 50.0 + lon)) * valueNoise(9.0 * ring + 90.0);
	float spot = 0.8 - 0.8 * smoothstep(0.6 * size, 1.8 * size, away);
	float patchy = 0.5 + fbm(20.0 * n.xy + 40.0);
	return spot + 2.4 * beam * beam * patchy * exp(-away / reach) * smoothstep(size, 2.0 * size, away);
}

// How much light the ground gives back, 0..1.
float brightness(vec3 n, float dark) {
	float rough = fbm(5.0 * n.yx + 33.0) - 0.5;
	// Bent by the coarse noise, or the grid of the fine one would show.
	float fine = fbm(mat2(0.8, 0.6, -0.6, 0.8) * n.xy * 34.0 + 3.0 * rough + 60.0) - 0.5;
	float tone = mix(0.68 + 0.35 * rough + 0.22 * fine, 0.32 + 0.30 * rough + 0.10 * fine, dark);
	tone += 0.32 * rays(n, -11.0, -43.0, 1.7, 22.0); // Tycho
	tone += 0.34 * rays(n, -20.0, 10.0, 1.8, 6.0); // Copernicus
	tone += 0.30 * rays(n, -38.0, 8.0, 1.0, 4.5); // Kepler
	tone += 0.45 * rays(n, -47.0, 24.0, 1.0, 3.0); // Aristarchus
	tone += 0.25 * rays(n, 47.0, 16.0, 0.8, 4.0); // Proclus
	tone -= 0.3 * sea(n, -9.0, 51.5, 1.3) + 0.35 * sea(n, -68.0, -5.0, 2.5); // Plato, Grimaldi
	return clamp(tone, 0.0, 1.0);
}

// What craters do to the slope of the ground, as a push on n. Five sizes,
// one crater at most in a cell of a grid laid over the near side.
vec3 relief(vec3 n, float dark) {
	vec2 q = n.xy * sqrt(2.0 / (1.0 + n.z)); // flattened with equal areas
	vec2 slope = vec2(0.0);
	float cells = 4.0;
	for (int k = 0; k < 5; ++k) {
		vec2 g = q * cells + 40.0 + float(k) * 17.0;
		for (int i = 0; i < 9; ++i) {
			vec2 c = floor(g) + vec2(mod(float(i), 3.0), floor(float(i) / 3.0)) - 1.0;
			float size = 0.10 + 0.30 * hash21(c + 5.0);
			vec2 d = (c + vec2(hash21(c), hash21(c + 91.0)) - g) / size;
			float r = length(d);
			// Down into the bowl, up the steep wall, and gently off the rim.
			float s = -1.3 * smoothstep(0.35, 0.75, r) * (1.0 - smoothstep(0.85, 1.05, r));
			s += 0.45 * smoothstep(0.9, 1.1, r) * (1.0 - smoothstep(1.1, 1.7, r));
			slope += step(0.4, hash21(c + 23.0)) * s * d / max(r, 0.01);
		}
		cells *= 2.0;
	}
	// The seas are younger than the land and have few craters.
	return 0.16 * (1.0 - 0.85 * dark) * vec3(slope, 0.0);
}
