rootProject.name = "heimdall-federated-catalog"

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include(":extensions:participant-webhook")
include(":extensions:gnap-client")
include(":launchers:federated-catalog")
