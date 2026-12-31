plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "cp.player.hiddenapi"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        minSdk = 24
    }
}
