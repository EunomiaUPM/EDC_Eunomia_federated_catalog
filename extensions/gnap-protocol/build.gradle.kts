plugins {
    `java-library`
    `java-test-fixtures`
}

dependencies {
    api(libs.edc.core.spi) // Result, EdcHttpClient, jakarta.json
    api(libs.nimbus.jose.jwt) // JWK
    implementation(project(":extensions:catalog-common"))

    testFixturesApi(libs.edc.core.spi)
    testFixturesApi(libs.edc.core.lib) // EdcHttpClientImpl
    testFixturesImplementation(libs.mockito.core)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj)
}
