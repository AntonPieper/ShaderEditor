package de.markusfisch.android.shadereditor.project;

import java.util.List;
import java.util.Locale;

/**
 * What the app found, as a kind and its values: a screen words it in the
 * reader's language (widget/SaidWords). Its English is what a log and the
 * code that reads a message go by. A value is a String, or a Said that
 * is worded where it stands.
 */
public record Said(Kind kind, List<Object> values) {
	// The fix for a sampler without a provider in a project file.
	private static final String ATTACH = "#pragma se input \"path\"";
	private static final String PROVIDES = "Nothing provides %1$s, so it reads ";
	private static final String ASK = "; run this shader in the app once ";

	public enum Kind {
		UNSET_TYPE("%1$s is not set because its type does not fit; " +
				"the builtin is %2$s"),
		READS_ZERO(PROVIDES + "zero"),
		MEANT_ZERO(PROVIDES + "zero; did you mean %2$s?"),
		READS_BLACK(PROVIDES + "black"),
		MEANT_BLACK(PROVIDES + "black; did you mean %2$s?"),
		ATTACH_INPUT(PROVIDES + "black; attach an image to it with " + ATTACH),
		// In an included file, which may hold no directive (SPEC 3.1).
		MOVE_INPUT(PROVIDES + "black; move its declaration to %2$s and " +
				"attach an image there with " + ATTACH),
		ADD_TEXTURE(PROVIDES + "black; add a texture named %1$s"),
		MISSING_SEMICOLON("';' is missing after '%1$s'"),
		SHADERTOY_FORM("Shadertoy's form: this defines mainImage, not main"),
		SHADERTOY_PASS(
				"Shadertoy's form: this pass defines mainImage, not main"),
		CAMERA_PERMISSION("The camera permission is missing"),
		CAMERA_ASK("The camera permission is missing" + ASK + "to allow it"),
		NO_CAMERA("The camera is not available here"),
		// The value is what the system said, after ": ", or empty.
		FRONT_CAMERA("The front camera cannot be opened%1$s"),
		BACK_CAMERA("The back camera cannot be opened%1$s"),
		NOTIFICATIONS_OFF("Notification access is off" + ASK +
				"to turn it on"),
		MICROPHONE_ASK("The microphone may not record" + ASK + "to allow it"),
		// What keep=yes cannot do. The megabytes, and the most.
		KEEP_SIZE("What is kept has to have the same size on every screen: " +
				"give its pass size=WIDTHxHEIGHT"),
		KEEP_LARGE("This pass would keep %1$s MB, and one keeps at most " +
				"%2$s; make it smaller"),
		KEEP_NO_HISTORY("keep=yes has no effect because nothing reads the " +
				"previous frame of %1$s; read it with frame=previous or " +
				"remove keep=yes"),
		KEEP_DAMAGED("Some of what this shader kept is damaged, so that " +
				"starts anew"),
		KEEP_NOT_READ("What this shader kept cannot be read now, so it " +
				"starts anew and keeps nothing this time"),
		KEEP_NOT_WRITTEN("What this shader keeps cannot be written, as the " +
				"phone may be full; it is lost once the app ends"),
		MICROPHONE_PERMISSION("The microphone permission is missing"),
		// Why a wallpaper was not set.
		SNAPSHOT_HAS_ERRORS("the shader has errors; fix them first"),
		SNAPSHOT_TUNING("a number is being tuned; finish tuning first"),
		SNAPSHOT_NOT_MADE("the snapshot cannot be made"),
		// The path, and what the storage said.
		SNAPSHOT_NOT_COPIED("%1$s cannot be copied: %2$s"),
		SNAPSHOT_NOT_PUBLISHED("the snapshot cannot be published"),
		SNAPSHOT_NOT_REMOVED("the snapshot of the wallpaper cannot be removed"),
		// The file se ask names, which is then not asked.
		ASK_NO_PASS("%1$s is not a shader that can be read, so a tap here " +
				"saves and opens nothing"),
		ASK_SIZE("%1$s must draw one pixel in every frame, so a tap here " +
				"saves and opens nothing; write only #pragma se pass " +
				"size=1x1 in it"),
		// Why a folder was not listed or a change refused (ProjectStore).
		NO_LISTING("this storage cannot list folders"),
		READ_ONLY_STORAGE("this storage is read-only"),
		READ_ONLY_FOLDER("this folder is read-only"),
		READ_ONLY_FILE("this file is read-only"),
		NAME_READ_ONLY_FOLDER("the folder %1$s is read-only"),
		NOT_A_FOLDER("it is not a folder"),
		IS_A_FOLDER("it is a folder"),
		NAME_NOT_A_FOLDER("%1$s is not a folder"),
		FOLDER_GONE("the folder is gone"),
		FOLDER_GONE_SINCE("the folder does not exist anymore"),
		NO_PROJECT_FOLDER("the project folder is missing"),
		PARENT_GONE("the folder it goes into is gone"),
		NOTHING_THERE("there is no %1$s"),
		IT_EXISTS("it exists"),
		NAME_EXISTS("%1$s exists"),
		FILE_EXISTS("the file exists"),
		FILE_CHANGED("the file has changed"),
		FILE_DELETED("the file was deleted"),
		CHANGED_WHILE_WRITTEN("the file changed while it was written"),
		INTO_ITSELF("a folder cannot move into itself"),
		TWO_NAMED("two entries are named %1$s"),
		IS_A_LINK("%1$s is a link"),
		NAME_TAKEN_ALIKE("the storage cannot tell %1$s from an existing name"),
		STORED_AS("the storage stored %1$s as %2$s"),
		CANNOT_LIST("cannot list %1$s"),
		CANNOT_REPLACE("cannot replace %1$s"),
		CANNOT_RENAME("cannot rename %1$s"),
		CANNOT_DELETE("cannot delete %1$s"),
		CANNOT_CREATE_FOLDER("cannot create the folder %1$s"),
		STORAGE_CANNOT_CHANGE("the storage cannot change %1$s"),
		STORAGE_CANNOT_MOVE("the storage cannot move %1$s"),
		STORAGE_CANNOT_RENAME("the storage cannot rename %1$s"),
		STORAGE_CANNOT_DELETE("the storage cannot delete %1$s"),
		STORAGE_CANNOT_CREATE("the storage cannot create %1$s here"),
		// The value is another Said.
		MAY_BE_INCOMPLETE("the file may be incomplete, %1$s"),
		PART_MAY_BE_GONE("part of it may be gone, %1$s"),
		PART_IS_GONE("part of it is gone, %1$s"),
		NO_LONGER_THERE("it is no longer available"),
		// The value is what the system said.
		IO_ERROR_SAYS("I/O error: %1$s"),
		IO_ERROR("I/O error"),
		STORAGE_FAILED_SAYS("the storage failed: %1$s"),
		STORAGE_FAILED("the storage failed"),
		LOST_FOLDER(
				"ShaderEditor lost access to this folder, choose it again"),
		LOST_FILE("ShaderEditor lost access to this file, open it again"),
		OPEN_FOLDER_TO_LOAD(
				"Open this shader's folder to load its other files"),
		OPEN_FOLDER_TO_CHANGE(
				"Open this shader's folder to change its files"),
		// Why unsaved text is not saved, or not kept (FileRecord, FileTexts).
		NOT_TEXT_NOW("the file is not text anymore"),
		TOO_LARGE_NOW("the file is too large now"),
		IS_GONE("it is gone"),
		NO_JOURNAL("the journal cannot be written"),
		NO_SYNC("the journal cannot be synced"),
		NO_ANSWER("storage does not answer"),
		// The path, and a Said.
		UNPROTECTED("the unsaved text of %1$s is not protected: %2$s"),
		MAY_BE_MISSING("unsaved text may be missing: the journal cannot be " +
				"read now"),
		NOT_RECOVERED_NOW("the unsaved text cannot be recovered: " +
				"it cannot be read now"),
		// The line and the place in it.
		UNSTORABLE("line %1$s has a character at %2$s that a file cannot " +
				"hold"),
		// Why a file was not opened or read again.
		NOT_A_TEXT_FILE("%1$s is not a text file"),
		A_PICTURE("%1$s is a picture, not text"),
		TOO_LARGE_HERE("%1$s is too large for this device"),
		// The path, and the most MiB a file may have.
		LARGER_THAN("%1$s is larger than %2$s MiB"),
		FILE_NOT_FOUND("File not found: %1$s"),
		NOT_READ("Could not read %1$s"),
		NOT_READ_SAYS("Could not read %1$s: %2$s"),
		CANNOT_BE_READ("it cannot be read"),
		CHANGED_AGAIN("the file changed again"),
		NOT_KEPT_FIRST("its unsaved text cannot be kept first"),
		// Why a journal was not read: the path, and a Said.
		NOT_RECOVERED("the unsaved text of %1$s cannot be recovered: %2$s"),
		TOO_LARGE_FOR_DEVICE("it is too large for this device"),
		NOT_READ_NOW("it cannot be read now"),
		HEADER_DAMAGED("its header is damaged"),
		BELONGS_TO("it belongs to %1$s"),
		TEXT_DAMAGED("its text is damaged"),
		TEXT_TOO_LARGE("its text is larger than a document may be"),
		NOT_A_JOURNAL("it is no journal"),
		// Why a project, a rename or a copy of OpenProject and Projects
		// did not come to be.
		ONLY_FOLDERS("only folders and documents open here"),
		FOLDER_UNAVAILABLE("this folder is no longer available"),
		SHADER_GONE("this shader is no longer on the phone"),
		CANNOT_OPEN("it cannot be opened"),
		UNKNOWN_PROJECT("it is not a known project"),
		NOT_OPENABLE("this folder cannot be opened"),
		NOT_TEXT("it is not text"),
		ONE_FILE("the project is this one file"),
		ONTO_ITSELF("a file cannot move to where it is"),
		OPEN_OR_UNSAVED("%1$s is open or has unsaved text"),
		ALREADY_THERE("there is already a %1$s"),
		// from, to, the other file, why it stayed, why from stayed at to.
		NOT_FOLLOWED("%1$s is %2$s now, but %3$s could not follow (%4$s) " +
				"nor %2$s go back: %5$s"),
		FOLDER_CLOSED("the folder was closed"),
		OUT_OF_MEMORY("it does not fit into memory"),
		NOTHING_CREATED("nothing can be created in this folder"),
		NO_ROOM_TO_COPY("there is no room to copy it"),
		NOT_LISTED_NAME("%1$s cannot be listed"),
		NAME_NOT_COPIED("%1$s: its name cannot be copied"),
		// What a file or folder is, and why not; two reasons.
		NAMED("%1$s: %2$s"),
		ALSO("%1$s; %2$s"),
		NO_LIBRARY_LISTING("the library cannot be listed"),
		NOT_OPENED_FILE("the file cannot be opened"),
		NOT_READ_FILE("the file cannot be read: %1$s"),
		NOT_OPEN_FOLDER("the folder is not open"),
		NO_FILES_TO_SEND("the folder holds no files to send"),
		WAS_CLOSED("%1$s was closed"),
		// Why a file was not read for a build or a copy.
		TOO_LARGE("it is too large"),
		// Why nothing is kept about a folder's files.
		PICTURES_NOT_FOLLOWED("the pictures of the folder have not followed " +
				"a rename yet; try again"),
		LIBRARY_NOT_FOLLOWED("what is kept about the files of the library " +
				"has not followed a rename yet; try again"),
		PICTURE_NOT_KEPT("the picture cannot be kept"),
		CHOSEN_NOT_KEPT("what was chosen for the controls cannot be kept"),
		FOLDER_NOT_KNOWN("the folder is not known"),
		// Why something was not shared.
		LIBRARIES_TOO_LARGE("its libraries hold more than %1$s MiB"),
		IS_HIDDEN("%1$s is hidden"),
		FILE_NOT_WRITTEN("the file cannot be written"),
		FILE_NOT_WRITTEN_SAYS("the file cannot be written: %1$s"),
		NOT_UTF8("%1$s is not UTF-8 text"),
		// Why the library was not changed, moved into or unpacked into.
		NOTE_NOT_WRITTEN("the note of the move cannot be written"),
		TOO_LARGE_TEXT("it is larger than %1$s MiB, the most text a file " +
				"may hold"),
		NOTE_NOT_READ("the note of what was moved before cannot be read, so " +
				"nothing is moved"),
		DATABASE_NOT_READ("the database cannot be read: %1$s"),
		LIBRARY_NOT_LISTED_SAYS("the library cannot be listed: %1$s"),
		NOT_READABLE("it cannot be read: %1$s"),
		GONE_FROM_DATABASE("it is gone from the database"),
		NO_TEXT("it has no text"),
		TEXTURE_GONE_FROM_LIBRARY("The library texture \"%1$s\" is gone from " +
				"the library"),
		NOT_WRITTEN("%1$s cannot be written: %2$s"),
		OTHER_FILE_MOVE("%1$s is another file than the one this shader " +
				"reads; rename it, then the shader is moved at the next start"),
		NOT_A_FILE_NAME("%1$s is not a file name"),
		OTHER_SHADER("%1$s is another file than this shader; it is moved as " +
				"%2$s at the next start"),
		PICTURE_OF_NOT_KEPT("the picture of %1$s cannot be kept"),
		SETTINGS_OF_NOT_KEPT("the settings of %1$s cannot be kept"),
		SETTINGS_NOT_READ("the settings of the library cannot be read"),
		SETTINGS_NOT_WRITTEN("the settings of the library cannot be written"),
		TEMPLATE_NOT_ROOT("the shader new ones are copied from must be in " +
				"the library itself, not in a folder of it"),
		LOOKS_NOT_KEPT("the quality or the picture of %1$s could not be kept"),
		PICTURE_OF_LOST("the picture of %1$s could not be kept"),
		QUALITY_OF_LOST("the quality of %1$s could not be kept"),
		BOTH_LOST("the quality and the picture of %1$s could not be kept"),
		NOT_A_FILE_PATH("%1$s is not a path of a file"),
		NOT_MOVED_IN("it cannot be moved into the library"),
		NOT_REMOVED("%1$s could not be removed"),
		NO_UNUSED_NAME("no unused name was found for %1$s"),
		TEXTURE_GONE("the texture \"%1$s\" is gone"),
		OTHER_FILE_READ("%1$s is another file than the one this shader " +
				"reads; rename it and try again"),
		TEMPLATE_NOT_READ("%1$s, which new shaders are copied from, cannot " +
				"be read: %2$s"),
		NO_SHADER("there is no shader in it"),
		TARGET_NOT_LISTED("the folder it goes into cannot be listed"),
		NO_ROOM_TO_UNPACK("there is no room to unpack it"),
		NOT_CREATED("%1$s cannot be created: %2$s"),
		NOT_REMOVED_SAYS("%1$s could not be removed: %2$s"),
		NOT_ZIP_SAYS("it cannot be read as a zip file%1$s"),
		NOT_A_ZIP("it is not a zip file, or it is empty"),
		CUT_OFF("it is cut off or damaged: its end does not list the %1$s " +
				"entries that were read"),
		HOLDS_NO_FILES("it holds no files"),
		PART_TOO_LARGE("%1$s is too large"),
		NOT_REMOVED_NOW("%1$s cannot be removed: %2$s"),
		OF_LIBRARY_NOT_READ("%1$s of the library cannot be read: %2$s"),
		CASE_CLASH("the library has %1$s under a name that differs only by " +
				"case, which a phone cannot keep apart"),
		WHERE_NEEDS_300("where= needs #version 300 es in the first line " +
				"of this " +
				"file"),
		NEEDS_GLES("#version %1$s es needs OpenGL ES %2$s, but this device " +
				"only has OpenGL ES %3$s"),
		NO_COMPUTE("The app has no compute shaders, images or storage buffers"),
		NO_MULTISAMPLE("The app has no multisample textures"),
		FTIME_NOT_NUMBER("FTIME_PERIOD %1$s is not a number; the period is 3 " +
				"seconds"),
		FRAME_HIGHP("frame counts the runs of this pass, %1$s in each frame, " +
				"and without highp it may be 16 bits and wrap after %2$s " +
				"seconds; declare it uniform highp int frame;"),
		WHOLE_BACKBUFFER("This pass draws whole numbers, write: " +
				"uniform highp " +
				"usampler2D backbuffer;"),
		PLAIN_BACKBUFFER("This pass draws no whole numbers, write: uniform " +
				"sampler2D backbuffer;"),
		OUTPUT_LOCATION("%1$s is at location %2$s, and this device writes at " +
				"most %3$s outputs a pass (locations 0 to %4$s)"),
		LEVELS_ES3("levels= needs OpenGL ES 3.0, and this device only has " +
				"OpenGL ES 2.0, which draws into no level of a texture " +
				"but the first"),
		WHERE_ES3("where= needs OpenGL ES 3.0, and this device only has " +
				"OpenGL ES 2.0"),
		SOUND_OF("%1$s %2$s"),
		SOUND_NO_HALF("reads the %1$s as half-float textures " +
				"(OES_texture_half_float), which this device does not " +
				"have"),
		SOUND_NO_FILTER("reads the %1$s with a linear filter, which needs " +
				"OES_texture_half_float_linear; this device does not " +
				"have it, read it with filter=nearest"),
		LINEAR_INPUT("%1$s reads %2$s, with a linear filter%3$s, read " +
				"it with " +
				"filter=nearest"),
		WHY_NO_HALF_FILTER(", which needs " +
				"OES_texture_half_float_linear; this " +
				"device does not have it"),
		WHY_FLOAT(", which a 32-bit float target does not allow"),
		WHY_WHOLE(", which whole numbers do not allow"),
		WHOLE_TARGET("%1$s, which draws whole numbers"),
		FORMAT_TARGET("%1$s, a target in format=%2$s"),
		WHOLE_START("An output of whole numbers starts as one of whole " +
				"numbers too: initial= names a pass that draws them"),
		STRETCH_VEC4("initial= stretches %1$s, linearly%2$s, start from a " +
				"pass that writes a vec4"),
		STRETCH_RGBA8("initial= stretches %1$s, linearly%2$s, start from a " +
				"pass in format=rgba8"),
		PRESENT_LINEAR("present=linear scales %1$s%2$s, use present=nearest"),
		WHOLE_OUT_ES3("An out variable of whole numbers needs OpenGL ES 3.0, " +
				"which this device does not have"),
		FORMAT_FLOAT("format=%1$s needs a device that draws into " +
				"32-bit float " +
				"textures (EXT_color_buffer_float), which this device " +
				"does not have; use format=%2$s"),
		FORMAT_FLOAT_ES3("format=%1$s needs OpenGL ES 3.0 and a device " +
				"that draws " +
				"into 32-bit float textures (EXT_color_buffer_float), " +
				"which this device does not have; use format=%2$s"),
		FORMAT_ES3("format=%1$s needs OpenGL ES 3.0, which this device does " +
				"not have; use format=%2$s"),
		FORMAT_HALF("format=%1$s needs a device that draws into half-float " +
				"textures (EXT_color_buffer_half_float), which this " +
				"device does not have; use format=%2$s"),
		FORMAT_HALF_OR("format=%1$s needs a device that draws into " +
				"half-float " +
				"textures (EXT_color_buffer_half_float or " +
				"EXT_color_buffer_float), which this device does not " +
				"have; use format=%2$s"),
		FORMAT_HALF_TEXTURES("format=%1$s needs half-float textures " +
				"(OES_texture_half_float), which this device does not " +
				"have; use format=%2$s"),
		MIPMAP_FLOAT32("format=%1$s is read with filter=nearest only"),
		MIPMAP_HALF("OpenGL ES 2.0 makes mipmaps of format=%1$s only where " +
				"half floats filter (OES_texture_half_float_linear), " +
				"which this device does not"),
		MIPMAP_NPOT("OpenGL ES 2.0 makes mipmaps only of a size that is a " +
				"power of two, and the target is %1$s"),
		NO_MIPMAPS_INPUT("%1$s reads %2$s with min=%3$s instead of " +
				"mipmaps: %4$s"),
		PREVIOUS_FRAME("the previous frame"),
		PREVIOUS_FRAME_OF("the previous frame of %1$s"),
		TEXTURE_UNITS("The shader needs %1$s texture units, but this device " +
				"has only %2$s"),
		TARGET_NOT_DRAWN("Cannot draw into a target of %1$s in " +
				"format=%2$s, %3$s"),
		TARGET_NO_MIPMAPS("Cannot make mipmaps of a target of %1$s in " +
				"format=%2$s, " +
				"%3$s; it is read with its base filter"),
		CAMERA_NO_MIPMAPS("Camera images have no mipmaps, remove mipmap="),
		CAMERA_ONLY_CLAMP("Camera images can only be read with " +
				"wrap=clamp, remove " +
				"wrap="),
		TARGET_TOO_LARGE("Target size %1$s is larger than %2$s, the largest " +
				"texture this device supports"),
		LEVELS_TOO_MANY("levels=%1$s does not fit a target of %2$s, " +
				"which halves " +
				"down to 1x1 in %3$s; write levels=%3$s or less"),
		RENDER_TOO_LARGE("Render size %1$s is larger than %2$s, the largest " +
				"texture this device supports, lower the quality"),
		VERTEX_VERSION("#version %1$s es is needed here, as in both " +
				"files of a " +
				"pass with a vertex shader"),
		CAMERA_ONE("%1$s reads black, because only one camera can be open " +
				"and the running shader reads %2$s"),
		STEPS_UNREAD("steps=%1$s runs this pass %1$s times a frame, but it " +
				"reads nothing of itself, so a run draws what the run " +
				"before did; read self or remove steps="),
		TILES_TOO_MANY("%1$s has %2$s pixels, and each is a tile here: " +
				"at most " +
				"%3$s, make it smaller with size= or scale="),
		SOUND_MIC("A sound cannot read micAmplitude: the microphone would " +
				"hear it; read it in a pass of the picture"),
		SOUND_CAMERA("A sound cannot read the camera, remove %1$s"),
		INPUT_UNUSED("%1$s has an input but the shader does not use it, so " +
				"nothing is bound to it"),
		NOT_A_STRIP("%1$s is %2$s, but a samplerCube reads a strip of six " +
				"square faces, six times as wide as high"),
		IMAGE_TOO_LARGE("%1$s is %2$s, larger than %3$s, the largest texture " +
				"this device supports"),
		FACES_TOO_LARGE("%1$s has faces of %2$s, larger than %3$s, the " +
				"largest " +
				"cubemap face this device supports"),
		NOT_POW2("%1$s is %2$s, not a power of two, so OpenGL ES 2.0 " +
				"reads it only with wrap=clamp and mipmap=none, and this " +
				"device has no OpenGL ES 3.0; resize the image or change " +
				"the settings of %3$s"),
		FACES_NOT_POW2("%1$s has faces of %2$s, not a power of two, " +
				"so OpenGL " +
				"ES 2.0 reads it only with wrap=clamp and mipmap=none, " +
				"and this device has no OpenGL ES 3.0; resize the image " +
				"or change the settings of %3$s"),
		IMAGE_SETTINGS("%1$s (%2$s) and %3$s read %4$s with different " +
				"settings, " +
				"which needs OpenGL ES 3.0; this device only has OpenGL " +
				"ES 2.0"),
		SOUND_SETTINGS("%1$s (%2$s) and %3$s read the %4$s with different " +
				"settings, which needs OpenGL ES 3.0; this device only " +
				"has OpenGL ES 2.0"),
		PASS_SETTINGS("%1$s and %2$s read %3$s with different " +
				"settings, which " +
				"needs OpenGL ES 3.0; this device only has OpenGL ES 2.0"),
		RESET_SETTINGS("%1$s and %2$s read %3$s with different " +
				"settings when a " +
				"reset draws %4$s, where the current and previous frame " +
				"of %3$s are one texture, which needs OpenGL ES 3.0; " +
				"this device only has OpenGL ES 2.0"),
		NPOT_TARGET_OWN("%1$s reads the previous frame of a target of " +
				"%2$s, not " +
				"a power of two, so OpenGL ES 2.0 reads it only with " +
				"wrap=clamp, and this device has no OpenGL ES 3.0; " +
				"change the settings of %1$s or the size of the target"),
		NPOT_TARGET("%1$s reads %2$s, a target of %3$s, not a power of two, " +
				"so OpenGL ES 2.0 reads it only with wrap=clamp, and " +
				"this device has no OpenGL ES 3.0; change the settings " +
				"of %1$s or the size of the target"),
		SOUND_ROW_TOO_WIDE("reads %1$s samples in a row, wider than " +
				"%2$s, the " +
				"widest texture this device supports"),
		SOUND_NO_SAMPLES("cannot get its samples: %1$s"),
		SOUND_NO_CONTEXT("this device gives it no OpenGL ES 3.0 context " +
				"of its own"),
		SOUND_NEEDS_HALF("it needs OpenGL ES 3.0 and a device that " +
				"draws into " +
				"half-float textures"),
		NO_SOUND("No sound: %1$s"),
		SOUND_STOPPED("The sound stopped: %1$s"),
		DECODE_NO_MEMORY("Cannot decode %1$s, it does not fit into memory"),
		DECODE_FAILED_SAYS("Cannot decode %1$s: %2$s"),
		NOT_AN_IMAGE("Cannot decode %1$s, it is not a PNG or JPEG image"),
		TOO_MANY_PIXELS("%1$s has %2$s pixels, more than the limit of %3$s"),
		DECODE_FAILED("Cannot decode %1$s"),
		TOO_LARGE_TO_RUN("too large to run on this device"),
		INITIAL_UNUSED("initial has no effect because nothing reads the " +
				"previous frame of %1$s, read it with frame=previous or " +
				"remove initial"),
		ENTRY_MISSING("Entry %1$s in %2$s does not exist"),
		INCLUDED_FROM("%1$s (included from %2$s)"),
		IS_TWICE("%1$s is there twice: %2$s and %3$s"),
		LOAD_TEXTURES("Cannot load the textures: %1$s"),
		SOUND_VERTEX_UNUSED("%1$s is not used: a sound has no vertex shader"),
		READS_SILENCE("%1$s reads silence, because %2$s has no sound; " +
				"name one " +
				"there with se sound \"Song.frag\""),
		SPELLING("Unsupported spelling se%1$s, write #pragma se %2$s"),
		BEFORE_SE("Nothing may stand between #pragma and se %1$s, write " +
				"the host directive right after #pragma"),
		NO_COMMAND("#pragma se needs a command, write #pragma se input, " +
				"pass, output, loop, control, draw, sound or ask"),
		UNKNOWN_COMMAND("Unknown command se %1$s, only #pragma se " +
				"input, pass, " +
				"output, loop, control, draw, sound and ask exist"),
		PATH_UNCLOSED("Path has no closing quote"),
		UNKNOWN_SOURCE("Unknown source %1$s in #pragma se input, the " +
				"words are " +
				"%2$s, %3$s and %4$s; write a file in quotes, \"%1$s\""),
		ONE_ROW("%1$s= does not apply to the %2$s, whose samples are one " +
				"row in this frame; remove it"),
		FILTER_BOTH("filter sets min and mag together, write either " +
				"filter=... or min=... mag=..."),
		INPUT_NEEDS("#pragma se input needs a path or an option, for example " +
				"#pragma se input \"assets/noise.png\""),
		FRAME_NEEDS_PASS("frame= needs the pass it is of, a file in " +
				"quotes or " +
				"self for this one: #pragma se input self frame=previous"),
		OUTPUT_ONLY_PASS("output= applies only to a pass, remove it"),
		BAD_OUTPUT("Invalid output=%1$s, write the name of an out variable " +
				"such as output=ink"),
		BELONGS_TO_OUTPUT("%1$s= belongs to an output: write #pragma " +
				"se output " +
				"%2$s above it"),
		PASS_NEEDS("#pragma se pass needs at least one property, for " +
				"example #pragma se pass scale=0.5"),
		SCALE_AND_SIZE("scale and size=WIDTHxHEIGHT cannot be " +
				"combined, write " +
				"one; scale= is a share of the screen or of a pass named " +
				"by size=\"matter.frag\""),
		ORDER_NEEDS_LEVELS("order= says how levels= are drawn, write " +
				"both, for " +
				"example levels=7 order=up"),
		WHERE_OR_LEVELS("where= draws parts of one picture and levels= " +
				"several " +
				"pictures, write one of them"),
		TARGET_GONE("#pragma se target is gone, write %1$s"),
		TARGET_GONE_OUTPUT("#pragma se target is gone, write #pragma se " +
				"output%1$s " +
				"above the output"),
		TARGET_GONE_BOTH("#pragma se target is gone, write #pragma se " +
				"pass%1$s " +
				"and #pragma se output%2$s above the output"),
		OUTPUT_NEEDS("#pragma se output needs a format or what it starts as, " +
				"for example #pragma se output format=rgba16f"),
		LOOP_NEEDS("#pragma se loop needs a number of turns and the files " +
				"that take turns with this one, for example #pragma se " +
				"loop 8 \"magnetic.frag\""),
		LOOP_TURNS("A loop has at least 2 and at most %1$s turns, not %2$s"),
		LOOP_ALONE("A loop is of several files, name the others; to run " +
				"this pass alone %1$s times write #pragma se pass " +
				"steps=%1$s"),
		LOOP_ITSELF("This file is in its loop by itself, remove %1$s"),
		LOOP_TWICE("%1$s is named twice, but has one turn after the other; " +
				"to run it 2 times in each write #pragma se pass steps=2 " +
				"there"),
		SOUND_NEEDS("#pragma se sound needs the shader that makes the sound, " +
				"for example #pragma se sound \"Song.frag\""),
		SOUND_ONLY_PATH("#pragma se sound takes only a path, remove %1$s"),
		ASK_NEEDS("#pragma se ask needs the pass of one pixel that says " +
				"what is under the finger, for example #pragma se ask " +
				"\"ask.frag\""),
		ASK_ONLY_PATH("#pragma se ask takes only a path, remove %1$s"),
		DRAW_LATER_KEY("%1$s= comes in a later version, this one draws " +
				"vertices=N"),
		DRAW_NEEDS_MODE("#pragma se draw needs what it draws first, one " +
				"of %1$s, " +
				"for example #pragma se draw points vertices=1000 " +
				"blend=add"),
		DRAW_NEEDS_VERTICES("#pragma se draw needs how many vertices it " +
				"draws, for " +
				"example #pragma se draw %1$s vertices=1000 blend=add"),
		WRITE_WHOLE("Invalid %1$s=%2$s, write a whole number such as " +
				"%1$s=%3$s"),
		OUT_OF_RANGE("%1$s=%2$s must be at least 1 and at most %3$s"),
		WRITE_QUOTED("Invalid %1$s %2$s, write it in double quotes such as " +
				"\"Drops\""),
		WRITE_QUOTED_NAME("Invalid name %1$s, write it in double quotes " +
				"such as \"Drops\""),
		NAME_LENGTH("The name %1$s must have 1 to %2$s characters, and some " +
				"that show"),
		WRITE_NUMBER("Invalid %1$s=%2$s, write a number such as %1$s=%3$s"),
		CHOICE_LENGTH("Each choice has 1 to %1$s characters, write " +
				"choices=\"Street, Neon\""),
		CHOICE_TWICE("The choice %1$s is there twice, a choice is " +
				"kept by its " +
				"word"),
		CHOICES_TWO("choices= needs at least two, write choices=\"Street, " +
				"Neon\""),
		WHOLE_FORMAT("format=%1$s: the type of the out variable says that " +
				"alone, uint, uvec2 or uvec4; remove it"),
		WRITE_SCALE("Invalid scale=%1$s, write a decimal number such as " +
				"scale=0.5"),
		SCALE_DIGITS("scale=%1$s has more than six digits after the decimal " +
				"point"),
		SCALE_RANGE("scale=%1$s must be greater than 0 and at most 1, use " +
				"size=WIDTHxHEIGHT for other sizes"),
		WRITE_SIZE("Invalid size=%1$s, write size=WIDTHxHEIGHT such as " +
				"size=256x256, or the pass whose size it takes, " +
				"size=\"matter.frag\""),
		SIZE_POSITIVE("size=%1$s must be positive in both dimensions"),
		SIZE_TOO_LARGE("size=%1$s is too large"),
		NAME_FIRST("The name must come right after #pragma se %1$s, before " +
				"any option"),
		PATH_FIRST("The path must come right after #pragma se %1$s, before " +
				"any option"),
		UNEXPECTED_TOKEN("Unexpected '%1$s' in #pragma se %2$s, write " +
				"options as " +
				"key=value"),
		UNKNOWN_KEY("Unknown key '%1$s' for #pragma se %2$s, use one of %3$s"),
		REPEATED_KEY("Repeated key %1$s, write it once"),
		BAD_CHOICE("Invalid %1$s=%2$s, use %1$s=%3$s"),
		BAD_WRAP("Invalid wrap=%1$s, use wrap=MODE or wrap=MODE,MODE with " +
				"MODE %2$s"),
		WRITE_PATH("Invalid path %1$s, write it in double quotes such as " +
				"\"assets/noise.png\""),
		NO_CONTINUATION("#pragma se cannot be continued with \\, write " +
				"the host " +
				"directive on one line"),
		NO_BLOCK_COMMENT("Block comments are not allowed on a line " +
				"with a host " +
				"directive, use a trailing // comment"),
		NOT_IN_INCLUDE("Host directives are not allowed in included files " +
				"(included from %1$s), write them in the shader that " +
				"includes this file and pass samplers as parameters"),
		NOT_IN_CONDITIONAL("Host directives are not allowed inside #if, " +
				"#ifdef or " +
				"#ifndef, move it outside the conditional block%1$s"),
		OR_CONTROL_GUARD(" (a control may stand in the guard of an " +
				"included file)"),
		OR_ABOVE_OUT(" or right above its out variable"),
		NOT_ASCII("Character %1$s (U+%2$s) outside a comment is read as a " +
				"space: shader compilers read only ASCII code; replace it"),
		NOT_ASCII_JOINED("Character %1$s (U+%2$s) outside a comment is " +
				"left out, " +
				"so that the line goes on behind its backslash: shader " +
				"compilers read only ASCII code; replace it"),
		CONTROL_NEEDS("#pragma se control needs a declaration on the next " +
				"line, write it as: const float NAME = 0.5;"),
		CONTROL_AGAIN("%1$s is declared as a control on line %2$s of " +
				"the same " +
				"file already"),
		NO_WRAP_CUBE("wrap= does not apply to samplerCube, remove it"),
		FILE_SAMPLER("A file is read as sampler2D, samplerCube or, a pass of " +
				"whole numbers, usampler2D, not %1$s"),
		PASS_SAMPLER("A pass is read as sampler2D, not %1$s, write: uniform " +
				"highp sampler2D %2$s;"),
		WORD_SAMPLER("The %1$s is read as sampler2D, not %2$s, write: " +
				"uniform " +
				"highp sampler2D %3$s;"),
		ENGINE_SELF("%1$s is an engine sampler, rename the uniform to " +
				"bind %2$s"),
		ENGINE_WORD("%1$s is an engine sampler, rename the uniform to bind " +
				"the %2$s"),
		ENGINE_TYPE("%1$s is an engine sampler of type %2$s, declare it as " +
				"uniform %2$s %1$s"),
		SAY_SOURCE("Say what %1$s reads: a file, #pragma se input " +
				"\"assets/%1$s.png\", or this pass, #pragma se input " +
				"self frame=previous"),
		NOT_ADJACENT("The declaration after #pragma se %1$s must " +
				"follow it in " +
				"the same file, with no #include in between, %2$s"),
		WRITE_AS_UNIFORM("write it as: uniform sampler2D name;"),
		WRITE_AS_CONST("write it as: const float NAME = 0.5;"),
		ONLY_ONE_ANNOTATION("Only one #pragma se %1$s may annotate a " +
				"declaration, " +
				"remove one of them"),
		ONLY_COMMENTS("Only comments may separate #pragma se %1$s from its " +
				"declaration, found #%2$s on line %3$s"),
		INPUT_NEXT_LINE("#pragma se input needs a declaration on the " +
				"next line, " +
				"write it as: uniform sampler2D name;"),
		NO_LAYOUT("Layout qualifiers are not supported on an input " +
				"declaration, write it as: uniform sampler2D name;"),
		NOT_A_UNIFORM("#pragma se input must be followed by a direct uniform " +
				"declaration, not '%1$s'; macro-generated declarations " +
				"are not supported, write it as: uniform sampler2D name;"),
		NO_STRUCT("Struct uniforms cannot be inputs, write it as: uniform " +
				"sampler2D name;"),
		NEEDS_SAMPLER("An input needs a sampler2D or samplerCube " +
				"uniform, not " +
				"'%1$s', write it as: uniform sampler2D name;"),
		EXPECTED_NAME("Expected a uniform name after %1$s, write it as: " +
				"uniform sampler2D name;"),
		NO_ARRAY("Array uniforms cannot be inputs, declare one uniform " +
				"per input, write it as: uniform sampler2D name;"),
		ONE_UNIFORM("An input annotates exactly one uniform, split the " +
				"comma-separated declaration, write it as: uniform " +
				"sampler2D name;"),
		EXPECTED_SEMICOLON("Expected ';' after uniform %1$s, write it as: " +
				"uniform " +
				"sampler2D name;"),
		ONE_PASS_LINE("Only one #pragma se pass per file, merge it into the " +
				"one on line %1$s"),
		ONE_DRAW_LINE("Only one #pragma se draw per file, merge it into the " +
				"one on line %1$s"),
		ONE_SOUND_LINE("Only one #pragma se sound, remove this one or " +
				"the one " +
				"on line %1$s"),
		ONE_ASK_LINE("Only one #pragma se ask, remove this one or the one on " +
				"line %1$s"),
		ONE_LOOP_LINE("Only one #pragma se loop per file, a file is in one " +
				"loop; merge it into the one on line %1$s"),
		FORMAT_TRIED_HALF("format=%1$s needs a device that draws into " +
				"half-float " +
				"textures, which this device cannot do: it names %2$s, " +
				"but drawing into a half-float texture failed; use " +
				"format=%3$s"),
		FORMAT_TRIED_FLOAT("format=%1$s needs a device that draws into " +
				"32-bit float " +
				"textures, which this device cannot do: it names %2$s, " +
				"but drawing into a 32-bit float texture failed; use " +
				"format=%3$s"),
		// A reason that has no kind yet, as it was given.
		REASON("%1$s");

		private final String english;

		Kind(String english) {
			this.english = english;
		}
	}

	public static Said of(Kind kind, Object... values) {
		return new Said(kind, List.of(values));
	}

	/** A reason as it was given, the storage's own words for one. */
	public static Said reason(String reason) {
		return of(Kind.REASON, String.valueOf(reason));
	}

	/** What message says, if it is a kind that has no values; else null. */
	static Said fixed(String message) {
		for (Kind kind : Kind.values()) {
			// A template is not what a kind with values says.
			if (kind.english.indexOf('%') < 0 &&
					message.equals(kind.english)) {
				return of(kind);
			}
		}
		return null;
	}

	// Words from where no kind is known: one of the app's own, else as
	// they are; or null.
	public static Said told(String words) {
		if (words == null) {
			return null;
		}
		Said fixed = fixed(words);
		return fixed != null ? fixed : reason(words);
	}

	public String english() {
		// A Said among them says its English, as toString does.
		return String.format(Locale.ROOT, kind.english, values.toArray());
	}

	// As where it is told in English, or put into a longer sentence.
	@Override
	public String toString() {
		return english();
	}

	/** This without what a button says where one is offered. */
	public Said withoutFix() {
		return switch (kind) {
			case MEANT_ZERO -> of(Kind.READS_ZERO, values.get(0));
			case MEANT_BLACK, ATTACH_INPUT ->
					of(Kind.READS_BLACK, values.get(0));
			default -> this;
		};
	}
}
