package de.markusfisch.android.shadereditor.project;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import de.markusfisch.android.shadereditor.editor.Room;

/**
 * One shader file with its literal includes expanded statically.
 */
public final class SourceAssembly {
	public record Dependency(ProjectPath path, String revision) {
		// The revision of a file that marks a project folder of the build
		// by being there (SPEC 8), read or not.
		static final String MARKS = "marks";

		boolean marks() {
			return MARKS.equals(revision);
		}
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
		assembler.expand(entry, null, false);
		// The list is copied twice.
		assembler.room.take(8 * assembler.assembled.size());
		return new SourceAssembly(assembler.assembled, assembler.diagnostics,
				assembler.versionLine,
				assembler.unread);
	}

	// Incomplete when diagnostics contain an error.
	/** The line of the #define of the guard around all of text, or 0. */
	public static int guard(String text) {
		List<PreprocessorScan.Directive> directives = PreprocessorScan.scan(
				SourceText.lines(text), null).directives();
		return Assembler.guarded(directives) ? directives.get(1).line() : 0;
	}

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
		private final Map<ProjectPath, Said> unreadable = new HashMap<>();
		private final List<ProjectPath> stack = new ArrayList<>();
		private final ProjectFiles files;
		private final ProjectPath entry;
		private final ProjectLimits limits;
		private int versionLine;
		private ProjectPath unread;
		private int expansions;
		private final Room room = new Room();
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

		// library: it was named in <...>.
		private void expand(ProjectPath file, SourceLocation from,
				boolean library) {
			LoadedFile source = load(file, from, library);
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
						error(here, Said.of(Said.Kind.NO_BLOCK_AT_INCLUDE));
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
				error(here, Said.of(Said.Kind.INCLUDE_LITERAL, operand));
				return;
			}
			int close = operand.indexOf(angle ? '>' : '"', 1);
			if (close < 0) {
				error(here, Said.of(angle ? Said.Kind.INCLUDE_NO_ANGLE
						: Said.Kind.INCLUDE_NO_QUOTE));
				return;
			} else if (!operand.substring(close + 1).isBlank()) {
				error(here, Said.of(Said.Kind.INCLUDE_AFTER,
						operand.substring(close + 1).strip()));
				return;
			}
			String reference = operand.substring(1, close);
			ProjectPath target;
			if (angle) {
				target = library(reference, operand.substring(0, close + 1),
						here);
				if (target == null) {
					return;
				}
			} else {
				ProjectParseResult<ProjectPath> resolved =
						ProjectPath.resolve(file, reference);
				if (!resolved.isSuccess()) {
					error(here, resolved.diagnostic().said());
					return;
				}
				target = resolved.value();
			}
			if (stack.contains(target)) {
				StringBuilder chain = new StringBuilder();
				for (ProjectPath path : stack) {
					chain.append(path).append(" -> ");
				}
				error(here, Said.of(Said.Kind.INCLUDE_CYCLE,
						chain.append(target).toString()));
			} else if (stack.size() > limits.includeDepth()) {
				error(here, Said.of(Said.Kind.INCLUDE_DEPTH,
						limits.includeDepth()));
			} else if (expansions >= limits.includeExpansions()) {
				error(here, Said.of(Said.Kind.INCLUDE_EXPANSIONS,
						limits.includeExpansions()));
				stopped = true;
			} else {
				++expansions;
				expand(target, here, angle);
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
				error(here, inLib(below.diagnostic().said()));
			} else if (marker() == null) {
				// A file opened alone says which folder to open.
				String alone = files.noProject();
				error(here, alone != null &&
						!alone.equals(ProjectManifest.NONE)
						? Said.of(Said.Kind.LOOKED_FOR, written,
								Said.told(alone))
						: Said.of(Said.Kind.NO_OWN_FOLDER));
			} else {
				return ProjectManifest.library(marker, below.value());
			}
			return null;
		}

		// What a path below lib/ says of the folder it may not leave.
		private static Said inLib(Said said) {
			return switch (said.kind()) {
				case PATH_LEAVES -> Said.of(Said.Kind.PATH_LEAVES_LIB,
						said.values().get(0));
				case PATH_FOLDER -> Said.of(Said.Kind.PATH_FOLDER_LIB,
						said.values().get(0));
				default -> said;
			};
		}

		// Why file of <...> cannot be read, and where it was looked for.
		private Said inLibrary(Said problem) {
			String folder = marker.getFolder();
			return folder.isEmpty()
					? Said.of(Said.Kind.LOOKS_IN, problem, marker.toString())
					: Said.of(Said.Kind.LOOKS_IN_FOLDER, problem, folder,
							marker.toString());
		}

		// Upwards from the pass file; only whether a file is there counts.
		private ProjectPath marker() {
			if (!searched) {
				searched = true;
				marker = ProjectManifest.marker(entry, files.noProject(),
						files::marks);
			}
			return marker;
		}

		private LoadedFile load(ProjectPath file, SourceLocation from,
				boolean library) {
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
				Said problem = CapturedFiles.said(file, read);
				return unreadable(site, file,
						library ? inLibrary(problem) : problem);
			}
			List<String> lines = SourceText.lines(content);
			if (lines == null) {
				return unreadable(site, file,
						Said.of(Said.Kind.FILE_NOT_UTF8, file.toString()));
			}
			PreprocessorScan scan = PreprocessorScan.scan(lines, file);
			for (ProjectDiagnostic problem : scan.diagnostics()) {
				error(new SourceLocation(file, problem.line(), from),
						problem.said());
			}
			for (PreprocessorScan.Directive directive : scan.directives()) {
				SourceLocation at = new SourceLocation(file,
						directive.line(), from);
				if (directive.kind() == PreprocessorScan.Kind.VERSION &&
						!file.equals(entry)) {
					error(at, Said.of(Said.Kind.VERSION_IN_INCLUDE));
				} else if (directive.kind() == PreprocessorScan.Kind.PRAGMA &&
						directive.argument().matches("(?s)once(?:\\s.*)?")) {
					report(ProjectDiagnostic.Severity.WARNING, at,
							Said.of(Said.Kind.PRAGMA_ONCE));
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
				Said message) {
			unreadable.put(file, message);
			unread = unread == null ? file : unread;
			error(site, message);
			return null;
		}

		private void emit(Line line) {
			// The line end before it: the last line may have none.
			bytes += line.raw().getBytes(StandardCharsets.UTF_8).length +
					(assembled.isEmpty() ? 0 : 1);
			if (bytes > limits.sourceBytes()) {
				error(line.at(), Said.of(Said.Kind.SOURCE_TOO_LARGE,
						String.valueOf(limits.sourceBytes())));
				stopped = true;
				return;
			}
			room.take(64);
			assembled.add(line);
			boundary = false;
		}

		private void error(SourceLocation at, Said message) {
			report(ProjectDiagnostic.Severity.ERROR, at, message);
		}

		private void report(
				ProjectDiagnostic.Severity severity,
				SourceLocation at,
				Said message) {
			StringBuilder sites = new StringBuilder();
			for (SourceLocation site = at.includedFrom(); site != null;
					site = site.includedFrom()) {
				sites.append(sites.length() > 0 ? ", " : "").append(site);
			}
			diagnostics.add(new ProjectDiagnostic(severity,
					sites.length() > 0 ? Said.of(Said.Kind.INCLUDED_FROM,
							message, sites.toString()) : message,
					at.file(), at.line()));
		}
	}
}
