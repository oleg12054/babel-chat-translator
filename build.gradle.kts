plugins {
    java
}

group = "dev.babel"
version = "0.1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
}

java {
    toolchain {
        // Paper 26.1+ требует Java 25.
        languageVersion = JavaLanguageVersion.of(25)
    }
}

dependencies {
    compileOnly("io.papermc.paper:paper-api:26.2.build.84-stable")

    // Тесты — про то, что не про Minecraft: угадывание языка по буквам и разбор
    // ответа движка. Оба места ошибаются молча (текст просто не переведётся или
    // переведётся в никуда), поэтому проверяются строками, а не сервером.
    testImplementation("io.papermc.paper:paper-api:26.2.build.84-stable")
    testImplementation("org.junit.jupiter:junit-jupiter:5.11.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        events("passed", "failed")
    }
}

tasks.processResources {
    filesMatching("plugin.yml") {
        expand("version" to project.version)
    }
}

tasks.jar {
    archiveFileName = "babel.jar"
}

// Тот же тестовый сервер, что у соседнего проекта, и по той же причине: копия
// jar-а руками — это когда «правка не сработала», а на самом деле не доехала.
val serverPlugins = layout.projectDirectory.dir("../server/plugins")

val install = tasks.register<Copy>("install") {
    description = "Copy the built jar into the local test server."
    group = "distribution"
    from(tasks.jar)
    into(serverPlugins)
    onlyIf { serverPlugins.asFile.isDirectory }
    doLast {
        logger.lifecycle("installed into ${serverPlugins.asFile} - RESTART the server")
    }
}

tasks.named("build") {
    finalizedBy(install)
}
