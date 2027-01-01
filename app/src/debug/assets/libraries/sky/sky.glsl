// Where the sun and the moon stand, for the place set in the app: their
// directions, how the moon is lit, and the hours of sunrise and sunset.
//
//   uniform highp vec4 date;
//   uniform highp int utcOffset; // mediump may cut it at 9.1 hours
//   uniform highp vec3 location;
//   vec3 sun = sunDirection(date, utcOffset, location);
//
// Directions have length 1: x east, y north, z up, so z is the sine of the
// height and below 0 it is under the horizon. They are without the air, which
// lifts what stands at the horizon by half a degree.
// With no place set, `location` is on the equator, at the longitude of the
// time zone: day and night come at the right time, about 12 hours each, but
// the sun passes overhead. For a place of your own give
// vec3(latitude, longitude, 1.0), degrees, north and east above 0.
//
// Against JPL's ephemeris DE440, 2024 to 2040: the sun within 0.02 degrees, the
// moon within 0.4, its lit part within 0.003, sunrise and sunset within a
// minute up to 60 degrees of latitude; where a polar day or night is near,
// within a quarter of an hour. The calendar holds from 1901 to 2099.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00, and needs highp.

#ifndef LIB_SKY_GLSL
#define LIB_SKY_GLSL

// Days since noon UTC of 1 January 2000: whole ones in x, the rest in y, as
// one float holds the sum only to a minute and a half. `date` counts months
// from 0. The day number of the Astronomical Almanac, for 1901 to 2099; the
// halves keep a division that is a little off on the right side of floor().
highp vec2 skyDays(highp vec4 date, highp int utcOffset) {
	highp float y = date.x - 2000.0, m = date.y + 1.0;
	highp float whole = 367.0 * y - floor((7.0 * (y + floor((m + 9.5) / 12.0)) + 0.5) / 4.0) +
			floor((275.0 * m + 0.5) / 9.0) + date.z - 31.0;
	return vec2(whole, (date.w - float(utcOffset)) / 86400.0 - 0.5);
}

// An angle that is `start` degrees at day 0 and grows by `rate` a day, in radians.
highp float skyAngle(highp vec2 days, highp float start, highp float rate) {
	return radians(mod(start + mod(rate * days.x, 360.0) + rate * days.y, 360.0));
}

// From longitude and latitude along the sun's path to the earth's axes:
// x to the spring point, z to the north pole. The tilt is that of 2020.
highp vec3 skyOfEarth(highp float along, highp float above) {
	highp vec3 v = vec3(cos(above) * cos(along), cos(above) * sin(along), sin(above));
	return vec3(v.x, 0.91751 * v.y - 0.39772 * v.z, 0.39772 * v.y + 0.91751 * v.z);
}

// The sun, in the earth's axes: "Low precision formulas for the Sun",
// Astronomical Almanac, page C5.
highp vec3 skySun(highp vec2 days) {
	highp float g = skyAngle(days, 357.528, 0.9856003);
	return skyOfEarth(skyAngle(days, 280.460, 0.9856474) +
			radians(1.915 * sin(g) + 0.020 * sin(2.0 * g)), 0.0);
}

// How far the earth has turned at this longitude, in radians: sidereal time,
// Astronomical Almanac, page B8. Whole days are whole turns and fall out.
highp float skyTurn(highp vec2 days, highp float longitude) {
	return skyAngle(days, 280.4606 + 360.0 * days.y + longitude, 0.98564737);
}

// From the earth's axes to east, north and up at the place.
highp vec3 skyAtPlace(highp vec3 v, highp vec2 days, highp vec3 location) {
	highp float turn = skyTurn(days, location.y), high = radians(location.x);
	highp float south = v.x * cos(turn) + v.y * sin(turn);
	return vec3(v.y * cos(turn) - v.x * sin(turn),
			v.z * cos(high) - south * sin(high), v.z * sin(high) + south * cos(high));
}

/// The direction of the sun: x east, y north, z up.
highp vec3 sunDirection(highp vec4 date, highp int utcOffset, highp vec3 location) {
	highp vec2 days = skyDays(date, utcOffset);
	return skyAtPlace(skySun(days), days, location);
}

/// The direction of the moon, as seen from the place and not from the
/// earth's middle, which is up to a degree beside it.
// The largest terms of chapter 47 of Jean Meeus, "Astronomical Algorithms".
highp vec3 moonDirection(highp vec4 date, highp int utcOffset, highp vec3 location) {
	highp vec2 days = skyDays(date, utcOffset);
	// Its way from its nearest point, from the sun's path and from the sun.
	highp float m = skyAngle(days, 134.963, 13.064993);
	highp float f = skyAngle(days, 93.272, 13.229350);
	highp float d = 2.0 * skyAngle(days, 297.850, 12.190749);
	highp float sun = skyAngle(days, 357.529, 0.9856003);
	highp float along = 6.289 * sin(m) + 1.274 * sin(d - m) + 0.658 * sin(d) +
			0.214 * sin(2.0 * m) - 0.186 * sin(sun) - 0.114 * sin(2.0 * f);
	highp float above = 5.128 * sin(f) + 0.281 * sin(m + f) + 0.278 * sin(m - f) + 0.173 * sin(d - f);
	// The earth's radius seen from there, in degrees: so far is the place
	// from the earth's middle, straight up.
	highp float earth = 0.9507 + 0.0518 * cos(m) + 0.0095 * cos(d - m) + 0.0078 * cos(d);
	highp vec3 v = skyOfEarth(skyAngle(days, 218.316, 13.176396) + radians(along), radians(above));
	return normalize(skyAtPlace(v, days, location) - vec3(0.0, 0.0, radians(earth)));
}

/// How the moon is lit, from the directions of both. w is the lit part of its
/// disc, 0 at new moon and 1 at full. xyz is the side the light comes from: a
/// direction of length 1, along the sky from the moon towards the sun.
// Meeus, chapter 48, with the sun's light taken as parallel.
highp vec4 moonLit(highp vec3 sun, highp vec3 moon) {
	highp float near = dot(sun, moon);
	highp vec3 side = sun - near * moon;
	// At an eclipse there is no side; any will do.
	return vec4(side / max(length(side), 1.0e-6), 0.5 - 0.5 * near);
}

/// Today's sunrise (x) and sunset (y) in hours of local time, 0 to 24; below 0
/// it was yesterday, above 24 it is tomorrow. The sun is up at `hour` if
/// mod(hour - x, 24.0) < y - x. Where it does not set, y is x + 24; where it
/// does not rise, both are the same, the hour it is highest. It goes by the
/// `utcOffset` of now, also on a day the clocks change.
// The hour angle of Meeus, chapter 15, with the sun as it stands at noon. The
// sun rises when its middle is 0.833 degrees down: its edge, and the air.
highp vec2 sunHours(highp vec4 date, highp int utcOffset, highp vec3 location) {
	highp float noon = mod(12.0 + float(utcOffset) / 3600.0 - location.y / 15.0, 24.0);
	highp vec2 days = skyDays(vec4(date.xyz, 3600.0 * noon), utcOffset);
	highp vec3 sun = skySun(days);
	// How far the sun is past its highest then, by the clock of the earth.
	highp vec3 then = skyAtPlace(sun, days, vec3(0.0, location.yz));
	noon += atan(then.x, then.z) * 3.819719;
	highp float high = radians(location.x);
	highp float need = -0.014538 - sin(high) * sun.z;
	highp float reach = cos(high) * length(sun.xy);
	if (need >= reach) { return vec2(noon); }
	if (need <= -reach) { return vec2(noon - 12.0, noon + 12.0); }
	highp float span = acos(need / reach) * 3.819719;
	return vec2(noon - span, noon + span);
}

#endif
