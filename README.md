![cryptomator-android](cryptomator-android.png)

[![Mastodon](https://img.shields.io/mastodon/follow/176112?domain=mastodon.online&style=flat)](https://mastodon.online/@cryptomator)
[![Community](https://img.shields.io/badge/help-Community-orange.svg)](https://community.cryptomator.org)
[![Documentation](https://img.shields.io/badge/help-Docs-orange.svg)](https://docs.cryptomator.org)
[![Crowdin](https://badges.crowdin.net/cryptomator/localized.svg)](https://translate.cryptomator.org/)

Cryptomator offers multi-platform transparent client-side encryption of your files in the cloud.

Cryptomator for Android is currently available in the following  distribution channels:

1. [Using Google Play](https://play.google.com/store/apps/details?id=org.cryptomator)
2. [Using Cryptomator's Website](https://cryptomator.org/android/)
3. [Using Cryptomator's F-Droid Repository](https://cryptomator.org/android/)
4. [Using F-Droid's Main Repository](https://f-droid.org/en/packages/org.cryptomator.lite)
5. [Using Accrescent](https://accrescent.app/app/org.cryptomator)
6. Building from source using Gradle (instructions below)

## Building

### Dependencies

* Git
* JDK 21
* Gradle

### Run Git and Gradle

```
./gradlew assembleApkstoreDebug
```

Before connecting to Dropbox, OneDrive, SharePoint, pCloud or Box you have to provide valid API keys using environment variables:
For build type

* **release**: `DROPBOX_API_KEY`, `ONEDRIVE_API_KEY` and  `ONEDRIVE_API_REDIRCT_URI`, `ONEDRIVE_API_KEY_FREEMIUM` and  `ONEDRIVE_API_REDIRCT_URI_FREEMIUM`, `PCLOUD_CLIENT_ID`, `BOX_CLIENT_ID` and `BOX_CLIENT_SECRET`

SharePoint uses the same Microsoft app registrations as OneDrive (`ONEDRIVE_API_*`). Each registration additionally needs the delegated Microsoft Graph permission `Sites.ReadWrite.All`, because resolving a site and its document libraries is outside the scope of OneDrive's `Files.ReadWrite`.

The Box app additionally needs `boxsdk-<BOX_CLIENT_ID>://boxsdkoauth2redirect` as redirect URI.

Before connecting to Google Drive you have to create a new project in [Google Cloud Platform](https://console.cloud.google.com) with Google Drive API, credentials including Google Drive scopes (read, write, delete,..) and the fingerprint of the key you use to build the app.

### Experimental flavor (Proton Drive)

```
./gradlew assembleExperimentalDebug
```

The `experimental` flavor adds an experimental Proton Drive provider. It requires Android 10 (minSdk 29) and uses the application ID suffix `.experimental`, so it can be installed next to a regular Cryptomator build. It ships Proton's SDK and crypto libraries, which are GPL-3.0 according to their published POMs, and it is not part of any store build. OneDrive and Google Drive do not work in this flavor.

### Reproducible Build Cryptomator Lite

Use the Docker image to verify the build of the 'lite' flavor:

1. Clone this repository
2. Checkout the tag you want to build, e.g. 1.8.0
3. Build the image using `docker build -t cryptomator-android .` in the `buildsystem/` directory
4. Build Cryptomator using `docker run --rm -u $(id -u):$(id -g) -v $(pwd):/project -w /project cryptomator-android ./gradlew clean assembleLiteRelease` in the root of this folder
5. Compare the build APK with the release version, using e.g. `apksigcopier compare --unsigned apk1 apk2`

## Verify downloaded APK

The published APKs are signed using a certificate with the following SHA-256 fingerprint `f7c3ec3b0d588d3cb52983e9eb1a7421c93d4339a286398e71d7b651e8d8ecdd`

You can verify the fingerprint of the signing key used e.g. with `apksigner verify --print-certs Cryptomator.apk`, which should report

```
Signer #1 certificate DN: O=Skymatic, L=Bonn, ST=North Rhine-Westphalia, C=DE
Signer #1 certificate SHA-256 digest: f7c3ec3b0d588d3cb52983e9eb1a7421c93d4339a286398e71d7b651e8d8ecdd
Signer #1 certificate SHA-1 digest: fcc234014be39e980ebca5c477922f2312e80cdd
Signer #1 certificate MD5 digest: a34b0b5af30529bf5b096d0e00acefe2
```

## Contributing to Cryptomator for Android

Please read our [contribution guide](https://github.com/cryptomator/.github/blob/main/CONTRIBUTING.md), if you would like to report a bug, ask a question, translate the app or help us with coding.

Please make sure before creating a PR, to apply the code style by executing reformat code with optimize imports and rearrange code enabled. The best way to do this is to create a macro for it in android studio and set it to the save shortcut.

## Code of Conduct

Help us keep Cryptomator open and inclusive. Please read and follow our [Code of Conduct](https://github.com/cryptomator/.github/blob/main/CODE_OF_CONDUCT.md).

## License

This project is dual-licensed under the GPLv3 for FOSS projects as well as a commercial license for independent software vendors and resellers. If you want to modify this application under different conditions, feel free to contact our support team.
