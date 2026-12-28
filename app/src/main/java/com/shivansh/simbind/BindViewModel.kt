package com.shivansh.simbind

import android.Manifest.permission.READ_PHONE_STATE
import android.Manifest.permission.SEND_SMS
import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.security.SecureRandom
import kotlinx.coroutines.Job
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.google.android.gms.auth.api.phone.SmsRetriever
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.launch

enum class Screen { WELCOME, PERMISSIONS, PICK_SIM, NUMBER, SENDING, OTP, DASHBOARD, ERROR }

class BindViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("binding", 0)

    var screen by mutableStateOf(Screen.WELCOME); private set
    var sims by mutableStateOf(emptyList<Sim>()); private set
    var selected by mutableStateOf<Sim?>(null); private set
    var canRead by mutableStateOf(false); private set
    var granted by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    var number by mutableStateOf("")

    private var otp = ""
    private var expiresAt = 0L
    private var tries = 0
    private var job: Job? = null

    val label get() = prefs.getString("label", "")!!
    private val boundSub get() = prefs.getInt("sub", -1)

    init { refresh() }

    fun refresh() {
        val app = getApplication<Application>()
        canRead = app.checkSelfPermission(READ_PHONE_STATE) == android.content.pm.PackageManager.PERMISSION_GRANTED
        granted = canRead && (app.checkSelfPermission(SEND_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
        sims = if (canRead) Sims.active(app) else emptyList()
        val binding = screen in listOf(Screen.PICK_SIM, Screen.NUMBER, Screen.SENDING, Screen.OTP)
        when {
            boundSub != -1 -> checkBinding()
            !granted -> if (screen != Screen.WELCOME) { job?.cancel(); screen = Screen.PERMISSIONS }
            screen == Screen.PERMISSIONS -> screen = Screen.PICK_SIM
            binding && screen != Screen.PICK_SIM && sims.none { it.subId == selected?.subId } -> {
                job?.cancel()
                message = "The selected SIM was removed. Choose again."
                screen = Screen.PICK_SIM
            }
        }
    }

    /** Dynamically checks if the bound SIM is currently present in the correct slot. */
    private fun checkBinding() {
        val slot = prefs.getInt("slot", -1)
        val current = sims.find { it.subId == boundSub }
        
        val problem = when {
            !canRead -> "Phone permission was turned off."
            !DeviceKey.exists() -> "The device key is missing."
            sims.isEmpty() -> "No SIM found. The bound SIM was removed or disabled."
            current == null && sims.any { it.slot == slot } ->
                "A different SIM is now in slot ${slot + 1}."
            current == null -> "The bound SIM was removed or disabled."
            current.slot != slot -> "The bound SIM moved to another slot."
            else -> null
        }

        if (problem == null) {
            // Clean up any previously latched problem from older versions
            if (prefs.contains("problem")) prefs.edit().remove("problem").apply()
            message = ""
            screen = Screen.DASHBOARD
        } else {
            message = problem
            screen = Screen.ERROR
        }
    }

    fun getStarted() {
        message = ""
        screen = if (granted) Screen.PICK_SIM else Screen.PERMISSIONS
    }

    fun pick(sim: Sim) {
        selected = sim
        number = sim.number.filter(Char::isDigit).takeLast(10)
        message = ""
        screen = Screen.NUMBER
    }

    fun back() {
        message = ""
        screen = when (screen) {
            Screen.OTP -> { retrieverJob?.cancel(); Screen.NUMBER }
            Screen.NUMBER -> Screen.PICK_SIM
            else -> Screen.WELCOME
        }
    }

    private var retrieverJob: Job? = null

    fun sendOtp() {
        val sim = selected ?: return
        otp = "%06d".format(SecureRandom().nextInt(1_000_000))
        tries = 3
        message = ""
        screen = Screen.SENDING
        
        job?.cancel()
        retrieverJob?.cancel()
        
        val app = getApplication<Application>()
        
        job = viewModelScope.launch {
            SmsRetriever.getClient(app).startSmsRetriever()
            
            val hash = AppSignatureHelper.getAppHash(app)
            val error = sendSms(app, sim.subId, "+91$number",
                "<#> SIM binding OTP: $otp. Do not share it.\n$hash")
                
            if (error == null) {
                expiresAt = SystemClock.elapsedRealtime() + 120_000
                screen = Screen.OTP
                
                retrieverJob = launch {
                    val receivedOtp = suspendCancellableCoroutine<String?> { cont ->
                        val receiver = object : BroadcastReceiver() {
                            override fun onReceive(context: Context, intent: Intent) {
                                if (SmsRetriever.SMS_RETRIEVED_ACTION == intent.action) {
                                    val extras = intent.extras
                                    @Suppress("DEPRECATION")
                                    val status = extras?.getParcelable<Status>(SmsRetriever.EXTRA_STATUS)
                                    if (status?.statusCode == CommonStatusCodes.SUCCESS) {
                                        val msg = extras.getString(SmsRetriever.EXTRA_SMS_MESSAGE)
                                        val match = msg?.let { Regex("\\d{6}").find(it)?.value }
                                        if (cont.isActive) cont.resume(match)
                                    } else if (status?.statusCode == CommonStatusCodes.TIMEOUT) {
                                        if (cont.isActive) cont.resume(null)
                                    }
                                }
                            }
                        }
                        ContextCompat.registerReceiver(
                            app, receiver, IntentFilter(SmsRetriever.SMS_RETRIEVED_ACTION),
                            ContextCompat.RECEIVER_EXPORTED
                        )
                        cont.invokeOnCancellation { app.unregisterReceiver(receiver) }
                    }
                    if (receivedOtp != null) {
                        verify(receivedOtp)
                    }
                }
            } else {
                message = error
                screen = Screen.NUMBER
            }
        }
    }

    fun verify(input: String) {
        refresh()
        val sim = sims.find { it.subId == selected?.subId } ?: return
        if (screen != Screen.OTP) return
        when {
            SystemClock.elapsedRealtime() > expiresAt -> {
                retrieverJob?.cancel()
                message = "OTP expired. Send a new one."
                screen = Screen.NUMBER
            }
            input != otp ->
                if (--tries == 0) {
                    retrieverJob?.cancel()
                    message = "Too many wrong attempts. Send a new OTP."
                    screen = Screen.NUMBER
                } else message = "Wrong OTP. Attempts left: $tries"
            else -> {
                retrieverJob?.cancel()
                DeviceKey.create()
                prefs.edit().putInt("sub", sim.subId).putInt("slot", sim.slot)
                    .putString("label", "+91 $number\nSIM ${sim.slot + 1}: ${sim.name}").apply()
                refresh()
            }
        }
    }

    fun checkNow() {
        refresh()
        if (screen == Screen.DASHBOARD) message = "SIM verified"
    }

    private fun clear() {
        job?.cancel()
        retrieverJob?.cancel()
        prefs.edit().clear().apply()
        DeviceKey.delete()
        selected = null
        message = ""
    }

    fun reverify() { clear(); getStarted() }
    fun unbind() { clear(); screen = Screen.WELCOME }
}
