// No server API here: everything in core runs in plain unit tests.
dependencies {
    // Paper downloads it at startup (plugin.yml libraries).
    compileOnly("com.zaxxer:HikariCP:7.1.0")

    testImplementation("com.zaxxer:HikariCP:7.1.0")
    testImplementation("org.xerial:sqlite-jdbc:3.49.1.0")
    testImplementation("org.postgresql:postgresql:42.7.15")
    testImplementation("com.mysql:mysql-connector-j:9.2.0")
    testRuntimeOnly("org.slf4j:slf4j-nop:2.0.17")
}
