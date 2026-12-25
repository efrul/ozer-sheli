package io.github.efrul.ozersheli.surfaces

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.WindowManager

/**
 * Turns the screen on, over the lock screen, and asks to unlock the phone for the screen of the app that is under it: a
 * note or a list that a key of the phone opened to dictate into. That one is not shown on a locked phone, and Android
 * turns the screen on only for what is. There is nothing to see here, and it goes once it has an answer.
 */
class WakeActivity : Activity() {
    /** How many times it looked whether the screen is on, and how many times it asked for the code. */
    private var looks = 0
    private var asks = 0
    private var asking = false

    private val unlock = Runnable(::askToUnlock)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // From Android 8.1 the manifest says it.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        soon()
    }

    /** After this window is in its place over the lock screen: the code that was asked for before that is put away. */
    private fun soon() {
        window.decorView.removeCallbacks(unlock)
        window.decorView.postDelayed(unlock, SETTLED_MS)
    }

    /** Asks for the code once the screen is on: this window is what turns it on, and gone too early it would not. */
    private fun askToUnlock() {
        if (asking || isFinishing) return
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            if (++looks < LOOKS) soon() else finish()
            return
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            finish()
            return
        }
        asking = true
        asks++
        val since = SystemClock.elapsedRealtime()
        keyguard.requestDismissKeyguard(
            this,
            object : KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() = finish()

                override fun onDismissCancelled() = refused(since)

                override fun onDismissError() = refused(since)
            },
        )
    }

    /** Put away sooner than anyone closes it, by a phone that was not ready yet, the code is asked for once more. */
    private fun refused(since: Long) {
        asking = false
        if (asks == 1 && SystemClock.elapsedRealtime() - since < BY_NO_ONE_MS) soon() else finish()
    }

    companion object {
        /** Opens over [activity], when that is not seen: the screen is off, or the phone is locked. */
        fun over(activity: Activity) {
            val seen = activity.getSystemService(PowerManager::class.java).isInteractive &&
                !activity.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            if (!seen) activity.startActivity(Intent(activity, WakeActivity::class.java))
        }

        private const val SETTLED_MS = 300L
        private const val BY_NO_ONE_MS = 1_500L
        private const val LOOKS = 20
    }
}
