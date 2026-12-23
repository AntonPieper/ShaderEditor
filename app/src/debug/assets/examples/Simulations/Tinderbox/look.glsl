// How a cell looks and how it shines, in the room and on the toolbox.

// The colour of something that hot: nothing below 800 kelvin, then red,
// yellow, white.
vec3 embers(float kelvin) {
	float t = clamp((kelvin - 800.0) / 2200.0, 0.0, 1.0);
	return vec3(min(1.0, 3.2 * t), t * (1.7 - 0.6 * t), 1.1 * t * t);
}

// The light a cell gives.
vec3 shine(Cell c, vec4 look) {
	if (c.id == AIR) {
		return vec3(0.0);
	}
	vec3 light = look.rgb * look.a + 0.9 * embers(float(c.heat));
	if (c.data >= LIT) {
		light += vec3(0.9, 0.42, 0.1);
	} else if (c.id == LAMP) {
		light += vec3(1.1, 0.85, 0.5) * float(c.data) / 60.0;
	} else if (c.data > 0 && about(c.id, HEAT).z > 0.0) {
		light += vec3(0.25, 0.4, 0.5) * float(c.data) / 6.0;
	}
	return light;
}

// Its colour, and how much it hides what is behind it. `open` says whether
// there is air above it and below it.
vec4 looks(Cell c, ivec2 at, bvec2 open) {
	vec4 look = about(c.id, LOOK), body = about(c.id, BODY);
	vec3 rgb = look.rgb;
	float hides = 1.0;
	float grain = float(c.shade) / 15.0 - 0.5;
	if (isPowder(body)) {
		rgb *= 1.0 + 0.36 * grain;
	} else if (isLiquid(body)) {
		hides = 0.9;
		rgb *= open.x ? 1.35 : 1.0;
	} else if (isSolid(body)) {
		rgb *= open.x ? 1.22 : open.y ? 0.8 : 1.0;
	}
	switch (c.id) {
	case FIRE: return vec4(mix(vec3(0.85, 0.22, 0.05), vec3(1.0, 0.78, 0.3), smoothstep(700.0, 1500.0, float(c.heat))), 0.75);
	case STONE: rgb *= 0.94 + 0.16 * roll(at / 3, 1).x + 0.06 * grain; break;
	case WOOD: rgb *= 0.86 + 0.24 * roll(ivec2(at.x / 11, at.y / 2), 2).x + 0.06 * grain; break;
	case PLANT: rgb = c.data == 1 && c.shade == 15 ? vec3(0.95, 0.62, 0.72) : rgb * (1.0 + 0.5 * grain); break;
	case GLASS: hides = open.x || open.y ? 0.75 : 0.4; break;
	case ICE: hides = 0.8; rgb *= 0.95 + 0.14 * roll(at / 2, 3).x; break;
	case TNT: rgb *= at.y % 6 == 0 ? 0.7 : 1.0; break;
	case BATTERY: rgb *= at.x % 4 == 0 ? 1.35 : 1.0; break;
	case HEATER: case COOLER: rgb *= (at.x + at.y) % 4 < 2 ? 1.2 : 0.9; break;
	case FUSE: rgb *= (at.x + at.y) % 3 == 0 ? 0.7 : 1.05; break;
	case SPRING: rgb = c.data > 0 && (at.x + at.y) % 3 != 0 ? mix(rgb, about(c.data, LOOK).rgb, 0.85) : rgb; break;
	case DRAIN: rgb *= 0.8 + 1.2 * roll(at, 4).x; break;
	}
	return vec4(min(rgb, 1.0) + shine(c, look), hides);
}
