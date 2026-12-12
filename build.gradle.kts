import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "addanyfile"
version = providers.gradleProperty("pluginVersion").get()

// Rider 2026.2 runs on JBR 25.
val jvmTargetVersion = 25

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        // Compile against an installed Rider when there is one, to skip a multi-GB download;
        // otherwise (as on CI) download the Rider version in gradle.properties.
        val localRider = providers.gradleProperty("riderLocalPath").orNull?.takeIf { file(it).isDirectory }
        if (localRider != null) {
            local(localRider)
        } else {
            rider(providers.gradleProperty("riderVersion"))
        }
        // Rider's project model (ProjectModelEntity, WorkspaceModel extensions) lives here.
        bundledModule("intellij.rider.rdclient.dotnet")
    }

    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testImplementation("org.junit.jupiter:junit-jupiter-params:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    // The downloaded Rider SDK (as on CI) registers IntelliJ's JUnit 5 session listener, which
    // needs JUnit 4 classes at run time (IJPL-159134, in the IntelliJ Platform Gradle Plugin FAQ).
    testRuntimeOnly("junit:junit:4.13.2")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(jvmTargetVersion.toString()))
    }
}

java {
    sourceCompatibility = JavaVersion.toVersion(jvmTargetVersion)
    targetCompatibility = JavaVersion.toVersion(jvmTargetVersion)
}

intellijPlatform {
    pluginConfiguration {
        version = providers.gradleProperty("pluginVersion")
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild")
            untilBuild = provider { null }
        }
    }
    // Searchable options need a headless IDE run; not worth it for one action.
    buildSearchableOptions = false
    // No GUI forms or @NotNull instrumentation needed, and it fails on JDKs without a Packages folder.
    instrumentCode = false
}

tasks.test {
    useJUnitPlatform()
}
