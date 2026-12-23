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

// contracts between the extensions
include(":spi:catalog-spi")
// libraries, no extensions in them
include(":extensions:catalog-common")
include(":extensions:gnap-protocol")
// extensions
include(":extensions:catalog-identity")
include(":extensions:crawl-access")
include(":extensions:gnap-gate")
include(":extensions:participant-registry")
include(":extensions:catalog-gui")

include(":launchers:federated-catalog")
