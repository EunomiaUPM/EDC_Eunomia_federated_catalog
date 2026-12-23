plugins {
    `java-library`
}

dependencies {
    api(project(":spi:catalog-spi"))
    api(project(":extensions:gnap-protocol")) // GnapClient, provided to crawl-access
    implementation(project(":extensions:catalog-common"))
    implementation(libs.edc.jetty.core) // JettyService connector callback
    implementation(libs.jetty.server) // request customizer before Jersey

    testImplementation(testFixtures(project(":extensions:gnap-protocol")))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.jersey.common) // JAX-RS RuntimeDelegate for Response
    testImplementation(libs.assertj)
    testImplementation(libs.mockito.core)
}
