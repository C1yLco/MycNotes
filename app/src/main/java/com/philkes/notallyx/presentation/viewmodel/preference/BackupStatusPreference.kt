package com.philkes.notallyx.presentation.viewmodel.preference

import android.content.SharedPreferences

internal data class BackupStatus(val lastSuccessAt: Long = -1L, val verified: Boolean? = null)

internal class BackupStatusPreference(preferences: SharedPreferences) :
    BasePreference<BackupStatus>(preferences, BackupStatus()) {

    override fun getValue(sharedPreferences: SharedPreferences): BackupStatus =
        BackupStatus(
            lastSuccessAt = sharedPreferences.getLong(LAST_SUCCESS, -1L),
            verified =
                if (sharedPreferences.contains(VERIFIED)) {
                    sharedPreferences.getBoolean(VERIFIED, false)
                } else {
                    null
                },
        )

    override fun SharedPreferences.Editor.put(value: BackupStatus) {
        putLong(LAST_SUCCESS, value.lastSuccessAt)
        val verified = value.verified
        if (verified == null) remove(VERIFIED) else putBoolean(VERIFIED, verified)
    }

    private companion object {
        const val LAST_SUCCESS = "lastBackupTime"
        const val VERIFIED = "lastBackupVerified"
    }
}
