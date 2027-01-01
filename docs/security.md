# Security

This is a demo wallet. Money is synthetic and Ledger Forge is the system of record.
The notes below follow the OWASP MASVS groups and say what this app does today.

Release builds set `FLAG_SECURE` on the main window. That blanks screenshots, screen
capture and the Recents preview on every supported version (minSdk 26). Debug builds
leave the flag off so screenshot tests and README pictures still work. One function,
`hideBalancesFromCapture`, decides.

A send still asks for a biometric or the device screen lock before it is queued.

| Group | Status | Why |
|---|---|---|
| MASVS-STORAGE | partly | `allowBackup` is false. Backup and device-transfer rules exclude every local file. The Room database is not encrypted. |
| MASVS-CRYPTO | partly | Release traffic uses TLS. The app does not encrypt local data at rest. |
| MASVS-AUTH | partly | A transfer needs a biometric or the screen lock. There is no app login: the demo talks to a local Ledger Forge. |
| MASVS-NETWORK | done | Release forbids cleartext. A release build also refuses a ledger URL that is not `https://`. Debug allows cleartext only to `10.0.2.2` and `localhost`. |
| MASVS-PLATFORM | partly | Release `FLAG_SECURE` hides balances from capture and Recents. Debug does not. There is no extra WebView or exported component beyond the launcher activity. |
| MASVS-CODE | partly | Release builds run R8 and resource shrinking. CI checks that the ledger API and Room database survived. |
| MASVS-RESILIENCE | not done | No root detection, no tamper detection, no anti-debug. Out of scope for this demo. |
| MASVS-PRIVACY | partly | The demo holds synthetic names and balances only. Release capture protection keeps those balances out of Recents. There is no analytics SDK. |

Not protected: a rooted device can still read the unencrypted database, and a debug
build can still be screenshotted.
