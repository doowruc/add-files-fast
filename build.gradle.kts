import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "io.github.doowruc.addfilesfast"
version = providers.gradleProperty("pluginVersion").get()

// Rider 2026.2 runs on JBR 25.
val jvmTargetVersion = 25

// Compile against (and verify with) an installed Rider when there is one, to skip a multi-GB
// download; otherwise (as on CI) download the Rider version in gradle.properties.
val localRider = providers.gradleProperty("riderLocalPath").orNull?.takeIf { file(it).isDirectory }
val riderVersion = providers.gradleProperty("riderVersion")
val verifyRiderVersions = providers.gradleProperty("verifyRiderVersions").orElse("")

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        if (localRider != null) {
            local(localRider)
        } else {
            rider(riderVersion)
        }
        pluginVerifier()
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
        // The newest version's section of CHANGELOG.md, as HTML list items for the Marketplace listing.
        changeNotes = providers.fileContents(layout.projectDirectory.file("CHANGELOG.md")).asText.map { changelog ->
            val section = changelog.split(Regex("(?m)^## ")).drop(1).firstOrNull().orEmpty()
            section.lines().drop(1).filter { it.startsWith("- ") }
                .map { it.removePrefix("- ").trim().replace("&", "&amp;").replace("<", "&lt;").replace(Regex("`([^`]*)`"), "<code>$1</code>") }
                .joinToString("", "<ul>", "</ul>") { "<li>$it</li>" }
        }
    }

    // Marketplace publishing. All values come from environment variables (GitHub secrets in the
    // release workflow); none are ever committed. Signing is skipped when the key isn't set.
    // GitHub passes an unset secret as an empty string, so blank counts as unset.
    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN").filter { it.isNotBlank() }
        privateKey = providers.environmentVariable("PRIVATE_KEY").filter { it.isNotBlank() }
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD").filter { it.isNotBlank() }
    }
    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN").filter { it.isNotBlank() }
    }

    // JetBrains' plugin verifier: checks every API the plugin uses resolves in Rider.
    pluginVerification {
        ides {
            if (localRider != null) {
                local(file(localRider))
            } else {
                create(IntelliJPlatformType.Rider, riderVersion)
            }
            // Newer Riders too, so deprecations show up here before the Marketplace's own verifier reports them.
            verifyRiderVersions.get().split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                create(IntelliJPlatformType.Rider, it)
            }
        }
        failureLevel = listOf(
            VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS,
            VerifyPluginTask.FailureLevel.INVALID_PLUGIN,
            VerifyPluginTask.FailureLevel.DEPRECATED_API_USAGES,
            VerifyPluginTask.FailureLevel.SCHEDULED_FOR_REMOVAL_API_USAGES,
            VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES,
            VerifyPluginTask.FailureLevel.OVERRIDE_ONLY_API_USAGES,
            VerifyPluginTask.FailureLevel.NON_EXTENDABLE_API_USAGES,
        )
    }
    // Searchable options need a headless IDE run; not worth it for one action.
    buildSearchableOptions = false
    // No GUI forms or @NotNull instrumentation needed, and it fails on JDKs without a Packages folder.
    instrumentCode = false
}

tasks.test {
    useJUnitPlatform()
}
