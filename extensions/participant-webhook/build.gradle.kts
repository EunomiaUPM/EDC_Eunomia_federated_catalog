plugins {
    `java-library`
}

dependencies {
    api(libs.edc.control.plane.spi)
    api(libs.edc.core.spi)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.jersey.common) // JAX-RS RuntimeDelegate for Response
    testImplementation(libs.assertj)
    testImplementation(libs.mockito.core)

    // integration test: the real SQL directory of the BOM against PostgreSQL
    testImplementation(libs.edc.target.node.directory.sql)
    testImplementation(libs.edc.core.lib)
    testImplementation(libs.postgres)
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.postgres)
}

tasks.test {
    // PostgreSQL tests need Docker; run them with -PincludeIntegration
    if (!project.hasProperty("includeIntegration")) {
        useJUnitPlatform { excludeTags("integration") }
    }
}
