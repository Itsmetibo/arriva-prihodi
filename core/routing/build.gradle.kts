plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin {
    jvmToolchain(21)
}

// Separate `cli` source set keeps `sqlite-jdbc` completely off `:core:routing`'s main
// `runtimeClasspath` so `:app` never inherits desktop sqlite-jdbc native binaries.
val cliSourceSet = sourceSets.create("cli") {
    compileClasspath += sourceSets["main"].output
    runtimeClasspath += sourceSets["main"].output
}

configurations.named("cliImplementation") {
    extendsFrom(configurations.implementation.get())
}
configurations.named("cliRuntimeOnly") {
    extendsFrom(configurations.runtimeOnly.get())
}

dependencies {
    api(project(":core:model"))
    implementation(libs.kotlinx.serialization.json)

    add("cliImplementation", libs.sqlite.jdbc)

    testImplementation(cliSourceSet.output)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    testRuntimeOnly(libs.sqlite.jdbc)
}

application {
    mainClass.set("app.odhod.core.routing.cli.RoutingCliKt")
    applicationName = "routing"
}

val cliJar = tasks.register<Jar>("cliJar") {
    archiveClassifier.set("cli")
    from(cliSourceSet.output)
}

tasks.named<JavaExec>("run") {
    workingDir = rootProject.projectDir
    classpath = cliSourceSet.runtimeClasspath
}

tasks.named<CreateStartScripts>("startScripts") {
    classpath = files(tasks.named("jar"), cliJar, configurations.named("cliRuntimeClasspath"))
}

distributions {
    main {
        contents {
            duplicatesStrategy = DuplicatesStrategy.EXCLUDE
            from(cliJar) {
                into("lib")
            }
            from(configurations.named("cliRuntimeClasspath")) {
                into("lib")
            }
        }
    }
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("benchmark")
    }
}

tasks.register<Test>("benchmarkTest") {
    description = "Runs the JVM routing benchmark against the real compiled odhod.db."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("benchmark")
    }
    outputs.upToDateWhen { false }
    testLogging {
        showStandardStreams = true
        events("passed", "skipped", "failed")
    }
}
