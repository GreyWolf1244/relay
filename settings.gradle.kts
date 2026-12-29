pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "Relay"
include(":app")
// Uplink (in-app updates), a copy of Daniel's shared library module (same as Ebb's)
include(":uplink")
// What the phone app and the watch app share: message protocol, PIN pairing, Wi-Fi + Data Layer transports
include(":link")
// The Wear OS companion app (same applicationId and signing key as :app, required by the Wearable Data Layer)
include(":wear")
