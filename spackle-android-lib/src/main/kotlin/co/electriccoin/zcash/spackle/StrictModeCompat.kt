package co.electriccoin.zcash.spackle

import android.annotation.SuppressLint
import android.os.StrictMode

object StrictModeCompat {
    fun enableStrictMode(isCrashOnViolation: Boolean) {
        configureStrictMode(isCrashOnViolation)
    }

    @SuppressLint("NewApi")
    private fun configureStrictMode(isCrashOnViolation: Boolean) {
        StrictMode.enableDefaults()

        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy
                .Builder()
                .apply {
                    detectAll()
                    if (isCrashOnViolation) {
                        penaltyDeath()
                    } else {
                        penaltyLog()
                    }
                }.build()
        )

        // Don't enable missing network tags, because those are noisy.
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy
                .Builder()
                .apply {
                    if (AndroidApiVersion.isAtLeastS) {
                        detectUnsafeIntentLaunch()
                    }
                    detectActivityLeaks()
                    detectCleartextNetwork()
                    detectContentUriWithoutPermission()
                    detectFileUriExposure()
                    detectLeakedClosableObjects()
                    detectLeakedRegistrationObjects()
                    detectLeakedSqlLiteObjects()
                    if (AndroidApiVersion.isAtLeastP) {
                        // Disable because this is mostly flagging Android X and Play Services
                        // builder.detectNonSdkApiUsage();
                    }

                    // Unencrypted network traffic is never acceptable in a wallet, so crash on it
                    // even in builds that only log other violations.
                    penaltyDeathOnCleartextNetwork()

                    if (isCrashOnViolation) {
                        penaltyDeath()
                    } else {
                        penaltyLog()
                    }
                }.build()
        )
    }
}
