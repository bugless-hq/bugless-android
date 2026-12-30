<p>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset=".github/assets/bugless-lockup-white.svg">
    <img src=".github/assets/bugless-lockup-black.svg" alt="Bugless" width="240">
  </picture>
</p>

# Bugless Android SDK

Add in-app bug reporting to an Android app with optional screenshots, app logs, and OkHttp diagnostics.

## Receipt handling in the 0.2.1 candidate

Success requires HTTP 201 and a valid report number from Bugless. After a lost or unreadable response, tap Send again on the same open sheet. An unchanged submission reuses its original request ID, diagnostics and screenshot. Editing the submitted fields or replacing the image starts a new upload. After seven days, check for the original report before sending a new one. Closing or recreating the sheet discards the pending request. Each direct call to `uploadBugReport` starts a new upload.

The instructions below refer to the published v0.2.0 release. To test this candidate locally, include this checkout and request `com.bugless:bugless:0.2.1`.

## Add the SDK from source

The SDK supports Android API 21 and later. Its standalone build uses Android SDK 34, Android Build Tools 35.0.0, AGP 8.9.2, and the included Gradle 8.11.1 wrapper. Use JDK 17 or a compatible Gradle runtime. [AGP compatibility](https://developer.android.com/build/releases/agp-8-9-0-release-notes)

Clone the versioned release beside your app's Gradle project.

```sh
git clone --branch v0.2.0 --depth 1 https://github.com/bugless-hq/bugless-android.git
```

Add the SDK checkout to your app project's `settings.gradle.kts`. Adjust the relative path for your workspace.

```kotlin
includeBuild("../bugless-android")
```

Add the SDK to the app module's `build.gradle.kts`.

```kotlin
dependencies {
    implementation("com.bugless:bugless:0.2.0")
}
```

The included build supplies the version pinned by the Git tag and resolves the library's dependencies. Make Google Maven and Maven Central available in the host build, enable AndroidX with `android.useAndroidX=true`, and run the app's usual Gradle build. The source checkout is available on the [GitHub release](https://github.com/bugless-hq/bugless-android/releases/tag/v0.2.0).

## Add the prebuilt Android library

Download and extract `bugless-android-0.2.0-maven.zip` from the [GitHub release](https://github.com/bugless-hq/bugless-android/releases/tag/v0.2.0). It contains the AAR, sources, and dependency metadata. Add its extracted `maven` directory to the app project's repositories.

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven {
            url = uri("../bugless-android-0.2.0-maven/maven")
            content { includeGroup("com.bugless") }
        }
    }
}
```

Use `implementation("com.bugless:bugless:0.2.0")` in the app module. Omit the source `includeBuild` when using the prebuilt library.

## Upgrade from 0.1.0

Replace the previous Gradle dependency and included checkout with one of the installation options above. Update Kotlin imports to `com.bugless` and any direct references to SDK resources to their `bugless_` names. Use the same token and report trigger configuration. Existing trigger preferences carry over for the same app installation.

## Configure and open the report form

```kotlin
import com.bugless.BugReporter
import com.bugless.LogLevel

// In application startup.
BugReporter.init(sdkToken = "<project SDK token>")
BugReporter.setUserAttributes(mapOf("user_handle" to "example_user"))
BugReporter.log("Opened account settings", LogLevel.INFO)

// In a foreground Activity, from your Report a bug button's click listener.
BugReporter.showReportDialog(this)
```

The SDK selects its ingestion endpoint internally. The project SDK token is the only required configuration value. The sheet starts with three categories. After selecting one, the reporter can enter an optional email, a description up to 2,500 characters, and one screenshot. An error alert leaves the draft and screenshot in place for retry. A successful submission shows an acknowledgment that the reporter dismisses with **Understood**.

On Android API 26 and later, `BugReporter.showReportDialog(activity)` attempts to capture the foreground app window before opening the sheet. The SDK skips automatic capture for secure windows, unavailable windows, and older Android versions. The preview stays in memory. To provide an image yourself, pass a readable `content://` URI to `BugReporter.showReportDialog(activity, screenshot = imageContentUri)`. Pass `screenshot = null` explicitly to opt out of automatic capture. The reporter can remove the preview or choose a different image through the Android system picker. The SDK only uploads the image attached when the reporter taps **Send**.

For a custom form, the existing suspend function `BugReporter.uploadBugReport(title, description, email, screenshot)` keeps its `Result<Unit>` return and submits the bug category. Its optional title is prepended to the description within the 2,500-character combined limit. A rejected submission can return a `ReportSubmissionException` with a safe message, HTTP status, and recognized server error code.

The SDK binds an open report form to the project session active when it opens. After a token change or application process restart, close and reopen a restored form before submitting. If your app owns a custom form, clear its draft when changing SDK tokens.

## Enable an automatic report trigger

During application startup on the main thread, pass the application and one trigger:

```kotlin
import com.bugless.ReportTrigger

BugReporter.init(application, "<project SDK token>", ReportTrigger.SHAKE)
```

`SHAKE` uses the foreground activity's accelerometer when available. `SCREENSHOT` listens for the Android 14 or later screenshot callback. The SDK declares the normal screenshot detection permission, skips secure windows, and opens without attaching the captured image. `MANUAL` and the token-only initializer support manual entry.

The report selector includes a switch for a supported automatic trigger. Each mode starts enabled and retains its own preference. A host can always open the selector with `showReportDialog(activity)`. Call `stopAutomaticReporting()` on the main thread to stop automatic reporting while keeping the saved preferences.

## Add optional diagnostics

```kotlin
import com.bugless.NetworkLogger
import okhttp3.OkHttpClient

val client = OkHttpClient.Builder()
    .addInterceptor(NetworkLogger())
    .build()
```

Network capture retains up to 100 entries with method, origin, status, elapsed time, and a generic transport failure. The SDK omits credentials embedded in URLs, paths, query strings, fragments, headers, and bodies. App logging retains up to 100 entries. Credential-bearing app diagnostics are redacted, and messages longer than 2,048 characters are replaced by a notice. Custom attributes are limited to 50 entries with keys of up to 128 characters, and credential keys are discarded. Supply only app diagnostics and attributes that are safe to share with your project. Retained diagnostics are included when a report is submitted and cleared when the SDK token changes to another project's token.

## Verify locally

With `ANDROID_HOME` pointing at the SDK, run `./gradlew test` and `./gradlew build`. With an emulator or device connected, run `./gradlew connectedDebugAndroidTest` to exercise the report form. Local transport tests use synthetic requests and MockWebServer.

## License

[MIT](LICENSE)
