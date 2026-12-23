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

include(":spi:catalog-spi")
include(":extensions:catalog-common")
include(":extensions:gnap-protocol")
include(":extensions:catalog-identity")
include(":extensions:crawl-access")
include(":extensions:gnap-gate")
include(":extensions:participant-webhook")
include(":extensions:gnap-client")
include(":extensions:catalog-gui")
include(":launchers:federated-catalog")
