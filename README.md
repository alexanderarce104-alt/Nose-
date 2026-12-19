# Nose-

## Compilar la app

El proyecto Android está en `app/`. En Android Studio, abre la carpeta del repositorio y ejecuta la configuración de Gradle. También puedes compilar desde una terminal con Gradle instalado:

```bash
gradle assembleDebug
```

El APK de depuración se crea en `app/build/outputs/apk/debug/app-debug.apk`. El workflow de GitHub Actions compila ese APK y lo publica como artefacto `nose-debug-apk`.

En la pantalla **Crear**, puedes generar desde texto o elegir **Subir foto**, escribir los cambios deseados y pulsar **Editar foto**. La imagen se reduce a un máximo de 1536 px por lado y se envía a Gemini; no se necesita permiso general para acceder a la galería. La generación de video no está incluida.

## Configuración de Gemini para generar imágenes

Obtén una clave de Gemini API en Google AI Studio y guárdala localmente en `local.properties`:

```properties
GEMINI_API_KEY=tu_clave
```

Expónla como `BuildConfig.GEMINI_API_KEY` en el `build.gradle.kts` del módulo de la app:

```kotlin
import java.util.Properties

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use(::load)
    }
}

android {
    buildFeatures {
        buildConfig = true
    }
    defaultConfig {
        buildConfigField(
            "String",
            "GEMINI_API_KEY",
            "\"${localProperties.getProperty("GEMINI_API_KEY", "")}\""
        )
    }
}
```

Agrega permiso de red en `AndroidManifest.xml`:

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

La app llama a `gemini-2.5-flash-image` para recibir la imagen en base64. No publiques una clave real ni distribuyas una clave incorporada en el APK: las claves incluidas en una app cliente se pueden extraer. El APK generado por Actions no incluye clave, por lo que la generación requiere compilar con tu propia configuración local. Para producción, usa un backend propio que guarde la clave y llame a Gemini.