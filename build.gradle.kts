import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar
import com.gtnewhorizons.retrofuturagradle.mcp.ReobfuscatedJar
import com.gtnewhorizons.retrofuturagradle.minecraft.RunMinecraftTask
import org.jetbrains.gradle.ext.Gradle
import org.jetbrains.gradle.ext.compiler
import org.jetbrains.gradle.ext.runConfigurations
import org.jetbrains.gradle.ext.settings
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

buildscript { 
    repositories {
        mavenCentral()
    }
    
    dependencies {
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:${libs.versions.kotlinVersion.get()}")
    }
}

plugins {
    id("java")
    id("java-library")
    id("jacoco")
    kotlin("jvm") version libs.versions.kotlinVersion
    id("com.github.johnrengelman.shadow") version "8.1.1"
    id("maven-publish")
    id("org.jetbrains.gradle.plugin.idea-ext") version "1.1.7"
    id("eclipse")
    id("com.gtnewhorizons.retrofuturagradle") version "1.4.9"
    id("com.matthewprenger.cursegradle") version "1.4.0"
}

@Suppress("PropertyName")
val mod_version: String by project
@Suppress("PropertyName")
val maven_group: String by project
@Suppress("PropertyName")
val mod_id: String by project
@Suppress("PropertyName")
val mod_name: String by project
@Suppress("PropertyName")
val archives_base_name: String by project
val mod_authors: String by project

@Suppress("PropertyName")
val forgelin_continuous_version: String by project

@Suppress("PropertyName")
val use_access_transformer: String by project

@Suppress("PropertyName")
val use_mixins: String by project
@Suppress("PropertyName")
val use_coremod: String by project
@Suppress("PropertyName")
val use_assetmover: String by project

@Suppress("PropertyName")
val include_mod: String by project
@Suppress("PropertyName")
val coremod_plugin_class_name: String by project

version = mod_version

// jar 파일 이름을 폴더 이름이 아닌 설정값(TACZ-Legacy)으로 고정
base {
    archivesName.set(archives_base_name)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(8))
        // Azul covers the most platforms for Java 8 toolchains, crucially including MacOS arm64
        vendor.set(JvmVendorSpec.AZUL)
    }
    // Generate sources and javadocs jars when building and publishing
    withSourcesJar()
    // withJavadocJar()
}

kotlin {
    explicitApi()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

/**
 * 다른 모드는 게임의 메서드를 부를 때 없는 값을 null로 넘기곤 한다(월드에 들어가기 전의 제작법 조회 등).
 * 코틀린은 매개변수마다 null인지 검사해서 쓰지도 않는 값 때문에 게임이 튕기므로, 자바로 만든 모드처럼 그 검사를 넣지 않는다.
 */
tasks.named<KotlinCompile>("compileKotlin") {
    compilerOptions.freeCompilerArgs.add("-Xno-param-assertions")
}

/**
 * 시험용 모드(tacz_harness). 자동 시험, 화면 캡처, 다른 모드와의 호환 점검 코드는 전부 여기에 둔다.
 * 본체와 따로 묶이므로 배포 jar에는 들어가지 않는다. 본체의 internal 멤버는 그대로 쓸 수 있다.
 */
val mainSources = sourceSets.getByName("main")
val harnessSources = sourceSets.create("harness") {
    compileClasspath += mainSources.output + mainSources.compileClasspath
    runtimeClasspath += mainSources.output + mainSources.runtimeClasspath
}
sourceSets.named("test") {
    compileClasspath += harnessSources.output
    runtimeClasspath += harnessSources.output
}
kotlin.target.compilations.run {
    getByName("harness").associateWith(getByName("main"))
    getByName("test").associateWith(getByName("harness"))
}

// 코틀린으로 쓴 클래스를 같은 소스셋의 자바 코드에서도 쓸 수 있게 한다
listOf("", "Test", "Harness").forEach { sourceSet ->
    tasks.named<JavaCompile>("compile${sourceSet}Java") {
        val kotlinTask = tasks.named<KotlinCompile>("compile${sourceSet}Kotlin")
        dependsOn(kotlinTask)
        classpath += files(kotlinTask.flatMap { it.destinationDirectory })
    }
}

val shade by configurations.creating

configurations.named("implementation") {
    extendsFrom(shade)
}

minecraft {
    mcVersion.set("1.12.2")

    // MCP Mappings
    mcpMappingChannel.set("stable")
    mcpMappingVersion.set("39")

    // Set username here, the UUID will be looked up automatically
    username.set("Developer")

    // Add any additional tweaker classes here
    // extraTweakClasses.add("org.spongepowered.asm.launch.MixinTweaker")

    // Add various JVM arguments here for runtime
    val args = mutableListOf("-ea:${group}")
    if (use_coremod.toBoolean()) {
        args += "-Dfml.coreMods.load=$coremod_plugin_class_name"
    }
    if (use_mixins.toBoolean()) {
        args += "-Dmixin.hotSwap=true"
        args += "-Dmixin.checks.interfaces=true"
        args += "-Dmixin.debug.export=true"
    }
    val forwardedRuntimeProperties = System.getProperties().stringPropertyNames()
        .filter { it.startsWith("tacz.focusedSmoke") || it.startsWith("tacz.audio") }
        .sorted()
        .mapNotNull { key ->
            System.getProperty(key)?.let { value -> "-D${key}=${value}" }
        }
    args += forwardedRuntimeProperties
    extraRunJvmArguments.addAll(args)

    // Include and use dependencies' Access Transformer files
    useDependencyAccessTransformers.set(true)

    // These libraries are shaded into the production jar, so obfuscated runtime
    // launches should not also add external copies to the classpath.
    groupsToExcludeFromAutoReobfMapping.addAll("org.luaj", "org.joml", "org.apache.commons", "dev.kosmx.player-anim")

    // Add any properties you want to swap out for a dynamic value at build time here
    // Any properties here will be added to a class at build time, the name can be configured below
    // Example:
    injectedTags.put("VERSION", project.version)
    injectedTags.put("MOD_ID", mod_id)
    injectedTags.put("MOD_NAME", mod_name)
}

// Generate a group.archives_base_name.Tags class
tasks.injectTags.configure {
    // Change Tags class' name here:
    outputClassName.set("${maven_group}.Tags")
}

repositories {
    maven {
        name = "CleanroomMC Maven"
        url = uri("https://maven.cleanroommc.com")
    }
    maven {
        name = "SpongePowered Maven"
        url = uri("https://repo.spongepowered.org/maven")
    }
    maven {
        name = "KosmX Maven"
        url = uri("https://maven.kosmx.dev/")
        content {
            includeGroup("dev.kosmx.player-anim")
        }
    }
    maven {
        name = "CurseMaven"
        url = uri("https://cursemaven.com")
        content {
            includeGroup("curse.maven")
        }
    }
    mavenLocal() // Must be last for caching to work
}

dependencies {
    implementation("io.github.chaosunity.forgelin:Forgelin-Continuous:${forgelin_continuous_version}") {
        exclude("net.minecraftforge")
    }
    shade("org.luaj:luaj-jse:3.0.1")
    shade("org.joml:joml:1.10.5")
    shade("org.apache.commons:commons-math3:3.6.1")
    // PlayerAnimator의 재생 엔진(MIT, 게임 코드에 의존하지 않음). 원작이 쓰는 것과 같은 판. 1.12용 모드가 없어 내장한다
    shade("dev.kosmx.player-anim:anim-core:1.0.2-rc1+1.20") { isTransitive = false }

    // Bloom effect and depends
    implementation(rfg.deobf("curse.maven:lumenized-1234162:6734060"))
    implementation(rfg.deobf("curse.maven:ctm-267602:2915363"))
    implementation(rfg.deobf("curse.maven:codechickenlib-242818:2779848"))
    
    // 호환성 테스트용: -Ptacz.devMods=항목,항목 으로 개발 클라이언트에 다른 모드를 넣는다.
    // 항목은 "curse.maven:이름-프로젝트:파일" 좌표 또는 이미 개발용 이름으로 바뀐 jar의 경로
    project.findProperty("tacz.devMods")?.toString()?.split(',')?.filter(String::isNotBlank)?.forEach { mod ->
        if (mod.startsWith("curse.maven:")) runtimeOnly(rfg.deobf(mod)) else runtimeOnly(files(mod))
    }
    // JEI/HEI 兼容（可选依赖，仅编译期使用 API）
    compileOnly(rfg.deobf("curse.maven:had-enough-items-557549:4543375"))
    if (project.findProperty("tacz.devHei")?.toString()?.toBoolean() == true) {
        runtimeOnly(rfg.deobf("curse.maven:had-enough-items-557549:4543375"))
    }
    // 어깨 시점과 컨트롤러 (선택 의존성): 설치되어 있을 때만 관련 클래스를 부른다
    compileOnly(rfg.deobf("curse.maven:shoulder-surfing-reloaded-243190:5183202"))
    compileOnly(rfg.deobf("curse.maven:controllable-317269:3222475"))
    // 무적시간을 피해 이름별로 계산하는 모드 (선택 의존성)
    compileOnly(rfg.deobf("curse.maven:worse-hurt-timer-1079060:6496071"))
    // 탄약 상자를 장신구 칸에 넣는 에드온 (선택 의존성). BaublesEX도 같은 API를 제공한다
    compileOnly(rfg.deobf("curse.maven:baubles-227083:2518667"))
    // 시험용 모드에서 들기 금지 목록을 확인하는 데만 쓴다
    "harnessCompileOnly"(rfg.deobf("curse.maven:carry-on-274259:4507139"))
    // 기어가기 자세 제공 (선택 의존성): 설치되어 있으면 TACZ 기어가기 키가 Aqua Acrobatics의 강제 기어가기를 사용한다
    compileOnly(rfg.deobf("curse.maven:aqua-acrobatics-321792:5225456"))
    if (project.findProperty("tacz.devAquaAcrobatics")?.toString()?.toBoolean() == true) {
        runtimeOnly(rfg.deobf("curse.maven:aqua-acrobatics-321792:5225456"))
    }
    // CraftTweaker（可选）：mods.tacz.GunSmithTable 脚本接口。
    // CraftTweaker 的 jar 里有重复的 zip 条目，RFG 反混淆会失败，所以先去重再反混淆
    compileOnly(rfg.deobf(files(craftTweakerDedupedJar())))
    if (project.findProperty("tacz.devCraftTweaker")?.toString()?.toBoolean() == true) {
        runtimeOnly(rfg.deobf(files(craftTweakerDedupedJar())))
    }
    // GroovyScript（可选）：mods.tacz.gun_smith_table 脚本接口
    compileOnly(rfg.deobf("curse.maven:groovyscript-687577:7925117"))
    if (project.findProperty("tacz.devGroovyScript")?.toString()?.toBoolean() == true) {
        runtimeOnly(rfg.deobf("curse.maven:groovyscript-687577:7925117"))
    }
    // 호환성 테스트용: -Ptacz.devSrp=true 일 때만 개발 클라이언트에 Scape and Run: Parasites를 넣는다
    if (project.findProperty("tacz.devSrp")?.toString()?.toBoolean() == true) {
        runtimeOnly(rfg.deobf("curse.maven:scape-and-run-parasites-348025:8787918"))
    }

    testImplementation("junit:junit:4.13.2")

    if (use_assetmover.toBoolean()) {
        implementation("com.cleanroommc:assetmover:2.5")
    }

    // Example of deobfuscating a dependency
    // implementation rfg.deobf("curse.maven:had-enough-items-557549:4543375")

    if (use_mixins.toBoolean()) {
        // Change your mixin refmap name here:
        val mixin =
            modUtils.enableMixins("zone.rong:mixinbooter:10.7", "mixins.${mod_id}.refmap.json") as String
        api(mixin) {
            isTransitive = true
        }
        annotationProcessor("org.ow2.asm:asm-debug-all:5.2")
        annotationProcessor("com.google.guava:guava:24.1.1-jre")
        annotationProcessor("com.google.code.gson:gson:2.8.6")
        annotationProcessor(mixin) {
            isTransitive = false
        }
    }
}

// Adds Access Transformer files to tasks
@Suppress("Deprecation")
if (use_access_transformer.toBoolean()) {
    for (at in sourceSets.getByName("main").resources.files) {
        if (at.name.toLowerCase().endsWith("_at.cfg")) {
            tasks.deobfuscateMergedJarToSrg.get().accessTransformerFiles.from(at)
            tasks.srgifyBinpatchedJar.get().accessTransformerFiles.from(at)
        }
    }
}

@Suppress("UnstableApiUsage")
tasks.withType<ProcessResources> {
    // This will ensure that this task is redone when the versions change
    inputs.property("version", mod_version)
    inputs.property("mcversion", minecraft.mcVersion.get())

    // Replace various properties in mcmod.info and pack.mcmeta if applicable
    filesMatching(arrayListOf("mcmod.info", "pack.mcmeta")) {
        expand(
            "version" to mod_version,
            // Property 객체를 그대로 넘기면 "extension 'minecraft' property 'mcVersion'" 문자열이 들어간다
            "mcversion" to minecraft.mcVersion.get()
        )
    }

    if (use_access_transformer.toBoolean()) {
        rename("(.+_at.cfg)", "META-INF/$1") // Make sure Access Transformer files are in META-INF folder
    }
}

tasks.withType<Jar> {
    // 배포 파일에도 코드와 에셋, 내장한 라이브러리의 라이선스를 함께 넣는다
    from("LICENSE", "LICENSE-ASSETS.md", "LICENSE-PLAYERANIMATOR.txt", "LICENSE-TACZNPCS.txt")
    // 시험용 모드는 코어 모드가 아니며 자기 믹스인 설정을 스스로 등록한다
    if (name.contains("harness", ignoreCase = true)) return@withType
    manifest {
        val attributeMap = mutableMapOf<String, String>()
        if (use_coremod.toBoolean()) {
            attributeMap["FMLCorePlugin"] = coremod_plugin_class_name
            if (include_mod.toBoolean()) {
                attributeMap["FMLCorePluginContainsFMLMod"] = true.toString()
//                attributeMap["ForceLoadAsMod"] = (project.gradle.startParameter.taskNames[0] == "build").toString()
            }
        }
        if (use_access_transformer.toBoolean()) {
            attributeMap["FMLAT"] = archives_base_name + "_at.cfg"
        }
        if (use_mixins.toBoolean()) {
            attributeMap["MixinConfigs"] = "mixins.${mod_id}.json"
        }
        // jar 속성(버전/공급자)에 표시되는 정보
        attributeMap["Implementation-Title"] = mod_name
        attributeMap["Implementation-Version"] = mod_version
        attributeMap["Implementation-Vendor"] = mod_authors
        attributeMap["Specification-Title"] = mod_id
        attributeMap["Specification-Version"] = mod_version
        attributeMap["Specification-Vendor"] = mod_authors
        attributes(attributeMap)
    }
}

/** 내장한 라이브러리의 패키지 이름을 바꾼다. 시험용 모드도 같은 이름을 써야 본체의 클래스와 맞물린다 */
fun ShadowJar.relocateLibraries() = listOf("org.luaj", "org.joml", "org.apache.commons.math3", "dev.kosmx.playerAnim").forEach { library ->
    relocate(library, "${maven_group}.shadow.$library")
}

val shadowJarTask = tasks.named<ShadowJar>("shadowJar") {
    archiveClassifier.set("shadow-dev")
    configurations = listOf(shade)
    relocateLibraries()

    mergeServiceFiles()
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST")
}

val reobfJarTask = tasks.named<ReobfuscatedJar>("reobfJar") {
    dependsOn(shadowJarTask)
    inputJar.set(shadowJarTask.flatMap { it.archiveFile })
}

// 시험용 모드의 jar는 배포 파일과 섞이지 않게 build/harness에 만든다
val harnessDirectory = layout.buildDirectory.dir("harness")

/** 개발 클라이언트에 넣는 jar */
val harnessJar = tasks.register<Jar>("harnessJar") {
    destinationDirectory.set(harnessDirectory)
    archiveBaseName.set("$archives_base_name-Harness")
    archiveClassifier.set("dev")
    from(harnessSources.output)
}

val harnessShadowJar = tasks.register<ShadowJar>("harnessShadowJar") {
    destinationDirectory.set(harnessDirectory)
    archiveBaseName.set("$archives_base_name-Harness")
    archiveClassifier.set("shadow-dev")
    from(harnessSources.output)
    relocateLibraries()
}

/** 실제 게임에서 배포 jar와 함께 쓰는 jar: ./gradlew reobfHarnessJar */
val reobfHarnessJar = tasks.register<ReobfuscatedJar>("reobfHarnessJar") {
    group = "verification"
    description = "시험용 모드를 실제 게임에서 쓸 수 있는 jar로 만든다"
    destinationDirectory.set(harnessDirectory)
    archiveBaseName.set("$archives_base_name-Harness")
    dependsOn(shadowJarTask)
    inputJar.set(harnessShadowJar.flatMap { it.archiveFile })
    val release = reobfJarTask.get()
    mcVersion.set(release.mcVersion)
    srg.set(release.srg)
    fieldCsv.set(release.fieldCsv)
    methodCsv.set(release.methodCsv)
    exceptorCfg.set(release.exceptorCfg)
    recompMcJar.set(release.recompMcJar)
    referenceClasspath.from(release.referenceClasspath, shadowJarTask.flatMap { it.archiveFile })
}

// 개발 클라이언트·서버에는 시험할 때만 시험용 모드를 넣는다.
// 자동 시험은 ./gradlew runClient -Dtacz.focusedSmoke=true, 모드만 넣을 때는 -Dtacz.harness=true
if (listOf("tacz.focusedSmoke", "tacz.harness").any { System.getProperty(it).toBoolean() }) {
    tasks.withType<RunMinecraftTask>().matching { it.name == "runClient" || it.name == "runServer" }.configureEach {
        classpath(harnessJar)
    }
}

/**
 * 개발 환경에서는 의존 모드(CodeChickenLib, HEI 등)의 접근 변환기가 마인크래프트의 private 멤버까지 공개로 바꾼다.
 * 그런 멤버를 직접 쓰면 개발 중에는 잘 돌지만, 그 모드가 없는 실제 게임에서는 IllegalAccessError로 튕긴다.
 * 배포 jar나 시험용 모드의 jar가 이런 멤버를 쓰고 있으면 빌드를 실패시킨다.
 */
val checkReleaseAccess = tasks.register("checkReleaseAccess") {
    val jars = files(reobfJarTask.flatMap { it.archiveFile }, reobfHarnessJar.flatMap { it.archiveFile })
    val dependencyAt = layout.buildDirectory.file("rfg/dependency_at.cfg")
    val forgeAt = provider { fileTree(gradle.gradleUserHomeDir.resolve("caches/minecraft/net/minecraftforge/forge")).matching { include("**/forge_at.cfg") }.files }
    inputs.files(jars)
    doLast {
        fun members(file: File) = file.readLines().map { it.substringBefore('#').trim().split(Regex("\\s+")) }
            .filter { it.size > 2 }.map { it[2].substringBefore('(') }.filter { it.startsWith("func_") || it.startsWith("field_") }.toSet()
        if (!dependencyAt.get().asFile.exists()) return@doLast
        val opened = members(dependencyAt.get().asFile) - forgeAt.get().flatMap(::members).toSet()
        val problems = sortedSetOf<String>()
        jars.forEach { jar ->
            ZipInputStream(jar.inputStream().buffered()).use { zip ->
                generateSequence { zip.nextEntry }.filter { it.name.startsWith("com/tacz/legacy/") && it.name.endsWith(".class") }.forEach { entry ->
                    fun report(owner: String, name: String) {
                        if (name in opened) problems += "${jar.name} ${entry.name}: $owner.$name"
                    }
                    ClassReader(zip.readBytes()).accept(object : ClassVisitor(Opcodes.ASM9) {
                        override fun visitMethod(access: Int, name: String, desc: String, signature: String?, exceptions: Array<out String>?) =
                            object : MethodVisitor(Opcodes.ASM9) {
                                override fun visitFieldInsn(opcode: Int, owner: String, name: String, desc: String) = report(owner, name)
                                override fun visitMethodInsn(opcode: Int, owner: String, name: String, desc: String, itf: Boolean) = report(owner, name)
                            }
                    }, ClassReader.SKIP_DEBUG)
                }
            }
        }
        if (problems.isNotEmpty()) throw GradleException("개발 환경에서만 공개된 멤버를 씁니다:\n" + problems.joinToString("\n"))
    }
}

/** 시험용 코드가 배포 jar에 섞이면 빌드를 실패시킨다. 시험에 필요한 연결은 본체가 아니라 시험용 모드의 믹스인에 둔다 */
val checkReleaseContents = tasks.register("checkReleaseContents") {
    val releaseJar = reobfJarTask.flatMap { it.archiveFile }
    inputs.file(releaseJar)
    doLast {
        val found = ZipInputStream(releaseJar.get().asFile.inputStream().buffered()).use { zip ->
            generateSequence { zip.nextEntry }
                .filter { it.name.startsWith("com/tacz/legacy/") && it.name.endsWith(".class") }
                .filter { it.name.startsWith("com/tacz/legacy/harness/") || "tacz.focusedSmoke" in String(zip.readBytes(), Charsets.ISO_8859_1) }
                .map { it.name }.toList()
        }
        if (found.isNotEmpty()) throw GradleException("배포 jar에 시험용 코드가 있습니다:\n" + found.joinToString("\n"))
    }
}
tasks.named("check") { dependsOn(checkReleaseAccess, checkReleaseContents) }

idea {
    module {
        inheritOutputDirs = true
    }
    project {
        settings {
            runConfigurations {
                add(Gradle("1. Run Client").apply {
                    setProperty("taskNames", listOf("runClient"))
                })
                add(Gradle("2. Run Server").apply {
                    setProperty("taskNames", listOf("runServer"))
                })
                add(Gradle("3. Run Obfuscated Client").apply {
                    setProperty("taskNames", listOf("runObfClient"))
                })
                add(Gradle("4. Run Obfuscated Server").apply {
                    setProperty("taskNames", listOf("runObfServer"))
                })
            }
            compiler.javac {
                afterEvaluate {
                    javacAdditionalOptions = "-encoding utf8"
                    moduleJavacAdditionalOptions = mutableMapOf(
                        (project.name + ".main") to tasks.compileJava.get().options.compilerArgs.joinToString(" ") { "\"$it\"" }
                    )
                }
            }
        }
    }
}

tasks.named("processIdeaSettings").configure {
    dependsOn("injectTags")
}

jacoco {
    toolVersion = "0.8.11"
}

tasks.named<JacocoReport>("jacocoTestReport") {
    reports {
        xml.required.set(true)
        html.required.set(true)
        csv.required.set(false)
    }
}

/** 下载 CraftTweaker（不经过反混淆）并去掉重复的 zip 条目，返回去重后的 jar */
fun craftTweakerDedupedJar(): File {
    val out = layout.buildDirectory.file("dedup/crafttweaker-4.1.20.715.jar").get().asFile
    if (out.isFile) {
        return out
    }
    val raw = configurations.detachedConfiguration(dependencies.create("curse.maven:crafttweaker-239197:8051578"))
        .apply { isTransitive = false }
        .singleFile
    out.parentFile.mkdirs()
    val seen = HashSet<String>()
    ZipInputStream(raw.inputStream().buffered()).use { input ->
        ZipOutputStream(out.outputStream().buffered()).use { output ->
            while (true) {
                val entry = input.nextEntry ?: break
                if (seen.add(entry.name)) {
                    output.putNextEntry(ZipEntry(entry.name))
                    input.copyTo(output)
                    output.closeEntry()
                }
            }
        }
    }
    return out
}

