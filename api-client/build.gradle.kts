import java.text.SimpleDateFormat
import java.util.*

plugins {
  id("java")
  id("groovy")
  id("org.jetbrains.kotlin.jvm")
  id("maven-publish")
  id("java-test-fixtures")
  id("signing")
  id("io.github.ben-manes.versions")
  id("org.sonatype.gradle.plugins.scan")
  id("io.freefair.maven-central.validate-poms")
}

java {
  toolchain {
    languageVersion.set(JavaLanguageVersion.of(17))
  }
}

dependencies {
  constraints {
    implementation(libs.moshi) {
      version {
        strictly(libs.versions.moshiVersionrange.get())
        prefer(libs.versions.moshi.get())
      }
    }
    listOf(libs.bundles.okio).forEach {
      implementation(it) {
        version {
          strictly(libs.versions.okioVersionrange.get())
          prefer(libs.versions.okio.get())
        }
      }
    }
    implementation(libs.okhttp) {
      version {
        strictly(libs.versions.okhttpVersionrange.get())
        prefer(libs.versions.okhttp.get())
      }
    }
    implementation("de.gesellix:docker-remote-api-model-1-52") {
      version {
        strictly("[2.0.0-202606131148,3)")
      }
    }
    implementation("de.gesellix:docker-filesocket") {
      version {
        strictly("[2.0.0-202606131111,3)")
      }
    }
    listOf(
      "net.java.dev.jna:jna",
      "net.java.dev.jna:jna-platform"
    ).forEach {
      implementation(it) {
        version {
          strictly("[5.0.0,)")
          prefer("5.9.0")
        }
      }
    }
    implementation(libs.slf4j) {
      version {
        strictly(libs.versions.slf4jVersionrange.get())
        prefer(libs.versions.slf4j.get())
      }
    }
  }
  implementation(libs.kotlinJdk8)
  implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
  implementation(libs.moshi)
  implementation(libs.okhttp)
  implementation("org.bouncycastle:bcpkix-jdk18on:1.87")
  implementation("org.apache.commons:commons-compress:1.28.0")
//  implementation("com.squareup.okhttp3:logging-interceptor:${libs.versions.okhttpVersionrange.get()}!!${libs.versions.okhttp.get()}")
  implementation("de.gesellix:docker-remote-api-model-1-52:2.0.202612062145")
  implementation("de.gesellix:docker-filesocket:2.0.202612061116")

  implementation(libs.slf4j)
  testImplementation("ch.qos.logback:logback-classic:${libs.versions.logbackVersionrange.get()}!!${libs.versions.logback.get()}")

  testImplementation("io.kotest:kotest-runner-junit5-jvm:6.3.0")
  testImplementation(libs.junitJupiterApi)
  testRuntimeOnly(libs.junitJupiterEngine)
  testRuntimeOnly("cglib:cglib-nodep:3.3.0")
  testImplementation(libs.junitPlatformLauncher)
  testImplementation(libs.junitPlatformCommons)

  testImplementation("org.spockframework:spock-core:2.5-groovy-4.0")
  testRuntimeOnly("net.bytebuddy:byte-buddy:1.18.17")

  testImplementation("org.apache.commons:commons-compress:1.28.0")
  testImplementation("de.gesellix:testutil:2.0.202611282233")
}

// The test fixtures (e.g. DockerRegistry) use the remote api client and its model,
// which are implementation dependencies of the main source set.
configurations.testFixturesImplementation {
  extendsFrom(configurations.implementation.get())
}

tasks {
  withType<JavaCompile> {
    options.encoding = "UTF-8"
  }
  withType<Test> {
    useJUnitPlatform()
  }
}

val javadocJar by tasks.registering(Jar::class) {
  dependsOn("classes")
  archiveClassifier.set("javadoc")
  from(tasks.javadoc)
}

val sourcesJar by tasks.registering(Jar::class) {
  dependsOn("classes")
  archiveClassifier.set("sources")
  from(sourceSets.main.get().allSource)
}

artifacts {
  add("archives", sourcesJar.get())
  add("archives", javadocJar.get())
}

fun findProperty(s: String) = project.findProperty(s) as String?

val isSnapshot = project.version == "unspecified"
val artifactVersion = if (!isSnapshot) project.version as String else SimpleDateFormat("yyyy-MM-dd\'T\'HH-mm-ss").format(Date())!!

// Consumers use the test fixtures with testFixtures("de.gesellix:docker-remote-api-client:<version>"),
// which asks for the capability "<module>-test-fixtures". Gradle would derive it from this
// subproject's name ("api-client-test-fixtures").
listOf("testFixturesApiElements", "testFixturesRuntimeElements").forEach { name ->
  configurations.named(name) {
    outgoing.capability("de.gesellix:docker-remote-api-client-test-fixtures:$artifactVersion")
  }
}
val publicationName = "dockerRemoteApiClient"
publishing {
  repositories {
    maven {
      name = "GitHubPackages"
      url = uri("https://maven.pkg.github.com/${property("github.package-registry.owner")}/${property("github.package-registry.repository")}")
      credentials {
        username = System.getenv("GITHUB_ACTOR") ?: findProperty("github.package-registry.username")
        password = System.getenv("GITHUB_TOKEN") ?: findProperty("github.package-registry.password")
      }
    }
  }
  publications {
    register(publicationName, MavenPublication::class) {
      pom {
        name.set("docker-remote-api-client")
        description.set("Client for the Docker remote api")
        url.set("https://github.com/docker-client/docker-remote-api-client")
        licenses {
          license {
            name.set("MIT")
            url.set("https://opensource.org/licenses/MIT")
          }
        }
        developers {
          developer {
            id.set("gesellix")
            name.set("Tobias Gesellchen")
            email.set("tobias@gesellix.de")
          }
        }
        scm {
          connection.set("scm:git:github.com/docker-client/docker-remote-api-client.git")
          developerConnection.set("scm:git:ssh://github.com/docker-client/docker-remote-api-client.git")
          url.set("https://github.com/docker-client/docker-remote-api-client")
        }
      }
      artifactId = "docker-remote-api-client"
      version = artifactVersion
      from(components["java"])
      artifact(sourcesJar.get())
      artifact(javadocJar.get())
    }
  }
}

signing {
  // snapshots are published without a signature
  isRequired = !isSnapshot
  val signingKey: String? by project
  val signingPassword: String? by project
  useInMemoryPgpKeys(signingKey, signingPassword)
  sign(publishing.publications[publicationName])
}
