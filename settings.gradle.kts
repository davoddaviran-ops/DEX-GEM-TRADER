pluginManagement {
  repositories {
    gradlePluginPortal()
    maven { url = uri("/data/data/com.itsaky.androidide/files/home/maven/localMvnRepository") }
    google()
    mavenCentral()
  }
}

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    maven { url = uri("/data/data/com.itsaky.androidide/files/home/maven/localMvnRepository") }
    google()
    mavenCentral()
  }
}

rootProject.name = "شکار میم کوین"

include(":app")
