package com.drivereply.app.data

enum class AndroidAutoCueMode(val storageValue: String) {
    OFF("off"),
    CHIME("chime"),
    VOICE("voice");

    companion object {
        fun fromStorage(value: String?): AndroidAutoCueMode =
            entries.firstOrNull { it.storageValue == value } ?: OFF
    }
}
