plugins {
    `java-library`
    application
    alias(libs.plugins.shadow)
}

dependencies {
    // base BOM, not the DCP one: ds-protocol agents take GNAP tokens, which :extensions:crawl-access provides as
    // IdentityService (plus the AudienceResolver and participant id function the DCP BOM would bring)
    runtimeOnly(libs.edc.bom.federatedcatalog.base)
    runtimeOnly(libs.edc.bom.federatedcatalog.sql)
    // missing from federatedcatalog-base-bom 1.0.0: without it the crawler fails with "No Transformer registered
    // that can handle class CatalogRequestMessage -> JsonObject" (the upstream e2e test adds it to its classpath)
    runtimeOnly(libs.edc.dsp.catalog.transform.v2025)
    // Vault for the GNAP key and certificate (edc.feature.vault=hashicorp)
    runtimeOnly(libs.edc.vault.hashicorp)
    runtimeOnly(project(":extensions:catalog-identity")) // the catalog's DID, credentials and public web context
    runtimeOnly(project(":extensions:crawl-access")) // grants the catalog asks agents for (G2)
    runtimeOnly(project(":extensions:gnap-gate")) // grants agents ask the catalog for (G1, G3)
    runtimeOnly(project(":extensions:participant-registry")) // who is in the catalog
    runtimeOnly(project(":extensions:catalog-gui")) // web console, off by default (gui/ built into the jar)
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
