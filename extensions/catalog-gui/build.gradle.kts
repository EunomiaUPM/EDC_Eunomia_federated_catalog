plugins {
    `java-library`
}

dependencies {
    api(libs.edc.core.spi)
    implementation(project(":spi:catalog-spi")) // what the console shows

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.jersey.common) // JAX-RS RuntimeDelegate for Response
    testImplementation(libs.assertj)
    testImplementation(libs.mockito.core)
}

// The React console (gui/, `npm run build`) goes into the jar under catalog-gui/. Without a build the jar has no
// console and the context answers that it is missing; -PguiDist=<dir> takes it from elsewhere.
val guiDist = providers.gradleProperty("guiDist").map { file(it) }.orElse(rootProject.layout.projectDirectory.dir("gui/dist").asFile)

tasks.processResources {
    from(guiDist) { into("catalog-gui") }
    inputs.dir(guiDist).optional().withPropertyName("guiDist")
}
