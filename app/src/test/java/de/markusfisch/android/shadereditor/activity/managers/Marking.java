package de.markusfisch.android.shadereditor.activity.managers;

import android.content.DialogInterface;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import org.robolectric.shadows.ShadowDialog;

import de.markusfisch.android.shadereditor.R;
import de.markusfisch.android.shadereditor.Screens;
import de.markusfisch.android.shadereditor.activity.MainActivity;
import de.markusfisch.android.shadereditor.navigation.Row;

// Does with one row what its button does once it is held.
final class Marking {
	private Marking() {
	}

	static void press(MainActivity screen, NavigationDrawer drawer, Row row,
			int button) {
		drawer.choosing().end();
		drawer.choosing().toggle(row);
		View pressed = screen.findViewById(button);
		Screens.until("the button", pressed::isEnabled);
		pressed.performClick();
	}

	// The question, once it can be answered.
	static AlertDialog delete(MainActivity screen, NavigationDrawer drawer,
			Row row) {
		var before = ShadowDialog.getLatestDialog();
		press(screen, drawer, row, R.id.choosing_delete);
		Screens.until("the question", () -> ShadowDialog.getLatestDialog()
				instanceof AlertDialog asks && asks != before &&
				asks.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled());
		return (AlertDialog) ShadowDialog.getLatestDialog();
	}
}
