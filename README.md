# Nose-

## Compilar la app

El proyecto Android está en `app/`. En Android Studio, abre la carpeta del repositorio y ejecuta la configuración de Gradle. También puedes compilar desde una terminal con Gradle instalado:

```bash
gradle assembleDebug
```

El APK de depuración se crea en `app/build/outputs/apk/debug/app-debug.apk`. El workflow de GitHub Actions compila ese APK y lo publica como artefacto `nose-debug-apk`.

En la pantalla **Crear**, puedes generar desde texto o elegir **Subir foto**, escribir los cambios deseados y pulsar **Editar foto**. La imagen se reduce a un máximo de 1536 px por lado y se envía a Gemini; no se necesita permiso general para acceder a la galería. La generación de video no está incluida.

## Configurar la clave API de Gemini

Obtén una clave de Gemini API en Google AI Studio. En la app, abre la pantalla **Crear**, pega la clave en **Clave API de Gemini** y pulsa **Guardar clave**. La app la cifra con Android Keystore y la conserva en el dispositivo; puedes quitarla con **Borrar**. No hace falta editar `local.properties` ni reconstruir la app para añadir la clave.

La app llama a `gemini-2.5-flash-image` para recibir la imagen en base64. La clave cifrada en el dispositivo aún se utiliza desde una app cliente; para una aplicación publicada o de producción, usa un backend propio para protegerla.