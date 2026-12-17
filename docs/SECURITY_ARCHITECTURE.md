# KapiArt security architecture and mobile-only runtime

Status: **baseline hardening only**. This document deliberately separates protections implemented in code from infrastructure that has not yet been provisioned.

## Target architecture

- **Android app:** owns the editing experience. The canonical editor assets are packaged in the APK and loaded through AndroidX WebViewAssetLoader at `https://appassets.androidplatform.net/assets/web/`. The document, image processing, history, design library and recovery remain local to the device.
- **KapiArt web portal:** should contain account sign-in, device management and licence/identity recognition only. It must not serve the editor, Canvas runtime, editing modules, templates or user artwork.
- **Licence service:** validates accounts and device entitlements. It is a server-side service, not JavaScript embedded in the app.
- **Repository:** must be private before source confidentiality can be claimed. The repository is currently public, so any visitor can clone the source and its history. A password added to the APK or repository cannot undo this exposure.

## Security facts and limitations

1. A public repository exposes its source. Client-side password checks, obfuscation, a startup command or an APK-internal secret are not effective access-control boundaries.
2. A private repository limits who can clone future source, but it does not prevent reverse engineering of an APK already distributed to a person.
3. The WebView editor already runs locally from packaged APK assets. Android does not need to download the editor from a public website to edit projects.
4. The web deployment workflow currently requires the repository variable `ENABLE_GITHUB_PAGES_DEPLOY=true`; the latest inspected deployment run skipped deployment. Keep it disabled until an authentication-only portal exists.
5. Do not add a master password, API secret, signing private key, database credential or HMAC signing secret to JavaScript, Kotlin, the APK, or tracked configuration.

## Licence design to implement after the owner provisions an API

1. The native Android entry point displays the KapiArt sign-in/device activation screen before constructing the editor WebView.
2. Credentials are sent only over HTTPS to a dedicated licence API. Passwords are stored server-side using a modern password hash, with rate limits, abuse logging and account recovery.
3. The service issues short-lived, asymmetric-signed entitlement tokens after validating the account and device. The signing private key stays on the server. The APK contains only the public verification key.
4. Android verifies token signature, audience, app identity, device binding and expiry before unlocking the local editor. Persist refresh credentials/tokens using Android Keystore-backed encryption.
5. Offline editing uses a bounded, signed grace period. A first activation requires connectivity. Revocation takes effect at the next online validation. The grace period and device limit must be chosen by the owner before production.
6. Play Integrity may be used as an additional risk signal, not as a replacement for authentication, source confidentiality or server-side licence checks.
7. The portal exposes account sign-in, activation status, device list and device revocation. It does not contain the editor.

## Implemented in this baseline branch

- Restricts Android WebView navigation to the packaged editor origin and path.
- Blocks non-packaged WebView subresources by default; a future licence API must be explicitly allowlisted as a separate HTTPS origin.
- Disables automatic JavaScript window creation and multiple WebView windows.
- Disables WebView debugging in all builds.
- Enables Safe Browsing on supported Android versions and disables mixed content.
- Disables Android app backup and cleartext network traffic.
- Adds JVM tests for trusted asset URL parsing and traversal/lookalike-host rejection.

These protections reduce WebView exposure. They do **not** yet authenticate a user, issue a licence, prevent a person from cloning this public repository, or prevent reverse engineering of a distributed APK. Android CI now skips uploading its installable APK artifact while the repository remains public.

## Owner actions required before claiming anti-copy protection

1. Change `jonhararagi/animeart` from public to private in GitHub Settings → General → Danger Zone → Change repository visibility. This action is not performed by this branch.
2. Review collaborator access and remove unneeded tokens, deploy keys and GitHub Actions secrets. Rotate any credential that was ever committed; deleting it from the latest tree is not sufficient.
3. Provision a licence API/domain and server-side database/secrets. No API URL, account database, signing key or owner bootstrap credential is present in this repository, so the application must not pretend that a production login gate is active.
4. Decide account policy: email/password vs. passkey, allowed devices per licence, recovery process, and offline grace period.
5. Keep the editor out of public web deployments and downloadable Web CI artifacts. Once the service exists, implement the native gate and signature verification, then deploy only the authentication-only portal.
6. Configure a stable Android release signing key in private GitHub Actions secrets. The currently inspected main APK uses an ephemeral debug signing certificate and is not a production release.

## Repository governance

The inspected `main` branch was not protected. Enable required pull-request review/status checks before integrating security-sensitive code. Keep credentials out of workflow logs and artifacts.
