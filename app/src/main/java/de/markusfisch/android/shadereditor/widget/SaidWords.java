package de.markusfisch.android.shadereditor.widget;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import java.util.ArrayList;
import java.util.List;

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
		List<Object> args = new ArrayList<>();
		for (Object value : said.values()) {
			args.add(value instanceof Said inner
					? of(context, inner)
					: value);
		}
		return context.getString(id(said.kind()), args.toArray());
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
			case KEEP_SIZE -> R.string.said_keep_size;
			case KEEP_LARGE -> R.string.said_keep_large;
			case KEEP_NO_HISTORY -> R.string.said_keep_no_history;
			case KEEP_DAMAGED -> R.string.said_keep_damaged;
			case KEEP_NOT_READ -> R.string.said_keep_not_read;
			case KEEP_NOT_WRITTEN -> R.string.said_keep_not_written;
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
			case NAME_READ_ONLY_FOLDER ->
					R.string.said_name_read_only_folder;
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
			case NOT_TEXT_NOW -> R.string.said_not_text_now;
			case TOO_LARGE_NOW -> R.string.said_too_large_now;
			case IS_GONE -> R.string.said_is_gone;
			case NO_JOURNAL -> R.string.said_no_journal;
			case NO_SYNC -> R.string.said_no_sync;
			case NO_ANSWER -> R.string.said_no_answer;
			case UNPROTECTED -> R.string.said_unprotected;
			case MAY_BE_MISSING -> R.string.said_may_be_missing;
			case NOT_RECOVERED_NOW -> R.string.said_not_recovered_now;
			case UNSTORABLE -> R.string.said_unstorable;
			case NOT_A_TEXT_FILE -> R.string.said_not_a_text_file;
			case A_PICTURE -> R.string.said_a_picture;
			case TOO_LARGE_HERE -> R.string.said_too_large_here;
			case LARGER_THAN -> R.string.said_larger_than;
			case FILE_NOT_FOUND -> R.string.said_file_not_found;
			case NOT_READ -> R.string.said_not_read;
			case NOT_READ_SAYS -> R.string.said_not_read_says;
			case CANNOT_BE_READ -> R.string.said_cannot_be_read;
			case CHANGED_AGAIN -> R.string.said_changed_again;
			case NOT_KEPT_FIRST -> R.string.said_not_kept_first;
			case NOT_RECOVERED -> R.string.said_not_recovered;
			case TOO_LARGE_FOR_DEVICE -> R.string.said_too_large_for_device;
			case NOT_READ_NOW -> R.string.said_not_read_now;
			case HEADER_DAMAGED -> R.string.said_header_damaged;
			case BELONGS_TO -> R.string.said_belongs_to;
			case TEXT_DAMAGED -> R.string.said_text_damaged;
			case TEXT_TOO_LARGE -> R.string.said_text_too_large;
			case NOT_A_JOURNAL -> R.string.said_not_a_journal;
			case ONLY_FOLDERS -> R.string.said_only_folders;
			case FOLDER_UNAVAILABLE -> R.string.said_folder_unavailable;
			case SHADER_GONE -> R.string.said_shader_gone;
			case CANNOT_OPEN -> R.string.said_cannot_open;
			case UNKNOWN_PROJECT -> R.string.said_unknown_project;
			case NOT_OPENABLE -> R.string.said_not_openable;
			case NOT_TEXT -> R.string.said_not_text;
			case ONE_FILE -> R.string.said_one_file;
			case ONTO_ITSELF -> R.string.said_onto_itself;
			case OPEN_OR_UNSAVED -> R.string.said_open_or_unsaved;
			case ALREADY_THERE -> R.string.said_already_there;
			case NOT_FOLLOWED -> R.string.said_not_followed;
			case FOLDER_CLOSED -> R.string.said_folder_closed;
			case OUT_OF_MEMORY -> R.string.said_out_of_memory;
			case NOTHING_CREATED -> R.string.said_nothing_created;
			case NO_ROOM_TO_COPY -> R.string.said_no_room_to_copy;
			case NOT_LISTED_NAME -> R.string.said_not_listed_name;
			case NAME_NOT_COPIED -> R.string.said_name_not_copied;
			case NAMED -> R.string.said_named;
			case ALSO -> R.string.said_also;
			case NO_LIBRARY_LISTING -> R.string.said_no_library_listing;
			case NOT_OPENED_FILE -> R.string.said_not_opened_file;
			case NOT_READ_FILE -> R.string.said_not_read_file;
			case NOT_OPEN_FOLDER -> R.string.said_not_open_folder;
			case NO_FILES_TO_SEND -> R.string.said_no_files_to_send;
			case WAS_CLOSED -> R.string.said_was_closed;
			case TOO_LARGE -> R.string.said_too_large;
			case PICTURES_NOT_FOLLOWED -> R.string.said_pictures_not_followed;
			case LIBRARY_NOT_FOLLOWED -> R.string.said_library_not_followed;
			case PICTURE_NOT_KEPT -> R.string.said_picture_not_kept;
			case CHOSEN_NOT_KEPT -> R.string.said_chosen_not_kept;
			case FOLDER_NOT_KNOWN -> R.string.said_folder_not_known;
			case LIBRARIES_TOO_LARGE -> R.string.said_libraries_too_large;
			case IS_HIDDEN -> R.string.said_is_hidden;
			case FILE_NOT_WRITTEN -> R.string.said_file_not_written;
			case FILE_NOT_WRITTEN_SAYS -> R.string.said_file_not_written_says;
			case NOT_UTF8 -> R.string.said_not_utf8;
			case NOTE_NOT_WRITTEN -> R.string.said_note_not_written;
			case TOO_LARGE_TEXT -> R.string.said_too_large_text;
			case NOTE_NOT_READ -> R.string.said_note_not_read;
			case DATABASE_NOT_READ -> R.string.said_database_not_read;
			case LIBRARY_NOT_LISTED_SAYS -> R.string.said_library_not_listed_says;
			case NOT_READABLE -> R.string.said_not_readable;
			case GONE_FROM_DATABASE -> R.string.said_gone_from_database;
			case NO_TEXT -> R.string.said_no_text;
			case TEXTURE_GONE_FROM_LIBRARY -> R.string.said_texture_gone_from_library;
			case NOT_WRITTEN -> R.string.said_not_written;
			case OTHER_FILE_MOVE -> R.string.said_other_file_move;
			case NOT_A_FILE_NAME -> R.string.said_not_a_file_name;
			case OTHER_SHADER -> R.string.said_other_shader;
			case PICTURE_OF_NOT_KEPT -> R.string.said_picture_of_not_kept;
			case SETTINGS_OF_NOT_KEPT -> R.string.said_settings_of_not_kept;
			case SETTINGS_NOT_READ -> R.string.said_settings_not_read;
			case SETTINGS_NOT_WRITTEN -> R.string.said_settings_not_written;
			case TEMPLATE_NOT_ROOT -> R.string.said_template_not_root;
			case LOOKS_NOT_KEPT -> R.string.said_looks_not_kept;
			case PICTURE_OF_LOST -> R.string.said_picture_of_lost;
			case QUALITY_OF_LOST -> R.string.said_quality_of_lost;
			case BOTH_LOST -> R.string.said_both_lost;
			case NOT_A_FILE_PATH -> R.string.said_not_a_file_path;
			case NOT_MOVED_IN -> R.string.said_not_moved_in;
			case NOT_REMOVED -> R.string.said_not_removed;
			case NO_UNUSED_NAME -> R.string.said_no_unused_name;
			case TEXTURE_GONE -> R.string.said_texture_gone;
			case OTHER_FILE_READ -> R.string.said_other_file_read;
			case TEMPLATE_NOT_READ -> R.string.said_template_not_read;
			case NO_SHADER -> R.string.said_no_shader;
			case TARGET_NOT_LISTED -> R.string.said_target_not_listed;
			case NO_ROOM_TO_UNPACK -> R.string.said_no_room_to_unpack;
			case NOT_CREATED -> R.string.said_not_created;
			case NOT_REMOVED_SAYS -> R.string.said_not_removed_says;
			case NOT_ZIP_SAYS -> R.string.said_not_zip_says;
			case NOT_A_ZIP -> R.string.said_not_a_zip;
			case CUT_OFF -> R.string.said_cut_off;
			case HOLDS_NO_FILES -> R.string.said_holds_no_files;
			case PART_TOO_LARGE -> R.string.said_part_too_large;
			case NOT_REMOVED_NOW -> R.string.said_not_removed_now;
			case OF_LIBRARY_NOT_READ -> R.string.said_of_library_not_read;
			case CASE_CLASH -> R.string.said_case_clash;
			case WHERE_NEEDS_300 -> R.string.said_where_needs_300;
			case NEEDS_GLES -> R.string.said_needs_gles;
			case NO_COMPUTE -> R.string.said_no_compute;
			case NO_MULTISAMPLE -> R.string.said_no_multisample;
			case FTIME_NOT_NUMBER -> R.string.said_ftime_not_number;
			case FRAME_HIGHP -> R.string.said_frame_highp;
			case WHOLE_BACKBUFFER -> R.string.said_whole_backbuffer;
			case PLAIN_BACKBUFFER -> R.string.said_plain_backbuffer;
			case OUTPUT_LOCATION -> R.string.said_output_location;
			case LEVELS_ES3 -> R.string.said_levels_es3;
			case WHERE_ES3 -> R.string.said_where_es3;
			case SOUND_OF -> R.string.said_sound_of;
			case SOUND_NO_HALF -> R.string.said_sound_no_half;
			case SOUND_NO_FILTER -> R.string.said_sound_no_filter;
			case LINEAR_INPUT -> R.string.said_linear_input;
			case WHY_NO_HALF_FILTER -> R.string.said_why_no_half_filter;
			case WHY_FLOAT -> R.string.said_why_float;
			case WHY_WHOLE -> R.string.said_why_whole;
			case WHOLE_TARGET -> R.string.said_whole_target;
			case FORMAT_TARGET -> R.string.said_format_target;
			case WHOLE_START -> R.string.said_whole_start;
			case STRETCH_VEC4 -> R.string.said_stretch_vec4;
			case STRETCH_RGBA8 -> R.string.said_stretch_rgba8;
			case PRESENT_LINEAR -> R.string.said_present_linear;
			case WHOLE_OUT_ES3 -> R.string.said_whole_out_es3;
			case FORMAT_FLOAT -> R.string.said_format_float;
			case FORMAT_FLOAT_ES3 -> R.string.said_format_float_es3;
			case FORMAT_ES3 -> R.string.said_format_es3;
			case FORMAT_HALF -> R.string.said_format_half;
			case FORMAT_HALF_OR -> R.string.said_format_half_or;
			case FORMAT_HALF_TEXTURES -> R.string.said_format_half_textures;
			case MIPMAP_FLOAT32 -> R.string.said_mipmap_float32;
			case MIPMAP_HALF -> R.string.said_mipmap_half;
			case MIPMAP_NPOT -> R.string.said_mipmap_npot;
			case NO_MIPMAPS_INPUT -> R.string.said_no_mipmaps_input;
			case PREVIOUS_FRAME -> R.string.said_previous_frame;
			case PREVIOUS_FRAME_OF -> R.string.said_previous_frame_of;
			case TEXTURE_UNITS -> R.string.said_texture_units;
			case TARGET_NOT_DRAWN -> R.string.said_target_not_drawn;
			case TARGET_NO_MIPMAPS -> R.string.said_target_no_mipmaps;
			case CAMERA_NO_MIPMAPS -> R.string.said_camera_no_mipmaps;
			case CAMERA_ONLY_CLAMP -> R.string.said_camera_only_clamp;
			case TARGET_TOO_LARGE -> R.string.said_target_too_large;
			case LEVELS_TOO_MANY -> R.string.said_levels_too_many;
			case RENDER_TOO_LARGE -> R.string.said_render_too_large;
			case VERTEX_VERSION -> R.string.said_vertex_version;
			case CAMERA_ONE -> R.string.said_camera_one;
			case STEPS_UNREAD -> R.string.said_steps_unread;
			case TILES_TOO_MANY -> R.string.said_tiles_too_many;
			case SOUND_MIC -> R.string.said_sound_mic;
			case SOUND_CAMERA -> R.string.said_sound_camera;
			case INPUT_UNUSED -> R.string.said_input_unused;
			case NOT_A_STRIP -> R.string.said_not_a_strip;
			case IMAGE_TOO_LARGE -> R.string.said_image_too_large;
			case FACES_TOO_LARGE -> R.string.said_faces_too_large;
			case NOT_POW2 -> R.string.said_not_pow2;
			case FACES_NOT_POW2 -> R.string.said_faces_not_pow2;
			case IMAGE_SETTINGS -> R.string.said_image_settings;
			case SOUND_SETTINGS -> R.string.said_sound_settings;
			case PASS_SETTINGS -> R.string.said_pass_settings;
			case RESET_SETTINGS -> R.string.said_reset_settings;
			case NPOT_TARGET_OWN -> R.string.said_npot_target_own;
			case NPOT_TARGET -> R.string.said_npot_target;
			case SOUND_ROW_TOO_WIDE -> R.string.said_sound_row_too_wide;
			case SOUND_NO_SAMPLES -> R.string.said_sound_no_samples;
			case SOUND_NO_CONTEXT -> R.string.said_sound_no_context;
			case SOUND_NEEDS_HALF -> R.string.said_sound_needs_half;
			case NO_SOUND -> R.string.said_no_sound;
			case SOUND_STOPPED -> R.string.said_sound_stopped;
			case DECODE_NO_MEMORY -> R.string.said_decode_no_memory;
			case DECODE_FAILED_SAYS -> R.string.said_decode_failed_says;
			case NOT_AN_IMAGE -> R.string.said_not_an_image;
			case TOO_MANY_PIXELS -> R.string.said_too_many_pixels;
			case DECODE_FAILED -> R.string.said_decode_failed;
			case TOO_LARGE_TO_RUN -> R.string.said_too_large_to_run;
			case INITIAL_UNUSED -> R.string.said_initial_unused;
			case ENTRY_MISSING -> R.string.said_entry_missing;
			case INCLUDED_FROM -> R.string.said_included_from;
			case IS_TWICE -> R.string.said_is_twice;
			case LOAD_TEXTURES -> R.string.said_load_textures;
			case SOUND_VERTEX_UNUSED -> R.string.said_sound_vertex_unused;
			case READS_SILENCE -> R.string.said_reads_silence;
			case FORMAT_TRIED_HALF -> R.string.said_format_tried_half;
			case FORMAT_TRIED_FLOAT -> R.string.said_format_tried_float;
			case REASON -> R.string.said_reason;
		};
	}
}
