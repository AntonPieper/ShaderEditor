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
import de.markusfisch.android.shadereditor.editor.RoomKept;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.project.BuiltinNames;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.Preparation;
import de.markusfisch.android.shadereditor.project.ProjectOnDisk;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.project.ProjectStore;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;

/**
 * What the app does with files, one opened after the other, step after step,
 * for LargeTextTest: open it, run it, colour and analyse it, build it, read
 * its names and type into it. A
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

	// The folder of the test, the MiB kept for the main thread, and for each
	// file its form and its size in KiB.
	public static void main(String[] args) throws IOException {
		RoomKept.set(Long.parseLong(args[1]) << 20);
		try {
			StringBuilder without = new StringBuilder();
			ProjectOnDisk disk = null;
			// As the app has it: the build before draws until the next does.
			for (int i = 2; i < args.length; i += 2) {
				File root = new File(args[0], "project");
				root.mkdirs();
				String name = "f" + i + ".frag";
				write(new File(root, name), args[i],
						Integer.parseInt(args[i + 1]) * 1024);
				disk = disk != null ? disk : new ProjectOnDisk(new File(args[0]));
				without.append(run(disk, name));
				picture = drawn != null ? drawn.preparation() : null;
			}
			System.out.println("OK" + without);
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

	private static OpenProject.Build drawn;
	// Of the file before, for when it runs again (ProjectHolds.Picture).
	private static Preparation picture;

	private static String run(ProjectOnDisk disk, String name) {
		OpenProject project = disk.project;
		ProjectPath path = ProjectPath.parse(name).value();
		step("open");
		String[] problem = {null};
		Document[] shown = {null};
		project.load(path, ProjectStore.UNKNOWN, told -> {
			problem[0] = told == null ? null : told.english();
			shown[0] = told == null ? project.show(path) : null;
		});
		disk.settle();
		if (problem[0] != null) {
			return " not opened: " + problem[0];
		}
		project.runThisFile(path);
		disk.settle();
		Document document = shown[0];
		LineStyles styles = new LineStyles(document, GlslSyntax.INSTANCE,
				LineStyles.BUDGET);
		Main main = new Main();
		Analysis[] analysis = {null};
		AnalysisScheduler scheduler = new AnalysisScheduler(document,
				GlslSyntax.INSTANCE, 0, Runnable::run, main,
				made -> analysis[0] = made);
		OpenProject.Build[] built = {drawn};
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
				try {
					PlanSource.of(made.plan().programs().get(0), 300,
							new ArrayList<>());
					drawn = built[0];
				} catch (OutOfMemoryError e) {
					// As PlanRuntime.link does.
					without += " not linked";
				}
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
		return document.text().length() > 0 ? without : " nothing";
	}

	private static String part(String form, int n) {
		return switch (form) {
			case "comments" -> "// The quick brown fox jumps over the lazy " +
					"dog, again and again.\n";
			case "empty" -> "\n";
			case "ifs" -> "#if 1\n#endif\n";
			default -> "float g" + n + "(float x) {\n" +
					"\tx = abs(x - u_one);\n".repeat(100) +
					"\treturn x;\n}\n";
		};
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
				String part = part(form, n);
				String call = form.equals("code") ? "\tx = g" + n + "(x);\n"
						: "";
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
