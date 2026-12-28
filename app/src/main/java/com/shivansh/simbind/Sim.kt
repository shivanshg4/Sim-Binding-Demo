package com.shivansh.simbind

import android.Manifest.permission.READ_PHONE_STATE
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.telephony.SubscriptionManager
import java.security.KeyPairGenerator
import java.security.KeyStore
import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlin.coroutines.resume

data class Sim(val subId: Int, val slot: Int, val name: String, val number: String, val esim: Boolean)

object Sims {
    fun allowed(c: Context) =
        c.checkSelfPermission(READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun active(c: Context): List<Sim> {
        val manager = c.getSystemService(SubscriptionManager::class.java)
        return manager.activeSubscriptionInfoList.orEmpty().map {
            // Many carriers do not store the number on the SIM, so it can be empty
            val number = runCatching {
                if (Build.VERSION.SDK_INT >= 33) manager.getPhoneNumber(it.subscriptionId)
                else it.number
            }.getOrNull().orEmpty()
            Sim(it.subscriptionId, it.simSlotIndex, it.carrierName.toString(), number,
                Build.VERSION.SDK_INT >= 28 && it.isEmbedded)
        }
    }
}

/** A Keystore key marks this install: it cannot be copied to another phone. */
object DeviceKey {
    private const val ALIAS = "sim_binding_key"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun create() {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            .apply { initialize(spec) }
            .generateKeyPair()
    }

    fun exists() = store().containsAlias(ALIAS)
    fun delete() = store().deleteEntry(ALIAS)
}

/** Sends in the background from the chosen SIM. Returns null on success. */
@Suppress("DEPRECATION")
suspend fun sendSms(c: Context, subId: Int, to: String, text: String): String? {
    val action = "${c.packageName}.SMS_SENT.${System.nanoTime()}"
    var receiver: BroadcastReceiver? = null
    return try {
        val code = withTimeoutOrNull(30_000) {
            suspendCancellableCoroutine<Int> { cont ->
                val r = object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        if (cont.isActive) cont.resume(resultCode)
                    }
                }
                receiver = r
                ContextCompat.registerReceiver(c, r, IntentFilter(action),
                    ContextCompat.RECEIVER_NOT_EXPORTED)
                val sent = PendingIntent.getBroadcast(c, 0,
                    Intent(action).setPackage(c.packageName), PendingIntent.FLAG_IMMUTABLE)
                val sms = if (Build.VERSION.SDK_INT >= 31)
                    c.getSystemService(SmsManager::class.java).createForSubscriptionId(subId)
                else SmsManager.getSmsManagerForSubscriptionId(subId)
                sms.sendTextMessage(to, null, text, sent, null)
            }
        }
        when (code) {
            Activity.RESULT_OK -> null
            SmsManager.RESULT_ERROR_NO_SERVICE -> "No network on this SIM"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "Turn off airplane mode"
            null -> "SMS send timed out"
            else -> "SMS failed (code $code). Check balance or SMS plan"
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        "SMS failed: ${e.message}"
    } finally {
        receiver?.let { c.unregisterReceiver(it) }
    }
}
