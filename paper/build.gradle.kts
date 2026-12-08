plugins {
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

repositories {
    maven("https://jitpack.io") { content { includeGroup("com.github.MilkBowl") } }
}

dependencies {
    // Oldest supported API: 1.21.8 has the dialogs used for amounts and confirmations.
    compileOnly("io.papermc.paper:paper-api:1.21.8-R0.1-SNAPSHOT")
    // Downloaded by Paper at startup (plugin.yml libraries). Paper ships the SQLite and MySQL drivers itself.
    compileOnly("com.zaxxer:HikariCP:7.1.0")
    // Optional: other plugins use our money through it.
    compileOnly("com.github.MilkBowl:VaultAPI:1.7.1") { isTransitive = false }
    implementation(project(":core"))
    testImplementation("io.papermc.paper:paper-api:1.21.8-R0.1-SNAPSHOT")
}

tasks {
    jar {
        archiveFileName = "BallastEconomy-Paper-${project.version}.jar"
        dependsOn(":core:classes")
        from(project(":core").the<SourceSetContainer>()["main"].output)
    }

    processResources {
        val props = mapOf("version" to project.version)
        inputs.properties(props)
        filesMatching("plugin.yml") {
            expand(props)
        }
    }

    runServer {
        minecraftVersion("1.21.8")
    }
}
