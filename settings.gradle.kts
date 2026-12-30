pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "UXLauncher"
include(":core", ":design", ":gestures", ":widgets", ":search", ":ai", ":layouts", ":settings", ":app", ":baselineprofile")
