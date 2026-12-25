package de.markusfisch.android.shadereditor.activity.managers;

import android.app.Activity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;
import java.util.Objects;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.editor.Document;
import de.markusfisch.android.shadereditor.editor.NameFilter;
import de.markusfisch.android.shadereditor.editor.Text;
import de.markusfisch.android.shadereditor.fragment.WordDefinition;
import de.markusfisch.android.shadereditor.fragment.WordDocs;
import de.markusfisch.android.shadereditor.project.FileKind;
import de.markusfisch.android.shadereditor.project.HostCompletion;
import de.markusfisch.android.shadereditor.project.OpenProject;
import de.markusfisch.android.shadereditor.project.ProjectPath;
import de.markusfisch.android.shadereditor.opengl.UniformTable;
import de.markusfisch.android.shadereditor.syntax.GlslSyntax;
import de.markusfisch.android.shadereditor.syntax.GlslWords;
import de.markusfisch.android.shadereditor.syntax.LexedLine;
import de.markusfisch.android.shadereditor.syntax.Style;
import de.markusfisch.android.shadereditor.tree.ShaderTree;
import de.markusfisch.android.shadereditor.widget.DocsSheet;
import de.markusfisch.android.shadereditor.widget.LookSheet;
import de.markusfisch.android.shadereditor.widget.UsesSheet;

// What leads on from the file shown over yours: a tap on a path offers to
// open it, one on a name of the folder its definition. Uses and Rename are
// for the file in the editor, after Edit.
final class LookTaps implements LookSheet.Host {
	private final Activity activity;
	private final ProjectLinks links;
	private final OpenProject project;

	// What the key back does after Edit, from a list; else null.
	@Nullable
	private final Runnable list;

	LookTaps(@NonNull Activity activity, @NonNull ProjectLinks links,
			@NonNull OpenProject project, @Nullable Runnable list) {
		this.activity = activity;
		this.links = links;
		this.project = project;
		this.list = list;
	}

	@Override
	public void edit(@NonNull LookSheet.Place at) {
		links.edit(at, list);
	}

	@NonNull
	LookSheet.Page page(@NonNull LookSheet.Place place,
			@NonNull Document document) {
		ProjectPath path = place.path();
		String folder = path.getFolder();
		String name = project.name();
		return new LookSheet.Page(place, document.text(), project.syntax(path),
				folder.isEmpty() && name != null ? name : folder,
				project.unsaved().contains(path));
	}

	@Override
	public void tapped(@NonNull LookSheet sheet, int offset) {
		links.whenListed(null);
		sheet.hideStrip();
		LookSheet.Page page = sheet.page();
		if (page.syntax() != GlslSyntax.INSTANCE) {
			return;
		}
		Text text = page.text();
		int n = text.lineOf(offset);
		int start = text.lineStart(n);
		int column = offset - start;
		LexedLine line = sheet.line(n);
		HostCompletion.Path written = HostCompletion.pathAt(line.text(),
				column);
		if (written != null) {
			path(sheet, page.place().path(), offset, start, written);
			return;
		}
		String word = NameFilter.nameAt(line, column, start,
				sheet.code().getAnalysis().knowledge(), text);
		if (word == null || GlslWords.style(word, 0, word.length()) !=
				Style.IDENTIFIER) {
			return;
		}
		int from = line.text().lastIndexOf(word, column);
		sheet.tint(start + from, start + from + word.length());
		int at = from;
		sheet.offer(word, null, null,
				() -> definition(sheet, word, n, at), null);
	}

	private void path(@NonNull LookSheet sheet, @NonNull ProjectPath from,
			int offset, int start, @NonNull HostCompletion.Path written) {
		Text text = sheet.page().text();
		String line = text.line(text.lineOf(offset));
		int step = sheet.step();
		// Files may have been made since the folder was listed. Once it is
		// listed, and differs, the tap is heard again.
		links.refresh();
		links.whenListed(() -> {
			if (step == sheet.step() && sheet.isShowing()) {
				tapped(sheet, offset);
			}
		});
		HostCompletion.Named named = HostCompletion.named(line,
				offset - start, from, links);
		if (named == null) {
			return;
		}
		links.whenListed(null);
		sheet.tint(start + written.start(), start + written.end());
		ProjectPath path = named.path();
		String name = path.getFileName();
		if (named.kind().isPicture() &&
				FileKind.hint(name, null) == FileKind.PICTURE) {
			int tapped = sheet.step();
			links.picture(path, picture -> {
				if (tapped == sheet.step() && sheet.isShowing()) {
					sheet.offer(name, picture, null, null, null);
				}
			});
			return;
		}
		DocsSheet.Content holds =
				named.kind() == HostCompletion.Kind.INCLUDE && named.closed()
						? WordDocs.file(path, project.header(path),
						project.declared(path))
						: null;
		String names = named.kind().isPicture() ? null
				: ProjectLinks.names(project.declared(path));
		sheet.offer(names != null ? names : name, null,
				holds != null ? () -> lookUp(sheet, holds) : null, null,
				() -> step(sheet, path, -1, 0, 0));
	}

	private void lookUp(@NonNull LookSheet sheet,
			@NonNull DocsSheet.Content content) {
		DocsSheet docs = new DocsSheet(activity, content, null, null);
		sheet.setOver(docs::close);
		docs.show();
	}

	private void definition(@NonNull LookSheet sheet, @NonNull String word,
			int line, int column) {
		LookSheet.Place at = sheet.place();
		Document now = links.document(at.path());
		if (now != null && now.text() != sheet.page().text()) {
			// The trees are of another text than the one shown, whose
			// lines no longer mean the same: show that one first.
			sheet.go(page(new LookSheet.Place(at.path(), -1, at.line(),
					at.column(), at.scroll(), at.keyboard(), at.before()),
					now));
			return;
		}
		ShaderTree tree = GlslSyntax.tree(
				sheet.code().getAnalysis().reading());
		if (sheet.code().getAnalysis().isGivenUp() ||
				tree != null && tree.large()) {
			sheet.say(activity.getString(R.string.names_too_large));
			return;
		}
		String file = at.path().toString();
		int step = sheet.step();
		project.definition(UniformTable.builtins(), ProjectPath.of(file),
				line, column, definition -> {
					if (step != sheet.step() || !sheet.isShowing()) {
						return;
					}
					UsesSheet list = WordDefinition.follow(sheet.code(), word,
							file, definition, sheet::say, place -> {
								ProjectPath to = ProjectPath.of(
										Objects.toString(place.file(), file));
								step(sheet, to, place.line(), place.line(),
										place.column());
							});
					if (list != null) {
						sheet.setOver(list::close);
					}
				});
	}

	// To path, with marked and the caret; nothing is said of a place the
	// user is looking at.
	private void step(@NonNull LookSheet sheet, @NonNull ProjectPath path,
			int marked, int line, int column) {
		int step = sheet.step();
		links.load(List.of(path), problem -> {
			if (step != sheet.step() || !sheet.isShowing()) {
				return;
			}
			Document document = links.document(path);
			if (document == null) {
				if (problem != null) {
					sheet.say(problem);
				}
				return;
			}
			LookSheet.Page from = sheet.page();
			boolean same = path.equals(from.place().path());
			if (same && marked == from.text().lineOf(
					sheet.code().getDocument().selection().head())) {
				// The declaration tapped: nowhere to go.
				sheet.code().markLines(new int[]{marked});
				return;
			}
			sheet.go(page(new LookSheet.Place(path, marked, line, column,
					same ? from.place().scroll() : null,
					from.place().keyboard(), from), document));
		});
	}
}
