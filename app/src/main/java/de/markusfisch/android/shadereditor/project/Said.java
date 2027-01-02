package de.markusfisch.android.shadereditor.project;

import android.database.sqlite.SQLiteCantOpenDatabaseException;
import android.system.ErrnoException;
import android.system.OsConstants;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
		CHANNEL_UNWIRED("%1$s is not connected"),
		MEANT_BLACK(PROVIDES + "black; did you mean %2$s?"),
		ATTACH_INPUT(PROVIDES + "black; attach an image to it with " + ATTACH),
		// In an included file, which may hold no directive (SPEC 3.1).
		MOVE_INPUT(PROVIDES + "black; move its declaration to %2$s and " +
				"attach an image there with " + ATTACH),
		ADD_TEXTURE(PROVIDES + "black; add a texture named %1$s"),
		MISSING_SEMICOLON("';' is missing after '%1$s'"),
		OPEN_BRACE("'{' is never closed"),
		WHOLE_NUMBER("%1$s is a whole number here, write %2$s"),
		WHOLE_NUMBERS("%1$s are whole numbers here, write %2$s"),
		SHADERTOY_FORM("Shadertoy's form: this defines mainImage, not main"),
		SHADERTOY_PASS(
				"Shadertoy's form: this pass defines mainImage, not main"),
		TWIGL_FORM("twigl's short form, which has to be converted to run"),
		TWIGL_SOUND("twigl's short form, which has to be converted to run; " +
				"its sound s is not carried over and reads 0"),
		CAMERA_PERMISSION("The camera permission is missing"),
		CAMERA_ASK("The camera permission is missing" + ASK + "to allow it"),
		NO_CAMERA("The camera is not available here"),
		// The value is what the system said, after ": ", or empty.
		FRONT_CAMERA("The front camera cannot be opened%1$s"),
		BACK_CAMERA("The back camera cannot be opened%1$s"),
		NOTIFICATIONS_OFF("Notification access is off" + ASK +
				"to turn it on"),
		MICROPHONE_ASK("The microphone may not record" + ASK + "to allow it"),
		// What the phone plays, which Android lets an app read only with
		// the microphone's permission.
		PLAYBACK_ASK("What the phone plays cannot be read" + ASK +
				"to allow it"),
		PLAYBACK_PERMISSION("What the phone plays cannot be read without " +
				"the microphone permission"),
		PLAYBACK_UNAVAILABLE("This phone does not give what it plays"),
		// Then what it plays is silence for a shader too.
		PLAYBACK_VOLUME_ZERO("Media volume is 0"),
		PLAYBACK_NOT_HERE("%1$s reads silence: what the device plays " +
				"cannot be read here"),
		// What keep=yes cannot do. The megabytes, and the most.
		KEEP_SIZE("What is kept has to have the same size on every screen: " +
				"give its pass size=WIDTHxHEIGHT"),
		KEEP_LARGE("This pass would keep %1$s MB, and one keeps at most " +
				"%2$s; make it smaller"),
		KEEP_NO_HISTORY("keep= has no effect because nothing reads the " +
				"previous frame of %1$s; read it with frame=previous or " +
				"remove keep="),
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
		WALLPAPER_NOT_SET("The wallpaper was not set: %1$s"),
		SNAPSHOT_NOT_REMOVED("the snapshot of the wallpaper cannot be removed"),
		// What an input says of its file, or does not.
		AS_VALUES("as= is glsl or text"),
		AS_WORD("as= does not apply to the %1$s, remove it"),
		AS_NEEDS_FILE("as= says what a file is, write the file in quotes " +
				"or remove as="),
		PICTURE_AS_TEXT("%1$s is a picture, not a text; remove as=text"),
		PICTURE_AS_GLSL("%1$s is a picture, not a shader; remove as=glsl"),
		OTHER_SHADING_LANGUAGE("%1$s is named as another shading language: " +
				"write as=text, or as=glsl if it is GLSL"),
		TEXT_DECLARE("%1$s is read as text: declare uniform highp " +
				"usampler2D %2$s"),
		TEXT_DECLARE_OR_GLSL("%1$s is read as text: declare uniform highp " +
				"usampler2D %2$s, or write as=glsl if it is a shader"),
		DRAWS_COLOURS("%1$s draws colours: declare uniform sampler2D %2$s, " +
				"or write as=text to read its text"),
		INPUT_WITHOUT_MAIN("%1$s defines no %2$s, so it draws nothing; " +
				"include it, or write as=text to read its text"),
		TEXT_HAS_NO("A text has no %1$s=; remove it, or write as=glsl if " +
				"%2$s is a shader"),
		TEXT_NEEDS_300("%1$s is read as text, which needs #version 300 es"),
		// The file, its lines, its longest, and what the device reads.
		TEXT_PAST_DEVICE("%1$s has %2$s lines, the longest of %3$s " +
				"characters: this device reads a text of at most %4$s by " +
				"%4$s and %5$s places"),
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
		CONFLICTS_OPEN("it has conflicts that are not decided"),
		CANNOT_MERGE("the two texts cannot be merged here"),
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
		VALUES_NOT_READ("the values could not be read back on this device"),
		NOTHING_CREATED("nothing can be created in this folder"),
		// Refusals that were told in English alone.
		NOT_OPEN_IN_EDITOR("not open in the editor"),
		NOT_A_SHADER("%1$s is no shader"),
		NOT_IN_PROJECT("This file is in no project: a main.frag or " +
				"shader-project.json in a folder makes it one"),
		NAMES_NO_LIBRARY("%1$s names no library of yours for it"),
		FOLDER_LOADING("the folder is still loading, try again"),
		STORAGE_NO_ANSWER("the storage did not answer"),
		MOVE_NEEDS_ANDROID_7("moving needs Android 7"),
		STORAGE_WOULD_NOT_DELETE("the storage refused"),
		APP_STORAGE_NOT_WRITTEN("the app's storage cannot be written"),
		TOO_MANY_TO_SEND("these are more than %1$s files"),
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
		// Why a library was not updated after its sheet was shown.
		TOO_MANY_FILES("it would hold more than %1$s files; move files of " +
				"your own out of lib/%2$s"),
		NOT_NAMED("%1$s is not one of the libraries of this project any more"),
		KEPT_IN("what was changed in between is in %1$s"),
		NAMED_TWICE("%1$s names the library %2$s twice; delete one of the " +
				"two entries"),
		OLD_IN("the old files are in %1$s"),
		FOLDER_IN_THE_WAY("the folder %1$s is in the way; give it any other " +
				"name first, then rename it to %2$s"),
		CHANGED_SINCE("%1$s was changed since; compare again"),
		CHANGED_ELSEWHERE("%1$s was changed elsewhere too; open it and " +
				"choose which stays"),
		// Why a library is not added or updated (LibraryAdding, -Update).
		MOVE_BY_HAND("this storage cannot move files: put the shader into a " +
				"folder of its own as %1$s"),
		ADD_TO_SHADER("add %1$s to the shader that uses this file"),
		LIBRARY_OWN_FILE("%1$s is that library's own file; add it to another " +
				"shader"),
		COPY_LACKS("%1$s is not there; lib/%2$s stayed as it is; rename " +
				"lib/%2$s, then add the library again"),
		COPY_OLDER("%1$s is not there: lib/%2$s is version %3$s; tap Look " +
				"for an update in the folder lib/%2$s, then add it again"),
		// As COPY_OLDER, while the update waits for its conflicts.
		COPY_WAITS("%1$s is not there: lib/%2$s is version %3$s; tap " +
				"Continue update in the folder lib/%2$s, then add it again"),
		INCLUDE_CANNOT_SAY("an include cannot say \"%1$s\"; rename it"),
		NEEDS_ADDED("%1$s needs %2$s. Open %1$s, add %2$s to it, then add " +
				"%1$s"),
		NEEDS_FIRST("%1$s needs %2$s. Open %3$s and add %2$s to it first"),
		LINE_WRONG("%1$s line %2$s: %3$s; correct that line"),
		// As LINE_WRONG, where the reason says what to do.
		LINE_SAYS("%1$s line %2$s: %3$s"),
		SAVE_FIRST("%1$s has unsaved changes; save it first"),
		OUTSIDE_LIBRARY("%1$s line %2$s names a file that is not part of the " +
				"library; change that line"),
		OTHER_SOURCE("lib/%1$s is %2$s, so %3$s was not added; rename " +
				"lib/%1$s first"),
		OTHER_SOURCE_OWN("lib/%1$s is %2$s, so your %3$s was not added; " +
				"rename lib/%1$s first"),
		LIBRARY_KEPT("lib/%1$s was there already and stayed as it is; " +
				"rename it to add this one"),
		NO_GLSL("%1$s holds no .glsl file; put one into it"),
		NOT_COPIED("%1$s cannot be copied under this name; rename it"),
		HOLDS_TOO_MANY("%1$s holds more than %2$s files; move some out of it"),
		NOT_BESIDE("the chosen folder is not beside the project; choose one " +
				"beside it"),
		// Why an update is not undone.
		CHANGED_AFTER("%1$s was changed since"),
		LATER_UPDATE("a later update of %1$s waits"),
		UPDATE_DAMAGED("the update that waits is damaged"),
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
		HOLDS_MORE_FILES("it holds more than %1$s files"),
		HOLDS_MORE_BYTES("it holds more than %1$s"),
		NAME_TWICE("%1$s is in it twice"),
		NAME_FILE_AND_FOLDER("%1$s is a file and a folder"),
		NAME_PATH_TOO_LONG("%1$s is longer than a path may be"),
		NAME_OUTSIDE("%1$s is not a name inside a library"),
		NAME_BAD_CHARACTER("%1$s has a character no folder holds in a name"),
		NAME_TOO_LONG("%1$s is longer than a name may be"),
		NAMES_BY_CASE("%1$s and %2$s differ only by case, which a phone cannot keep " +
				"apart"),
		FOLDER_NAMES_TOO_LONG("the names of its folders are too long"),
		MADE_NEWER("it was made by a newer version of ShaderEditor (format %1$s)"),
		LIBRARY_EMPTY("the library holds no files"),
		NO_ROOM_FOR_MORE("%1$s, and this phone has no room for more"),
		NEEDS_ROOM("it needs %1$s MB of free space"),
		OLD_LINES_APART("its lines cannot be told apart after conversion"),
		OLD_REWRITTEN("line %1$s has the character %2$s in text the conversion " +
				"rewrites"),
		OLD_OUTSIDE("line %1$s has the character %2$s and is not part of the " +
				"converted shader"),
		OLD_COMMENT("line %1$s has the character %2$s in a comment the conversion " +
				"takes away"),
		OLD_BACKSLASH("line %1$s ends a comment in a backslash and the character " +
				"%2$s, which the old renderer dropped, so that the comment " +
				"went on in the next line"),
		OLD_IN_CODE("line %1$s has the character %2$s inside code, where the old " +
				"renderer dropped it and a file reads a space"),
		OLD_CAMERA_NAME("%1$s is the camera's name, so it cannot read the library " +
				"texture %1$s; rename the uniform and the texture to bind it"),
		OLD_MACRO_TEXTURE("%1$s is declared by a macro, which #pragma se input cannot " +
				"annotate, so it is left as written and does not read the " +
				"library texture %1$s"),
		OLD_UNDECLARED_TEXTURE("%1$s read the library texture %1$s, but it has no declaration " +
				"like uniform %2$s %1$s; to attach #pragma se input to, so it " +
				"is not bound"),
		OLD_MACRO_SETTINGS("%1$s is declared by a macro, which #pragma se input cannot " +
				"annotate, so it is left as written and does not get its " +
				"settings"),
		OLD_UNDECLARED_SETTINGS("backbuffer has settings, but it has no declaration like " +
				"uniform sampler2D backbuffer; to attach #pragma se input to, " +
				"so they are not applied"),
		OLD_CAMERA_TWICE("The old renderer showed no camera image for %1$s, because it " +
				"found the name more than once, comments included; it now " +
				"shows the camera"),
		OLD_SCALE_FILTER("The output is scaled to the screen with %1$s filtering also " +
				"when the quality is above 1, where the old renderer used the " +
				"backbuffer's min=%2$s"),
		OLD_EDGE_PIXELS("The edge pixels of the output are no longer blended with the " +
				"opposite edge when it is scaled to the screen, which the " +
				"backbuffer's wrap=repeat did"),
		OLD_TEXTURE_NAME("The library texture \"%1$s\" has a name that cannot be a file " +
				"name, so its copy is %2$s"),
		OLD_OTHER_TYPE("The old renderer bound %1$s as a %2$s from line %3$s, so " +
				"uniform %4$s %1$s did not read the texture but whatever its " +
				"texture unit held from earlier drawing; it now reads black"),
		OLD_DECLARED_TWICE("%1$s is declared more than once, so this declaration inside " +
				"#if, #ifdef or #ifndef, where #pragma se input cannot be, is " +
				"left as written without its texture or settings; declare it " +
				"once outside the conditional block"),
		OLD_OVER_LINES("%1$s is declared over several lines inside #if, #ifdef or " +
				"#ifndef, where #pragma se input cannot be, so it is left as " +
				"written without its texture or settings; declare it on one " +
				"line outside the conditional block"),
		OLD_AFTER_BACKSLASH("%1$s would get #pragma se input after a line that ends in a " +
				"backslash, which would continue into it, so it is left as " +
				"written without its texture or settings; remove the backslash"),
		OLD_MOVED_OUT("Moved uniform %1$s %2$s out of the conditional block on line " +
				"%3$s, because #pragma se input cannot be inside one"),
		OLD_DISCARD("Discarded pixels are now opaque black, where they may have " +
				"kept older content of the output"),
		TEXTURE_CHANGED("The library texture \"%1$s\" changed from %2$sx%3$s to " +
				"%4$sx%5$s pixels after the shader was opened; open the shader " +
				"again"),
		TEXTURE_EMPTY("The library texture \"%1$s\" has no pixels"),
		TEXTURE_TOO_BIG("The library texture \"%1$s\" needs %2$s decoded pixels, more " +
				"than the limit of %3$s pixels per image; use a smaller texture"),
		TEXTURE_UNREADABLE("The library texture \"%1$s\" is gone from the library or " +
				"could not be decoded; import it again"),
		TEXTURE_REMOVED("The library texture \"%1$s\" was removed from the library " +
				"after the shader was opened; open the shader again"),
		TEXTURE_NOT_CUBEMAP("The library texture \"%1$s\" cannot be cut into the six faces " +
				"of a cubemap; import it again as a cubemap"),
		TEXTURE_NOT_ENCODED("The library texture \"%1$s\" could not be encoded as PNG"),
		TEXTURE_NO_MEMORY("The library texture \"%1$s\" does not fit into memory; close " +
				"other apps or use a smaller texture"),
		TEXTURE_DATABASE("The library texture \"%1$s\" could not be read from the " +
				"database; try again"),
		NEEDS_UNKNOWN("it needs %1$s, which is not in Community"),
		NEEDS_TWO("it needs %1$s and %2$s, and lib/ has room for one %3$s"),
		NEEDS_MANY("it needs more than %1$s other libraries"),
		NEEDS_UNREADABLE("its manifest cannot be read"),
		ZIP_NOT_FOLDER("the ZIP has no folder %1$s"),
		ZIP_TOO_LARGE("the ZIP is too large"),
		FILE_TOO_LARGE("the file is too large"),
		TOY_BROKEN("the JSON is cut off or broken in line %1$s"),
		TOY_TOO_LARGE("the JSON is too large to read"),
		TOY_NOT_A_SHADER("it is not a shader of ShaderToy"),
		TOY_ERROR("ShaderToy answered with an error: %1$s"),
		TOY_NO_PASSES("it has no passes"),
		TOY_NO_CODE("%1$s (pass %2$s) has no code"),
		TOY_TWO_IMAGES("it has two Image passes"),
		TOY_TOO_MANY_BUFFERS("it has more buffers than there are letters"),
		TOY_SAME_BUFFER("two passes write Buffer %1$s"),
		TOY_NO_IMAGE("it has no Image pass"),
		TOY_SEVERAL("The text holds %1$s shaders; the first was imported."),
		TOY_NO_CHANNEL("An input of %1$s names no channel from 0 to 3 and was left " +
				"out."),
		TOY_CUBEMAP_TAB("The %1$s tab draws a cubemap, which the app cannot do. Its " +
				"code is kept in %2$s and is not run."),
		TOY_VOLUME_TAB("The %1$s tab draws a volume texture, which the app cannot do. " +
				"Its code is kept in %2$s and is not run."),
		TOY_SOUND_TAB("The %1$s tab makes sound, which the import does not carry over. " +
				"Its code is kept in %2$s and is not run."),
		TOY_OTHER_TAB("The tab %1$s is of a kind the import does not know. Its code " +
				"is kept in %2$s and is not run."),
		TOY_OWN_MAIN("%1$s defines main itself, so it was kept as it is, without " +
				"ShaderToy's inputs."),
		TOY_TEXTURE("%1$s read a texture of ShaderToy%2$s, which is not part of " +
				"the shader. It reads black until you attach a picture; the " +
				"file says how."),
		TOY_CUBE_A("%1$s read Cube A, a pass that draws a cubemap, which the app " +
				"cannot do. It reads black."),
		TOY_CUBEMAP("%1$s read a cubemap of ShaderToy%2$s, which is not part of " +
				"the shader. It reads black until you attach a picture; the " +
				"file says how."),
		TOY_VOLUME("%1$s read a volume texture of ShaderToy%2$s, which the app " +
				"cannot load. It reads black."),
		TOY_KEYBOARD("%1$s read the keyboard, which the app does not have. It reads " +
				"black: no key is down."),
		TOY_WEBCAM("%1$s read the webcam, which the import does not attach the " +
				"app's camera to. It reads black."),
		TOY_MIC("%1$s read the microphone. The import does not connect the app's " +
				"own. It reads black."),
		TOY_MUSIC("%1$s read music%2$s, which is not part of the shader. It reads " +
				"black."),
		TOY_VIDEO("%1$s read a video%2$s, which the app does not play. It reads " +
				"black."),
		TOY_BUFFER("%1$s read a buffer, which this shader does not have. It reads " +
				"black."),
		TOY_KIND("%1$s read something of the kind \"%2$s\", which the import " +
				"does not know. It reads black."),
		TOY_UNKNOWN("%1$s is not attached, because the code does not say what a " +
				"channel reads. It reads black; the file lists the lines to " +
				"choose from."),
		STATE_DAMAGED("the state in it is damaged"),
		NO_STATE_TO_SEND("the shader does not run, or this state has no " +
				"picture that fits it"),
		PART_TOO_LARGE("%1$s is too large"),
		NOT_REMOVED_NOW("%1$s cannot be removed: %2$s"),
		OF_LIBRARY_NOT_READ("%1$s of the library cannot be read: %2$s"),
		STATE_NOT_KEPT("the saved state. The phone may be full."),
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
		// These four have as their last value the file that a line at its
		// top cures, empty where the text itself says mediump or leaves the
		// line no place.
		LONG_HIGHP("%1$s passes 32767, and without highp it may wrap on a " +
				"phone"),
		NARROW_HIGHP("%1$s needs more than 16 bits here, and without highp " +
				"it may have only 16 on a phone; declare it highp"),
		FRAME_HIGHP("frame counts the runs of this pass, %1$s in each frame, " +
				"and without highp it may wrap after %2$s seconds"),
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
		WHY_FLOAT(", which 32-bit floats do not allow"),
		WHY_WHOLE(", which whole numbers do not allow"),
		WHOLE_TARGET("%1$s, which draws whole numbers"),
		FORMAT_TARGET("%1$s, a target in format=%2$s"),
		WHOLE_START("An output of whole numbers starts as one of whole " +
				"numbers too: initial= names a pass that draws them, or an " +
				"OpenEXR file that holds them"),
		FLOATS_START("%1$s holds whole numbers, and only an output of whole " +
				"numbers starts as those"),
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
		MIPMAP_NOT_DRAWN("OpenGL ES makes mipmaps of format=%1$s only where " +
				"the device draws into it, which this one does not"),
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
		SONG_LARGE("%1$s is larger than %2$s MB, which is the most a sound " +
				"file may have"),
		SONG_LONG("%1$s is longer than %2$s minutes, which is the most a " +
				"sound file may last"),
		SONG_NO_SOUND("This phone finds no sound in %1$s; name an MP3, M4A, " +
				"OGG, WAV or FLAC file"),
		SONG_NO_CODEC("This phone cannot play %1$s (%2$s); save it as MP3 " +
				"or M4A"),
		SONG_NO_ENCODER("This phone cannot make a song smaller; save it as " +
				"MP3 or M4A on another device"),
		// The song, how much of it was read, and how long it is.
		SONG_BREAKS_OFF("Only %2$s of the %3$s of %1$s can be read; the file " +
				"is cut off, or its storage is gone"),
		SONG_NOT_SMALLER("The song could not be made smaller; close other " +
				"apps that play or record, and try again"),
		DECODE_NO_MEMORY("Cannot decode %1$s, it does not fit into memory"),
		DECODE_FAILED_SAYS("Cannot decode %1$s: %2$s"),
		NOT_AN_IMAGE("Cannot decode %1$s, it is not a PNG, JPEG or OpenEXR " +
				"image"),
		EXR_BROKEN("%1$s is not a whole OpenEXR file: it is cut off or " +
				"damaged"),
		// The kind in OpenEXR's own word, such as tiled or PIZ.
		EXR_KIND("%1$s is an OpenEXR file of a kind that is not read (%2$s); " +
				"save it as one part in scan lines, with ZIP or no " +
				"compression"),
		EXR_CHANNELS("%1$s has the channels %2$s; save it with R, RG, RGB, " +
				"RGBA or a single one, all of one type and of full size"),
		EXR_TOO_LARGE("%1$s takes %2$s MB as a texture, more than the limit " +
				"of %3$s MB"),
		EXR_ES3("%1$s is an OpenEXR file, whose numbers need OpenGL ES 3.0, " +
				"and this device only has OpenGL ES 2.0"),
		EXR_CUBE("%1$s is an OpenEXR file, which is not read as a cubemap; " +
				"read it as %2$s"),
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
				"pass, output, loop, control, draw or sound"),
		UNKNOWN_COMMAND("Unknown command se %1$s, only #pragma se " +
				"input, pass, " +
				"output, loop, control, draw and sound exist"),
		PATH_UNCLOSED("Path has no closing quote"),
		UNKNOWN_SOURCE("Unknown source %1$s in #pragma se input, the " +
				"words are " +
				"%2$s, %3$s, %4$s, %5$s and %6$s; write a file in quotes, " +
				"\"%1$s\""),
		AXES("axes=%1$s: write two of %2$s"),
		WRITE_AS_VEC4("write it as: uniform vec4 name[32];"),
		ASKS_VEC4("#pragma se input %1$s needs a uniform vec4 on the next " +
				"line, not '%2$s'"),
		BUILTIN_NAME("%1$s is the name of a built-in uniform, give this one " +
				"another name"),
		WEATHER_NO_PLACE("No place is set, so this reads a dry, calm day"),
		WEATHER_NO_PHONE("This phone does not say where it is, so this " +
				"reads a dry, calm day"),
		WEATHER_NO_ANSWER("The weather service does not answer, so this " +
				"reads a dry, calm day"),
		WEATHER_OLD("No weather since %1$s, so this reads a dry, calm day"),
		NO_SENSOR("No sensor %1$s here: %2$s is -1"),
		TOUCHES_LINE("The touches need no line: write uniform vec4 " +
				"touchEvents[32]; a line with axes= stays"),
		SENSOR_LINE("#pragma se input %1$s is gone, a sensor needs no line: " +
				"write uniform vec4 gyroscopeReadings[32]; with the name of one " +
				"of %2$s"),
		SAMPLES_LINE("%1$s needs no line: write uniform highp sampler2D " +
				"%1$s; a line with filter= or wrap= stays"),
		LIST_SIZES("%1$s[%2$s] here and %1$s[%3$s] at %4$s:%5$s: one shader " +
				"has one %1$s, remove one of them"),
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
		WORLD_AND_WINDOW("world= and window= go together: world= is the " +
				"size of the whole, and window= names the pass that " +
				"says which part is seen"),
		WORLD_LEVELS("levels= cannot stand beside world=, nor in a pass " +
				"of its size whose previous frame is read"),
		OUTPUT_NEEDS("#pragma se output needs a format or what it starts as, " +
				"for example #pragma se output format=rgba16f"),
		LOOP_NEEDS("#pragma se loop needs a number of turns and the files " +
				"that take turns with this one, for example #pragma se " +
				"loop 8 \"magnetic.frag\""),
		LOOP_TURNS("A loop has at least %3$s and at most %1$s turns, not " +
				"%2$s"),
		LOOP_COUNT("turns= needs another pass of one pixel, size=1x1, " +
				"outside of the loop, with one output, out highp uint: how " +
				"many turns it makes. %1$s is none"),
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
		SOUND_QUOTE_NAME("Write the whole file name in quotes, \"%1$s\""),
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
				"scale=0.5, or width by height as scale=0.5x0.25"),
		SCALE_DIGITS("scale=%1$s has more than six digits after the decimal " +
				"point"),
		SCALE_RANGE("scale=%1$s must be greater than 0 and at most 1, use " +
				"size=WIDTHxHEIGHT for other sizes"),
		WRITE_SIZE("Invalid size=%1$s, write size=WIDTHxHEIGHT such as " +
				"size=256x256, or the pass whose size it takes, " +
				"size=\"matter.frag\""),
		WRITE_WORLD("Invalid world=%1$s, write the size of the whole " +
				"world, such as world=16384x16384"),
		SIZE_POSITIVE("%1$s=%2$s must be positive in both dimensions"),
		SIZE_TOO_LARGE("%1$s=%2$s is too large"),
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
		BAD_KEEP("Invalid keep=%1$s, use keep=yes or keep=shared"),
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
		NOT_IN_INCLUDE("Of the host directives only se input and se " +
				"control are allowed in included files (included from " +
				"%1$s), write this one in the shader that includes this file"),
		NOT_IN_CONDITIONAL("Host directives are not allowed inside #if, " +
				"#ifdef or " +
				"#ifndef, move it outside the conditional block%1$s"),
		OR_GUARD(" (an input or a control may stand in the guard of an " +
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
		NO_ENTRY_POINT("defines no %1$s, so it cannot run"),
		ENDLESS_LOOP("This loop never ends, so nothing runs: its condition " +
				"has to become false, or a break has to leave it"),
		NO_PASS_SIZE("%1$s defines no %2$s, so it is no pass and has no size"),
		LINK_SIZED("%1$s:%2$s is sized as %3$s"),
		LINK_STARTS("%1$s:%2$s starts as %3$s"),
		LINK_READS("%1$s:%2$s reads %3$s"),
		LIST_COMMA("%1$s, %2$s"),
		SIZE_CYCLE("Size cycle, write size=WIDTHxHEIGHT in one of them: " +
				"%1$s (%2$s)"),
		CURRENT_CYCLE("Current-frame cycle, read one of them with " +
				"frame=previous: %1$s (%2$s)"),
		LOOP_CYCLE("Drawn between two files of a loop, name it in the loop " +
				"too, or read one of them with frame=previous: %1$s " +
				"(%2$s)"),
		INITIAL_CYCLE("Initial source cycle, start one of them from an image " +
				"or from black: %1$s (%2$s)"),
		TIME_CONTROL_TWICE("time is a control already, in %1$s:%2$s; the " +
				"speed is " +
				"set once in a shader"),
		DRAW_IN_VERTEX("%1$s belongs in the vertex shader of a pass, a file " +
				"%2$s.vert beside %2$s.frag"),
		NO_OUTPUT_TO_START("%1$s has the outputs %2$s: the one this " +
				"starts as is " +
				"the one of the same name"),
		NO_OUTPUT_NAMED("%1$s has the outputs %2$s: the one this " +
				"starts as is " +
				"the one of the same name, %3$s, which it lacks"),
		IS_PICTURE_NOT_SHADER("%1$s is a picture, not a shader"),
		ENTRY_PICTURE("is a picture, not a shader"),
		IS_NOT_TEXT("%1$s is not text"),
		ENTRY_NOT_TEXT("is not text"),
		OTHER_LANGUAGE("%1$s is named as a shader in another language than " +
				"GLSL, which ShaderEditor does not run; rename it if it " +
				"is GLSL"),
		ENTRY_OTHER_LANGUAGE("is named as a shader in another language " +
				"than GLSL, " +
				"which ShaderEditor does not run; rename it if it is GLSL"),
		TILES_NAME("%1$s is what where= is read by, give it another name"),
		READS_ITSELF("%1$s reads itself by its name: write se input self"),
		READS_ITSELF_PREVIOUS("%1$s reads itself by its name: write se " +
				"input self " +
				"frame=previous"),
		INPUT_TWICE("%1$s is an input in %2$s:%3$s already, which reads it " +
				"otherwise; write it once"),
		WORLD_FOLLOWS_SCREEN("world= needs a size that is the same on " +
				"every screen, such as size=768x1408"),
		WORLD_SMALL("world=%1$s is smaller than this pass, which is %2$s"),
		WORLD_LARGE("world=%1$s is too large, a side has at most %2$s pixels"),
		WORLD_HIGHP("This shader's world is %2$s pixels long, and without " +
				"highp %1$s may end at 32767"),
		WORLD_TWICE("%1$s says world= on line %2$s already, and a shader " +
				"has one"),
		WORLD_UNREAD("%1$s says world=, but nothing reads it, so it is not " +
				"drawn and this pass is no part of its world: give a pass " +
				"that is drawn an input of it"),
		WORLD_STEP("The window would move by %1$s pixels at once so that " +
				"this pass moves by whole ones, and 32 is the most: " +
				"write a scale such as 0.5, 0.25 or 0.125"),
		WORLD_STEP_AXIS("The window would move by %1$s pixels at once so " +
				"that this pass moves by whole ones in %2$s, and 32 is the " +
				"most: write a scale such as 0.5x0.25 or 0.25x0.125"),
		WORLD_WHOLE("The window moves by %1$s pixels, so that the smaller " +
				"passes of its size move by whole ones: size= and " +
				"world= need multiples of %1$s"),
		WORLD_NAMED("%1$s, which another pass takes its size from, has to " +
				"be a whole number of pixels: size= needs multiples of %2$s"),
		WINDOW_PASS("window= needs another pass of one pixel, size=1x1, " +
				"with one output, out highp uvec2: the lower left corner. " +
				"%1$s is none"),
		WORLD_START("In a world an output starts as a shader of its " +
				"size, which draws new land by windowOrigin, and %1$s is " +
				"none: that needs size=\"%2$s\""),
		WORLD_FULL("The world keeps %1$s MB in memory: what was left " +
				"longest ago is forgotten"),
		WORLD_NO_ROOM("Less than 1 GB of this phone is free, so the window " +
				"does not go on to new land; what is known stays"),
		WORLD_NOT_READ("A part of the world cannot be read now, so the " +
				"window waits, and that part stays as it was written last"),
		WORLD_SHARED("keep=shared does not go with world=: each state has " +
				"a world of its own, so write keep=yes"),
		OWN_TILES("%1$s cannot say its own tiles: name a small pass that " +
				"reads it with frame=previous"),
		TILES_PICTURE("%1$s is a picture; where= names a pass, whose " +
				"red says " +
				"where this one is drawn"),
		TILES_OUTPUTS("where= needs a pass with one output, and %1$s has %2$s"),
		TILES_VERTEX("where= is of a pass that covers its target, and %1$s " +
				"says what this one draws; remove where="),
		TILES_FPS("A pass and its tiles are drawn together, write fps=%1$s " +
				"in %2$s too"),
		TARGET_IN_FRAGMENT("The target of a pass is set in its fragment " +
				"shader, " +
				"move this line to %1$s"),
		SOUND_IN_FRAGMENT("The sound of a shader is named in its fragment " +
				"shader, " +
				"move this line to %1$s"),
		LOOP_IN_FRAGMENT("The loop of a pass is said in its fragment " +
				"shader, move " +
				"this line to %1$s"),
		NOT_VERTEX("defines no %1$s, so it cannot be the vertex " +
				"shader of %2$s"),
		SAYS_NO_DRAW("%1$s does not say what it draws: add %2$s points " +
				"vertices=1000 blend=add"),
		NEEDS_BLEND("Write blend=add or blend=mix in this line"),
		BLEND_WHOLE("blend=%1$s into whole numbers is not possible"),
		BLEND_FLOAT("blend=%1$s into a 32-bit float target is not possible; " +
				"write format=%2$s in %3$s"),
		NOT_SOUND_SHADER("%1$s is not a shader; name one that writes " +
				"a sample " +
				"into each pixel"),
		MAKES_NO_SOUND("%1$s defines no %2$s, so it makes no sound"),
		SOUND_HAS_SOUND("A sound has no sound itself, remove the line"),
		SOUND_HAS_PASS("A sound is always drawn 256 samples at a " +
				"time, remove " +
				"se pass"),
		SOUND_HAS_OUTPUT("A sound is always made of the same numbers " +
				"and starts " +
				"with none, remove se output"),
		SOUND_WHOLE("%1$s draws whole numbers and makes no sound, write out " +
				"vec4 there"),
		SOUND_HAS_LOOP("A sound takes no turns, remove se loop"),
		SOUND_HAS_DRAW("A sound is no vertex shader, remove se draw"),
		SOUND_ALL_HEARD("A sound cannot read all that was heard; the " +
				"block of " +
				"samples before is se input self frame=previous"),
		SOUND_HEARS_IT("A sound cannot read the %1$s, which would hear " +
				"it; read " +
				"it in a pass of the picture"),
		SOUND_NO_CAMERA_IT("A sound cannot read the camera, remove it"),
		SOUND_PASS_FRAME("A sound reads the picture finished last, remove " +
				"frame="),
		SOUND_READS_BLACK("%1$s reads black in a sound: this device does " +
				"not hand on what a pass draws"),
		SOUND_READS_LARGE("%1$s is %2$s KB of the %3$s KB this sound reads " +
				"of a frame, and it can read %4$s KB: read it through a " +
				"smaller pass"),
		IS_MODEL("%1$s is a model, which this version does not use yet; " +
				"it cannot be an input"),
		WITHOUT_QUOTES("%1$s (the %2$s is read without quotes)"),
		NEITHER("%1$s is neither a picture (PNG, JPEG, OpenEXR) nor " +
				"text"),
		TOY_INPUT("%1$s is Shadertoy's form; open it to convert it"),
		NO_ENTRY_INPUT("%1$s defines no %2$s, so it cannot be an input; " +
				"include " +
				"it instead"),
		SELF_ONCE("self is what the run just before drew in this frame, " +
				"and this pass runs once: write self frame=previous"),
		READ_WHOLE("%1$s draws whole numbers, which are read as %2$s, " +
				"not %3$s"),
		READ_PASS_AS("A pass is read as %1$s, not %2$s"),
		PICTURE_NOT_WHOLE("%1$s is a picture and holds no whole numbers, " +
				"read it " +
				"as %2$s"),
		PICTURE_WHOLE("%1$s holds whole numbers, read it as %2$s"),
		FRAME_ONLY_PASS("frame= applies only to a pass, %1$s is a picture; " +
				"remove it"),
		OUTPUT_ONLY_PASS_PICTURE("output= applies only to a pass, %1$s is a " +
				"picture; " +
				"remove it"),
		NO_OUT_VARIABLE("output=%1$s: %2$s has no out variable"),
		HAS_OUT_VARIABLES("output=%1$s: %2$s has the out variables %3$s"),
		NAME_OUTPUT("%1$s has the outputs %2$s: name the one to read with " +
				"output="),
		LOOP_ALREADY("%1$s takes turns in the loop on %2$s:%3$s already; a " +
				"loop is said once, in one of its files"),
		LOOP_SAME_FPS("The files of a loop are drawn together, write " +
				"the same " +
				"fps= in %1$s and %2$s"),
		SAME_TURNS("Every turn draws what the one before did, because no " +
				"file of the loop reads another or itself with " +
				"frame=previous"),
		TOO_MANY_RUNS("The passes of this build would run more than " +
				"%1$s times " +
				"a frame; lower steps=, levels= or the turns of a loop, " +
				"here or in another pass"),
		TOO_MANY_VERTICES("The passes of this build would draw more " +
				"than %1$s " +
				"vertices a frame, copies counted; lower vertices= or " +
				"copies= here or in another pass"),
		LOCATION_OCTAL("the location %1$s is octal, because of its " +
				"leading 0, " +
				"and octal has no 8 or 9"),
		LOCATION_TOO_LARGE("the location is too large, write a small " +
				"number as in " +
				"layout(location = 1)"),
		LOCATION_NOT_NUMBER("the location must be a number, as in " +
				"layout(location = " +
				"1)"),
		BRANCH_TYPES("%1$s is %2$s here and %3$s is %4$s at the same " +
				"location: write the same type in every branch"),
		OUTPUT_ARRAY("%1$s is an array: write one out variable for each " +
				"output, each with its own layout(location = n)"),
		OUTPUT_FAULT("%1$s: %2$s"),
		NO_LOCATION("%1$s has no location: with several outputs each needs " +
				"layout(location = n)"),
		NOT_VEC4("%1$s is a %2$s: an output is drawn into a texture of " +
				"four numbers, write out vec4 %1$s;"),
		SAME_LOCATION("%1$s and %2$s are both at location %3$s"),
		UVEC3("%1$s is a uvec3: whole numbers are held as one, two or " +
				"four, write out %2$s %1$s;"),
		SIGNED("%1$s is an %2$s: whole numbers are held without a sign, " +
				"write out %3$s %1$s;"),
		OUT_AND_BUILTIN("%1$s is an out variable and the builtin uniform " +
				"%1$s at " +
				"once: rename the out variable"),
		OUTPUT_IN_FRAGMENT("An output of a pass is written in its fragment " +
				"shader, " +
				"move this line there"),
		WRITE_OUTPUT_HERE("This pass has no out variable: write #pragma " +
				"se output " +
				"in the shader itself, outside #if, #ifdef or #ifndef"),
		WRITE_ABOVE("This pass has the outputs %1$s: write #pragma se output " +
				"right above the one it is of"),
		ONE_PER_OUTPUT("Only one #pragma se output for each output, merge it " +
				"into the one on line %1$s"),
		WHOLE_IS_FORMAT("The type of a whole number is its format, " +
				"remove format="),
		NO_BLOCK_AT_INCLUDE("Block comments are not allowed on a line with " +
				"#include, " +
				"use a trailing // comment"),
		INCLUDE_LITERAL("#include needs a literal \"relative/path\", " +
				"macros are " +
				"not expanded: %1$s"),
		INCLUDE_NO_QUOTE("Include path has no closing quote"),
		INCLUDE_NO_ANGLE("Include path has no closing >"),
		INCLUDE_AFTER("Unexpected text after include path: %1$s"),
		INCLUDE_CYCLE("Include cycle: %1$s"),
		INCLUDE_DEPTH("Includes are nested deeper than the limit of %1$s"),
		INCLUDE_EXPANSIONS("Includes are expanded more often than the " +
				"limit of %1$s"),
		LOOKS_IN("%1$s (<...> looks in lib/ of the project folder, the " +
				"top one, marked by %2$s)"),
		LOOKS_IN_FOLDER("%1$s (<...> looks in lib/ of the project " +
				"folder %2$s, " +
				"marked by %3$s)"),
		LOOKED_FOR("%1$s is looked for in lib/ of the project folder. %2$s"),
		NO_OWN_FOLDER("This shader has no folder of its own yet: Add library " +
				"makes one where the storage can move files"),
		VERSION_IN_INCLUDE("#version belongs in the running shader, " +
				"not in an " +
				"included file"),
		PRAGMA_ONCE("#pragma once is not supported, use an include guard: " +
				"#ifndef NAME, #define NAME, #endif"),
		SOURCE_TOO_LARGE("Assembled source is larger than the limit of " +
				"%1$s bytes"),
		FILE_NOT_UTF8("File is not UTF-8 text: %1$s"),
		IF_MISSING("#%1$s without #if in this file"),
		COMMENT_UNCLOSED("Block comment is not closed in this file"),
		CONDITIONAL_UNCLOSED("Conditional is not closed by #endif in " +
				"this file"),
		READ_LIMIT("the build reads more than the limit of %1$s files"),
		PATH_EMPTY("Path is empty"),
		PATH_QUOTE("Path contains a double quote: %1$s"),
		PATH_BACKSLASH("Path contains a backslash, use / instead: %1$s"),
		PATH_CONTROL("Path contains a control character: %1$s"),
		PATH_ABSOLUTE("Path is absolute: %1$s"),
		PATH_DRIVE("Path has a drive letter: %1$s"),
		PATH_URI("Path is a URI, not a project path: %1$s"),
		PATH_LEAVES("Path leaves the project folder: %1$s"),
		PATH_LEAVES_LIB("Path leaves lib/: %1$s"),
		PATH_FOLDER("Path names the project folder, not a file: %1$s"),
		PATH_FOLDER_LIB("Path names lib/, not a file: %1$s"),
		PATH_VCS("Path is inside a version-control folder: %1$s"),
		ONLY_TIME("Only uniform float time can be a control, for another " +
				"value write a constant: const float NAME = 0.5;"),
		CONTROL_FOLLOWED("#pragma se control must be followed by a " +
				"declaration on " +
				"the next line, write it as: const float NAME = 0.5;"),
		CONTROL_LINE("A control is one line with nothing else on it, a const " +
				"float, int or vec3 of a plain number, write it as: " +
				"const float NAME = 0.5;"),
		TIME_NO_CHOICES("choices= does not apply to time, write min= and max="),
		TIME_NEEDS_RANGE("time needs min= and max=, for example #pragma se " +
				"control min=0 max=2"),
		TIME_MIN("min=%1$s of time must be at least 0"),
		TIME_ONE("The range of time must include 1, the speed it has now"),
		VEC3_COLOUR("A vec3 control is a colour, its parts are 0 to 1: it " +
				"takes no min=, max= or choices="),
		CONTROL_PICTURE("#pragma se control over an input needs one that " +
				"reads a picture or a pass as sampler2D from a file"),
		CONTROL_PICTURE_PASS("A photo can take the place of this input, so " +
				"its line takes no frame=, output= or as="),
		CONTROL_PICTURE_OPTIONS("#pragma se control over an input takes " +
				"only a name, no min=, max= or choices="),
		CHOICES_INT("choices= applies to an int, a float takes min= and max="),
		CHOICES_OR_RANGE("Write either choices= or min= and max="),
		NO_CHOICE("The value %1$s is no choice, they are counted from " +
				"0 to %2$s"),
		NEEDS_RANGE("A %1$s control needs min= and max=, for example #pragma " +
				"se control min=0 max=1"),
		NEEDS_RANGE_OR_CHOICES("A %1$s control needs min= and max= or " +
				"choices=, for " +
				"example #pragma se control min=0 max=1"),
		OUTSIDE_RANGE("The value %1$s is outside the range min=%2$s max=%3$s"),
		MIN_BELOW_MAX("min=%1$s must be below max=%2$s"),
		FITS_INT("min= and max= must fit an int"),
		FITS_FLOAT("min= and max= must fit a float"),
		INT_WHOLE_RANGE("min= and max= of an int are whole numbers"),
		FLOAT_VALUE("The value of a float control is a number with a point, " +
				"such as 0.5 or 1.0, not '%1$s'"),
		VALUE_TOO_LARGE("The value %1$s is too large for a float"),
		INT_VALUE("The value of an int control is a whole number in " +
				"decimal, such as 3, not '%1$s'"),
		INT_NO_FIT("The value %1$s does not fit an int"),
		COLOUR_FORM("The value of a colour is vec3(r, g, b) or vec3(v) of " +
				"plain numbers, such as vec3(0.5, 0.6, 0.8), not '%1$s'"),
		NO_NUMBER("'%1$s' is no number, write a plain number such as 0.5"),
		COLOUR_PART("A part of a colour is 0 to 1, not %1$s"),
		MANIFEST_COLON("Expected ':' after key"),
		MANIFEST_COMMA("Expected ',' or '}'"),
		MANIFEST_QUOTED("Expected a string in double quotes"),
		MANIFEST_OPEN_STRING("Unterminated string"),
		MANIFEST_NOT_OBJECT("The manifest must be a JSON object"),
		MANIFEST_VALUE("Values must be strings or numbers"),
		MANIFEST_AFTER("Unexpected text after the JSON object"),
		MANIFEST_KEY("Unknown key \"%1$s\""),
		MANIFEST_ENTRY("\"entry\" must be a string, found %1$s"),
		MANIFEST_LIBRARY("Library \"%1$s\": name it author/name@version or by a path that begins with ../"),
		MANIFEST_VERSION("Unsupported projectVersion %1$s, this app reads " +
				"version 1; update the app; if no newer app wrote this, " +
				"write 1"),
		MANIFEST_ENTRY_PATH("Invalid entry: %1$s"),
		MANIFEST_LIBRARIES("\"libraries\" must be an object, found %1$s; " +
				"write \"name\": \"source\" pairs between { and }"),
		MANIFEST_FOLDER("\"%1$s\" is not the name of a folder in lib/; " +
				"use a plain folder name, not hidden"),
		MANIFEST_LIBRARY_TWICE("Duplicate library \"%1$s\"; delete one of the two " +
				"entries"),
		MANIFEST_KEY_TWICE("Duplicate key \"%1$s\"; delete one of the two"),
		MANIFEST_NESTED("It is nested too deeply; remove some brackets"),
		MANIFEST_CONTROL("Control character in string; remove it or close the " +
				"quote"),
		MANIFEST_ESCAPE("Invalid escape sequence in string; write \\\\ for a " +
				"backslash"),
		MANIFEST_END("The file ends too early; add what is missing"),
		MANIFEST_LIST_COMMA("Expected ',' or ']'"),
		STORAGE_DID_NOT_RENAME("the storage did not rename it to %1$s"),
		STORAGE_DID_NOT_MOVE("the storage did not move it"),
		GL_NO_NAME("GL gave the object no name"),
		GL_NO_SAMPLER("GL gave a sampler no name"),
		GL_FAILED("%1$s failed with GL error %2$s"),
		GL_INCOMPLETE("framebuffer incomplete: %1$s"),
		GL_NO_SHADER("Cannot create shader; restart the app"),
		GL_NO_PROGRAM("Cannot create program; restart the app"),
		THUMBNAIL_NOT_MADE("The preview picture cannot be made: %1$s; restart the " +
				"app"),
		CAMERA_TEXTURE("Cannot make the texture of %1$s: %2$s; restart the app"),
		SAMPLERS_NOT_MADE("Cannot make the samplers of the inputs: %1$s; restart the " +
				"app"),
		TILES_NOT_KEPT("Cannot keep the tiles: %1$s"),
		DECODE_NOT_RGBA8("Cannot decode %1$s to RGBA8; save it as an 8-bit PNG"),
		NO_ACCESS("ShaderEditor may not access it"),
		NO_SPACE("the storage is full; free some space and try again"),
		SYSTEM_FAILED("the device could not read or write it; try again"),
		IN_BRACKETS(" (%1$s)"),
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

	// How Android and a JVM write a failed file, where no number says it.
	private static final Pattern FAILED_FILE = Pattern.compile(
			"failed: (E[A-Z]+) \\(|\\((Permission denied|" +
					"No space left on device|No such file or directory)\\)$");

	/**
	 * What went wrong where e is the system's about a file, whose words
	 * name it by its place in the app's storage; else null.
	 */
	public static Said system(Throwable e) {
		for (Throwable cause = e; cause != null; cause = cause.getCause()) {
			if (cause instanceof ErrnoException failed) {
				return failed(OsConstants.errnoName(failed.errno));
			}
		}
		if (e instanceof SecurityException) {
			return of(Kind.NO_ACCESS);
		}
		// Its words are SQLite's, with the path of the database.
		if (e instanceof SQLiteCantOpenDatabaseException) {
			return of(Kind.SYSTEM_FAILED);
		}
		if (!(e instanceof IOException)) {
			return null;
		}
		String message = e.getMessage();
		Matcher words = message != null ? FAILED_FILE.matcher(message) : null;
		if (words != null && words.find()) {
			return failed(words.group(1) != null
					? words.group(1) : words.group(2));
		}
		return e instanceof FileNotFoundException
				? of(Kind.NO_LONGER_THERE) : null;
	}

	private static Said failed(String error) {
		return of(switch (String.valueOf(error)) {
			case "EACCES", "EPERM", "EROFS", "Permission denied" ->
					Kind.NO_ACCESS;
			case "ENOSPC", "EDQUOT", "No space left on device" ->
					Kind.NO_SPACE;
			case "ENOENT", "No such file or directory" ->
					Kind.NO_LONGER_THERE;
			default -> Kind.SYSTEM_FAILED;
		});
	}

	/** What a screen says of an exception that was caught. */
	public static Said caught(Throwable e) {
		Said system = system(e);
		return system != null ? system
				: says(e) ? reason(e.getMessage())
						: of(Kind.IO_ERROR);
	}

	/** The same as a value of a sentence. */
	public static Object words(Throwable e) {
		return system(e) == null && says(e) ? e.getMessage() : caught(e);
	}

	// An empty message is no reason.
	static boolean says(Throwable e) {
		String message = e.getMessage();
		return message != null && !message.isEmpty();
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

	/**
	 * The path of the file whose top "precision highp int;" cures this, or
	 * null where it is of something else or cured otherwise.
	 */
	public String highpFile() {
		String file = lacksHighp()
				? String.valueOf(values.get(values.size() - 1)) : "";
		return file.isEmpty() ? null : file;
	}

	/** Whether this is of a whole number that may have only 16 bits. */
	public boolean lacksHighp() {
		return switch (kind) {
			case LONG_HIGHP, NARROW_HIGHP, FRAME_HIGHP, WORLD_HIGHP -> true;
			default -> false;
		};
	}

	/** Whether this sentence of a manifest names its own next step. */
	boolean namesItsStep() {
		return switch (kind) {
			case MANIFEST_VERSION, MANIFEST_LIBRARIES, MANIFEST_FOLDER,
					MANIFEST_LIBRARY, MANIFEST_LIBRARY_TWICE,
					MANIFEST_KEY_TWICE, MANIFEST_NESTED, MANIFEST_CONTROL,
					MANIFEST_ESCAPE, MANIFEST_END, PATH_BACKSLASH -> true;
			case MANIFEST_ENTRY_PATH ->
					((Said) values.get(0)).namesItsStep();
			default -> false;
		};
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
