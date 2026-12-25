// Pipeline OCR en Kotlin pur (sans Android) : testable sur le Mac contre les
// mêmes images que les scripts Python de export/.
plugins {
    kotlin("jvm")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions.jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
}

val onnxruntimeVersion = "1.30.0"

dependencies {
    // Analyse morphologique (découpage en mots, lectures, conjugaisons), dictionnaire IPADIC inclus
    implementation("com.atilika.kuromoji:kuromoji-ipadic:0.9.0")

    // Fourni par onnxruntime-android dans l'appli, par onnxruntime (JVM) dans les tests
    compileOnly("com.microsoft.onnxruntime:onnxruntime:$onnxruntimeVersion")

    testImplementation("com.microsoft.onnxruntime:onnxruntime:$onnxruntimeVersion")
    testImplementation(kotlin("test"))
    testImplementation("org.json:json:20250517")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("models.dir", rootProject.file("../export/out").absolutePath)
    systemProperty("repo.dir", rootProject.file("..").absolutePath)
    System.getProperty("probe")?.let { systemProperty("probe", it) }
    maxHeapSize = "2g"
    testLogging {
        events("passed", "failed")
        showStandardStreams = true
    }
}

// Mots courants en hiragana pour le découpage (voir KanaIndex.kt) : gradlew :core:kanaIndex -Pwords=<tsv>
tasks.register<JavaExec>("kanaIndex") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "dev.marc.japanesehelper.core.KanaIndexKt"
    maxHeapSize = "2g"
    val words = providers.gradleProperty("words").orNull ?: "kana_words.tsv"
    args(rootProject.file(words).absolutePath, file("src/main/resources/dev/marc/japanesehelper/core/text/kana.bin").absolutePath)
}
