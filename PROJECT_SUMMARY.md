# SIM Binding Demo - Project Summary

## Overview
This project is a standalone proof-of-concept (PoC) Android application demonstrating **SIM Binding**. SIM Binding is a high-security mechanism frequently used by banking and financial applications to lock a user's account to a specific physical device and SIM card.

Since there is no backend involved in this demo, the app acts as its own server—it generates an OTP, sends it via SMS using the selected SIM, and auto-verifies it when received. 

## Key Features
* **Zero-Touch OTP Verification:** Integrates the **SMS Retriever API** from Google Play Services. The app generates a cryptographically signed SMS (using a unique 11-character app hash) and automatically intercepts it to verify the OTP without requiring the user to type anything or requesting broad `READ_SMS` permissions.
* **Hardware-Level Security:** Creates an asymmetric cryptographic key pair using the Android Keystore (`DeviceKey`). This ensures the binding is mathematically tied to the specific hardware and cannot be spoofed or transferred.
* **Real-time SIM Monitoring:** Actively listens to `SubscriptionManager.OnSubscriptionsChangedListener`. If the bound SIM is ejected, swapped, disabled, or moved to a different slot, the app instantly detects this and kicks the user back to the verification screen.
* **Modern UI/UX:** Built entirely with **Jetpack Compose**. It features a responsive layout, beautiful state-driven animations (`AnimatedContent`), full Light/Dark mode support, and clear Material 3 design paradigms.

## Technical Architecture

### Core Components
1. **`MainActivity.kt`**
   * Hosts the Jetpack Compose UI.
   * Manages the theming (`SimBindingTheme`) and the Animated transitions between screens.
   * Requests runtime permissions (`READ_PHONE_STATE`, `SEND_SMS`, `READ_PHONE_NUMBERS`).

2. **`BindViewModel.kt`**
   * The core brain of the app (extends `AndroidViewModel`).
   * Manages the State (`Screen` enum: `WELCOME`, `PERMISSIONS`, `PICK_SIM`, `NUMBER`, `SENDING`, `OTP`, `DASHBOARD`, `ERROR`).
   * Handles the OTP generation, triggering the SMS send, and starting the `SmsRetriever` client.
   * Verifies the OTP, provisions the `DeviceKey`, and saves the bound SIM's `subscriptionId` in `SharedPreferences`.

3. **`Sim.kt`**
   * Contains the `Sim` data class representing physical/eSIMs.
   * Exposes a `Sims` object with utility functions to query `SubscriptionManager` for active SIMs.
   * Contains the `sendSms` suspend function which uses `SmsManager` and a `BroadcastReceiver` to handle the asynchronous SMS sending process and report errors (e.g., Airplane mode).

4. **`AppSignatureHelper.kt`**
   * A utility class that programmatically computes the 11-character hash of the app's signing certificate.
   * This hash is appended to the OTP SMS so the Google Play Services SMS Retriever API knows to route the incoming SMS exclusively to this app.

## Recent Upgrades (Implementation History)
* **Auto OTP Reading:** Replaced manual OTP entry with Google's SMS Retriever API for a seamless user experience.
* **UI Overhaul:** Upgraded the UI from basic Compose layouts to a polished Material 3 design, including custom styling, grammatical improvements, icons, and smooth slide-in/slide-out animations.

## Test Cases Validated
- [x] Eject or disable the bound SIM -> Forces Re-verification.
- [x] Put a different SIM in that slot -> Forces Re-verification.
- [x] Move the bound SIM to the other slot -> Forces Re-verification.
- [x] Remove the other (unbound) SIM -> Stays bound.
- [x] Turn off phone permission -> Prompts for permission.
- [x] Close and reopen the app -> Returns directly to Dashboard.
