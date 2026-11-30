plugins {
    java
    id("com.gradleup.shadow") version "9.6.1"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

val minecraftVersion = "1.21.4"
val relocationBase = "dev.ninetwofive.claimmertp.libs"

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(21))
}

/**
 * NineTwoFiveBanking's public API, copied from NineTwoFiveBanking 1.0.0 (api module, commit 96f6eaf) into
 * src/bankingApi because it is not on a Maven repository. The plugin compiles against it for RTP costs; the
 * installed NineTwoFiveBanking jar provides the classes at runtime, so it is never shaded.
 */
val bankingApi: SourceSet = sourceSets.create("bankingApi")

dependencies {
    // Server API: provided at runtime by Paper / Purpur / Folia. Includes Adventure + MiniMessage natively.
    compileOnly("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")

    // Optional soft-dependencies, resolved from the running server.
    // ClaimMe: only the public dev.ninetwofive.claimme.api package may be used.
    compileOnly("com.github.NineTwoFiveDev:ClaimMe:V1.1.0:thin") {
        isTransitive = false
    }
    compileOnly(bankingApi.output)
    "bankingApiCompileOnly"("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    "bankingApiCompileOnly"("org.jetbrains:annotations:26.0.2")
    compileOnly("me.clip:placeholderapi:2.11.6")

    // Shaded + relocated.
    implementation("dev.dejvokep:boosted-yaml:1.3.8")

    testImplementation("io.papermc.paper:paper-api:$minecraftVersion-R0.1-SNAPSHOT")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(21)
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Xlint:-processing", "-Xlint:-serial", "-parameters"))
    }

    test {
        useJUnitPlatform()
    }

    processResources {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filteringCharset = "UTF-8"
        filesMatching("plugin.yml") { expand(props) }
    }

    jar {
        // The shaded jar is the only distributable artifact.
        enabled = false
    }

    shadowJar {
        archiveClassifier.set("")
        relocate("dev.dejvokep.boostedyaml", "$relocationBase.boostedyaml")
        // BoostedYAML bundles SnakeYAML Engine; relocate it so we never clash with other plugins.
        relocate("org.snakeyaml.engine", "$relocationBase.snakeyaml")
        mergeServiceFiles()
        exclude("META-INF/maven/**", "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")
    }

    assemble {
        dependsOn(shadowJar)
    }

    runServer {
        minecraftVersion(minecraftVersion)
    }
}

// `./gradlew runFolia` spins up a local Folia server with the plugin installed.
runPaper.folia.registerTask()
