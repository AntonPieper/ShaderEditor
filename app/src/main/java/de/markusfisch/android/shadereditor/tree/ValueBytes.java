package de.markusfisch.android.shadereditor.tree;

/**
 * How a value leaves a GLSL ES 1.00 fragment shader, which has no whole
 * outputs and no floatBitsToUint, and whose gl_FragColor is mediump: as the
 * bytes of its bits, the lowest in red. Five blocks of 2 x 2 pixels side by
 * side all stand for the block asked: one for each component, and one for
 * what the value is and how often the shader got there, as se_kind of
 * GLSL ES 3. Exact; a subnormal number is 0 where the GPU takes it for 0.
 */
public final class ValueBytes {
	/** The block that says what the value is; before it, its components. */
	public static final int KIND = 4;
	/** Of all blocks, in pixels. */
	public static final int WIDTH = 2 * (KIND + 1);

	// A number only loses what it is made of here: it is compared, halved,
	// doubled and has whole parts taken off, all without rounding. se_asked
	// is the pixel asked, then 1 and the largest number: compared with what
	// it knows, a compiler that expects no NaN and no infinity leaves the
	// question out.
	private static final String BYTES = """
			highp vec4 se_whole(highp int v) {
			 bool under = v < 0;
			 if (under) v = -(v + 1);
			 highp vec4 b = vec4(0.0);
			 highp int p = 1073741824;
			 highp float w = 64.0;
			 for (int i = 30; i >= 0; --i) {
			  if (v >= p) {
			   v -= p;
			   if (i > 23) b.w += w;
			   else if (i > 15) b.z += w;
			   else if (i > 7) b.y += w;
			   else b.x += w;
			  }
			  p /= 2;
			  w = w < 1.5 ? 128.0 : w * 0.5;
			 }
			 return under ? vec4(255.0) - b : b;
			}
			highp vec4 se_real(highp float v) {
			 highp float a = abs(v);
			 highp float e = 127.0;
			 bool under = v < 0.0 || v == 0.0 && 1.0 / v < 0.0;
			 if (!(a >= se_asked.z) && !(a < 1.0))
			  return vec4(0.0, 0.0, 192.0, 127.0);
			 if (a > se_asked.w)
			  return vec4(0.0, 0.0, 128.0, under ? 255.0 : 127.0);
			 if (a == 0.0) return vec4(0.0, 0.0, 0.0, under ? 128.0 : 0.0);
			 for (int i = 0; i < 10; ++i) {
			  if (a >= 65536.0) { a *= 0.0000152587890625; e += 16.0; }
			  if (a < 1.0) { a *= 65536.0; e -= 16.0; }
			 }
			 if (a >= 256.0) { a *= 0.00390625; e += 8.0; }
			 if (a >= 16.0) { a *= 0.0625; e += 4.0; }
			 if (a >= 4.0) { a *= 0.25; e += 2.0; }
			 if (a >= 2.0) { a *= 0.5; e += 1.0; }
			 highp float one = 1.0;
			 for (int i = 0; i < 23; ++i) {
			  if (e < 1.0) { a *= 0.5; e += 1.0; one = 0.0; }
			 }
			 e *= one;
			 highp vec4 b;
			 a = (a - one) * 128.0;
			 b.z = floor(a);
			 a = (a - b.z) * 256.0;
			 b.y = floor(a);
			 b.x = (a - b.y) * 256.0;
			 b.w = floor(e * 0.5);
			 b.z += (e - b.w * 2.0) * 128.0;
			 if (under) b.w += 128.0;
			 return b;
			}
			void se_write() {
			 highp vec4 b;
			 if (se_block > 3.5) {
			  b = vec4(float(se_kind), se_whole(se_times).xyz);
			 } else if (se_kind < 16) {
			  b = se_real(se_block < 0.5 ? se_reals.x
			   : se_block < 1.5 ? se_reals.y
			   : se_block < 2.5 ? se_reals.z : se_reals.w);
			 } else {
			  b = se_whole(se_block < 0.5 ? se_wholes.x
			   : se_block < 1.5 ? se_wholes.y
			   : se_block < 2.5 ? se_wholes.z : se_wholes.w);
			 }
			 gl_FragColor = b / 255.0;
			}
			""";

	private ValueBytes() {
	}

	// What stands before the shader, in one line. gl_FragCoord is mediump
	// here, and the shader's own gl_FragColor and gl_FragData plain
	// variables of their precision.
	static String declarations() {
		var made = new StringBuilder("uniform highp vec4 se_asked; " +
				"mediump vec4 se_pixel; mediump float se_block; " +
				"mediump vec4 se_gl_FragColor; " +
				"mediump vec4 se_gl_FragData[gl_MaxDrawBuffers]; " +
				"bool se_is; highp vec4 se_reals; highp ivec4 se_wholes; " +
				"highp int se_kind; highp int se_times;");
		add(made, ValueProbe.FLOAT, "highp ", "float", "vec", "0.0");
		add(made, ValueProbe.INT, "highp ", "int", "ivec", "0");
		// A bool has no precision.
		add(made, ValueProbe.BOOL, "", "bool", "bvec", "0");
		return made.append(' ').append(BYTES.replace('\n', ' ').trim())
				.append('\n').toString();
	}

	private static void add(StringBuilder made, int kind, String precision,
			String one, String more, String rest) {
		for (int size = 1; size <= 4; ++size) {
			made.append(" bool se_probe(").append(precision)
					.append(size == 1 ? one : more + size).append(" v) { ")
					.append(kind == ValueProbe.FLOAT ? "se_reals = vec4(v"
							: "se_wholes = ivec4(v");
			for (int i = size; i < 4; ++i) {
				made.append(", ").append(rest);
			}
			made.append("); se_kind = ").append(kind * 16 + size)
					.append("; ++se_times; return true; }");
		}
	}

	static String main(String probe) {
		return "\nvoid main() { se_block = floor(gl_FragCoord.x * 0.5); " +
				"se_pixel = vec4(se_asked.x - se_block * 2.0, se_asked.y, " +
				"0.0, 0.0); se_kind = 0; se_times = 0; se_main(); " + probe + "se_write(); }\n";
	}
}
