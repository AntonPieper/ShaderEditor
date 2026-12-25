package de.markusfisch.android.shadereditor.syntax;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.markusfisch.android.shadereditor.project.HostCompletion;

/**
 * The tags of a doc comment against the function or macro it describes: the
 * names it lacks, those not described yet, and where one more goes.
 */
public final class DocTags {
	/** The word for what a function returns, among the names of parameters. */
	public static final String RETURN = "return";
	// A tag that is being typed.
	private static final Pattern BEGUN = Pattern.compile("^[@\\\\]\\w*$");
	private static final Pattern NAMED = Pattern.compile(
			"^[@\\\\](?:brief|returns?)$");

	private final DocEdit lines;
	private final List<DocEdit.Param> params;
	private final List<String> names = new ArrayList<>();
	private final boolean returns;
	// Of a prototype that names not all, no name can be told to be wrong.
	private boolean unnamed;

	public DocTags(DocEdit lines, Knowledge.Symbol described) {
		this.lines = lines;
		params = lines.params();
		for (Knowledge.Symbol part : described.parts()) {
			if (part.name().isEmpty()) {
				unnamed = true;
			} else {
				names.add(part.name());
			}
		}
		returns = described.kind() == Knowledge.Kind.FUNCTION &&
				described.type() != null && !described.type().equals("void");
	}

	/** Where in the comment the names stand that are no parameters. */
	public List<DocEdit.Param> wrong() {
		List<DocEdit.Param> wrong = new ArrayList<>();
		for (DocEdit.Param param : params) {
			if (isWrong(param) && !param.name().isEmpty()) {
				wrong.add(param);
			}
		}
		return wrong;
	}

	// Also one that is still to be typed.
	private boolean isWrong(DocEdit.Param param) {
		return !names.contains(param.name()) &&
				(!unnamed || param.name().isEmpty());
	}

	/** What is not described yet, in the order of the function. */
	public List<String> missing() {
		List<String> missing = new ArrayList<>(names);
		for (DocEdit.Param param : params) {
			missing.remove(param.name());
		}
		if (returns && !lines.hasReturn()) {
			missing.add(RETURN);
		}
		return missing;
	}

	/**
	 * What can stand at caret: in a name that is no parameter, or in a tag
	 * that is being typed. Empty anywhere else.
	 */
	public List<String> offers(int caret) {
		DocEdit.Param param = at(caret);
		if (param == null) {
			return begun(caret) < 0 ? Collections.emptyList() : missing();
		} else if (!isWrong(param)) {
			return Collections.emptyList();
		}
		List<String> missing = missing();
		missing.remove(RETURN);
		// The one meant is most often the one most alike.
		Collections.sort(missing, (a, b) -> Integer.compare(
				distance(a, param.name()), distance(b, param.name())));
		return missing;
	}

	// None for one that is only cut.
	private static int distance(String name, String typed) {
		return name.startsWith(typed) || typed.startsWith(name) ? 0
				: HostCompletion.distance(name, typed);
	}

	/** Puts name, of what is missing, where it belongs for caret. */
	public DocEdit.Edit put(String name, int caret) {
		DocEdit.Param param = at(caret);
		if (param != null && isWrong(param)) {
			return lines.renamed(param, name);
		}
		String tag = name.equals(RETURN) ? "@return " : "@param " + name + " ";
		int begun = begun(caret);
		return begun < 0 ? lines.tagged(tag, caret)
				: new DocEdit.Edit(begun, caret, tag, begun + tag.length());
	}

	private DocEdit.Param at(int caret) {
		for (DocEdit.Param param : params) {
			// Behind a name that is still to be typed there is a blank.
			if (param.at() <= caret && caret <= param.end() +
					(param.name().isEmpty() ? 1 : 0)) {
				return param;
			}
		}
		return null;
	}

	// Where the tag starts that is typed at caret, else -1.
	private int begun(int caret) {
		String line = lines.lineBefore(caret);
		Matcher m = BEGUN.matcher(line);
		return line.isEmpty() || !m.matches() || NAMED.matcher(line).matches()
				? -1 : caret - line.length();
	}
}
