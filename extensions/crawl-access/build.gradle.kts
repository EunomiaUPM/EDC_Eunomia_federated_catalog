plugins {
    `java-library`
}

dependencies {
    api(project(":spi:catalog-spi"))
    api(libs.edc.control.plane.spi) // IdentityService, AudienceResolver, TargetNodeDirectory
    implementation(project(":extensions:gnap-protocol"))
    implementation(project(":extensions:catalog-common"))

    testImplementation(testFixtures(project(":extensions:gnap-protocol")))
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.jersey.common) // JAX-RS RuntimeDelegate for Response
    testImplementation(libs.assertj)
    testImplementation(libs.mockito.core)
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
