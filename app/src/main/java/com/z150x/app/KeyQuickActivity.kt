package com.z150x.app

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Locks or unlocks the bike from outside the app (the home-screen widget): a small sheet that
 * says what is happening and how it went, then gets out of the way. Unlocking first asks for
 * the phone's own fingerprint or screen lock — a phone left on a table must not open the bike —
 * unless the rider switched that off on the pairing screen.
 */
class KeyQuickActivity : AppCompatActivity() {

    private lateinit var action: PkeCommand.Action
    private var busy = false
    private var cancelAuth: CancellationSignal? = null

    private val permission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (KeyUi.missingBlePermissions(this).isEmpty()) send() else failed(PkeCommand.Failure.NO_PERMISSION)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only the two commands the widget offers; anything else is not this screen's business.
        action = when (intent.getStringExtra(EXTRA_ACTION)) {
            PkeCommand.Action.LOCK.name -> PkeCommand.Action.LOCK
            PkeCommand.Action.UNLOCK.name -> PkeCommand.Action.UNLOCK
            else -> { finish(); return }
        }
        if (!KeyUi.paired(this)) {
            startActivity(Intent(this, KeylessPairingActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_key_quick)
        val sheet = findViewById<View>(R.id.quick_sheet)
        val bottom = sheet.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(sheet) { v, insets ->
            v.setPadding(v.paddingLeft, v.paddingTop, v.paddingRight, bottom + insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom)
            insets
        }
        findViewById<View>(R.id.quick_root).setOnClickListener { if (!busy) finish() }
        findViewById<View>(R.id.quick_close).setOnClickListener { finish() }
        findViewById<View>(R.id.quick_retry).setOnClickListener { start() }
        findViewById<ImageView>(R.id.quick_icon).setImageResource(
            if (action == PkeCommand.Action.LOCK) R.drawable.ic_z_lock else R.drawable.ic_z_unlock
        )
        if (savedInstanceState == null) start()
    }

    override fun onDestroy() {
        cancelAuth?.cancel()
        super.onDestroy()
    }

    /** Locking is the safe direction and goes straight through; unlocking proves it's the rider. */
    private fun start() {
        if (busy) return
        showWorking()
        val secure = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
        if (action == PkeCommand.Action.UNLOCK && KeyUi.authBeforeUnlock(this) && secure) authenticate() else permitted()
    }

    @Suppress("DEPRECATION")
    private fun authenticate() {
        val builder = BiometricPrompt.Builder(this)
            .setTitle(getString(R.string.kq_auth_title))
            .setSubtitle(getString(R.string.kq_auth_sub))
        if (Build.VERSION.SDK_INT >= 30) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
        } else {
            builder.setDeviceCredentialAllowed(true)
        }
        val signal = CancellationSignal().also { cancelAuth = it }
        try {
            builder.build().authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) { permitted() }
                // Cancelled or locked out: nothing was sent to the bike, so just leave.
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) { finish() }
            })
        } catch (e: Exception) {
            LogBus.log("[key] device authentication unavailable: $e")
            finish()
        }
    }

    private fun permitted() {
        val missing = KeyUi.missingBlePermissions(this)
        if (missing.isEmpty()) send() else permission.launch(missing.toTypedArray())
    }

    private fun send() {
        if (busy) return
        busy = true
        showWorking()
        Thread({
            val r = PkeCommand.send(this, action)
            runOnUiThread {
                busy = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (r.ok) succeeded() else failed(r.failure)
            }
        }, "pke-quick").start()
    }

    private fun showWorking() {
        findViewById<View>(R.id.quick_busy).visibility = View.VISIBLE
        findViewById<TextView>(R.id.quick_title).setText(
            if (action == PkeCommand.Action.LOCK) R.string.kq_locking else R.string.kq_unlocking
        )
        findViewById<TextView>(R.id.quick_body).apply {
            setText(R.string.key_working)
            setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
        findViewById<View>(R.id.quick_retry).visibility = View.GONE
        findViewById<View>(R.id.quick_close).visibility = View.GONE
    }

    private fun succeeded() {
        findViewById<View>(R.id.quick_busy).visibility = View.GONE
        findViewById<ImageView>(R.id.quick_icon).imageTintList =
            android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, R.color.status_live))
        findViewById<TextView>(R.id.quick_title).setText(
            if (action == PkeCommand.Action.LOCK) R.string.kq_locked else R.string.kq_unlocked
        )
        findViewById<View>(R.id.quick_body).visibility = View.GONE
        findViewById<View>(R.id.quick_root).postDelayed({ if (!isFinishing) finish() }, 1400)
    }

    private fun failed(f: PkeCommand.Failure?) {
        findViewById<View>(R.id.quick_busy).visibility = View.GONE
        findViewById<TextView>(R.id.quick_title).setText(
            if (action == PkeCommand.Action.LOCK) R.string.kq_lock_failed else R.string.kq_unlock_failed
        )
        findViewById<TextView>(R.id.quick_body).apply {
            visibility = View.VISIBLE
            text = KeyUi.failureText(this@KeyQuickActivity, f)
            setTextColor(ContextCompat.getColor(context, R.color.status_error))
        }
        findViewById<View>(R.id.quick_retry).visibility = View.VISIBLE
        findViewById<View>(R.id.quick_close).visibility = View.VISIBLE
    }

    companion object {
        private const val EXTRA_ACTION = "action"

        fun intent(ctx: Context, action: PkeCommand.Action): Intent =
            Intent(ctx, KeyQuickActivity::class.java)
                .putExtra(EXTRA_ACTION, action.name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
