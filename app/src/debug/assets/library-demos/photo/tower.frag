#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// The nearest layer, cut out of the photo: a lighthouse on its rock.
#pragma se pass size=320x480

// How much of a pixel lies in a box around c.
float box(vec2 p, vec2 c, vec2 reach) {
	vec2 d = reach - abs(p - c);
	return clamp(min(d.x, d.y) + 0.5, 0.0, 1.0);
}

void main(void) {
	vec2 p = gl_FragCoord.xy;
	float x = p.x - 160.0;
	// The rock ends before the sides of the picture, and goes on below it.
	float ridge = 150.0 * (1.0 - pow(abs(x) / 150.0, 2.6)) + 6.0 * sin(0.11 * p.x) + 3.0 * sin(0.31 * p.x);
	float rock = clamp(ridge - p.y, 0.0, 1.0) * step(abs(x), 150.0);
	vec3 stone = mix(vec3(0.07, 0.07, 0.14), vec3(0.19, 0.15, 0.23), smoothstep(-90.0, 0.0, p.y - ridge));

	float wide = mix(34.0, 22.0, clamp((p.y - 130.0) / 230.0, 0.0, 1.0));
	float tower = box(p, vec2(160.0, 245.0), vec2(wide, 115.0));
	vec3 paint = mix(vec3(0.72, 0.22, 0.22), vec3(0.93, 0.87, 0.84), step(0.5, fract((p.y - 130.0) / 92.0)));
	// The evening sun is on its left.
	paint *= mix(1.0, 0.42, smoothstep(-0.7, 0.9, x / wide));
	// From vec4(0.0) on, colour and alpha together: no fringe at the edges.
	vec4 color = mix(vec4(0.0), vec4(paint, 1.0), tower);
	color = mix(color, vec4(stone, 1.0), rock);

	vec3 dark = vec3(0.10, 0.10, 0.18);
	color = mix(color, vec4(dark, 1.0), box(p, vec2(160.0, 363.0), vec2(32.0, 4.0)));
	color = mix(color, vec4(0.42, 0.36, 0.40, 1.0), box(p, vec2(160.0, 386.0), vec2(17.0, 19.0)));
	float roof = clamp(min(p.y - 405.0, 24.0 - (p.y - 405.0) - abs(x)) + 0.5, 0.0, 1.0);
	color = mix(color, vec4(dark, 1.0), roof);
	gl_FragColor = color;
}
