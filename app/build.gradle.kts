import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

/**
 * Lit une valeur dans local.properties, sinon dans une variable d'environnement (CI),
 * sinon la valeur par défaut. La base Supabase RouteAlerte est configurée par défaut :
 * la clé "anon" est publique par conception (elle est incluse dans chaque APK) et ne donne
 * accès qu'à la vue active_reports et aux fonctions create_report / vote_report.
 */
fun cfg(key: String, env: String, default: String = ""): String =
    localProps.getProperty(key)?.takeIf { it.isNotBlank() }
        ?: System.getenv(env)?.takeIf { it.isNotBlank() }
        ?: default

android {
    namespace = "com.routealerte.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.routealerte.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"

        buildConfigField("String", "SUPABASE_URL", "\"${cfg("supabase.url", "SUPABASE_URL", "https://wsdujogrosmjofppzbyr.supabase.co")}\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"${cfg("supabase.anonKey", "SUPABASE_ANON_KEY", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6IndzZHVqb2dyb3Ntam9mcHB6YnlyIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTYzMDUwOTEsImV4cCI6MjExMTg4MTA5MX0.-rQzPa3xh00CXtI-_-u_KH2_ql9bm-irNstxlYqrbH8")}\"")
        buildConfigField("String", "OSRM_URL", "\"${cfg("osrm.url", "OSRM_URL", "https://router.project-osrm.org")}\"")
        buildConfigField("String", "MAP_STYLE_URL", "\"${cfg("map.styleUrl", "MAP_STYLE_URL", "https://tiles.openfreemap.org/styles/liberty")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signé avec la clé de debug pour pouvoir installer l'APK directement.
            // Pour publier sur le Play Store, créez votre propre clé de signature.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.maplibre.gl:android-sdk:11.5.2")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
