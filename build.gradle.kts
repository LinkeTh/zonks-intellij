plugins {
    id("org.jetbrains.kotlin.jvm") version "2.4.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "dev.zonks"
version = "0.4.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    testImplementation("org.junit.jupiter:junit-jupiter-api:6.1.3")
    testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
    intellijPlatform {
        val platformPath = providers.gradleProperty("platformLocalPath")
        if (platformPath.isPresent) local(platformPath) else rustRover("2026.3.1")
        // The embedded browser (JCEF) is a bundled plugin since 2026.2.
        bundledPlugin("com.intellij.modules.jcef")
        // Optional Markdown editor and diagram export action.
        bundledPlugin("org.intellij.plugins.markdown")
    }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("zonks.plugin.version", version.toString())
}

kotlin {
    jvmToolchain(25)
}

intellijPlatform {
    pluginConfiguration {
        ideaVersion {
            sinceBuild = "263"
            untilBuild = provider { null }
        }
    }
    buildSearchableOptions = false
    pluginVerification {
        ides {
            val localIdes = providers.gradleProperty("verificationIdePaths").orNull
            if (localIdes == null) {
                create(providers.provider { listOf("RR-2026.3.1", "IU-2026.3", "PY-2026.3.0.1", "CL-2026.3.0.1", "RD-2026.3.0.1") })
            } else {
                localIdes.split(File.pathSeparatorChar).forEach { local(file(it)) }
            }
        }
    }
}

// The engine checkout to bundle; -PzonksPath=... picks another one, such as a detached worktree of a release commit.
val zonks = layout.projectDirectory.dir(providers.gradleProperty("zonksPath").getOrElse("../zonks"))
val wasmPackage = zonks.dir("target/wasm-pkg")
val buildZonksWasm = tasks.register<Exec>("buildZonksWasm") {
    workingDir(zonks)
    commandLine("cargo", "xtask", "wasm", "build")
    inputs.files(fileTree(zonks) {
        include("Cargo.*", ".cargo/**", "rust-toolchain*", "crates/**", "xtask/**")
    })
    outputs.dir(wasmPackage)
}

tasks.processResources {
    dependsOn(buildZonksWasm)
    from(wasmPackage) {
        include("zonks_wasm.js", "zonks_wasm_bg.wasm", "fonts/**")
        into("engine")
    }
    from(listOf("LICENSE", "ARTWORK.md")) { into("licenses/zonks-intellij") }
    from(listOf(zonks.file("LICENSE"), zonks.file("THIRD_PARTY_NOTICES.md"))) { into("licenses/zonks") }
    from(zonks.dir("crates")) {
        include(
            "zonks/assets/**/*LICENSE*",
            "zonks/src/**/*LICENSE",
            "zonks-katex/*LICENSE",
            "zonks-svg/src/bezier/KURBO-LICENSE",
        )
        into("licenses/zonks/crates")
    }
}
