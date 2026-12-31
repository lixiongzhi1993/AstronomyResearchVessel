package com.spacetraveler.platform

import android.view.InputDevice
import android.view.KeyEvent

/** A keyboard Menu key is not a controller shortcut. The active window also verifies live left tracking. */
internal fun KeyEvent.isControllerMenuDown(): Boolean =
    keyCode == KeyEvent.KEYCODE_MENU && action == KeyEvent.ACTION_DOWN && repeatCount == 0 && !isCanceled &&
        device?.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC
