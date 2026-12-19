package com.ejemplo.app

import android.app.Application
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

private val availableSizes = listOf(512, 768, 1024)

enum class ArtStyle(val label: String) {
    Illustration("Ilustración"),
    DigitalRealism("Realismo digital"),
    Fantasy("Fantasía"),
    ScienceFiction("Ciencia ficción"),
    Portrait("Retrato")
}

data class GenerationSettings(
    val style: ArtStyle = ArtStyle.Illustration,
    val size: Int = 512,
    val steps: Int = 30
)

data class HistoryItem(
    val id: Long,
    val prompt: String,
    val settings: GenerationSettings,
    val createdAt: Long,
    val image: Bitmap? = null
)

private class GeminiApiKeyStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    fun read(): String? {
        val encrypted = preferences.getString(ENCRYPTED_KEY, null) ?: return null
        val iv = preferences.getString(IV_KEY, null)
            ?: throw IllegalStateException("No se pudo leer la clave guardada.")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateSecretKey(),
            GCMParameterSpec(GCM_TAG_LENGTH_BITS, Base64.decode(iv, Base64.NO_WRAP))
        )
        return String(
            cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)),
            Charsets.UTF_8
        )
    }

    fun write(apiKey: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = Base64.encodeToString(cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val saved = preferences.edit()
            .putString(ENCRYPTED_KEY, encrypted)
            .putString(IV_KEY, iv)
            .commit()
        if (!saved) {
            throw IllegalStateException("No se pudo guardar la clave en el dispositivo.")
        }
    }

    fun clear() {
        if (!preferences.edit().clear().commit()) {
            throw IllegalStateException("No se pudo borrar la clave guardada.")
        }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEY_STORE)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return keyGenerator.generateKey()
    }

    companion object {
        private const val ANDROID_KEY_STORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "nose_gemini_api_key"
        private const val PREFERENCES_NAME = "secure_api_settings"
        private const val ENCRYPTED_KEY = "gemini_api_key"
        private const val IV_KEY = "gemini_api_key_iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
    }
}

class GeneratorViewModel(application: Application) : AndroidViewModel(application) {
    private val apiKeyStore by lazy { GeminiApiKeyStore(application) }

    var apiKey by mutableStateOf("")
        private set
    var isApiKeySaved by mutableStateOf(false)
        private set
    var prompt by mutableStateOf("")
        private set
    var settings by mutableStateOf(GenerationSettings())
        private set
    var isGenerating by mutableStateOf(false)
        private set
    var isLoadingImage by mutableStateOf(false)
        private set
    var inputImage by mutableStateOf<Bitmap?>(null)
        private set
    var result by mutableStateOf<HistoryItem?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    val history = mutableStateListOf<HistoryItem>()

    init {
        try {
            apiKey = apiKeyStore.read().orEmpty()
            isApiKeySaved = apiKey.isNotBlank()
        } catch (exception: Exception) {
            message = exception.message ?: "No se pudo leer la clave guardada."
        }
    }

    fun updateApiKey(value: String) {
        apiKey = value.take(MAX_API_KEY_LENGTH)
        isApiKeySaved = false
    }

    fun saveApiKey() {
        val key = apiKey.trim()
        if (key.isBlank()) {
            message = "Pega una clave API de Gemini antes de guardarla."
            return
        }
        try {
            apiKeyStore.write(key)
            apiKey = key
            isApiKeySaved = true
            message = "Clave de Gemini guardada de forma cifrada en este dispositivo."
        } catch (exception: Exception) {
            message = exception.message ?: "No se pudo guardar la clave de Gemini."
        }
    }

    fun clearApiKey() {
        try {
            apiKeyStore.clear()
            apiKey = ""
            isApiKeySaved = false
            message = "Clave de Gemini eliminada."
        } catch (exception: Exception) {
            message = exception.message ?: "No se pudo borrar la clave guardada."
        }
    }

    fun updatePrompt(value: String) {
        prompt = value.take(MAX_PROMPT_LENGTH)
    }

    fun updateStyle(value: ArtStyle) {
        settings = settings.copy(style = value)
    }

    fun updateSize(value: Int) {
        settings = settings.copy(size = value)
    }

    fun updateSteps(value: Int) {
        settings = settings.copy(steps = value)
    }

    fun loadImage(contentResolver: ContentResolver, uri: Uri) {
        if (isLoadingImage || isGenerating) return

        viewModelScope.launch {
            isLoadingImage = true
            message = null
            try {
                inputImage = decodeImage(contentResolver, uri)
                result = null
            } catch (exception: Exception) {
                message = exception.message ?: "No se pudo abrir la foto."
            } finally {
                isLoadingImage = false
            }
        }
    }

    fun clearInputImage() {
        inputImage = null
        result = null
    }

    fun generate() {
        if (prompt.isBlank() || apiKey.isBlank() || !isApiKeySaved || isGenerating || isLoadingImage) return

        viewModelScope.launch {
            isGenerating = true
            message = null
            try {
                val bitmap = generateImage(prompt, settings, inputImage, apiKey.trim())
                val now = System.currentTimeMillis()
                val item = HistoryItem(now, prompt, settings, now, bitmap)
                result = item
                history.add(0, item)
            } catch (exception: Exception) {
                message = exception.message ?: "No se pudo generar la imagen."
            } finally {
                isGenerating = false
            }
        }
    }

    private suspend fun generateImage(
        promptText: String,
        generationSettings: GenerationSettings,
        sourceImage: Bitmap?,
        apiKey: String
    ): Bitmap = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            throw IllegalStateException(
                "Agrega y guarda tu clave API de Gemini antes de generar imágenes."
            )
        }

        val requestParts = JSONArray().put(
            JSONObject().put(
                "text",
                if (sourceImage == null) {
                    "$promptText; estilo: ${generationSettings.style.label}"
                } else {
                    "Edita la foto adjunta según esta instrucción: $promptText. " +
                        "Estilo solicitado: ${generationSettings.style.label}."
                }
            )
        )
        if (sourceImage != null) {
            val imageBytes = ByteArrayOutputStream().use { output ->
                if (!sourceImage.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                    throw IllegalStateException("No se pudo preparar la foto para enviarla.")
                }
                output.toByteArray()
            }
            requestParts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", "image/jpeg")
                        .put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
                )
            )
        }

        val requestBody = JSONObject()
            .put(
                "contents",
                JSONArray().put(
                    JSONObject().put("parts", requestParts)
                )
            )
            .put(
                "generationConfig",
                JSONObject()
                    .put("responseModalities", JSONArray().put("TEXT").put("IMAGE"))
                    .put("imageConfig", JSONObject().put("aspectRatio", "1:1"))
            )

        val connection = (URL(GEMINI_IMAGES_ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 30_000
            readTimeout = 120_000
            doOutput = true
            setRequestProperty("x-goog-api-key", apiKey)
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }

        try {
            connection.outputStream.use { output ->
                output.write(requestBody.toString().toByteArray(Charsets.UTF_8))
            }

            val responseCode = connection.responseCode
            val responseStream = if (responseCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }
            val responseText = responseStream?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (responseCode !in 200..299) {
                val errorMessage = try {
                    JSONObject(responseText)
                        .optJSONObject("error")
                        ?.optString("message")
                        ?.takeIf { it.isNotBlank() }
                } catch (_: Exception) {
                    null
                }
                throw IllegalStateException(
                    errorMessage ?: "Error $responseCode de la API de Google Gemini."
                )
            }

            val parts = JSONObject(responseText)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?: throw IllegalStateException("Gemini no devolvió contenido.")
            var imageData: String? = null
            for (index in 0 until parts.length()) {
                val part = parts.optJSONObject(index) ?: continue
                imageData = part.optJSONObject("inlineData")?.optString("data")
                    ?: part.optJSONObject("inline_data")?.optString("data")
                if (!imageData.isNullOrBlank()) {
                    break
                }
            }
            val encodedImage = imageData?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Gemini no devolvió una imagen.")

            val bytes = Base64.decode(encodedImage, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("La imagen devuelta no se pudo decodificar.")
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun decodeImage(
        contentResolver: ContentResolver,
        uri: Uri
    ): Bitmap = withContext(Dispatchers.IO) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo leer el archivo seleccionado.")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IllegalStateException("El archivo seleccionado no es una imagen válida.")
        }

        var sampleSize = 1
        while (
            bounds.outWidth / sampleSize > MAX_INPUT_IMAGE_DIMENSION ||
            bounds.outHeight / sampleSize > MAX_INPUT_IMAGE_DIMENSION
        ) {
            sampleSize *= 2
        }

        val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val imageStream = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("No se pudo volver a leer la foto.")
        imageStream.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IllegalStateException("No se pudo decodificar la foto.")
    }

    fun clearMessage() {
        message = null
    }

    fun savePlaceholder() {
        message = "Guardar la imagen todavía no está implementado."
    }

    companion object {
        const val MAX_PROMPT_LENGTH = 500
        const val MAX_API_KEY_LENGTH = 256
        const val MAX_INPUT_IMAGE_DIMENSION = 1536
        const val GEMINI_IMAGES_ENDPOINT =
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-image:generateContent"
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AppTheme {
                GeneratorScreen()
            }
        }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF9FA8FF),
            onPrimary = Color(0xFF1B1F4B),
            secondary = Color(0xFF6ED3C4),
            background = Color(0xFF0E0F13),
            surface = Color(0xFF161821),
            surfaceVariant = Color(0xFF232634),
            onBackground = Color(0xFFE6E8EF),
            onSurface = Color(0xFFE6E8EF),
            onSurfaceVariant = Color(0xFFA7ACBD)
        ),
        content = content
    )
}

@Composable
private fun GeneratorScreen(vm: GeneratorViewModel = viewModel()) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TabRow(selectedTabIndex = selectedTab) {
            Tab(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                text = { Text("Crear") }
            )
            Tab(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                text = { Text("Historial") }
            )
        }

        if (selectedTab == 0) {
            CreateScreen(vm)
        } else {
            HistoryScreen(vm.history)
        }
    }
}

@Composable
private fun CreateScreen(vm: GeneratorViewModel) {
    val context = LocalContext.current
    val selectedSizeIndex = availableSizes.indexOf(vm.settings.size).coerceAtLeast(0)
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            vm.loadImage(context.contentResolver, uri)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            "Generador de imágenes",
            style = MaterialTheme.typography.headlineSmall
        )
        Text(
            "Genera imágenes desde texto o sube una foto y describe cómo quieres modificarla.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Text("Clave API de Gemini", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = vm.apiKey,
            onValueChange = vm::updateApiKey,
            label = { Text("Pega aquí tu clave") },
            supportingText = {
                Text(
                    if (vm.isApiKeySaved) {
                        "Guardada cifrada en este dispositivo"
                    } else {
                        "Guárdala para habilitar la generación. No se incluye en el APK."
                    }
                )
            },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            enabled = !vm.isGenerating,
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = vm::saveApiKey,
                enabled = !vm.isGenerating && vm.apiKey.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) {
                Text("Guardar clave")
            }
            if (vm.apiKey.isNotBlank()) {
                TextButton(
                    onClick = vm::clearApiKey,
                    enabled = !vm.isGenerating
                ) {
                    Text("Borrar")
                }
            }
        }

        OutlinedTextField(
            value = vm.prompt,
            onValueChange = vm::updatePrompt,
            label = { Text("Describe la imagen o los cambios") },
            supportingText = {
                Text("${vm.prompt.length}/${GeneratorViewModel.MAX_PROMPT_LENGTH}")
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    photoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                enabled = !vm.isLoadingImage && !vm.isGenerating,
                modifier = Modifier.weight(1f)
            ) {
                Text(if (vm.inputImage == null) "Subir foto" else "Cambiar foto")
            }
            if (vm.inputImage != null) {
                OutlinedButton(
                    onClick = vm::clearInputImage,
                    enabled = !vm.isGenerating,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Quitar foto")
                }
            }
        }
        Text(
            "La foto seleccionada se enviará a Google Gemini para editarse.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (vm.isLoadingImage) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.height(20.dp), strokeWidth = 2.dp)
                Text("Cargando foto…")
            }
        }

        Text("Estilo", style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ArtStyle.entries) { style ->
                FilterChip(
                    selected = vm.settings.style == style,
                    onClick = { vm.updateStyle(style) },
                    label = { Text(style.label) }
                )
            }
        }

        Text(
            "Tamaño: ${vm.settings.size} × ${vm.settings.size} px",
            style = MaterialTheme.typography.titleSmall
        )
        Slider(
            value = selectedSizeIndex.toFloat(),
            onValueChange = { value ->
                val index = value.roundToInt().coerceIn(availableSizes.indices)
                vm.updateSize(availableSizes[index])
            },
            valueRange = 0f..availableSizes.lastIndex.toFloat(),
            steps = availableSizes.size - 2
        )

        Text("Pasos: ${vm.settings.steps}", style = MaterialTheme.typography.titleSmall)
        Slider(
            value = vm.settings.steps.toFloat(),
            onValueChange = { vm.updateSteps(it.roundToInt()) },
            valueRange = 10f..50f
        )

        Button(
            onClick = vm::generate,
            enabled = !vm.isGenerating && !vm.isLoadingImage &&
                vm.prompt.isNotBlank() && vm.apiKey.isNotBlank() && vm.isApiKeySaved,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (vm.isGenerating) {
                CircularProgressIndicator(
                    modifier = Modifier.height(20.dp),
                    strokeWidth = 2.dp
                )
                Text("  Generando imagen…")
            } else {
                Text(if (vm.inputImage == null) "Generar imagen" else "Editar foto")
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            val previewImage = vm.result?.image ?: vm.inputImage
            if (previewImage == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Aquí aparecerá la vista previa",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Image(
                    bitmap = previewImage.asImageBitmap(),
                    contentDescription = vm.result?.prompt ?: "Foto seleccionada para editar",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    vm.savePlaceholder()
                    Toast.makeText(context, vm.message, Toast.LENGTH_SHORT).show()
                },
                enabled = vm.result != null,
                modifier = Modifier.weight(1f)
            ) {
                Text("Guardar")
            }
            OutlinedButton(
                onClick = {
                    val text = vm.result?.prompt ?: return@OutlinedButton
                    val sendIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(sendIntent, "Compartir descripción")
                    )
                },
                enabled = vm.result != null,
                modifier = Modifier.weight(1f)
            ) {
                Text("Compartir texto")
            }
        }

        vm.message?.let { message ->
            Text(message, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun HistoryScreen(items: List<HistoryItem>) {
    if (items.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                "Todavía no hay generaciones",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    val dateFormat = remember {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(items, key = { it.id }) { item ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(item.prompt, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${item.settings.style.label} · ${item.settings.size} px · " +
                            "${item.settings.steps} pasos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        dateFormat.format(Date(item.createdAt)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
