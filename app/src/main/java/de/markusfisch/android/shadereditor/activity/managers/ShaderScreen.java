package de.markusfisch.android.shadereditor.activity.managers;

import android.content.Intent;
import android.os.Bundle;

import androidx.activity.result.ActivityResultLauncher;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import de.markusfisch.android.shadereditor.project.ProjectDiagnostic;

/**
 * One of the two worlds the main screen can be in: the shaders are rows
 * of the database, as in release builds, or files of the library and of
 * other folders. Which one is decided once, where the screen is made;
 * from then on the activity only tells the screen what happens to it and
 * what the user asks for.
 *
 * <p>A screen owns what is open, the list in the drawer, and everything
 * started for them; it hears the activity's lifecycle and lets
 * everything go in {@link #onDestroy}. Main thread only.
 */
public interface ShaderScreen {
	String CODE_VISIBLE = "code_visible";
	long SAVED_NOTICE_MILLIS = 2000;

	interface Host {
		// Pick it if it is not picked, else say it is set.
		void showWallpaper();

		/** Opens Find on the code with word, at the caret. */
		void find(@NonNull String word);

		// Something of the open project changed: the menu may say it.
		void projectChanged();

		void clearErrors();

		// Whether Back has a page to show again: it asks goBack.
		void canGoBack(boolean can);

		// Behind the code, or in the preview that preview launches.
		void runText(@NonNull OpenItem open,
				@NonNull ActivityResultLauncher<Intent> preview);
	}

	// Once the toolbar and the menu are set up: shared text, what state says
	// was open, or what was open last.
	void start(@Nullable Bundle state, @Nullable Intent intent);

	void onRestoreInstanceState(@NonNull Bundle state);

	void onSaveInstanceState(@NonNull Bundle state);

	// The toolbar shows what is open.
	void onPostCreate();

	void onStart();

	void onStop();

	// Show the page the last link was followed from again.
	default void goBack() {
	}

	void onResume();

	void onPause();

	void onDestroy();

	void onNewIntent(@Nullable Intent intent);

	// What the toolbar shows and Save, Share and the other menu entries act
	// on.
	@NonNull
	OpenItem open();

	void newShader();

	void saveCopy();

	// The user said yes, or is asked here: OpenItem.asksToDelete().
	void delete();

	// It can be one.
	void updateWallpaper();

	boolean isWallpaper();

	// The name of the file Set as wallpaper takes when it is not the one
	// open, else null.
	@Nullable
	String wallpaperFrom();

	void showExamples();

	void run();

	void toggleCode();

	// Shows the code whatever hides it, for what goes to a place in it.
	void showCode();

	void addUniform();

	// The user stopped typing.
	void onEditPaused(@NonNull CharSequence text);

	void onQualityChanged(float quality);

	// source, or a plan for null, is about to run.
	void onShaderLoading(@Nullable String source);

	// What runs drew its first frame.
	void onFrame();

	/** See {@link ShaderViewManager.Listener#onRestarted}. */
	default void onRestarted(boolean undoable) {
	}

	/** See {@link ShaderViewManager.Listener#onRestartHeld}. */
	default void onRestartHeld() {
	}

	// A report of the engine without errors was told.
	default void onReported() {
	}

	// What runs will draw no frame.
	void onFailed();

	/** infoLog, each in the text that shows its line. */
	@NonNull
	default List<ProjectDiagnostic> placed(
			@NonNull List<ProjectDiagnostic> infoLog) {
		return infoLog;
	}

	void showErrors(@NonNull List<ProjectDiagnostic> infoLog);

	/** Whether warnings are read after the picture, beside the report. */
	boolean awaitsLateWarnings();

	// What a run reported is gone, and what the next reports is not known.
	void forgetErrors();

	// Not of a build of what was open before, whose report may come after.
	boolean isAbout(@NonNull ProjectDiagnostic diagnostic);

	// As the strip offers it; only where the shaders are files.
	default void tune() {
	}

	// Whether tune() would tune, as the strip asks before it offers it.
	default boolean canTune() {
		return false;
	}

	default boolean isTuning() {
		return false;
	}

	// Go to the file looked at before; whether there was one.
	default boolean toFileBefore() {
		return false;
	}

	// The name of that file, null where there is none.
	@Nullable
	default String fileBefore() {
		return null;
	}

	// Close the panel of a shader's controls as Done does; whether it was
	// open.
	default boolean closeAdjust() {
		return false;
	}

	default void onTextModified() {
	}

	// A touch on the window, before the views get it.
	default void onTouch(@NonNull android.view.MotionEvent event) {
	}
}
