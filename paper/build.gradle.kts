plugins {
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    maven("https://jitpack.io") { content { includeGroup("com.github.MilkBowl") } }
    maven("https://repo.bluecolored.de/releases") { content { includeGroup("de.bluecolored") } }
    maven("https://repo.extendedclip.com/releases/") { content { includeGroup("me.clip") } }
}

// FeatherMap's API, copied from github.com/AxAce67/FeatherMap: only to compile against, never put in the jar.
val feathermapApi: SourceSet by sourceSets.creating

// What only newer servers have: dialogs. The rest is compiled against the oldest one, so nothing newer is used by accident.
val newer: SourceSet by sourceSets.creating

dependencies {
    "feathermapApiCompileOnly"("io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT")
    compileOnly(feathermapApi.output)
    // Oldest supported API.
    compileOnly("io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT")
    // Downloaded by Paper at startup (plugin.yml libraries). Paper ships the SQLite and MySQL drivers itself.
    compileOnly("com.zaxxer:HikariCP:7.1.0")
    // Optional: other plugins use our money through it.
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }
    compileOnly("de.bluecolored:bluemap-api:2.7.3")
    compileOnly("me.clip:placeholderapi:2.11.6") { isTransitive = false }
    compileOnly("redis.clients:jedis:5.2.0")
    implementation(project(":core"))
    testImplementation("io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT")
    "newerCompileOnly"("io.papermc.paper:paper-api:1.21.8-R0.1-SNAPSHOT")
    "newerCompileOnly"(sourceSets.main.get().output)
}

tasks {
    jar {
        archiveFileName = "BallastEconomy-Paper-${project.version}.jar"
        dependsOn(":core:classes")
        from(project(":core").the<SourceSetContainer>()["main"].output)
        from(newer.output)
    }

    processResources {
        val props = mapOf("version" to project.version)
        inputs.properties(props)
        filesMatching("plugin.yml") {
            expand(props)
        }
    }

    runServer {
        minecraftVersion("1.21.1")
    }
}
