package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One shader file with its literal includes expanded statically.
 */
public final class SourceAssembly {
	public record Dependency(ProjectPath path, String revision) {
		// The revision of a file that is there and was not read.
		public static final String PRESENT = "present";
	}

	// One assembled line as the scan of its own file saw it. boundary:
	// an include lies between it and the line before; guarded: its file
	// is wrapped in its own include guard.
	record Line(
			String raw,
			String code,
			SourceLocation at,
			boolean boundary,
			PreprocessorScan.Directive directive,
			boolean guarded) {
		// Otherwise code is raw without a trailing // comment.
		boolean blockComment() {
			return !raw.startsWith(code);
		}
	}

	private final List<Line> source;
	private final List<String> lines;
	private final List<ProjectDiagnostic> diagnostics;
	private final int versionLine;
	private final ProjectPath unread;
	private final SourceMap sourceMap;

	private SourceAssembly(
			List<Line> source,
			List<ProjectDiagnostic> diagnostics,
			int versionLine,
			ProjectPath unread) {
		this.source = List.copyOf(source);
		this.diagnostics = List.copyOf(diagnostics);
		this.versionLine = versionLine;
		this.unread = unread;
		List<String> lines = new ArrayList<>(source.size());
		List<SourceLocation> map = new ArrayList<>(source.size());
		for (Line line : source) {
			lines.add(line.raw);
			map.add(line.at);
		}
		this.lines = List.copyOf(lines);
		sourceMap = new SourceMap(map);
	}

	public static SourceAssembly assemble(
			ProjectFiles files,
			ProjectPath entry,
			ProjectLimits limits) {
		Assembler assembler = new Assembler(files, entry, limits);
		assembler.expand(entry, null, "");
		return new SourceAssembly(assembler.assembled, assembler.diagnostics,
				assembler.versionLine,
				assembler.unread);
	}

	// Incomplete when diagnostics contain an error.
	public List<String> lines() {
		return lines;
	}

	public SourceMap sourceMap() {
		return sourceMap;
	}

	public List<ProjectDiagnostic> diagnostics() {
		return diagnostics;
	}

	// From 1; generated lines go after it: the #version line, or the line
	// that closes a block comment opened on it; 0 without #version.
	public int versionLine() {
		return versionLine;
	}

	// The first file named that could not be read, absent or not UTF-8;
	// null when every one could.
	public ProjectPath unread() {
		return unread;
	}

	List<Line> source() {
		return source;
	}

	private record LoadedFile(List<String> lines, PreprocessorScan scan,
			boolean guarded) {
	}

	private static final class Assembler {
		private final List<Line> assembled = new ArrayList<>();
		private final List<ProjectDiagnostic> diagnostics = new ArrayList<>();
		private final Map<ProjectPath, LoadedFile> loaded = new HashMap<>();
		private final Map<ProjectPath, String> unreadable = new HashMap<>();
		private final List<ProjectPath> stack = new ArrayList<>();
		private final ProjectFiles files;
		private final ProjectPath entry;
		private final ProjectLimits limits;
		private int versionLine;
		private ProjectPath unread;
		private int expansions;
		private long bytes;
		private boolean stopped;
		private boolean boundary;
		// The file that marks the project folder of entry, once searched;
		// null when none does.
		private ProjectPath marker;
		private boolean searched;

		private Assembler(
				ProjectFiles files,
				ProjectPath entry,
				ProjectLimits limits) {
			this.files = files;
			this.entry = entry;
			this.limits = limits;
		}

		// where: said behind why file cannot be read.
		private void expand(ProjectPath file, SourceLocation from,
				String where) {
			LoadedFile source = load(file, from, where);
			if (source == null) {
				return;
			}
			stack.add(file);
			List<PreprocessorScan.Directive> directives =
					source.scan.directives();
			int next = 0;
			int versionEnd = 0;
			for (int i = 0; i < source.lines.size() && !stopped; ++i) {
				SourceLocation here = new SourceLocation(file, i + 1, from);
				PreprocessorScan.Directive directive = null;
				if (next < directives.size() &&
						directives.get(next).line() == i + 1) {
					directive = directives.get(next++);
				}
				Line line = new Line(source.lines.get(i),
						source.scan.code().get(i), here, boundary, directive,
						source.guarded);
				if (directive != null &&
						directive.kind() == PreprocessorScan.Kind.INCLUDE) {
					if (line.blockComment()) {
						error(here, "Block comments are not allowed on a " +
								"line with #include, use a trailing // comment");
					}
					boundary = true;
					include(file, directive.argument(), here);
					boundary = true;
					continue;
				}
				if (directive != null && from == null && versionLine == 0 &&
						directive.kind() == PreprocessorScan.Kind.VERSION) {
					versionEnd = directive.end();
				}
				if (i + 1 == versionEnd) {
					versionLine = assembled.size() + 1;
				}
				emit(line);
			}
			stack.remove(stack.size() - 1);
		}

		private void include(
				ProjectPath file,
				String operand,
				SourceLocation here) {
			boolean angle = operand.startsWith("<");
			if (!angle && !operand.startsWith("\"")) {
				error(here, "#include needs a literal \"relative/path\", " +
						"macros are not expanded: " + operand);
				return;
			}
			int close = operand.indexOf(angle ? '>' : '"', 1);
			if (close < 0) {
				error(here, "Include path has no closing " +
						(angle ? ">" : "quote"));
				return;
			} else if (!operand.substring(close + 1).isBlank()) {
				error(here, "Unexpected text after include path: " +
						operand.substring(close + 1).strip());
				return;
			}
			String reference = operand.substring(1, close);
			ProjectPath target;
			String where = "";
			if (angle) {
				target = library(reference, operand.substring(0, close + 1),
						here);
				if (target == null) {
					return;
				}
				String folder = marker.getFolder();
				where = " (<...> looks in lib/ of the project folder" +
						(folder.isEmpty() ? ", the top one" : " " + folder) +
						", marked by " + marker + ")";
			} else {
				ProjectParseResult<ProjectPath> resolved =
						ProjectPath.resolve(file, reference);
				if (!resolved.isSuccess()) {
					error(here, resolved.diagnostic().message());
					return;
				}
				target = resolved.value();
			}
			String refusal = ShaderLanguage.of(target.toString())
					.refusal(target);
			if (refusal != null) {
				// Read all the same, so that it stays a dependency.
				load(target, here, where);
				error(here, refusal);
			} else if (stack.contains(target)) {
				StringBuilder chain = new StringBuilder("Include cycle: ");
				for (ProjectPath path : stack) {
					chain.append(path).append(" -> ");
				}
				error(here, chain.append(target).toString());
			} else if (stack.size() > limits.includeDepth()) {
				error(here, "Includes are nested deeper than the limit of " +
						limits.includeDepth());
			} else if (expansions >= limits.includeExpansions()) {
				error(here, "Includes are expanded more often than the " +
						"limit of " + limits.includeExpansions());
				stopped = true;
			} else {
				++expansions;
				expand(target, here, where);
			}
		}

		// The file <reference> means, or null after saying why it means
		// none.
		private ProjectPath library(
				String reference,
				String written,
				SourceLocation here) {
			ProjectParseResult<ProjectPath> below =
					ProjectPath.parse(reference);
			if (!below.isSuccess()) {
				error(here, below.diagnostic().message()
						.replace("the project folder", "lib/"));
			} else if (files.top() == ProjectFiles.Top.ONE_FILE) {
				error(here, written + " is looked for in lib/ of the project " +
						"folder. " + DocumentProjectFiles.OPEN_FOLDER);
			} else if (marker() == null) {
				error(here, written + " is looked for in lib/ of a project, " +
						"and this file is in no project: a " +
						ProjectManifest.MAIN + " or " + ProjectManifest.FILE +
						" in a folder makes it one");
			} else {
				String folder = marker.getFolder();
				return ProjectPath.of((folder.isEmpty() ? "" : folder + "/") +
						"lib/" + below.value());
			}
			return null;
		}

		// Upwards from the pass file; only whether a file is there counts.
		private ProjectPath marker() {
			if (searched) {
				return marker;
			}
			searched = true;
			String folder = entry.getFolder();
			while (!folder.isEmpty() ||
					files.top() != ProjectFiles.Top.HOLDS_PROJECTS) {
				String in = folder.isEmpty() ? "" : folder + "/";
				ProjectPath manifest =
						ProjectPath.of(in + ProjectManifest.FILE);
				if (files.look(manifest)) {
					// Read, for a copy of the files to keep it.
					files.read(manifest);
					marker = manifest;
					break;
				}
				ProjectPath main = ProjectPath.of(in + ProjectManifest.MAIN);
				if (files.look(main)) {
					marker = main;
					break;
				}
				if (folder.isEmpty()) {
					break;
				}
				folder = folder.substring(0,
						Math.max(0, folder.lastIndexOf('/')));
			}
			return marker;
		}

		private LoadedFile load(ProjectPath file, SourceLocation from,
				String where) {
			SourceLocation site = from != null
					? from
					: new SourceLocation(file, 0, null);
			if (loaded.containsKey(file)) {
				LoadedFile source = loaded.get(file);
				if (source == null) {
					error(site, unreadable.get(file));
				}
				return source;
			}
			ProjectFiles.Read read = files.read(file);
			loaded.put(file, null);
			if (!(read instanceof ProjectFiles.Content content)) {
				return unreadable(site, file,
						CapturedFiles.problem(file, read) + where);
			}
			String text = SourceText.decode(content.bytes());
			if (text == null) {
				return unreadable(site, file, "File is not UTF-8 text: " + file);
			}
			List<String> lines = SourceText.lines(text);
			PreprocessorScan scan = PreprocessorScan.scan(lines, file);
			for (ProjectDiagnostic problem : scan.diagnostics()) {
				error(new SourceLocation(file, problem.line(), from),
						problem.message());
			}
			for (PreprocessorScan.Directive directive : scan.directives()) {
				SourceLocation at = new SourceLocation(file,
						directive.line(), from);
				if (directive.kind() == PreprocessorScan.Kind.VERSION &&
						!file.equals(entry)) {
					error(at, "#version belongs in the running shader, " +
							"not in an included file");
				} else if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
						directive.argument().matches("(?s)once(?:\\s.*)?")) {
					report(ProjectDiagnostic.Severity.WARNING, at,
							"#pragma once is not supported, use an include " +
									"guard: #ifndef NAME, #define NAME, #endif");
				}
			}
			LoadedFile source = new LoadedFile(lines, scan,
					guarded(scan.directives()));
			loaded.put(file, source);
			return source;
		}

		// #ifndef NAME, #define NAME, and the #endif that closes the first
		// is the last directive: all of the file is inside one block.
		private static boolean guarded(
				List<PreprocessorScan.Directive> directives) {
			int n = directives.size();
			if (n < 3 || directives.get(0).kind() !=
					PreprocessorScan.Kind.IFNDEF ||
					!directives.get(1).name().equals("define") ||
					directives.get(n - 1).kind() !=
							PreprocessorScan.Kind.ENDIF ||
					!directives.get(1).argument().split("\\s+")[0].equals(
							directives.get(0).argument())) {
				return false;
			}
			for (int i = 0; i < n; ++i) {
				if ((directives.get(i).depth() == 0) != (i == 0 ||
						i == n - 1)) {
					return false;
				}
			}
			return true;
		}

		private LoadedFile unreadable(
				SourceLocation site,
				ProjectPath file,
				String message) {
			unreadable.put(file, message);
			unread = unread == null ? file : unread;
			error(site, message);
			return null;
		}

		private void emit(Line line) {
			bytes += line.raw().getBytes(StandardCharsets.UTF_8).length + 1;
			if (bytes > limits.sourceBytes()) {
				error(line.at(), "Assembled source is larger than the limit " +
						"of " + limits.sourceBytes() + " bytes");
				stopped = true;
				return;
			}
			assembled.add(line);
			boundary = false;
		}

		private void error(SourceLocation at, String message) {
			report(ProjectDiagnostic.Severity.ERROR, at, message);
		}

		private void report(
				ProjectDiagnostic.Severity severity,
				SourceLocation at,
				String message) {
			StringBuilder sb = new StringBuilder(message);
			String separator = " (included from ";
			for (SourceLocation site = at.includedFrom(); site != null;
					site = site.includedFrom()) {
				sb.append(separator).append(site);
				separator = ", ";
			}
			if (at.includedFrom() != null) {
				sb.append(')');
			}
			diagnostics.add(new ProjectDiagnostic(severity, sb.toString(),
					at.file(), at.line()));
		}
	}
}
