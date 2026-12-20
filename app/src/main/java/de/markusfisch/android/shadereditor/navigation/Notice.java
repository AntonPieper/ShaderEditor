package de.markusfisch.android.shadereditor.navigation;

import java.util.List;

/**
 * What stands under the rows of a level that is being read or cannot
 * be: what is going on, the reason storage gave, or null, and the ways
 * out. The label names what {@link Action#SEARCH_ALL} searches.
 */
public record Notice(Kind kind, String reason, List<Action> actions,
		String label) {
	public Notice(Kind kind, String reason) {
		this(kind, reason, actions(kind), null);
	}

	public Notice(Kind kind, String reason, List<Action> actions) {
		this(kind, reason, actions, null);
	}

	public enum Kind {
		/** Reading, which may be stopped. */
		READING,
		/** Reading was stopped. */
		STOPPED,
		/** The folder holds nothing to show. */
		EMPTY,
		/** The library holds no shader. */
		NO_SHADERS,
		/** The folder could not be listed. */
		FAILED,
		/** The folder opened before cannot be reached anymore. */
		LOST_FOLDER,
		/** The single file opened before cannot be reached anymore. */
		LOST_FILE,
		/** A list is loaded; the reason says from where, or null. */
		LOADING,
		/** Nothing of a list was loaded yet; the reason says why. */
		NOT_LOADED,
		/** The list can only be read by a newer version of the app. */
		NEEDS_NEWER_APP,
		/** Folders are still searched. */
		SEARCHING,
		/** Searching was stopped. */
		SEARCH_STOPPED,
		/** All was searched; the reason says what came of it. */
		SEARCHED
	}

	public enum Action {
		STOP,
		TRY_AGAIN,
		/** Search again from the root of the place. */
		SEARCH_ALL,
		CHOOSE_AGAIN,
		REMOVE,
		NEW_SHADER,
		EXAMPLES
	}

	private static List<Action> actions(Kind kind) {
		return switch (kind) {
			case READING, SEARCHING -> List.of(Action.STOP);
			case STOPPED, FAILED, SEARCH_STOPPED, NOT_LOADED ->
					List.of(Action.TRY_AGAIN);
			case LOST_FOLDER, LOST_FILE ->
					List.of(Action.CHOOSE_AGAIN, Action.REMOVE);
			case NO_SHADERS -> List.of(Action.NEW_SHADER, Action.EXAMPLES);
			default -> List.of();
		};
	}
}
