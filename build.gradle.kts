import java.util.zip.ZipFile

plugins {
  java
  id("net.neoforged.moddev") version "2.0.148"
  id("com.diffplug.spotless") version "8.11.0"
}

val modId = providers.gradleProperty("mod_id").get()
val minecraftVersion = providers.gradleProperty("minecraft_version").get()

version = providers.gradleProperty("mod_version").get()

group = providers.gradleProperty("mod_group").get()

base { archivesName = "$modId-neoforge-$minecraftVersion" }

java { toolchain.languageVersion = JavaLanguageVersion.of(21) }

repositories {
  mavenCentral()
  exclusiveContent {
    forRepository {
      ivy {
        url = uri("https://github.com/alittlemore-craft/sky-fauna/releases/download")
        patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
        metadataSources { artifact() }
      }
    }
    filter { includeModule("io.github.alittlemorecraft", "sky_fauna-neoforge-1.21.1") }
  }
  exclusiveContent {
    forRepository { maven("https://api.modrinth.com/maven") }
    filter {
      includeModule("maven.modrinth", "create")
      includeModule("maven.modrinth", "create-aeronautics")
      includeModule("maven.modrinth", "sable")
      includeModule("maven.modrinth", "entity-model-features")
      includeModule("maven.modrinth", "entitytexturefeatures")
    }
  }
}

val optionalProviders =
  configurations.create("optionalProviders") {
    isCanBeConsumed = false
    isTransitive = false
  }
val providerLibraries = layout.buildDirectory.dir("provider-libraries")
// Match Create's nested module identifiers and ranges in META-INF/jarjar/metadata.json.
// The pinned Create archive contains the original jars, including their MIT licenses.
val lessonLibraries =
  listOf("ponder-neoforge-1.0.82+mc1.21.1.jar", "flywheel-neoforge-1.21.1-1.0.6.jar")
val extractProviderLibraries =
  tasks.register<Sync>("extractProviderLibraries") {
    inputs.property("lessonLibraries", lessonLibraries)
    from(optionalProviders.map { zipTree(it) })
    include(
      "META-INF/jarjar/dev.simulated_team.simulated.simulated-neoforge-1.21.1-1.3.2.jar",
      *lessonLibraries.map { "META-INF/jarjar/$it" }.toTypedArray(),
      "META-INF/jarjar/sable-companion-common-1.21.1-1.6.0.jar",
      "META-INF/jarjar/veil-neoforge-1.21.1-4.3.2.jar",
    )
    eachFile { path = name }
    includeEmptyDirs = false
    into(providerLibraries)
  }

dependencies {
  compileOnly("io.github.alittlemorecraft:sky_fauna-neoforge-1.21.1:0.1.0.alpha.6@jar")
  testRuntimeOnly("io.github.alittlemorecraft:sky_fauna-neoforge-1.21.1:0.1.0.alpha.6@jar")
  optionalProviders("maven.modrinth:create:UjX6dr61")
  optionalProviders("maven.modrinth:create-aeronautics:44pLdPGg")
  optionalProviders("maven.modrinth:sable:fg9dTRz9")
  compileOnly("maven.modrinth:create:UjX6dr61") { isTransitive = false }
  compileOnly("maven.modrinth:sable:fg9dTRz9") { isTransitive = false }
  compileOnly("maven.modrinth:entity-model-features:197m3VoU") { isTransitive = false }
  compileOnly("maven.modrinth:entitytexturefeatures:lwNx1nD1") { isTransitive = false }
  runtimeOnly(
    files(fileTree(providerLibraries) { include(lessonLibraries) })
      .builtBy(extractProviderLibraries),
  )
  compileOnly(
    files(fileTree(providerLibraries) { include("*.jar") }).builtBy(extractProviderLibraries),
  )
}

neoForge {
  version = providers.gradleProperty("neo_version").get()
  runs {
    create("client") { client() }
    create("server") { server() }
  }
  mods { create(modId) { sourceSet(sourceSets.main.get()) } }
}

val metadata =
  listOf("minecraft_version", "neo_version", "mod_id", "mod_name", "mod_description", "mod_license")
    .associateWith { providers.gradleProperty(it).get().replace("\"", "\\\"") } +
    ("mod_version" to version.toString())

tasks.processResources {
  from("publishing/modrinth/icon.png") { rename { "logo.png" } }
  inputs.properties(metadata)
  filesMatching("META-INF/neoforge.mods.toml") { expand(metadata) }
}

spotless {
  java { googleJavaFormat("1.36.1") }
  kotlinGradle { ktfmt("0.65").googleStyle() }
}

tasks.withType<JavaCompile>().configureEach {
  options.release = 21
  options.encoding = "UTF-8"
  options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
}

sourceSets.test {
  compileClasspath += sourceSets.main.get().compileClasspath
  runtimeClasspath += sourceSets.main.get().runtimeClasspath
}

val verificationTasks =
  mapOf(
      "languageTest" to "LanguageTest",
      "ropePathTest" to "hook.RopePathTest",
      "ropeLineTest" to "rope.RopeLineTest",
      "whaleRouteTest" to "hook.WhaleRouteTest",
      "hookVisualTrackTest" to "hook.HookVisualTrackTest",
      "hookSocketProjectionTest" to "hook.HookSocketProjectionTest",
      "ledgeTest" to "ledge.LedgeTest",
      "ledgeShapeTest" to "ledge.LedgeShapeTest",
      "hookSwingTest" to "hook.HookSwingTest",
      "staminaReserveTest" to "movement.StaminaReserveTest",
      "gliderDescentTest" to "movement.glider.GliderDescentTest",
    )
    .map { (taskName, testClass) ->
      tasks.register<JavaExec>(taskName) {
        classpath = sourceSets.test.get().runtimeClasspath
        mainClass = "io.github.alittlemorecraft.endurance.$testClass"
      }
    }

tasks.check { dependsOn(verificationTasks) }

// Checks are standalone test programs run by the tasks above.
tasks.test { enabled = false }

tasks.jar {
  includeEmptyDirs = false
  isPreserveFileTimestamps = false
  isReproducibleFileOrder = true
  from("LICENSE") { into("META-INF") }
  from(extractProviderLibraries) {
    include(lessonLibraries)
    into("META-INF/jarjar")
  }
  doLast {
    ZipFile(archiveFile.get().asFile).use { jar ->
      lessonLibraries.forEach { name ->
        val entry = requireNotNull(jar.getEntry("META-INF/jarjar/$name")) { "Missing $name" }
        check(
          jar
            .getInputStream(entry)
            .use { it.readBytes() }
            .contentEquals(providerLibraries.get().file(name).asFile.readBytes()),
        )
      }
    }
  }
}

// Standalone fixtures for testing the public API together or independently.
for (addon in listOf("testhook", "testwing", "teststamina")) {
  tasks.register<Jar>(addon + "Jar") {
    archiveBaseName.set(addon)
    destinationDirectory.set(layout.buildDirectory.dir("test-addons"))
    from(sourceSets.test.get().output) { include("$addon/**") }
    from("src/test/addons/$addon")
  }
}
