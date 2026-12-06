import java.text.SimpleDateFormat
import java.util.*

rootProject.extra.set("artifactVersion", SimpleDateFormat("yyyy-MM-dd\'T\'HH-mm-ss").format(Date()))

plugins {
  id("maven-publish")
  id("io.github.ben-manes.versions") version "0.67.0"
  id("org.sonatype.gradle.plugins.scan") version "4.2.0-01"
  id("io.freefair.maven-central.validate-poms") version "9.8.3"
  id("io.github.gradle-nexus.publish-plugin") version "2.0.0"
  alias(libs.plugins.kotlinJvm) apply false
}

val dependencyVersions = listOf(
  "commons-io:commons-io:2.22.0",
  "net.bytebuddy:byte-buddy:1.18.17",
  "net.bytebuddy:byte-buddy-agent:1.18.17",
  "org.jetbrains:annotations:26.1.0",
  "org.jetbrains.kotlin:kotlin-reflect:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlin:kotlin-scripting-jvm:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlin:kotlin-stdlib:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlin:kotlin-stdlib-common:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlin:kotlin-stdlib-jdk7:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlin:kotlin-stdlib-jdk8:${libs.versions.kotlin.get()}",
  "org.jetbrains.kotlinx:kotlinx-coroutines-core:${libs.versions.kotlinx.get()}",
  "org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:${libs.versions.kotlinx.get()}",
  "org.jetbrains.kotlinx:kotlinx-coroutines-debug:${libs.versions.kotlinx.get()}",
  "org.jetbrains.kotlinx:kotlinx-coroutines-jdk8:${libs.versions.kotlinx.get()}",
  "org.jetbrains.kotlinx:kotlinx-coroutines-test:${libs.versions.kotlinx.get()}",
  "org.junit:junit-bom:${libs.versions.junitJupiter.get()}",
  "org.junit.jupiter:junit-jupiter-api:${libs.versions.junitJupiter.get()}",
)

val dependencyVersionsByGroup = mapOf(
  "org.junit.platform" to libs.versions.junitPlatform.get(),
)

subprojects {
  repositories {
//    mavenLocal()
//    listOf<String>(
//      "gesellix/okhttp",
////      "docker-client/*",
//    ).forEach { slug ->
////      fun findProperty(s: String) = project.findProperty(s) as String?
//      maven {
//        name = "githubPackages"
//        url = uri("https://maven.pkg.github.com/${slug}")
//        credentials(PasswordCredentials::class)
////        credentials {
////          username = System.getenv("PACKAGE_REGISTRY_USER") ?: findProperty("github.package-registry.username")
////          password = System.getenv("PACKAGE_REGISTRY_TOKEN") ?: findProperty("github.package-registry.password")
////        }
//      }
//    }
    mavenCentral()
  }
}

allprojects {
  configurations.all {
    resolutionStrategy {
      failOnVersionConflict()
      force(dependencyVersions)
      eachDependency {
        val forcedVersion = dependencyVersionsByGroup[requested.group]
        if (forcedVersion != null) {
          useVersion(forcedVersion)
        }
      }
//      dependencySubstitution {
//        substitute(module("com.squareup.okhttp3:okhttp"))
//          .using(module("de.gesellix.okhttp3-forked:okhttp:${libs.versions.okhttp.get()}"))
//        substitute(module("com.squareup.okhttp3:okhttp-jvm"))
//          .using(module("de.gesellix.okhttp3-forked:okhttp-jvm:${libs.versions.okhttp.get()}"))
//      }
      dependencySubstitution {
        // test dependencies like docker-registry depend on a released docker-remote-api-client,
        // which must not end up on the classpath next to this project's own classes.
        substitute(module("de.gesellix:docker-remote-api-client"))
          .using(project(":api-client"))
        substitute(module("de.gesellix:docker-remote-api-model-1-41"))
          .using(module("de.gesellix:docker-remote-api-model-1-52:2.0.202612062145"))
        substitute(module("de.gesellix:docker-remote-api-model-1-44"))
          .using(module("de.gesellix:docker-remote-api-model-1-52:2.0.202612062145"))
      }
    }
  }
}

ossIndexAudit {
  username = System.getenv("SONATYPE_INDEX_USERNAME") ?: findProperty("sonatype.index.username")
  password = System.getenv("SONATYPE_INDEX_PASSWORD") ?: findProperty("sonatype.index.password")
}

fun findProperty(s: String) = project.findProperty(s) as String?

val isSnapshot = project.version == "unspecified"
nexusPublishing {
  repositories {
    if (!isSnapshot) {
      sonatype {
        // 'sonatype' is pre-configured for Sonatype Nexus (OSSRH) which is used for The Central Repository
        stagingProfileId.set(System.getenv("SONATYPE_STAGING_PROFILE_ID") ?: findProperty("sonatype.staging.profile.id")) //can reduce execution time by even 10 seconds
        username.set(System.getenv("SONATYPE_USERNAME") ?: findProperty("sonatype.username"))
        password.set(System.getenv("SONATYPE_PASSWORD") ?: findProperty("sonatype.password"))
        nexusUrl.set(uri("https://ossrh-staging-api.central.sonatype.com/service/local/"))
        snapshotRepositoryUrl.set(uri("https://central.sonatype.com/repository/maven-snapshots/"))
      }
    }
  }
}
