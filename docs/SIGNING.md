# Android APK signing for GitHub releases

The `Release` workflow (`.github/workflows/release.yml`) builds, signs and
publishes the Android APK when you push a tag like `v1.1.0`.

Android installs an update over an app only when both are signed with the same
key. The workflow therefore has no temporary-key fallback: without the secrets
below it fails.

## Which key

A local `./gradlew assembleRelease` with no `RELEASE_KEYSTORE` set and no
`android/app/release.keystore` file is signed with
the Android debug keystore, `~/.android/debug.keystore` (alias `androiddebugkey`,
store and key password `android`). To let releases install over such a build
without losing its settings, history and models, give CI that same file.

Compare an installed APK with the keystore:

```bash
adb shell pm path dev.sirbepy.sirsay      # then adb pull that path
apksigner verify --print-certs base.apk
keytool -list -v -keystore ~/.android/debug.keystore -storepass android
```

The two SHA-256 values must match.

**Back up the keystore.** Android tools create a new debug keystore when the file
is missing, and a new key cannot update the installed app.

The debug keystore also signs other debug builds made on the same machine, so a
leak from CI would affect those too.

A dedicated release key is the alternative. Switching to one means uninstalling
the app once.

## Add the repository secrets

PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME\.android\debug.keystore")) | gh secret set -R SirBepy/sirsay-android RELEASE_KEYSTORE_BASE64
gh secret set -R SirBepy/sirsay-android RELEASE_KEYSTORE_PASSWORD --body android
gh secret set -R SirBepy/sirsay-android RELEASE_KEY_ALIAS --body androiddebugkey
gh secret set -R SirBepy/sirsay-android RELEASE_KEY_PASSWORD --body android
```

The workflow assumes PKCS12. For a JKS keystore, set the repository variable
`RELEASE_KEYSTORE_TYPE` to `JKS`.

## Build a release

```bash
git tag v1.1.0
git push origin v1.1.0
```

Push that one tag. Never use `git push --tags`: a clone with the upstream remote
also holds upstream's old tags.

The workflow sets `versionName` from the tag and `versionCode` from the workflow
run number, then attaches `SirSay-<tag>.apk` to a GitHub Release. The in-app
update check offers a release only when its tag is higher than the installed
version (local builds are `1.0.0`).

A local build has `versionCode` 1, so Android refuses to install it over a
release with a higher number. Set `VERSION_CODE` when building to avoid that.
