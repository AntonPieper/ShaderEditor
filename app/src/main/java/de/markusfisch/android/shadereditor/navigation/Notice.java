package de.markusfisch.android.shadereditor.navigation;

import java.util.List;

/**
 * What stands under the rows of a level that is being read or cannot
 * be: what is going on, the reason storage gave, or null, and the ways
 * out.
 */
public record Notice(Kind kind, String reason, List<Action> actions) {
	public Notice(Kind kind, String reason) {
		this(kind, reason, actions(kind));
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
		/** The search is open and nothing is typed: the reason says what it searches. */
		SEARCH_WHAT,
		/** Folders are still searched. */
		SEARCHING,
		/** Searching was stopped. */
		SEARCH_STOPPED,
		/** All was searched; the reason says what came of it. */
		SEARCHED,
		/** The site gave no list: the reason says why. */
		UNANSWERED,
		/** The site cannot be reached: the reason says what needs it. */
		OFFLINE
	}

	public enum Action {
		STOP,
		TRY_AGAIN,
		CHOOSE_AGAIN,
		REMOVE,
		NEW_SHADER,
		EXAMPLES
	}

	private static List<Action> actions(Kind kind) {
		return switch (kind) {
			case READING, SEARCHING -> List.of(Action.STOP);
			case STOPPED, FAILED, SEARCH_STOPPED, UNANSWERED, OFFLINE ->
					List.of(Action.TRY_AGAIN);
			case LOST_FOLDER, LOST_FILE ->
					List.of(Action.CHOOSE_AGAIN, Action.REMOVE);
			case NO_SHADERS -> List.of(Action.NEW_SHADER, Action.EXAMPLES);
			default -> List.of();
		};
	}
}
