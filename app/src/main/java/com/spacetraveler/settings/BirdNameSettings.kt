package com.spacetraveler.settings

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.spacetraveler.companion.CompanionCommand

/** 平板与语音共用已保存的名字。编辑草稿不改变唤醒词。 */
class BirdNameSettings(context: Context) {
    private val prefs = context.getSharedPreferences("hummingbird", Context.MODE_PRIVATE)
    var name by mutableStateOf(
        prefs.getString("name", null)?.takeIf(CompanionCommand::isSavedName) ?: CompanionCommand.PET_NAME,
    )
        private set

    fun save(value: String) {
        val next = value.trim()
        if (!CompanionCommand.isValidName(next)) return
        prefs.edit().putString("name", next).apply()
        name = next
    }
}
