MoGram Lite — build signing and API credentials

PRIVATE FILES INCLUDED
- TMessagesProj/config/exteraGram.jks: private Android release-signing keystore.
- API_KEYS: the Gradle properties file loaded from the project root. It supplies signing values and app/API configuration.
- BUILD_SIGNING_CREDENTIALS.txt: a readable backup listing each value and what it is used for. Values in this file are plaintext by request.
- TMessagesProj/config/exteraGram-cert.pem: public certificate corresponding to the release keystore. This certificate is safe to use for signature verification; it cannot sign an APK by itself.

SIGNING FIELDS
- SIGNING_KEY_STORE_PASSWORD: password that opens exteraGram.jks.
- SIGNING_KEY_ALIAS: alias of the release key inside the keystore.
- SIGNING_KEY_PASSWORD: password for that private key.
- APP_ID and APP_HASH: Telegram app API credentials used by this build.
- MAPS_V2_API: map API key used by the app build.

BUILD SETUP
Keep API_KEYS at the repository root and keep exteraGram.jks at TMessagesProj/config/exteraGram.jks. Gradle reads the signing fields from API_KEYS and uses the keystore for the release APK. The local.properties file is not included because it contains a machine-specific Android SDK path; set sdk.dir for the machine building the project.

From the repository root, the ARM64 release task is:
./gradlew :TMessagesProj:assembleLiteArm64Release --no-daemon

SECURITY WARNING
The archive now contains the private signing keystore and plaintext passwords/API keys. Anyone who obtains it can use the signing identity to produce APKs that appear signed by the same release key. Do not upload this ZIP publicly or send it to anyone who should not be allowed to sign MoGram Lite updates. Keep a separate secure backup. If the signing key is exposed, treat it as compromised; replacing it may prevent in-place updates for users who installed builds signed with the old key.
