package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;
import de.markusfisch.android.shadereditor.project.Said;

/** The reader's words for what the app found. */
public final class SaidWords {
	private SaidWords() {
	}

	// A problem without a kind says its message: the compiler's own, or
	// one that has no translation yet.
	@NonNull
	public static String of(@NonNull Context context,
			@NonNull ProjectDiagnostic problem) {
		return problem.said() == null
				? problem.message()
				: of(context, problem.said());
	}

	@NonNull
	public static String of(@NonNull Context context, @NonNull Said said) {
		return context.getString(id(said.kind()), said.values().toArray());
	}

	/** As {@link ProjectDiagnostic#toString}, in the reader's words. */
	@NonNull
	public static String line(@NonNull Context context,
			@NonNull ProjectDiagnostic problem) {
		String location = problem.location();
		String words = of(context, problem);
		return location.isEmpty() ? words : location + ": " + words;
	}

	// No default: a kind without words does not compile.
	@StringRes
	static int id(@NonNull Said.Kind kind) {
		return switch (kind) {
			case UNSET_TYPE -> R.string.said_unset_type;
			case READS_ZERO -> R.string.said_reads_zero;
			case MEANT_ZERO -> R.string.said_meant_zero;
			case READS_BLACK -> R.string.said_reads_black;
			case MEANT_BLACK -> R.string.said_meant_black;
			case ATTACH_INPUT -> R.string.said_attach_input;
			case MOVE_INPUT -> R.string.said_move_input;
			case ADD_TEXTURE -> R.string.said_add_texture;
			case MISSING_SEMICOLON -> R.string.said_missing_semicolon;
			case SHADERTOY_FORM -> R.string.said_shadertoy_form;
			case SHADERTOY_PASS -> R.string.said_shadertoy_pass;
			case CAMERA_PERMISSION -> R.string.said_camera_permission;
			case CAMERA_ASK -> R.string.said_camera_ask;
			case NO_CAMERA -> R.string.said_no_camera;
			case FRONT_CAMERA -> R.string.said_front_camera;
			case BACK_CAMERA -> R.string.said_back_camera;
			case NOTIFICATIONS_OFF -> R.string.said_notifications_off;
			case MICROPHONE_ASK -> R.string.said_microphone_ask;
			case MICROPHONE_PERMISSION -> R.string.said_microphone_permission;
			case SNAPSHOT_HAS_ERRORS -> R.string.said_snapshot_has_errors;
			case SNAPSHOT_TUNING -> R.string.said_snapshot_tuning;
			case SNAPSHOT_NOT_MADE -> R.string.said_snapshot_not_made;
			case SNAPSHOT_NOT_COPIED -> R.string.said_snapshot_not_copied;
			case SNAPSHOT_NOT_PUBLISHED -> R.string.said_snapshot_not_published;
			case SNAPSHOT_NOT_REMOVED -> R.string.said_snapshot_not_removed;
			case ASK_NO_PASS -> R.string.said_ask_no_pass;
			case ASK_SIZE -> R.string.said_ask_size;
			case REASON -> R.string.said_reason;
		};
	}
}
