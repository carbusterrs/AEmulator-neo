pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // OneAEmu style, 2026-12-24: the One UI (SESL) libraries by tribalfs are published only on GitHub
        // Packages, which needs a token with read:packages even for public packages. Give it as
        // gpr.user / gpr.key in ~/.gradle/gradle.properties or as GITHUB_ACTOR / GITHUB_TOKEN in the
        // environment (in GitHub Actions: permissions packages: read and those two env vars on the
        // build step); see docs/oneaemu-style.md.
        val gprUser = providers.gradleProperty("gpr.user").orElse(providers.environmentVariable("GITHUB_ACTOR")).orNull
        val gprKey = providers.gradleProperty("gpr.key").orElse(providers.environmentVariable("GITHUB_TOKEN")).orNull
        for (repo in listOf("sesl-androidx", "sesl-material-components-android", "oneui-design")) {
            maven {
                name = repo
                url = uri("https://maven.pkg.github.com/tribalfs/$repo")
                credentials { username = gprUser; password = gprKey }
                content { includeGroupByRegex("sesl\\..*"); includeGroup("io.github.tribalfs") }
            }
        }
    }
}
rootProject.name = "AEmulator-Neo"
include(":app")
