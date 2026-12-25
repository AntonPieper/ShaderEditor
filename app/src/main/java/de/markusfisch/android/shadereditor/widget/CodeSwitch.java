package de.markusfisch.android.shadereditor.widget;

import android.content.Context;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.markusfisch.android.shadereditor.R;

/**
 * Whether the code is shown over the shader: lit while it is, not lit while
 * it is away or the list of all shaders lies over it. Who has it says what a
 * tap does.
 */
public final class CodeSwitch extends BarSwitch {
	private boolean checked = true;
	// How much of the code is there by the switch, and of the list over it.
	private float there = 1;
	private float under;

	public CodeSwitch(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs, R.string.code, R.string.show_code,
				R.string.hide_code);
		super.setLit(1);
	}

	/** Take whether the code is shown, as it is said. */
	public void setChecked(boolean checked) {
		boolean said = isChecked();
		this.checked = checked;
		tell(said);
	}

	/** Whether the code is what one sees. */
	@Override
	public boolean isChecked() {
		return checked && under == 0;
	}

	/** Take how much of the code is there, 0 to 1, as it is seen. */
	@Override
	public void setLit(float part) {
		there = part;
		super.setLit(there * (1 - under));
	}

	/** Take how far the list of all shaders lies over it, 0 to 1. */
	public void setUnder(float under) {
		boolean said = isChecked();
		this.under = under;
		super.setLit(there * (1 - under));
		tell(said);
	}
}
