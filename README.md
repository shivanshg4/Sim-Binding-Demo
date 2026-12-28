# SIM Binding Demo (no backend)
Journey: Welcome, Permissions, Choose SIM, Test number, OTP, Dashboard.
Use a real phone. SEND_SMS needs Google Play approval before release.

## Test cases (on the Dashboard)
| Do this | Expect |
|---|---|
| Eject or disable the bound SIM | Verify again |
| Put a different SIM in that slot | Verify again |
| Move the bound SIM to the other slot | Verify again |
| Remove the other SIM | Stays bound |
| Turn off phone permission | Asks for permission |
| Close and reopen the app | Dashboard |
| Airplane mode while sending | Error, retry |

The app creates and checks the OTP itself, so this does not prove the number belongs to the SIM.
