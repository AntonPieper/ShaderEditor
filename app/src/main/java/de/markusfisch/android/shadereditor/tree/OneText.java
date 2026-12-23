package de.markusfisch.android.shadereditor.tree;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import de.markusfisch.android.shadereditor.tree.ShaderTree.Meaning;

/**
 * What a name means, read from the tree of the text the compiler gets:
 * Go to definition, and what Uses and Rename tell of the places of a
 * word. Of one text, places are offsets of it; a build puts together
 * what the texts of its programs say, in places of its files.
 */
public final class OneText {
	/** A name from start to end of the text. */
	public record Place(int start, int end) {
	}

	/** A tree whose names are written at places P. */
	public interface Placed<P> {
		ShaderTree tree();

		/**
		 * Where the name from start to end of the tree's text is written;
		 * null where it is not written, as in a line the engine wrote.
		 */
		P place(int start, int end);

		/** Why nothing declares a name here. */
		default Why undeclared() {
			return tree().isBroken() ? Why.BROKEN : Why.NOT_DECLARED;
		}
	}

	/** The places the names of trees are written at. */
	public interface Places<P> {
		/** The word written at place. */
		String spelled(P place);

		/**
		 * What a place no tree reads a name at tells: NO_NAME, as in a
		 * comment.
		 */
		default Why unseen(P place) {
			return Why.NO_NAME;
		}
	}

	/** Why a name has no place it is declared at. */
	public enum Why {
		/** No name is written there. */
		NO_NAME,
		/** The language or the app itself has the name. */
		LANGUAGE,
		/** Nothing compiles the place. */
		NOT_COMPILED,
		/** Nothing declares it. */
		NOT_DECLARED,
		/** The text has errors: its declaration may not have been read. */
		BROKEN,
		/** It is a member of a value whose type the text does not say. */
		UNKNOWN_TYPE,
		/** A file the program includes cannot be read: it may declare it. */
		UNREAD
	}

	/**
	 * What a name means.
	 *
	 * @param places where it is declared: one place, or several for a
	 *               name in a macro's text that means one thing here
	 *               and another there, or in texts that differ
	 * @param why    with no place: why; with places, a text that cannot
	 *               tell, as with BROKEN, or says it is declared
	 *               nowhere; else null
	 * @param guess  whether a conditional that could not be decided
	 *               has a part in the answer, so that a driver may
	 *               compile something else; or a macro on the way was
	 *               left as written for the budget
	 * @param orLanguage whether the name may as well be the language's:
	 *               a call of a function that has the name of one of its
	 *               own, or a name that is the language's in another
	 *               place where the text is compiled
	 * @param unread with why UNREAD, the first tree that said it
	 */
	public record Definition<P>(List<P> places, Why why, boolean guess,
			boolean orLanguage, Placed<P> unread) {
	}

	/**
	 * What Uses tells of places: what each means, in order, null for
	 * one that tells nothing, as a word of #extension; the places a
	 * rename of the one asked changes, by index, none where it is
	 * refused, and why.
	 */
	public record Uses<P>(List<Definition<P>> meanings, Set<Integer> renamed,
			Refusal<P> refused) {
	}

	/** Why a rename changes nothing, and the place that says it. */
	public record Refusal<P>(Refused why, P at) {
	}

	/** See {@link Refusal}. */
	public enum Refused {
		/** The name asked is not compiled. */
		NOT_COMPILED,
		/** It may be the language's: a call of a built-in's name. */
		BUILT_IN,
		/** What it means cannot be told exactly: a guess, errors. */
		UNTOLD,
		/**
		 * It is not written as one name there: a line continuation
		 * splits it, a macro pastes it, or the engine wrote it.
		 */
		UNWRITTEN,
		/** A declaration is global and has the name of an app uniform. */
		APP_UNIFORM,
		/** A shader that compiles a file of it cannot be put together. */
		UNREAD
	}

	private OneText() {
	}

	/** Return what the name written at offset of the tree's text means. */
	public static Definition<Place> definition(ShaderTree tree, int offset) {
		Told<Place> told = new Told<>();
		if (offset >= 0 && offset <= tree.text.length()) {
			told.at(new Own(tree), offset);
		}
		return told.definition();
	}

	/**
	 * Return what the names written at places of the tree's text mean,
	 * and what a rename of the one at places[anchor] changes; see
	 * {@link #uses(List, Places, List, int, Set)}.
	 */
	public static Uses<Place> uses(ShaderTree tree, List<Place> places,
			int anchor, Set<String> uniforms) {
		Own own = new Own(tree);
		return uses(List.of(own), own, places, anchor, uniforms);
	}

	/**
	 * Return what the names written at places mean in trees, read in one
	 * pass over each tree per word the places spell, and what a rename
	 * of the name at places[anchor] changes.
	 *
	 * The rename is a class of declarations: those the name at anchor
	 * means, and every one a name means together with one of them, as a
	 * name in a macro's text that means two, or a place that means one
	 * thing in one tree and another in another. It changes every name
	 * that means one of them, and the declarations. It changes none if
	 * one of those is not one of places, or not written there as one
	 * name; if one may mean something else as well, or cannot be told;
	 * if a name of the word anywhere is a guess, as in an arm that an
	 * #if the device decides may compile; or if the name is one of
	 * uniforms, the app's, and a declaration is global.
	 */
	public static <P> Uses<P> uses(List<? extends Placed<P>> trees,
			Places<P> where, List<P> places, int anchor,
			Set<String> uniforms) {
		return uses(trees, where, places, anchor, uniforms, List.of());
	}

	/** The name at name is one name with the declaration at declared. */
	public record Join<P>(P name, P declared) {
	}

	/**
	 * As above, where joined tells what no tree can: of two stages that
	 * link, an in and the out it reads, or each of several where one text
	 * is in several programs. A name no tree reads means the declaration,
	 * as a word of a host directive that names it.
	 */
	public static <P> Uses<P> uses(List<? extends Placed<P>> trees,
			Places<P> where, List<P> places, int anchor,
			Set<String> uniforms, List<Join<P>> joined) {
		Map<String, Map<P, Told<P>>> index = new HashMap<>();
		for (P place : places) {
			index.put(where.spelled(place), new LinkedHashMap<>());
		}
		for (Placed<P> placed : trees) {
			for (Map.Entry<String, Map<P, Told<P>>> word : index.entrySet()) {
				// Those in lines the engine wrote go under null.
				for (ShaderTree.Reference reference :
						placed.tree().references(word.getKey())) {
					P place = placed.place(reference.start(), reference.end());
					Told<P> told = word.getValue().get(place);
					if (told == null) {
						told = new Told<>();
						word.getValue().put(place, told);
					}
					if (reference.meaning() != null) {
						told.add(placed, reference.meaning());
					}
				}
			}
		}
		for (Join<P> join : joined) {
			Map<P, Told<P>> word = index.get(where.spelled(join.name));
			if (word != null && !word.containsKey(join.name)) {
				Told<P> told = new Told<>();
				told.any = true;
				told.places.add(join.declared);
				told.globals.add(join.declared);
				word.put(join.name, told);
			}
		}
		List<Definition<P>> meanings = new ArrayList<>();
		Map<P, Integer> rows = new HashMap<>();
		for (P place : places) {
			Told<P> told = index.get(where.spelled(place)).get(place);
			rows.put(place, meanings.size());
			meanings.add(told != null ? told.any ? told.definition() : null
					: new Definition<>(List.of(), where.unseen(place), false,
					false, null));
		}
		if (anchor < 0) {
			return new Uses<>(meanings, Set.of(), null);
		}
		P asked = places.get(anchor);
		Definition<P> at = meanings.get(anchor);
		Refusal<P> refused = at == null || at.guess || at.orLanguage ||
				(at.why != null && at.why != Why.NOT_COMPILED)
				? refusal(asked, at) : at.why != null
				? new Refusal<>(Refused.NOT_COMPILED, asked) : null;
		// The declarations meant together, by the one that stands for
		// them all.
		Map<P, P> up = new HashMap<>();
		Map<P, Told<P>> told = index.get(where.spelled(asked));
		for (Told<P> one : told.values()) {
			for (P declared : one.places) {
				P a = root(up, one.places.iterator().next());
				P b = root(up, declared);
				if (!a.equals(b)) {
					up.put(a, b);
				}
			}
		}
		for (Join<P> join : joined) {
			P a = root(up, join.name);
			P b = root(up, join.declared);
			if (told.containsKey(join.name) && !a.equals(b)) {
				up.put(a, b);
			}
		}
		P root = at == null || at.places.isEmpty() ? null
				: root(up, at.places.get(0));
		Set<Integer> renamed = new TreeSet<>();
		// A declaration is a reference of the word too, that means it.
		for (Map.Entry<P, Told<P>> one : told.entrySet()) {
			P place = one.getKey() != null ? one.getKey() : asked;
			Told<P> t = one.getValue();
			if (refused == null && t.guess) {
				refused = new Refusal<>(Refused.UNTOLD, place);
			}
			if (root == null || t.places.isEmpty() ||
					!root(up, t.places.iterator().next()).equals(root)) {
				continue;
			}
			Integer row = one.getKey() == null ? null : rows.get(place);
			Definition<P> d = t.definition();
			if (refused == null && (row == null || d.why != null ||
					d.orLanguage)) {
				refused = row == null
						? new Refusal<>(Refused.UNWRITTEN, place)
						: refusal(place, d);
			} else if (refused == null && !t.globals.isEmpty() &&
					uniforms.contains(where.spelled(asked))) {
				refused = new Refusal<>(Refused.APP_UNIFORM,
						t.globals.iterator().next());
			}
			if (row != null) {
				renamed.add(row);
			}
		}
		return new Uses<>(meanings, refused == null ? renamed : Set.of(),
				refused);
	}

	// Why a rename of what d says a name at place means changes nothing.
	private static <P> Refusal<P> refusal(P place, Definition<P> d) {
		return new Refusal<>(d != null && !d.guess && (d.orLanguage ||
				d.why == Why.LANGUAGE) ? Refused.BUILT_IN : Refused.UNTOLD,
				place);
	}

	// The declaration that stands for those meant together with place.
	private static <P> P root(Map<P, P> up, P place) {
		P root = place;
		for (P next; (next = up.get(root)) != null; ) {
			root = next;
		}
		for (P next; (next = up.get(place)) != null; place = next) {
			up.put(place, root);
		}
		return root;
	}

	// One text: places are its offsets.
	private record Own(ShaderTree tree) implements Placed<Place>,
			Places<Place> {
		@Override
		public Place place(int start, int end) {
			return new Place(start, end);
		}

		@Override
		public String spelled(Place place) {
			return tree.text.substring(place.start, place.end);
		}
	}

	/**
	 * What the meanings of a name add up to, in every tree and at every
	 * place it is compiled.
	 */
	public static final class Told<P> {
		final Set<P> places = new LinkedHashSet<>();
		// Those of places that are global variables.
		final Set<P> globals = new HashSet<>();
		Why why = Why.NOT_COMPILED;
		boolean guess;
		boolean orLanguage;
		boolean language;
		boolean any;
		Placed<P> unread;

		/** Add what the name written at offset of placed's text means. */
		public void at(Placed<P> placed, int offset) {
			List<Meaning> meanings = placed.tree().meanings(offset);
			if (meanings.isEmpty()) {
				why = worse(why, Why.NO_NAME);
			}
			for (Meaning meaning : meanings) {
				add(placed, meaning);
			}
		}

		void add(Placed<P> placed, Meaning meaning) {
			any = true;
			guess |= meaning.guess();
			orLanguage |= meaning.orLanguage();
			Why reason = switch (meaning.kind()) {
				case DECLARED, MACRO -> {
					P place = placed.place(meaning.start(), meaning.end());
					if (place != null) {
						places.add(place);
						if (meaning.global()) {
							globals.add(place);
						}
					}
					yield place == null ? Why.LANGUAGE : null;
				}
				case LANGUAGE -> Why.LANGUAGE;
				case NOT_DECLARED -> placed.undeclared();
				case NOT_READ, DECLARED_TWICE -> Why.BROKEN;
				case UNKNOWN_TYPE -> Why.UNKNOWN_TYPE;
				default -> Why.NOT_COMPILED;
			};
			unread = unread == null && reason == Why.UNREAD ? placed : unread;
			why = worse(why, reason);
			language |= reason == Why.LANGUAGE;
		}

		public Definition<P> definition() {
			Why told = places.isEmpty() ||
					worse(why, Why.LANGUAGE) != Why.LANGUAGE ? why : null;
			return new Definition<>(new ArrayList<>(places), told, guess,
					orLanguage || (language && !places.isEmpty()),
					told == Why.UNREAD ? unread : null);
		}
	}

	// Of two reasons, the one to tell: what cannot be told comes before
	// what is surely so.
	private static Why worse(Why a, Why b) {
		List<Why> order = List.of(Why.NOT_COMPILED, Why.NO_NAME, Why.LANGUAGE,
				Why.NOT_DECLARED, Why.UNKNOWN_TYPE, Why.BROKEN, Why.UNREAD);
		return a == null ? b : b == null ? a
				: order.indexOf(a) >= order.indexOf(b) ? a : b;
	}
}
