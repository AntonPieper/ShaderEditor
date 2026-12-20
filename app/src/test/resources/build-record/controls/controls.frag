precision mediump float;
uniform vec2 resolution;

#pragma se control "Rain" min=0 max=1
const float DROPS = 0.5; // how much rain

#pragma se control choices="Street, Neon, Harbour"
const int LIGHTS = 0;

#pragma se control "Mist colour"
const vec3 MIST = vec3(0.48, 0.60, 0.80);

#pragma se control min=1 max=8
const int ROWS = 5;

#pragma se control "Speed" min=0 max=4
uniform float time;

void main() {
	vec2 p = gl_FragCoord.xy / resolution;
	float row = floor(p.y * float(ROWS));
	gl_FragColor = vec4(MIST * DROPS * (row + float(LIGHTS)) *
			(0.5 + 0.5 * sin(time + p.x)), 1.0);
}
