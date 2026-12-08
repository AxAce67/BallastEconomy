dependencies {
    compileOnly("com.velocitypowered:velocity-api:3.4.0")
    annotationProcessor("com.velocitypowered:velocity-api:3.4.0")
    implementation(project(":core"))
}

// The version, as a constant the @Plugin annotation can use.
val generateBuildInfo by tasks.registering(Copy::class) {
    val props = mapOf("version" to project.version.toString())
    inputs.properties(props)
    from("src/main/templates")
    into(layout.buildDirectory.dir("generated/sources/templates"))
    expand(props)
}
sourceSets["main"].java.srcDir(generateBuildInfo.map { it.destinationDir })

tasks {
    jar {
        archiveFileName = "BallastEconomy-Velocity-${project.version}.jar"
        dependsOn(":core:classes")
        from(project(":core").the<SourceSetContainer>()["main"].output)
    }
}
