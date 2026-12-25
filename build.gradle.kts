plugins {
    alias(libs.plugins.fabric.loom)
}

base {
    archivesName = properties["archives_base_name"] as String
    version = libs.versions.mod.version.get()
    group = properties["maven_group"] as String
}

repositories {
    mavenCentral()
    maven {
        name = "fabric"
        url = uri("https://maven.fabricmc.net/")
    }
}

dependencies {
    // Fabric
    minecraft(libs.minecraft)
    mappings(variantOf(libs.yarn) { classifier("v2") })
    modImplementation(libs.fabric.loader)
    modImplementation("net.fabricmc.fabric-api:fabric-api:0.141.6+1.21.11")

    // Java-WebSocket
    implementation("org.java-websocket:Java-WebSocket:1.5.7")
    include("org.java-websocket:Java-WebSocket:1.5.7")
}

tasks {
    processResources {
        val propertyMap = mapOf(
            "version" to project.version,
            "mc_version" to libs.versions.minecraft.get()
        )

        inputs.properties(propertyMap)

        filteringCharset = "UTF-8"

        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    jar {
        archiveFileName.set("mcpmc-dev.jar")
    }

    remapJar {
        archiveFileName.set("mcpmc.jar")
    }

    val modrinthModsDir = (project.findProperty("modrinthModsDir") as String?)
        ?: System.getenv("MODRINTH_MODS_DIR")
    if (!modrinthModsDir.isNullOrBlank()) {
        val copyToModrinth = register<Copy>("copyToModrinth") {
            from(remapJar)
            into(modrinthModsDir)
        }
        build {
            finalizedBy(copyToModrinth)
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
