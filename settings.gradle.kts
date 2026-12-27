pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "XiangMealPlanner"
include(":app")

// TEMP-DIAG: 把构建失败原因打成 GitHub annotation（CI 日志不可读时定位用，定位后删除）
gradle.buildFinished {
    var cause: Throwable? = buildResult.failure
    var depth = 0
    while (cause != null && depth < 8) {
        val msg = (cause.message ?: "").replace("\n", " | ").take(1200)
        println("::error::DIAG[" + depth + "] " + cause.javaClass.name + ": " + msg)
        cause = cause.cause
        depth++
    }
}
