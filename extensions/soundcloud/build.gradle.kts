extension { name = "extensions/soundcloud.mpe" }

android {
    namespace = "nl.johninnl.soundcloud"
    defaultConfig { minSdk = 32 }
}

dependencies {
    // Compile-only stubs of the app's TrackMenuItem (stubs/src) and obfuscated OkHttp API
    // (stubs/okhttp-src). They must stay compileOnly: the real classes live in the patched APK
    // and must never be packaged into the extension.
    compileOnly(files("stubs/soundcloud-app-stubs.jar", "stubs/soundcloud-okhttp-stubs.jar"))
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib:2.2.10")
    // Pure-Java LAME MP3 encoder (LGPL-2.1+) for offline Audio Lab MP3 export (128..320 kbps CBR).
    implementation("de.sciss:jump3r:1.0.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlin:kotlin-stdlib:2.2.10")
}

configurations.matching { it.name == "releaseRuntimeClasspath" || it.name == "debugRuntimeClasspath" }
    .configureEach { exclude(group = "org.jetbrains.kotlin") }
