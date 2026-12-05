package de.markusfisch.android.shadereditor.syntax;

import java.util.Collections;
import java.util.List;

/**
 * What a language knows about one version of one text, in words no
 * language owns. The syntax of a file makes one off the main thread, see
 * {@link Syntax#knowledge}; the editor then asks it about the text it
 * was made of. It never changes, so it may be asked on any thread, and
 * its offsets are UTF-16 offsets into that text.
 *
 * A language answers what it can. One that knows nothing has none, and
 * the editor holds {@link #NONE}.
 */
public interface Knowledge {
	/** What a symbol is. */
	enum Kind {
		FUNCTION,
		VARIABLE,
		UNIFORM,
		CONSTANT,
		MACRO,
		TYPE,
		PARAMETER,
		FIELD,
		/** A file whose text is part of this one. */
		INCLUDE
	}

	/**
	 * Something with a name: a declaration, a parameter or field of
	 * one, or a file the text names.
	 *
	 * @param detail        how the language writes it: a signature, a
	 *                      type and a name, the line of a macro; for a
	 *                      file what names it. Never null
	 * @param documentation the comment that belongs to it, or null
	 * @param file          null for a symbol of this text; whoever hands
	 *                      a symbol to another file names its file here
	 * @param start         where its name stands, for a file its path;
	 *                      in the text it was read from, which for a
	 *                      symbol of another file is not its file: its
	 *                      line there is {@link Scope#line}
	 * @param end           the end of the name
	 * @param from          where the whole declaration starts
	 * @param to            where the whole declaration ends
	 * @param parts         the parameters of a function or a macro, the
	 *                      fields of a type, in their order; a parameter
	 *                      without a name has an empty one
	 * @param type          what the language calls its type, whole and
	 *                      without qualifiers: of a variable, a parameter
	 *                      or a field its own, of a function what it
	 *                      returns; null where there is none to tell
	 */
	record Symbol(String name, Kind kind, String detail,
			String documentation, String file, int start, int end, int from,
			int to, List<Symbol> parts, String type) {
		/** Return this symbol as one of file. */
		public Symbol in(String file) {
			return new Symbol(name, kind, detail, documentation, file, start,
					end, from, to, parts, type);
		}
	}

	/**
	 * What is declared outside of a text and known in it, as the files
	 * around it tell at the moment it is asked: as they were when they
	 * were last read ({@link #read}).
	 */
	interface Scope {
		/** Nothing is declared outside. */
		Scope NONE = new Scope() {
			@Override
			public List<String> names() {
				return Collections.emptyList();
			}

			@Override
			public List<Symbol> find(CharSequence word) {
				return Collections.emptyList();
			}

			@Override
			public int line(Symbol symbol) {
				return -1;
			}
		};

		/**
		 * Return the names declared outside, each once; the same list
		 * for as long as they stay the same.
		 */
		List<String> names();

		/**
		 * Return what word refers to outside of the text, as
		 * {@link Knowledge#at} does inside: a function with every form,
		 * else one symbol, or nothing; each with its file.
		 */
		List<Symbol> find(CharSequence word);

		/**
		 * Return the line, from 0, the name of symbol stands in in its
		 * file, for a symbol find or declarations gave; -1 if it cannot
		 * be told.
		 */
		int line(Symbol symbol);

		/**
		 * Return every declaration outside, each with its file, by
		 * file; none by default.
		 */
		default List<Symbol> declarations() {
			return Collections.emptyList();
		}

		/**
		 * Return what the text itself declares outside of functions, and
		 * its macros, as the programs that compile it compile it with
		 * what the files around it define: by its lines, each with its
		 * file; null where they cannot tell, and by default.
		 */
		default List<Symbol> compiled() {
			return null;
		}

		/**
		 * Read the files around the text again as they are now, off the
		 * main thread; heard runs on the main thread once the answers
		 * are of them. Asked after each reading of the text itself.
		 */
		default void read(Runnable heard) {
		}

		/**
		 * Ask for the 0-based lines of the text that are not compiled on
		 * OpenGL ES glesVersion, from the files as they are now; heard
		 * gets them on the main thread, none where it cannot tell, unless
		 * a later ask replaced this one. Return false when there is no
		 * one to ask.
		 */
		default boolean off(int glesVersion, Lines heard) {
			return false;
		}
	}

	/** What hears the lines of a text. */
	interface Lines {
		void heard(List<Integer> lines);
	}

	/** Knows nothing. */
	Knowledge NONE = new Knowledge() {
		@Override
		public List<Symbol> symbols() {
			return Collections.emptyList();
		}

		@Override
		public List<Symbol> at(int offset, CharSequence word) {
			return Collections.emptyList();
		}

		@Override
		public List<Symbol> links() {
			return Collections.emptyList();
		}
	};

	/** Return the declarations of the text in its order: the outline. */
	List<Symbol> symbols();

	/**
	 * Return what word, which stands at offset, refers to: a function
	 * with every form it is declared in, else one symbol, or nothing.
	 * The word says what is asked for, the offset from where, so that a
	 * local or a parameter is found where it can be seen and hides what
	 * is declared outside; an offset of -1 asks from outside of the
	 * text, by the name alone.
	 */
	List<Symbol> at(int offset, CharSequence word);

	/**
	 * Return the files the text includes, in its order, each with the
	 * path as written for a name and where the path stands.
	 */
	List<Symbol> links();
}
