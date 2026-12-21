plugins {
    `java-library`
    application
    alias(libs.plugins.shadow)
}

dependencies {
    // base BOM, not the DCP one: ds-protocol agents take GNAP tokens, which :extensions:gnap-client provides as
    // IdentityService (plus the AudienceResolver and participant id function the DCP BOM would bring)
    runtimeOnly(libs.edc.bom.federatedcatalog.base)
    runtimeOnly(libs.edc.bom.federatedcatalog.sql)
    // missing from federatedcatalog-base-bom 1.0.0: without it the crawler fails with "No Transformer registered
    // that can handle class CatalogRequestMessage -> JsonObject" (the upstream e2e test adds it to its classpath)
    runtimeOnly(libs.edc.dsp.catalog.transform.v2025)
    // Vault for the webhook secret and the GNAP key and certificate (edc.feature.vault=hashicorp)
    runtimeOnly(libs.edc.vault.hashicorp)
    runtimeOnly(project(":extensions:participant-webhook"))
    runtimeOnly(project(":extensions:gnap-client"))
    runtimeOnly(project(":extensions:catalog-gui")) // web console at / (gui/ built into the jar)
}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}

tasks.shadowJar {
    // every BOM module ships its own META-INF/services/*: they must be merged, not overwritten
    mergeServiceFiles()
    archiveFileName.set("federated-catalog.jar")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}
