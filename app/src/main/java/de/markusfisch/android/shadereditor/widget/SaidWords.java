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
		return context.getString(id(said.kind()), said.then() == null
				? said.values().toArray()
				: new Object[]{of(context, said.then())});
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
			case NO_LISTING -> R.string.said_no_listing;
			case READ_ONLY_STORAGE -> R.string.said_read_only_storage;
			case READ_ONLY_FOLDER -> R.string.said_read_only_folder;
			case READ_ONLY_FILE -> R.string.said_read_only_file;
			case NOT_A_FOLDER -> R.string.said_not_a_folder;
			case IS_A_FOLDER -> R.string.said_is_a_folder;
			case NAME_NOT_A_FOLDER -> R.string.said_name_not_a_folder;
			case FOLDER_GONE -> R.string.said_folder_gone;
			case FOLDER_GONE_SINCE -> R.string.said_folder_gone_since;
			case NO_PROJECT_FOLDER -> R.string.said_no_project_folder;
			case PARENT_GONE -> R.string.said_parent_gone;
			case NOTHING_THERE -> R.string.said_nothing_there;
			case IT_EXISTS -> R.string.said_it_exists;
			case NAME_EXISTS -> R.string.said_name_exists;
			case FILE_EXISTS -> R.string.said_file_exists;
			case FILE_CHANGED -> R.string.said_file_changed;
			case FILE_DELETED -> R.string.said_file_deleted;
			case CHANGED_WHILE_WRITTEN -> R.string.said_changed_while_written;
			case INTO_ITSELF -> R.string.said_into_itself;
			case TWO_NAMED -> R.string.said_two_named;
			case IS_A_LINK -> R.string.said_is_a_link;
			case NAME_TAKEN_ALIKE -> R.string.said_name_taken_alike;
			case STORED_AS -> R.string.said_stored_as;
			case CANNOT_LIST -> R.string.said_cannot_list;
			case CANNOT_REPLACE -> R.string.said_cannot_replace;
			case CANNOT_RENAME -> R.string.said_cannot_rename;
			case CANNOT_DELETE -> R.string.said_cannot_delete;
			case CANNOT_CREATE_FOLDER -> R.string.said_cannot_create_folder;
			case STORAGE_CANNOT_CHANGE -> R.string.said_storage_cannot_change;
			case STORAGE_CANNOT_MOVE -> R.string.said_storage_cannot_move;
			case STORAGE_CANNOT_RENAME -> R.string.said_storage_cannot_rename;
			case STORAGE_CANNOT_DELETE -> R.string.said_storage_cannot_delete;
			case STORAGE_CANNOT_CREATE -> R.string.said_storage_cannot_create;
			case MAY_BE_INCOMPLETE -> R.string.said_may_be_incomplete;
			case PART_MAY_BE_GONE -> R.string.said_part_may_be_gone;
			case PART_IS_GONE -> R.string.said_part_is_gone;
			case NO_LONGER_THERE -> R.string.said_no_longer_there;
			case IO_ERROR_SAYS -> R.string.said_io_error_says;
			case IO_ERROR -> R.string.said_io_error;
			case STORAGE_FAILED_SAYS -> R.string.said_storage_failed_says;
			case STORAGE_FAILED -> R.string.said_storage_failed;
			case LOST_FOLDER -> R.string.said_lost_folder;
			case LOST_FILE -> R.string.said_lost_file;
			case OPEN_FOLDER_TO_LOAD -> R.string.said_open_folder_to_load;
			case OPEN_FOLDER_TO_CHANGE -> R.string.said_open_folder_to_change;
			case REASON -> R.string.said_reason;
		};
	}
}
