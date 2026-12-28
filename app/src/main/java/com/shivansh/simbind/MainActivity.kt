package com.shivansh.simbind

import android.Manifest.permission.*
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telephony.SubscriptionManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class MainActivity : ComponentActivity() {
    private val vm: BindViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SimBindingTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Journey(vm)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}

@Composable
fun SimBindingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val darkColors = darkColorScheme(
        primary = Color(0xFF8AB4F8),
        onPrimary = Color(0xFF000000),
        primaryContainer = Color(0xFF8AB4F8).copy(alpha = 0.2f),
        onPrimaryContainer = Color(0xFFD2E3FC),
        secondary = Color(0xFF81C995),
        onSecondary = Color.Black,
        background = Color(0xFF121212),
        surface = Color(0xFF1E1E1E),
        surfaceVariant = Color(0xFF2C2C2C),
        onBackground = Color(0xFFE8EAED),
        onSurface = Color(0xFFE8EAED),
        onSurfaceVariant = Color(0xFF9AA0A6),
        error = Color(0xFFF28B82)
    )

    val lightColors = lightColorScheme(
        primary = Color(0xFF1A73E8),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFD2E3FC),
        onPrimaryContainer = Color(0xFF174EA6),
        secondary = Color(0xFF1E8E3E),
        onSecondary = Color.White,
        background = Color(0xFFF8F9FA),
        surface = Color.White,
        surfaceVariant = Color(0xFFF1F3F4),
        onBackground = Color(0xFF202124),
        onSurface = Color(0xFF202124),
        onSurfaceVariant = Color(0xFF5F6368),
        error = Color(0xFFD93025)
    )

    MaterialTheme(
        colorScheme = if (darkTheme) darkColors else lightColors,
        content = content
    )
}

@Composable
fun Journey(vm: BindViewModel) {
    val context = LocalContext.current
    var otp by remember { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { vm.refresh() }
    val allow = { ask.launch(arrayOf(READ_PHONE_STATE, SEND_SMS, READ_PHONE_NUMBERS)) }
    val settings = {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null)))
    }

    DisposableEffect(vm.canRead) {
        val manager = context.getSystemService(SubscriptionManager::class.java)
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() = vm.refresh()
        }
        if (vm.canRead) manager.addOnSubscriptionsChangedListener(listener)
        onDispose { manager.removeOnSubscriptionsChangedListener(listener) }
    }

    BackHandler(vm.screen in listOf(Screen.PERMISSIONS, Screen.PICK_SIM, Screen.NUMBER, Screen.OTP)) {
        vm.back()
    }

    AnimatedContent(
        targetState = vm.screen,
        transitionSpec = {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Left,
                animationSpec = tween(400)
            ) togetherWith slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Left,
                animationSpec = tween(400)
            )
        },
        label = "screen_transition"
    ) { screen ->
        when (screen) {
            Screen.WELCOME -> Page(0, "Secure Your Account",
                "To ensure your security, we will link this application to your SIM card. This guarantees that only your current phone and SIM can access your account.", Icons.Default.Lock) {
                Action("Get Started") { vm.getStarted() }
            }
            Screen.PERMISSIONS -> Page(1, "Permissions Required",
                "We need the following permissions to proceed:\n\n• Phone: To identify your SIMs and monitor for changes.\n• SMS: To send a one-time verification message.\n• Phone Number: To display your SIM's stored number (if available).", Icons.Default.Info) {
                Action("Allow Permissions") { allow() }
                TextButton(onClick = settings, modifier = Modifier.fillMaxWidth()) { Text("Denied earlier? Open settings") }
            }
            Screen.PICK_SIM -> Page(2, "Select a SIM",
                if (vm.sims.isEmpty()) "No active SIM detected. Please insert a SIM card or enable your eSIM to continue."
                else "Please select the SIM card you wish to bind to this app.", Icons.Default.Phone) {
                vm.sims.forEach { sim ->
                    SimCardItem(sim) { vm.pick(sim) }
                }
            }
            Screen.NUMBER -> Page(3, "Verify Mobile Number",
                "We will send a one-time password (OTP) via SMS to verify your chosen SIM. Standard messaging rates may apply.", Icons.Default.Call) {
                OutlinedTextField(
                    value = vm.number,
                    onValueChange = { vm.number = it.filter(Char::isDigit).take(10) },
                    label = { Text("10-digit mobile number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Action("Send SMS", vm.number.length == 10) { otp = ""; vm.sendOtp() }
            }
            Screen.SENDING -> Page(3, "Sending Verification SMS", "Please wait while we send the SMS. Ensure your SIM remains active.", Icons.AutoMirrored.Filled.Send) {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            Screen.OTP -> Page(4, "Enter Verification Code", "An OTP has been sent to +91 ${vm.number}. It is valid for the next 2 minutes.", Icons.Default.Lock) {
                OutlinedTextField(
                    value = otp,
                    onValueChange = { otp = it.filter(Char::isDigit).take(6) },
                    label = { Text("6-digit OTP") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )
                Action("Verify and Bind", otp.length == 6) { vm.verify(otp) }
                TextButton(onClick = { vm.back() }, modifier = Modifier.fillMaxWidth()) { Text("Change number or resend") }
            }
            Screen.DASHBOARD -> Page(0, "SIM Successfully Bound", vm.label, Icons.Default.CheckCircle) {
                Action("Check SIM Status") { vm.checkNow() }
                OutlinedButton(onClick = { vm.reverify() }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("Re-verify SIM", fontSize = 16.sp) }
                TextButton(onClick = { vm.unbind() }, modifier = Modifier.fillMaxWidth()) { Text("Unbind", color = MaterialTheme.colorScheme.error) }
            }
            Screen.ERROR -> Page(0, "Verification Required", vm.message, Icons.Default.Warning) {
                if (!vm.canRead) {
                    Action("Allow Permission") { allow() }
                    TextButton(onClick = settings, modifier = Modifier.fillMaxWidth()) { Text("Open settings") }
                } else {
                    Action("Re-verify SIM") { vm.reverify() }
                }
            }
        }
    }
}

@Composable
fun SimCardItem(sim: Sim, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Phone,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(16.dp))
            Column {
                val type = if (sim.esim) "eSIM" else "SIM"
                Text("$type (Slot ${sim.slot + 1})", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(sim.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(sim.number.ifEmpty { "Number not stored on SIM" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun Page(step: Int, title: String, body: String, icon: ImageVector? = null, content: @Composable ColumnScope.() -> Unit) {
    val vm: BindViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (step > 0) {
            LinearProgressIndicator(
                progress = { step / 4f },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Text("Step $step of 4", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
        } else {
            Spacer(Modifier.height(32.dp))
        }

        if (icon != null) {
            val iconTint = if (vm.screen == Screen.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(40.dp),
                    tint = iconTint
                )
            }
            Spacer(Modifier.height(24.dp))
        }

        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(12.dp))

        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(32.dp))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            content()
        }

        if (vm.screen != Screen.ERROR && vm.message.isNotEmpty()) {
            Spacer(Modifier.height(24.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    vm.message,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@Composable
fun Action(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(56.dp),
        enabled = enabled,
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
