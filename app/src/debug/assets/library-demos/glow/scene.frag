#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

// Three small lights, to have something that glows.
uniform vec2 resolution;
uniform float time;

void main(void) {
	vec2 p = (gl_FragCoord.xy - 0.5 * resolution) / min(resolution.x, resolution.y);
	vec3 color = vec3(0.02, 0.025, 0.05);
	for (int i = 0; i < 3; ++i) {
		float a = 0.5 * time + 2.0944 * float(i);
		vec3 tint = 0.5 + 0.5 * cos(2.0944 * float(i) + vec3(0.0, 2.0944, 4.1888));
		color = mix(tint, color, smoothstep(0.03, 0.035, length(p - 0.28 * vec2(cos(a), sin(a)))));
	}
	gl_FragColor = vec4(color, 1.0);
}
