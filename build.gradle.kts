import java.util.Base64

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.google.devtools.ksp) apply false
  alias(libs.plugins.secrets) apply false
  alias(libs.plugins.google.services) apply false
}

// Ensure local/exported builds never fail due to a missing gitignored debug.keystore.
// Never modifies an existing debug.keystore or debug.keystore.base64.
gradle.projectsLoaded {
  val debugKeystore = file("${rootDir}/debug.keystore")
  val encodedKeystore = file("${rootDir}/debug.keystore.base64")
  if (!debugKeystore.exists()) {
    if (encodedKeystore.exists()) {
      val bytes = Base64.getMimeDecoder().decode(encodedKeystore.readText())
      debugKeystore.writeBytes(bytes)
    } else {
      val keytool = System.getProperty("java.home") + "/bin/keytool"
      ProcessBuilder(
        keytool,
        "-genkeypair",
        "-noprompt",
        "-keystore",
        debugKeystore.absolutePath,
        "-storepass",
        "android",
        "-alias",
        "androiddebugkey",
        "-keypass",
        "android",
        "-keyalg",
        "RSA",
        "-keysize",
        "2048",
        "-validity",
        "10000",
        "-dname",
        "CN=Android Debug,O=Android,C=US",
      )
        .inheritIO()
        .start()
        .waitFor()
    }
  }
}
