plugins {
    `java-library`
}

dependencies {
    api(libs.edc.core.spi) // jakarta.json, TransactionContext
    api(libs.edc.core.lib) // QueryExecutor, DataSourceRegistry

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.assertj)
}
