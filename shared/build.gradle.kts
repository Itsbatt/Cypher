// Código que Android y escritorio comparten. Hoy es lógica pura (sin Android, sin Compose),
// así que el mismo código compila para los dos sin envoltorios.
//
// Con AGP 9 el target de Android de un módulo multiplataforma usa el plugin
// `com.android.kotlin.multiplatform.library`; `com.android.library` ya no se combina con KMP.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    android {
        namespace = "com.cypher.shared"
        compileSdk = 36
        minSdk = 29
    }

    jvm()
    // La misma versión que :app y :desktop. Sin esto, el target JVM de :shared usa el JDK
    // del daemon de Gradle (más nuevo) y el PC falla al cargar estas clases con
    // UnsupportedClassVersionError: letras y estadísticas dejaban de funcionar.
    jvmToolchain(17)

    sourceSets {
        commonMain.dependencies {
            // Las filas de escucha viajan como JSON entre el móvil y el PC.
            api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
