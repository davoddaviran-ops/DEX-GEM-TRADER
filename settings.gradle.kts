pluginManagement {
  resolutionStrategy {
    eachPlugin {
      if (requested.id.id == "com.android.application" || requested.id.id == "com.android.library") {
        useModule("com.android.tools.build:gradle:${requested.version}")
      }
    }
  }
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
    maven { url = uri("https://maven.scijava.org/content/repositories/public/") }
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
  }
}

rootProject.name = "شکار میم کوین"

include(":app")
