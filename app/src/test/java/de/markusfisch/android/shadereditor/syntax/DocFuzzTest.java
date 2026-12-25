package de.markusfisch.android.shadereditor.syntax;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.tree.ShaderTree;

// Comments of every style, with code round them, read, written, changed,
// removed and created: the code stays, and unchanged lines too. Each kind
// of failure is told with its shortest case.
public class DocFuzzTest {
	static final String[] W = {"-", "*", "#", "1.", ">", "`x`", "@param", "\\", "|", "```", "/", "**b**", "*/", "/*",
			"===", "---", "<b>", "\uD83D\uDE00", "\u00DCber", "//", "~~~", "1)", "+", "*", "a\\", "[l](x)", "_", "@return", "<", "!"};
	static final String[] LEAD = {"", "", "", "", "- ", "* ", "# ", "> ", "    ", "\t", "  - ", "1. ", "| ", "@param x ", "@brief ", "```", "~~~", "> - ", "  ", "<p>"};
	static final String[] TRAIL = {"", "", "", "", "", "", " ", "\t", "  "};
	static final String[] CODE = {"uniform float x;", "#version 300 es", "#if 0", "#endif", "#ifdef X", "void main() {", "}", "precision mediump float;",
			"#pragma se control slider", "#define A 1 \\", "// plain", "/* p */", "int a; /* q", "", "", "// p \\"};
	private final Map<String, String> least = new TreeMap<>();
	private static int word;

	private void fail(String kind, String detail) {
		String old = least.get(kind);
		if (old == null || detail.length() < old.length()) least.put(kind, detail);
	}

	static String show(String s) {
		return s.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t").replace("\uFEFF", "<BOM>");
	}

	static String words(Random r, boolean plain) {
		StringBuilder sb = new StringBuilder("w" + (++word) + "w");
		for (int k = r.nextInt(9); k > 0; --k) {
			sb.append(' ').append(plain || r.nextInt(5) > 0 ? "w" + (++word) + "w" : W[r.nextInt(W.length)]);
		}
		return sb.toString();
	}

	static String nl(Random r, int mode) {
		return mode == 0 ? "\n" : mode == 1 ? "\r\n" : r.nextBoolean() ? "\n" : "\r\n";
	}

	static String comment(Random r, int mode, boolean plain, boolean slashOk) {
		int n = 1 + r.nextInt(6);
		int style = r.nextInt(8);
		String in = new String[]{"", "", "\t", "  "}[r.nextInt(4)];
		StringBuilder sb = new StringBuilder();
		String[] lines = new String[n];
		for (int i = 0; i < n; ++i) {
			lines[i] = r.nextInt(4) == 0 ? "" : LEAD[r.nextInt(LEAD.length)] + words(r, plain);
			lines[i] = style >= 3 ? lines[i].replace("*/", "").replace("/*", "") : lines[i];
		}
		if (style < 3) {
			String m = style == 0 ? "/// " : style == 1 ? "//! " : "///";
			for (int i = 0; i < n; ++i) {
				String line = lines[i].isEmpty() && r.nextInt(3) > 0 ? m.trim() : m + lines[i];
				if (style == 2 && lines[i].startsWith("/")) line = "/// " + lines[i];
				sb.append(i > 0 ? nl(r, mode) + in : "").append(line).append(TRAIL[r.nextInt(TRAIL.length)])
						.append(slashOk && i < n - 1 && r.nextInt(12) == 0 ? "\\" : "");
			}
			return in + sb;
		}
		String open = style == 7 ? "/*!" : "/**";
		String m = style == 3 || style == 7 ? " * " : style == 4 ? " ** " : style == 5 ? "" : "   ";
		boolean inline = r.nextBoolean();
		sb.append(in).append(open).append(inline ? " " : TRAIL[r.nextInt(TRAIL.length)] + nl(r, mode));
		for (int i = 0; i < n; ++i) {
			sb.append(i > 0 ? nl(r, mode) : "");
			if (i > 0 || !inline) sb.append(lines[i].isEmpty() && r.nextInt(3) > 0 ? m.replaceAll(" $", "") : in + m);
			sb.append(lines[i]).append(TRAIL[r.nextInt(TRAIL.length)]);
		}
		return sb.append(r.nextBoolean() ? " " : nl(r, mode) + in + " ").append("*/").toString();
	}

	// Code without comments, blanks folded, as a compiler reads it: "\r" ends a line as "\n" does.
	static String code(String s) {
		s = s.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').replace("\\\n", "");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < s.length(); ++i) {
			if (s.startsWith("//", i)) {
				int e = s.indexOf('\n', i);
				i = (e < 0 ? s.length() : e) - 1;
			} else if (s.startsWith("/*", i)) {
				int e = s.indexOf("*/", i + 2);
				sb.append(e < 0 ? " UNTERMINATED" : " ");
				i = e < 0 ? s.length() : e + 1;
			} else sb.append(s.charAt(i));
		}
		return sb.toString().replaceAll("[ \t]+", " ").replaceAll(" ?\n[ \n]*", "\n").trim();
	}

	static String apply(String t, DocWriter.Edit e) {
		return e == null ? t : t.substring(0, e.from()) + e.text() + t.substring(e.to());
	}

	static List<int[]> free(String t) {
		return GlslKnowledge.descriptions(ShaderTree.read(t), t);
	}

	private void round(Random r) {
		word = 0;
		int mode = r.nextInt(3);
		boolean plain = r.nextInt(3) == 0;
		StringBuilder sb = new StringBuilder(r.nextInt(12) == 0 ? "\uFEFF" : "");
		for (int k = r.nextInt(3); k > 0; --k) sb.append(CODE[r.nextInt(CODE.length)]).append(nl(r, mode));
		sb.append(comment(r, mode, plain, true));
		if (r.nextInt(5) > 0) {
			sb.append(nl(r, mode)).append(nl(r, mode));
			for (int k = r.nextInt(3); k > 0; --k) sb.append(CODE[r.nextInt(CODE.length)]).append(nl(r, mode));
		}
		String t = sb.toString();
		String before = code(t);
		for (int[] c : free(t)) {
			String part = t.substring(c[0], c[1]);
			boolean open = part.startsWith("/*") && !(part.endsWith("*/") && part.length() > 4);
			String md = DocWriter.read(t, c[0], c[1]);
			String same = apply(t, DocWriter.write(t, c[0], c[1], md));
			if (!same.equals(t)) {
				String why = same.replaceAll("[ \t]+(?=\r?\n)", "").equals(t.replaceAll("[ \t]+(?=\r?\n)", ""))
						? "trailing blanks" : part.startsWith("//") && part.contains("\\") ? "backslash" : "other";
				fail("A unchanged, " + why, show(part) + "  =>  " + show(same.substring(c[0], Math.max(c[0], c[1] + same.length() - t.length()))));
			}
			if (open) { fail("unterminated is free", show(t)); continue; }
			String gone = apply(t, DocWriter.write(t, c[0], c[1], ""));
			if (!code(gone).equals(before)) fail("C removal changes code", show(t) + "  =>  " + show(gone));
			// Other text.
			int save = word;
			StringBuilder other = new StringBuilder();
			for (int k = 1 + r.nextInt(4); k > 0; --k) other.append(LEAD[r.nextInt(LEAD.length)]).append(words(r, false)).append(r.nextBoolean() ? "\n" : "\n\n");
			String written = apply(t, DocWriter.write(t, c[0], c[1], other.toString()));
			if (!code(written).equals(before)) fail("C other text changes code", show(t) + " + " + show(other.toString()) + "  =>  " + show(written));
			else {
				List<CommentScan.Comment> all = new CommentScan(written).comments;
				int end = c[1] + written.length() - t.length();
				String once = DocWriter.read(written, c[0], end);
				String twice = apply(written, DocWriter.write(written, c[0], end, once));
				if (!twice.equals(written)) fail("D written is not stable", show(part) + " + " + show(other.toString()) + "  =>  " + show(written.substring(c[0], end)));
				if (!once.replaceAll("\\s+|[\\\\*/>-]", "").equals(other.toString().replaceAll("\\s+|[\\\\*/>-]", "")))
					fail("D words lost", show(part) + " + " + show(other.toString()) + "  =>  " + show(once));
			}
			// One unit changed: only lines that hold its words may go.
			String[] units = md.split("\n", -1);
			int n = r.nextInt(units.length);
			Matcher m = Pattern.compile("w\\d+w").matcher(units[n]);
			if (m.find() && !md.contains("```") && !md.contains("~~~")) {
				Set<String> mine = new HashSet<>();
				do mine.add(m.group()); while (m.find());
				units[n] = units[n].replaceFirst("w\\d+w", "NEW");
				String changed = apply(t, DocWriter.write(t, c[0], c[1], String.join("\n", units)));
				String[] a = t.split("(?<=\n)", -1), b = changed.split("(?<=\n)", -1);
				int from = 0;
				while (from < a.length && from < b.length && a[from].equals(b[from])) ++from;
				int ta = a.length, tb = b.length;
				while (ta > from && tb > from && a[ta - 1].equals(b[tb - 1])) { --ta; --tb; }
				for (int i = from; i < ta; ++i) {
					Matcher w = Pattern.compile("w\\d+w").matcher(a[i]);
					boolean any = false, foreign = false;
					while (w.find()) { any = true; foreign |= !mine.contains(w.group()); }
					if (!any || foreign) {
						fail("B another line changed, " + (a[i].matches("(?s).*[ \t]\r?\n?") ? "trailing blanks" : part.contains("\\") ? "backslash" : "other"),
								show(part) + " unit " + n + "  =>  " + show(changed));
						break;
					}
				}
				if (!code(changed).equals(before)) fail("C change changes code", show(t) + "  =>  " + show(changed));
			}
			word = save;
		}
		// A new one.
		String md = words(r, false);
		String made = apply(t, DocWriter.create(t, md));
		if (!code(made).equals(before) && !before.contains("UNTERM")) fail("E create changes code", show(t) + " + " + show(md) + "  =>  " + show(made));
		if (r.nextInt(4) == 0) {
			boolean found = false;
			for (int[] c : free(made)) if (DocWriter.read(made, c[0], c[1]).contains(md.substring(0, 3))) {
				found = true;
			}
			if (!found && !before.contains("UNTERM")) fail("E created is not found", show(t) + "  =>  " + show(made));
		}
	}

	@Test
	public void theCodeAndTheUnchangedLinesStay() {
		Random r = new Random(1);
		for (int i = 0; i < 20_000; ++i) {
			long seed = r.nextLong();
			try {
				round(new Random(seed));
			} catch (RuntimeException e) {
				throw new AssertionError("seed " + seed, e);
			}
		}
		assertEquals("", String.join("\n", least.keySet().stream()
				.map(kind -> kind + ": " + least.get(kind))
				.toArray(String[]::new)));
	}
}
