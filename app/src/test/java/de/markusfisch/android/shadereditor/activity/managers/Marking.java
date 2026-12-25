package de.markusfisch.android.shadereditor.activity.managers;

import android.content.DialogInterface;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

import org.robolectric.shadows.ShadowDialog;

import java.util.function.BooleanSupplier;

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

	// Delete the row's one file, until gone says it went. A file that
	// nobody reads goes without a question, unless it has text that is not
	// saved yet, which depends on when its save ran: what is asked is
	// confirmed.
	static void delete(MainActivity screen, NavigationDrawer drawer, Row row,
			BooleanSupplier gone) {
		var before = ShadowDialog.getLatestDialog();
		press(screen, drawer, row, R.id.choosing_delete);
		var answered = new Object[]{before};
		Screens.until("it went", () -> {
			var latest = ShadowDialog.getLatestDialog();
			if (latest != answered[0] && latest instanceof AlertDialog asks) {
				var yes = asks.getButton(DialogInterface.BUTTON_POSITIVE);
				if (yes.isEnabled()) {
					answered[0] = latest;
					yes.performClick();
				}
			}
			return gone.getAsBoolean();
		});
	}
}
