package de.markusfisch.android.shadereditor.opengl;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import de.markusfisch.android.shadereditor.editor.Analysis;
import de.markusfisch.android.shadereditor.editor.AnalysisScheduler;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.LineStyles;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

/**
 * What the app does with one file, step after step, for LargeTextTest: open
 * it, colour and analyse it, build it, read its names and type into it. A
 * JVM of its own with a fixed heap runs it, so whether it fits depends on
 * what is kept alone, not on when the collector runs. Prints OK and what
 * was given up, or the step that ran out of memory. With -Dlive=true, what
 * is kept after each step.
 */
public final class LargeTextRun {
	private static final class Main implements AnalysisScheduler.MainThread {
		private final List<Runnable> tasks = new ArrayList<>();

		@Override
		public void post(Runnable task, long delayMillis) {
			tasks.add(task);
		}

		@Override
		public void cancel(Runnable task) {
			tasks.remove(task);
		}

		private void run() {
			while (!tasks.isEmpty()) {
				tasks.remove(0).run();
			}
		}
	}

	private static String step = "";

	private static void step(String name) {
		step = name;
		if (Boolean.getBoolean("live")) {
			System.gc();
			Runtime runtime = Runtime.getRuntime();
			System.out.printf("%-10s %.1f MB%n", name,
					(runtime.totalMemory() - runtime.freeMemory()) /
							1048576.0);
		}
	}

	// form, size in KiB, the folder of the test.
	public static void main(String[] args) throws IOException {
		try {
			System.out.println("OK" + run(new File(args[2]), args[0],
					Integer.parseInt(args[1]) * 1024));
		} catch (OutOfMemoryError e) {
			StringBuilder at = new StringBuilder("out of memory: " + step);
			for (StackTraceElement frame : e.getStackTrace()) {
				if (frame.getClassName().contains("shadereditor")) {
					at.append(" < ").append(frame.getFileName()).append(':')
							.append(frame.getLineNumber());
				}
			}
			System.out.println(at);
		}
	}

	private static String run(File folder, String form, int size)
			throws IOException {
		File root = new File(folder, "project");
		root.mkdirs();
		write(new File(root, "main.frag"), form, size);
		ProjectOnDisk disk = new ProjectOnDisk(folder);
		OpenProject project = disk.project;
		ProjectPath path = ProjectPath.parse("main.frag").value();
		step("open");
		String[] problem = {null};
		project.load(path, ProjectStore.UNKNOWN, told -> problem[0] = told);
		disk.settle();
		if (problem[0] != null) {
			return " not opened: " + problem[0];
		}
		Document document = project.show(path);
		LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		Main main = new Main();
		Analysis[] analysis = {null};
		AnalysisScheduler scheduler = new AnalysisScheduler(document,
				GlslSyntax.INSTANCE, 0, Runnable::run, main,
				made -> analysis[0] = made);
		OpenProject.Build[] built = {null};
		PlanSource linked = null;
		String without = "";
		// Twice more: the build and the names before are kept while the
		// next are made.
		for (int round = 0; round < 3; ++round) {
			step("analyse " + round);
			main.run();
			for (LineStyles.Continuation next;
					(next = styles.continuation()) != null; ) {
				LineStyles.Result result = next.run(1 << 19);
				while (styles.apply(result)) {
					Thread.yield();
				}
			}
			without += analysis[0].isGivenUp() ? " no names" : "";
			step("build " + round);
			project.prepare(BuiltinNames.ALL, build -> built[0] = build);
			disk.settle();
			Preparation made = built[0].preparation();
			if (made.plan() == null) {
				without += " " + made.diagnostics().get(0).message();
			} else {
				step("link " + round);
				linked = PlanSource.of(made.plan().programs().get(0), 3,
						new ArrayList<>());
			}
			step("scope " + round);
			project.scope(path, BuiltinNames.ALL).read(() -> {
			});
			disk.settle();
			step("type " + round);
			document.type(0, 0, Text.of("/"));
			document.type(1, 1, Text.of("/"));
			disk.later();
		}
		step("kept");
		// All of it is reachable until here, as in the app.
		scheduler.close();
		return document.text().length() > 0 && (linked == null ||
				linked.fTimeMax() > 0) ? without : " nothing";
	}

	private static void write(File file, String form, int size)
			throws IOException {
		try (var out = Files.newBufferedWriter(file.toPath(),
				StandardCharsets.UTF_8)) {
			String head = "precision highp float;\nuniform float u_one;\n";
			out.write(head);
			StringBuilder main = new StringBuilder(
					"void main() {\n\tfloat x = 0.0;\n");
			int at = head.length() + 200;
			for (int n = 0; ; ++n) {
				String part = form.equals("comments")
						? "// The quick brown fox jumps over the lazy dog, " +
								"again and again.\n"
						: "float g" + n + "(float x) {\n" +
								"\tx = abs(x - u_one);\n".repeat(100) +
								"\treturn x;\n}\n";
				String call = form.equals("comments") ? ""
						: "\tx = g" + n + "(x);\n";
				at += part.length() + call.length();
				if (at > size) {
					break;
				}
				out.write(part);
				main.append(call);
			}
			out.write(main.append("\tgl_FragColor = vec4(x);\n}\n")
					.toString());
		}
	}
}
