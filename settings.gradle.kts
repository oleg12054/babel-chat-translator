plugins {
    // Как и у соседнего проекта: Gradle сам достанет JDK 25, чтобы сборка не
    // зависела от того, что стоит на конкретной машине.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

// Отдельная сборка целиком: этот проект НЕ модуль pixelmon-test и никогда им не
// станет. Общего у них ровно одно — папка server/plugins, куда оба кладут свой
// jar, и то лишь потому, что тестовый сервер один.
rootProject.name = "babel"
