plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.ktor)
}

group = "com.naslabs.yardscape"
version = "1.0.0"
application {
    mainClass = "com.naslabs.yardscape.ApplicationKt"
}

dependencies {
    api(projects.core)
    implementation(libs.logback)
    implementation("org.flywaydb:flyway-core:11.15.0")
    runtimeOnly("org.flywaydb:flyway-database-postgresql:11.15.0")
    runtimeOnly("org.postgresql:postgresql:42.7.15")
    implementation(libs.ktor.serverCore)
    implementation(libs.ktor.serverNetty)
    testImplementation(libs.ktor.serverTestHost)
    testImplementation(libs.kotlin.testJunit)
}

// Inherits YARDSCAPE_DB_* from the developer environment; never stores credentials in Gradle.
tasks.register<JavaExec>("migrateDatabase") {
    group = "database"
    description = "Run Flyway migrations against the configured local PostgreSQL database"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "com.naslabs.yardscape.DatabaseRuntimeKt"
}
