plugins {
    alias(libs.plugins.mat.mcp.kotlin.jvm)
    application
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(libs.mat.mcp.server)
    implementation(libs.ktor.server.cio)
    implementation(libs.ktor.content.negotiation)
    implementation(libs.ktor.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

application { mainClass.set("com.samyaktechlabs.mat.mcp.MainKt") }

tasks.test {
    systemProperty("mat.mcp.classpath", sourceSets.main.get().runtimeClasspath.asPath)
}

version = "0.5.0"

distributions {
    main {
        contents {
            from("README.md")
            from("examples") { into("examples") }
            from("docs/CURRENT_CAPABILITIES.md") { into("docs") }
        }
    }
}

// Explicit source allowlist excludes caches, private environment/config and build output.
tasks.register<Zip>("sourceZip") {
    archiveClassifier.set("source")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    into("${project.name}-${project.version}-source") {
        from(projectDir) {
            include("src/**", "gradle/**", "examples/**", "docs/**", "gradlew", "gradlew.bat", "run.sh", "build.gradle.kts", "settings.gradle.kts", "README.md", "AGENTS.md", ".gitignore", "Dockerfile", ".dockerignore", "render.yaml", ".github/workflows/**")
        }
    }
}
