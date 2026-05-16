import java.util.concurrent.TimeUnit

plugins {
    id("fabric-loom") version "1.10-SNAPSHOT"
}

base {
    archivesName = properties["archives_base_name"] as String
    version = "${properties["mod_version"] as String}+mc${properties["minecraft_version"] as String}-${getVersionMetadata()}"
    group = properties["maven_group"] as String
}

repositories {
    // Meteor 依赖的主仓库（orbit、starscript、discord-ipc 都在这里）
    maven {
        name = "meteor-maven"
        url = uri("https://maven.meteordev.org/releases")
    }
    // Meteor Client 的 SNAPSHOT 版本在这里（例如 meteor-client-1.21.8-SNAPSHOT）
    maven {
        name = "meteor-maven-snapshots"
        url = uri("https://maven.meteordev.org/snapshots")
    }
    maven {
        name = "jitpack"
        url = uri("https://jitpack.io")
    }
}

dependencies {
    // Fabric
    minecraft("com.mojang:minecraft:${properties["minecraft_version"] as String}")
    mappings("net.fabricmc:yarn:${properties["yarn_mappings"] as String}:v2")
    modImplementation("net.fabricmc:fabric-loader:${properties["loader_version"] as String}")

    // Meteor
    modImplementation("meteordevelopment:meteor-client:${properties["minecraft_version"] as String}-SNAPSHOT")
}

tasks {
    processResources {
        val propertyMap = mapOf(
            "version" to project.version,
            "mc_version" to project.property("minecraft_version"),
        )

        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    jar {
        val licenseSuffix = project.base.archivesName.get()
        from("LICENSE") {
            rename { "${it}_${licenseSuffix}" }
        }
    }

    java {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    withType<JavaCompile> {
        options.encoding = "UTF-8"
        options.release = 21
    }
}

configurations.modImplementation {
    exclude("club.minnced")// fuck you
}

fun getVersionMetadata(): String {
    val buildId = System.getenv("GITHUB_RUN_NUMBER")
    if (buildId != null) {
        return "build.$buildId"
    }

    return try {
        val headHash = executeGitCommand("git", "rev-parse", "--short", "HEAD").trim()
        val status = executeGitCommand("git", "status", "--porcelain").trim()
        val isClean = status.isEmpty()
        val id = if (isClean) headHash else "$headHash-dirty"
        "rev.$id"
    } catch (e: Exception) {
        logger.warn("Unable to determine Git metadata: ${e.message}")
        "unknown"
    }
}

fun executeGitCommand(vararg command: String): String {
    val process = ProcessBuilder(*command)
        .directory(project.rootDir)
        .redirectOutput(ProcessBuilder.Redirect.PIPE)
        .redirectError(ProcessBuilder.Redirect.PIPE)
        .start()

    val finished = process.waitFor(10, TimeUnit.SECONDS)
    if (!finished) {
        process.destroyForcibly()
        throw RuntimeException("Git command timed out: ${command.joinToString(" ")}")
    }

    if (process.exitValue() != 0) {
        val err = process.errorStream.bufferedReader().readText()
        throw RuntimeException("Git command failed: $err")
    }

    return process.inputStream.bufferedReader().readText()
}
