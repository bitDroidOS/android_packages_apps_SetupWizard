/*
 * SPDX-FileCopyrightText: 2016 The CyanogenMod Project
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.user

import android.content.Intent
import androidx.activity.result.ActivityResult
import android.os.Bundle
import android.provider.Settings
import com.google.android.setupcompat.util.ResultCodes.RESULT_SKIP
import org.lineageos.setupwizard.base.SubBaseActivity
import org.lineageos.setupwizard.util.SetupWizardUtils

class BiometricActivity : SubBaseActivity() {

    override fun onStartSubactivity() {
        if (!SetupWizardUtils.hasBiometric(this)) {
            SetupWizardUtils.enableComponent(this, ScreenLockActivity::class.java)
            finishAction(RESULT_SKIP)
            return
        }
        SetupWizardUtils.disableComponent(this, ScreenLockActivity::class.java)
        startSubactivity(Intent(Settings.ACTION_BIOMETRIC_ENROLL))
    }

    // bitDroid: backing out of a failed face/fingerprint scan used to throw you out of this step
    // (and could land you back at the start). Back now retries the scan once; a second back
    // skips ahead, and it can be set up later in Settings.
    private var backs = 0

    override fun onSubactivityResult(activityResult: ActivityResult) {
        if (activityResult.resultCode == RESULT_CANCELED && !isSubactivityNotFound) {
            backs++
            if (backs == 1) {
                onStartSubactivity()
            } else {
                finishAction(RESULT_SKIP)
            }
            return
        }
        backs = 0
        super.onSubactivityResult(activityResult)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("bit_backs", backs)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        backs = savedInstanceState.getInt("bit_backs", 0)
    }
}
