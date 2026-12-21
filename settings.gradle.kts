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
include(":extensions:catalog-gui")
include(":launchers:federated-catalog")
