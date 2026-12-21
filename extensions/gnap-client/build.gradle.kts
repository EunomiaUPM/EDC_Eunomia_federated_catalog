plugins {
    `java-library`
}

dependencies {
    api(libs.edc.control.plane.spi)
    api(libs.edc.core.spi)
    implementation(libs.edc.core.lib) // AbstractSqlStore, QueryExecutor, SqlPersistenceFeature
    implementation(project(":extensions:participant-webhook")) // ParticipantLifecycleListener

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
