plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

/**
 * Numarul versiunii creste la fiecare compilare de pe GitHub.
 *
 * Android refuza sa instaleze peste o aplicatie existenta un APK cu versionCode
 * mai mic. Compilarile locale raman la 1, deci dupa ce ai instalat o versiune
 * de pe GitHub va trebui sa dezinstalezi inainte de a instala una locala.
 */
val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "ro.upt.tahoapp"
    compileSdk = 34

    defaultConfig {
        applicationId = "ro.upt.tahoapp"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.2.$buildNumber"
    }

    /**
     * Semnare cu o cheie fixa, pastrata in repository.
     *
     * Fara ea, Gradle genereaza automat o cheie de depanare noua la fiecare
     * compilare. Cum fiecare rulare GitHub porneste pe o masina curata, cheia
     * era alta de fiecare data, iar Android refuza sa actualizeze o aplicatie
     * semnata cu alta cheie — de aici obligatia de a dezinstala, si pierderea
     * datelor odata cu ea.
     *
     * Cheia NU este secreta si nu trebuie sa fie. Aplicatia nu se publica in
     * Play Store. Consecinta acceptata: oricine are acces la repository poate
     * compila un APK pe care Android il considera aceeasi aplicatie. Daca
     * proiectul ajunge vreodata sa fie distribuit public, cheia trebuie
     * inlocuita cu una pastrata ca secret GitHub.
     */
    signingConfigs {
        create("comun") {
            storeFile = file("../keystore/tahoapp.jks")
            storePassword = "tahoapp"
            keyAlias = "tahoapp"
            keyPassword = "tahoapp"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("comun")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("comun")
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
    }
}

/**
 * Room scrie aici schema fiecarei versiuni, in format JSON.
 *
 * Fisierele se pastreaza in repository. Fara ele nu se poate verifica daca o
 * migrare produce exact schema pe care o asteapta codul — verificarea se face
 * comparand JSON-ul versiunii vechi cu cel al versiunii noi.
 */
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    val room = "2.6.1"

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Supravegherea periodica a serviciului de monitorizare
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    testImplementation("junit:junit:4.13.2")
}
