// How the phone is held: where it points, as a compass, and how steeply the
// earth's field goes down. It brings attitude.glsl along.
//
//   uniform int screenTurn;
//   vec3 angles = anglesOf(turnOf(attitude(), screenTurn)); // azimuth, pitch, roll
// So north stays north when the screen turns; with 0 it goes by the phone.
// dipOf(senseGravity(), magnetic) is the inclination.
//
// MIT licence. Runs in GLSL ES 1.00 and 3.00.
#ifndef LIB_SENSE_TURN_GLSL
#define LIB_SENSE_TURN_GLSL
#include "attitude.glsl"

/// The phone's axes in east, north and up, a column each, turned with the
/// screen. Without a reading `q` is 0, and so is all of this.
highp mat3 turnOf(highp vec4 q, int screenTurn) {
	highp float xx = q.x * q.x, yy = q.y * q.y, zz = q.z * q.z, ww = q.w * q.w;
	highp vec3 x = vec3(ww + xx - yy - zz, 2.0 * (q.x * q.y + q.z * q.w), 2.0 * (q.x * q.z - q.y * q.w));
	highp vec3 y = vec3(2.0 * (q.x * q.y - q.z * q.w), ww - xx + yy - zz, 2.0 * (q.y * q.z + q.x * q.w));
	highp vec3 z = vec3(2.0 * (q.x * q.z + q.y * q.w), 2.0 * (q.y * q.z - q.x * q.w), ww - xx - yy + zz);
	if (screenTurn == 1) { return mat3(-y, x, z); }
	if (screenTurn == 2) { return mat3(-x, -y, z); }
	if (screenTurn == 3) { return mat3(y, -x, z); }
	return mat3(x, y, z);
}

// GLSL leaves atan open where `along` is 0, and a phone that lies flat to the north is there.
highp float angleOf(highp float across, highp float along) { return atan(across, along == 0.0 ? 1.0e-20 : along); }

/// Azimuth, pitch and roll in radians.
highp vec3 anglesOf(highp mat3 m) {
	return vec3(angleOf(m[1].x, m[1].y), asin(clamp(-m[1].z, -1.0, 1.0)), angleOf(-m[0].z, m[2].z));
}

/// How steeply the earth's field goes into the ground, in radians; 0 without readings.
highp float dipOf(highp vec3 gravity, highp vec3 field) {
	highp vec3 east = cross(field, gravity);
	if (length(gravity) < 0.981 || length(east) < 0.1) { return 0.0; }
	highp vec3 up = normalize(gravity), north = cross(up, normalize(east));
	return atan(dot(field, up), dot(field, north));
}
#endif
