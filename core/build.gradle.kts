import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// The calendar and zmanim logic, as plain Kotlin on the JVM: no Android SDK on the classpath, so
// nothing here can reach for a Context, a resource or a widget — that is the app's side. What this
// module works out is worded by the app (see :app's i18n package).
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    // Everything the app may use is marked public on purpose; the rest stays internal.
    explicitApi()
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

lint {
    abortOnError = true
    warningsAsErrors = true
}

dependencies {
    // KosherJava's calendar types appear in this module's API (the app builds JewishCalendars too).
    api(libs.kosherjava.zmanim)
    // Only the @Immutable/@Stable annotations — no Compose runtime, no Android — so the app's Compose
    // compiler can trust these types without the module depending on Compose itself.
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.runtime.annotation)
    // Decodes the books' brotli blocks.
    implementation(libs.brotli.dec)

    testImplementation(libs.junit)
}

// The reader's tests read the bundled texts where the app keeps them.
tasks.test {
    val texts = layout.projectDirectory.dir("../app/src/main/assets/texts")
    inputs.dir(texts).withPropertyName("learningTexts").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.file(layout.projectDirectory.file("../app/src/main/assets/commentary-packs.tsv"))
        .withPropertyName("commentaryManifest").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(layout.projectDirectory.dir("../app/src/main/assets/commentary"))
        .withPropertyName("builtInCommentary").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("learningTexts", texts.asFile.parentFile.absolutePath)
    // The page view's margins, and its fonts for the screenshots DafPageScreenshotTest draws when asked to
    // (-PdafPageScreenshots=<folder>, with -PdafPagePacks=<folder of unpacked commentary packs> for the margins'
    // commentaries, -PdafPageScans=<folder of printed pages' scans> to draw each beside its scan,
    // -PdafPageWording=<folder of the unpacked Vilna wording downloads> and -PdafPageSquareFont=<font file> to try one,
    // -PdafPagePages=Shabbat:2a,… for other amudim).
    inputs.dir(layout.projectDirectory.dir("../app/src/main/assets/tzurat-hadaf"))
        .withPropertyName("pageMargins").withPathSensitivity(PathSensitivity.RELATIVE)
    systemProperty("dafPageFonts", layout.projectDirectory.dir("../app/src/main/res/font").asFile.absolutePath)
    providers.gradleProperty("dafPageScreenshots").orNull?.let { systemProperty("dafPageScreenshots", it) }
    providers.gradleProperty("dafPagePacks").orNull?.let { systemProperty("dafPagePacks", it) }
    providers.gradleProperty("dafPageScans").orNull?.let { systemProperty("dafPageScans", it) }
    providers.gradleProperty("dafPageWording").orNull?.let { systemProperty("dafPageWording", it) }
    providers.gradleProperty("dafPageSquareFont").orNull?.let { systemProperty("dafPageSquareFont", it) }
    providers.gradleProperty("dafPagePages").orNull?.let { systemProperty("dafPagePages", it) }
}
