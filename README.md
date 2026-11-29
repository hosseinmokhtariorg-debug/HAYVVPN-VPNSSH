# HAYV VPN

Native Android VPN client (Kotlin, Jetpack Compose, Material 3, Android `VpnService`, `hevtunnel`) paired with a self-hosted FastAPI + PostgreSQL SSH tunnel gateway backend.

## Project Structure

- `app/` — Native Android application (`applicationId = "com.hayv.vpn"`, bilingual Persian RTL / English LTR).
- `backend/` — Self-hosted Python FastAPI + PostgreSQL control plane and authenticated WebSocket-to-SSH gateway (`Dockerfile`, `docker-compose.yml`, `Caddyfile`, `tests/`).
- `.github/workflows/build-apk.yml` — GitHub Actions workflow to build `app-debug.apk` on `apk-build-test` pushes or manual dispatch.

## Backend Setup & Deployment

1. Create `backend/.env` from `backend/.env.example`:
   ```bash
   cp backend/.env.example backend/.env
   ```
2. Configure strong, persistent secrets in `backend/.env`:
   - `POSTGRES_PASSWORD`
   - `CREDENTIAL_ENCRYPTION_KEY` (Fernet key, e.g. generated via `cryptography.fernet.Fernet.generate_key()`)
   - `CLIENT_TOKEN_SECRET` (at least 16 characters)
   - `ADMIN_API_TOKEN` (at least 16 characters)
   - `CLIENT_ENROLLMENT_KEY` (at least 16 characters)
   - `HAYV_DOMAIN` (your HTTPS domain for Caddy TLS)
3. Start PostgreSQL, the FastAPI gateway, and Caddy:
   ```bash
   cd backend
   docker compose up -d --build
   ```
4. Run backend tests in a Python 3.12+ environment with backend dependencies installed:
   ```bash
   cd backend
   pip install -r requirements.txt
   pytest tests/test_api.py
   ```

## Building the Android APK

### Option A: GitHub Actions
Push to the `apk-build-test` branch or trigger **Build Debug APK** manually from the GitHub **Actions** tab. The workflow sets up JDK 17, Android SDK `platforms;android-36.1`, and `build-tools;36.0.0`, generates a local `debug.keystore` if missing, runs `./gradlew :app:assembleDebug --no-daemon`, and uploads `app/build/outputs/apk/debug/app-debug.apk` as the `hayv-vpn-debug-apk` artifact.

### Option B: Local Gradle Build
Requires JDK 17 and Android SDK (`platforms;android-36.1`, `build-tools;36.0.0`):
```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```
Output APK path: `app/build/outputs/apk/debug/app-debug.apk`.

## Client Enrollment Key & Security Notes

- **No enrollment secret packaged in the APK:** The Android client does not embed any shared enrollment key in `BuildConfig` or build outputs; `HAYV_CLIENT_ENROLLMENT_KEY` is excluded from Gradle `BuildConfig` generation and ignored by the Secrets plugin.
- **Manual entry & encrypted storage in app:** Enter the backend HTTPS URL and client enrollment key manually in **Settings -> Server Management** inside the Android app. The key is encrypted locally with Android Keystore (`SettingsDataStore`) before storage and sent only during device token registration (`X-App-Enrollment-Key`).
- **SSH host verification:** Add each SSH server with its SHA-256 host key fingerprint (`SHA256:...`) via the admin API/UI; the backend rejects unknown or mismatched SSH host keys and never sends SSH passwords or private keys to the Android client.
