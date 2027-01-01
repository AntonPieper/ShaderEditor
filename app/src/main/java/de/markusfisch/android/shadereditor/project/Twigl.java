package de.markusfisch.android.shadereditor.project;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.tree.ShaderTree.Meaning.Kind;

/**
 * A shader in the short form of twigl.app (its modes geeker and geekest,
 * also with two outputs), converted: above the author's code only what it
 * uses, and in it the 0 WebGL gives variables without a value. twigl's names are ordinary variables that main fills,
 * as a name of the author's own may hide one.
 *
 * @param text  the converted file
 * @param code  where the author's code starts in it
 * @param line  the line, from 1, of the original that first uses a name
 *              only twigl declares
 * @param sound whether it reads twigl's sound, which the app has not
 */
public record Twigl(String text, int code, int line, boolean sound) {
	// A post has far less; a build looks at no more than this.
	private static final int LONGEST = 1 << 14;
	// What the form leaves out: who writes one of these writes a shader of
	// another kind, or has not finished it.
	private static final Pattern OTHER = Pattern.compile("\\b(?:uniform|" +
			"precision|mainImage|varying)\\b|#\\s*(?:version|include|pragma)\\b");
	private static final Pattern OLD = Pattern.compile("\\bgl_FragColor\\b");
	// The hashtag that ends a copied post.
	private static final Pattern TAG = Pattern.compile(
			"(?m)^[ \\t]*#(?=[^\\x00-\\x7F])[^\\n]*\\s*\\z");
	private static final String AUTHORS = "twiglMain";

	// What declares each, and what main fills it with.
	private static final Map<String, String[]> INPUTS = new LinkedHashMap<>();
	// What geekest declares besides, by name.
	private static final Map<String, String> HELPERS = new LinkedHashMap<>();
	private static final Set<String> UNIFORMS = Set.of("resolution", "mouse",
			"time", "frame");
	// twigl's names and those.
	private static final Set<String> NAMES = new HashSet<>(UNIFORMS);

	static {
		INPUTS.put("r", new String[]{"vec2 resolution;\nvec2", "resolution"});
		INPUTS.put("m", new String[]{"vec2 mouse;\nvec2", "mouse"});
		INPUTS.put("t", new String[]{"float time;\nfloat", "time"});
		// twigl counts from 1.
		INPUTS.put("f", new String[]{"highp int frame;\nfloat", "float(frame + 1)"});
		HELPERS.put("FC", "#define FC gl_FragCoord\n");
		HELPERS.put("PI", "const float PI = 3.141592653589793;\n");
		HELPERS.put("PI2", "const float PI2 = 6.283185307179586;\n");
		HELPERS.put("hsv", """
				vec3 hsv(float h, float s, float v) {
					vec3 p = abs(fract(h + vec3(3.0, 2.0, 1.0) / 3.0) * 6.0 - 3.0);
					return v * mix(vec3(1.0), clamp(p - 1.0, 0.0, 1.0), s);
				}
				""");
		HELPERS.put("rotate2D", "mat2 rotate2D(float r) { " +
				"return mat2(cos(r), sin(r), -sin(r), cos(r)); }\n");
		HELPERS.put("rotate3D", """
				mat3 rotate3D(float angle, vec3 axis) {
					float c = cos(angle);
					vec3 a = normalize(axis), s = a * sin(angle), b = a * (1.0 - c);
					return mat3(a * b.x + vec3(c, s.z, -s.y), a * b.y + vec3(-s.z, c, s.x),
							a * b.z + vec3(s.y, -s.x, c));
				}
				""");
		HELPERS.put("fsnoise", "float fsnoise(vec2 c) { return fract(sin(" +
				"dot(c, vec2(12.9898, 78.233))) * 43758.5453); }\n");
		HELPERS.put("fsnoiseDigits", "float fsnoiseDigits(vec2 c) { return " +
				"fract(sin(dot(c, vec2(0.129898, 0.78233))) * 437.585453); }\n");
		HELPERS.put("snoise2D", """
				float snoise2D(vec2 v) {
					vec2 i = floor(v + dot(v, vec2(0.366025403784439)));
					vec2 x0 = v - i + dot(i, vec2(0.211324865405187));
					vec2 i1 = x0.x > x0.y ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
					vec2 x1 = x0 + 0.211324865405187 - i1, x2 = x0 - 0.577350269189626;
					i = mod289(i);
					vec3 p = permute(permute(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
					vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x1, x1), dot(x2, x2)), 0.0);
					vec3 x = 2.0 * fract(p * 0.024390243902439) - 1.0;
					vec3 h = abs(x) - 0.5, a = x - floor(x + 0.5);
					m = m * m * m * m * (1.79284291400159 - 0.85373472095314 * (a * a + h * h));
					return 130.0 * dot(m, a * vec3(x0.x, x1.x, x2.x) + h * vec3(x0.y, x1.y, x2.y));
				}
				""");
		HELPERS.put("snoise3D", """
				float snoise3D(vec3 v) {
					vec3 i = floor(v + dot(v, vec3(1.0 / 3.0)));
					vec3 x0 = v - i + dot(i, vec3(1.0 / 6.0));
					vec3 g = step(x0.yzx, x0.xyz), l = 1.0 - g;
					vec3 i1 = min(g.xyz, l.zxy), i2 = max(g.xyz, l.zxy);
					vec3 x1 = x0 - i1 + 1.0 / 6.0, x2 = x0 - i2 + 1.0 / 3.0, x3 = x0 - 0.5;
					i = mod289(i);
					vec4 j = permute(permute(permute(i.z + vec4(0.0, i1.z, i2.z, 1.0)) +
							i.y + vec4(0.0, i1.y, i2.y, 1.0)) + i.x + vec4(0.0, i1.x, i2.x, 1.0));
					j -= 49.0 * floor(j * 0.142857142857 * 0.142857142857);
					vec4 k = floor(j * 0.142857142857);
					vec4 x = k * 0.285714285714 - 0.9285714285715;
					vec4 y = floor(j - 7.0 * k) * 0.285714285714 - 0.9285714285715;
					vec4 h = 1.0 - abs(x) - abs(y), sh = -step(h, vec4(0.0));
					x += (floor(x) * 2.0 + 1.0) * sh;
					y += (floor(y) * 2.0 + 1.0) * sh;
					vec4 m = max(0.6 - vec4(dot(x0, x0), dot(x1, x1), dot(x2, x2), dot(x3, x3)), 0.0);
					m = m * m;
					return 42.0 * dot(m * m, taylorInvSqrt(x * x + y * y + h * h) *
							(x * vec4(x0.x, x1.x, x2.x, x3.x) + y * vec4(x0.y, x1.y, x2.y, x3.y) +
							h * vec4(x0.z, x1.z, x2.z, x3.z)));
				}
				""");
		HELPERS.put("snoise4D", """
				vec4 grad4(float j) {
					vec3 p = floor(fract(j * vec3(1.0 / 294.0, 1.0 / 49.0, 1.0 / 7.0)) * 7.0) * (1.0 / 7.0) - 1.0;
					vec4 g = vec4(p, 1.5 - dot(abs(p), vec3(1.0)));
					vec4 s = vec4(lessThan(g, vec4(0.0)));
					g.xyz += (s.xyz * 2.0 - 1.0) * s.w;
					return g * taylorInvSqrt(vec4(dot(g, g)));
				}
				float snoise4D(vec4 v) {
					vec4 i = floor(v + dot(v, vec4(0.309016994374947451)));
					vec4 x0 = v - i + dot(i, vec4(0.138196601125011));
					vec3 a = step(x0.yzw, x0.xxx), b = step(x0.zww, x0.yyz);
					vec4 o = vec4(a.x + a.y + a.z, 1.0 - a) + vec4(0.0, b.x + b.y, 1.0 - b.xy) +
							vec4(0.0, 0.0, b.z, 1.0 - b.z);
					vec4 i3 = clamp(o, 0.0, 1.0), i2 = clamp(o - 1.0, 0.0, 1.0), i1 = clamp(o - 2.0, 0.0, 1.0);
					vec4 x1 = x0 - i1 + 0.138196601125011, x2 = x0 - i2 + 0.276393202250021;
					vec4 x3 = x0 - i3 + 0.414589803375032, x4 = x0 - 0.447213595499958;
					i = mod289(i);
					float j = permute(permute(permute(permute(i.w) + i.z) + i.y) + i.x);
					vec4 k = permute(permute(permute(permute(i.w + vec4(i1.w, i2.w, i3.w, 1.0)) +
							i.z + vec4(i1.z, i2.z, i3.z, 1.0)) + i.y + vec4(i1.y, i2.y, i3.y, 1.0)) +
							i.x + vec4(i1.x, i2.x, i3.x, 1.0));
					vec3 m = max(0.6 - vec3(dot(x0, x0), dot(x1, x1), dot(x2, x2)), 0.0);
					vec2 n = max(0.6 - vec2(dot(x3, x3), dot(x4, x4)), 0.0);
					m = m * m, n = n * n;
					return 49.0 * (dot(m * m, vec3(dot(grad4(j), x0), dot(grad4(k.x), x1), dot(grad4(k.y), x2))) +
							dot(n * n, vec2(dot(grad4(k.z), x3), dot(grad4(k.w), x4))));
				}
				""");
		NAMES.addAll(INPUTS.keySet());
		NAMES.addAll(HELPERS.keySet());
		NAMES.addAll(List.of("s", "b", "b0", "b1", "o", "o0", "o1"));
	}

	/**
	 * src converted, or null unless it surely is the form: it runs once it
	 * is converted, as far as the syntax tree can tell, and not before.
	 */
	public static Twigl of(String src) {
		if (src.length() > LONGEST || OTHER.matcher(src).find()) {
			return null;
		}
		src = TAG.matcher(src).replaceFirst("//$0");
		boolean old = OLD.matcher(src).find();
		ShaderTree tree = ShaderTree.readIn(src, old ? 100 : 300);
		boolean main = tree.definesMain();
		if (!main && !tree.isBroken()) {
			return null; // Declarations alone, as of an include.
		}
		String open = main ? "" : "void main() {\n";
		String close = main ? "" : "\n}\n";
		tree = main ? tree : ShaderTree.readIn(open + src + close, old ? 100 : 300);
		Set<String> used = new HashSet<>();
		int first = Integer.MAX_VALUE;
		for (ShaderTree.Reference at : tree.references(NAMES)) {
			ShaderTree.Meaning meaning = at.meaning();
			int start = at.start() - open.length();
			String name = src.substring(start, at.end() - open.length());
			boolean none = meaning != null && meaning.kind() == Kind.NOT_DECLARED;
			if (none && !meaning.guess()) {
				used.add(name);
				first = Math.min(first, start);
			} else if (none || meaning != null && (UNIFORMS.contains(name)
					? meaning.global() : HELPERS.containsKey(name) &&
					at.start() == meaning.start() && src.substring(at.end() -
					open.length()).trim().startsWith("("))) {
				// The device may leave the name out; or the app's uniform of
				// that name, or a helper, meets one of the author's.
				return null;
			}
		}
		boolean one = used.contains("o");
		boolean two = used.contains("o0") || used.contains("o1");
		// One name alone may be a variable somebody forgot to declare.
		if (used.size() < 2 && !used.contains("FC") ||
				(old ? one || two || !used.contains("r") &&
						!used.contains("t") && !used.contains("FC")
						: one == two)) {
			return null;
		}
		// Nor may a global get its value from what main fills later. Read as
		// ES 3.00, where no header of a for has to be a constant.
		ShaderTree globals = ShaderTree.readIn(main ? src : "", 300);
		for (String name : INPUTS.keySet()) {
			if (used.contains(name) && globals.placeOf(name, Set.of()) ==
					ShaderTree.Place.CONSTANT) {
				return null;
			}
		}
		StringBuilder code = new StringBuilder(src);
		List<ShaderTree.Unset> plain = tree.plainVariables();
		for (int i = plain.size(); i-- > 0; ) {
			code.insert(plain.get(i).at() - open.length(),
					"=" + plain.get(i).zero());
		}
		String head = head(used, old, two, main);
		String text = head + code + close;
		return runs(text) ? new Twigl(text, head.length(),
				SourceText.lines(src.substring(0, first) + "|").size(),
				used.contains("s")) : null;
	}

	// Whether text reads without an error and declares all it names.
	private static boolean runs(String text) {
		ShaderTree tree = ShaderTree.read(text);
		if (tree.isBroken()) {
			return false;
		}
		for (ShaderTree.Reference at : tree.references(new HashSet<>(
				Arrays.asList(("main " + text).split("\\W+"))))) {
			Kind kind = at.meaning() != null ? at.meaning().kind() : null;
			if (kind == Kind.NOT_DECLARED || kind == Kind.NOT_READ || kind == Kind.DECLARED_TWICE) {
				return false;
			}
		}
		return true;
	}

	private static String head(Set<String> used, boolean old, boolean two,
			boolean main) {
		StringBuilder sb = new StringBuilder(old ? "" : "#version 300 es\n")
				.append("precision highp float;\nprecision highp int;\n\n")
				.append("// twigl's names, filled from the app's in main().\n");
		StringBuilder fill = new StringBuilder();
		for (Map.Entry<String, String[]> input : INPUTS.entrySet()) {
			String name = input.getKey();
			String[] of = input.getValue();
			if (used.contains(name)) {
				sb.append("uniform " + of[0] + " " + name + ";\n");
				fill.append("\t" + name + " = " + of[1] + ";\n");
			}
		}
		if (used.contains("s")) {
			sb.append("// twigl's sound, which is not carried over.\n" +
					"const float s = 0.0;\n");
		}
		boolean past = false;
		for (String name : two ? List.of("b0", "b1") : List.of("b")) {
			if (used.contains(name)) {
				past = true;
				sb.append("#pragma se input self frame=previous " +
						(two ? "output=o" + name.charAt(1) + " " : "") +
						"filter=linear\nuniform highp sampler2D " + name + ";\n");
			}
		}
		// twigl keeps the frame before in floats.
		String format = past ? "#pragma se output format=rgba16f\n" : "";
		for (String name : old ? List.of("gl_FragColor")
				: two ? List.of("o0", "o1") : List.of("o")) {
			sb.append(format + (two ? "layout(location = " + name.charAt(1) +
					") " : "") + (old ? "" : "out vec4 " + name + ";\n"));
			fill.append("\t" + name + " = vec4(0.0);\n");
		}
		helpers(sb.append('\n'), used);
		if (main) {
			sb.append("void " + AUTHORS + "();\n\n");
		}
		sb.append("void main() {\n").append(fill);
		return sb.append(main ? "\t" + AUTHORS + "();\n}\n\n" +
				"#define main " + AUTHORS + "\n\n" : "\n").toString();
	}

	private static void helpers(StringBuilder sb, Set<String> used) {
		if (!Collections.disjoint(used, List.of("snoise2D", "snoise3D", "snoise4D"))) {
			sb.append("""
					// Simplex noise by Ian McEwan, Ashima Arts. Distributed under the MIT License.
					// Copyright (C) 2011 Ashima Arts. All rights reserved.
					// https://github.com/ashima/webgl-noise
					vec4 taylorInvSqrt(vec4 r) { return 1.79284291400159 - 0.85373472095314 * r; }
					""");
			for (String type : List.of("float", "vec2", "vec3", "vec4")) {
				sb.append("""
						T mod289(T x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
						T permute(T x) { return mod289((x * 34.0 + 1.0) * x); }
						""".replace("T ", type + " "));
			}
		}
		for (Map.Entry<String, String> helper : HELPERS.entrySet()) {
			if (used.contains(helper.getKey())) {
				sb.append(helper.getValue());
			}
		}
		sb.append(sb.charAt(sb.length() - 2) == '\n' ? "" : "\n");
	}
}
