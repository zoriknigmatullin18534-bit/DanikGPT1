package ru.nexusai.app

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import coil.compose.AsyncImage
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

private val client = OkHttpClient.Builder().callTimeout(180, TimeUnit.SECONDS).build()

data class ChatMessage(
    val role: String,
    val text: String,
    val imageData: String? = null,
    val mime: String? = null,
    val imageUrl: String? = null
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        setContent { NexusApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexusApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(context, "nexus_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }
    var apiKey by remember { mutableStateOf(prefs.getString("api_key", "") ?: "") }
    var model by remember { mutableStateOf(prefs.getString("model", "openrouter/free") ?: "openrouter/free") }
    var webSearch by remember { mutableStateOf(prefs.getBoolean("web_search", false)) }
    var imageGeneration by remember { mutableStateOf(prefs.getBoolean("image_generation", false)) }
    var showSettings by remember { mutableStateOf(apiKey.isBlank()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Готов к работе") }
    var selectedImage by remember { mutableStateOf<Pair<String,String>?>(null) }
    val messages = remember { mutableStateListOf<ChatMessage>() }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }

    LaunchedEffect(Unit) {
        tts = TextToSpeech(context) { }
        val saved = prefs.getString("chat_history", null)
        if (!saved.isNullOrBlank()) {
            try {
                val arr = JSONArray(saved)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    messages.add(ChatMessage(o.getString("role"), o.getString("text"), imageUrl = o.optString("imageUrl").takeIf { it.isNotBlank() }))
                }
            } catch (_: Exception) { status = "Не удалось восстановить историю" }
        }
    }
    LaunchedEffect(messages.size) {
        val arr = JSONArray()
        messages.takeLast(100).forEach { m ->
            arr.put(JSONObject().put("role", m.role).put("text", m.text).put("imageUrl", m.imageUrl ?: ""))
        }
        prefs.edit().putString("chat_history", arr.toString()).apply()
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                if (bytes != null && bytes.size <= 8 * 1024 * 1024) {
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    selectedImage = "data:$mime;base64,${Base64.encodeToString(bytes, Base64.NO_WRAP)}" to mime
                    status = "Изображение прикреплено"
                } else status = "Изображение больше 8 МБ"
            } catch (_: Exception) { status = "Не удалось прочитать изображение" }
        }
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) scope.launch {
            status = "Читаю PDF…"
            try {
                val extracted = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Не удалось открыть PDF")
                    require(bytes.size <= 20 * 1024 * 1024) { "PDF больше 20 МБ" }
                    PDDocument.load(bytes).use { doc ->
                        PDFTextStripper().getText(doc).take(45000)
                    }
                }
                input = (input + "\n\n[Текст из PDF]\n" + extracted).trim()
                status = if (extracted.isBlank()) "В PDF не найден текст (возможно, это скан)" else "Текст PDF добавлен в сообщение"
            } catch (e: Exception) { status = "Ошибка PDF: ${e.message}" }
        }
    }
    val voicePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            try {
                if (!SpeechRecognizer.isRecognitionAvailable(context)) { status = "Распознавание речи недоступно на устройстве"; return@rememberLauncherForActivityResult }
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { status = "Слушаю…" }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { status = "Обрабатываю голос…" }
                    override fun onError(error: Int) { status = "Не удалось распознать речь (код $error)"; recognizer.destroy() }
                    override fun onResults(results: Bundle?) {
                        val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        input = (input + " " + said).trim()
                        status = "Голос распознан"; recognizer.destroy()
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Говорите")
                })
            } catch (e: Exception) { status = "Голосовой ввод недоступен: ${e.message}" }
        } else status = "Разреши доступ к микрофону"
    }

    fun sendMessage() {
        val prompt = input.trim()
        val image = selectedImage
        if (apiKey.isBlank()) { showSettings = true; return }
        if (prompt.isEmpty() && image == null) return
        val userText = prompt.ifBlank { "Проанализируй изображение." }
        messages.add(ChatMessage("user", userText, image?.first, image?.second))
        input = ""; selectedImage = null; busy = true; status = "NEXUS AI думает…"
        scope.launch {
            try {
                val answer = askOpenRouter(apiKey, model, messages.toList(), webSearch, imageGeneration)
                messages.add(answer)
                status = "Готово"
            } catch (e: Exception) { status = "Ошибка: ${e.message ?: "неизвестная ошибка"}" }
            busy = false
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Color(0xFF9B8CFF), secondary = Color(0xFF63D7C8),
        background = Color(0xFF101018), surface = Color(0xFF1A1A26)
    )) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Column { Text("NEXUS AI", fontWeight = FontWeight.Bold); Text(model, fontSize = 10.sp, color = Color.LightGray) } },
                    actions = {
                        IconButton(onClick = { showSettings = true }) { Icon(Icons.Default.Settings, "Настройки") }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF171723), titleContentColor = Color.White)
                )
            },
            containerColor = Color(0xFF101018),
            bottomBar = {
                Column(Modifier.background(Color(0xFF171723)).padding(8.dp)) {
                    selectedImage?.let { Text("Изображение прикреплено", color = Color(0xFF9B8CFF), fontSize = 12.sp) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { imagePicker.launch("image/*") }) { Icon(Icons.Default.Image, "Добавить фото", tint = Color.White) }
                        IconButton(onClick = { pdfPicker.launch("application/pdf") }) { Text("PDF", color = Color.White, fontSize = 11.sp) }
                        IconButton(onClick = { voicePermission.launch(Manifest.permission.RECORD_AUDIO) }) { Icon(Icons.Default.Mic, "Голосовой ввод", tint = Color.White) }
                        BasicTextField(
                            value = input, onValueChange = { input = it },
                            modifier = Modifier.weight(1f).background(Color(0xFF292938), RoundedCornerShape(22.dp)).padding(13.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
                            decorationBox = { inner -> if (input.isEmpty()) Text("Сообщение…", color = Color.Gray); inner() }
                        )
                        IconButton(enabled = !busy && (input.isNotBlank() || selectedImage != null), onClick = { sendMessage() }) {
                            Icon(Icons.Default.Send, "Отправить", tint = Color(0xFF9B8CFF))
                        }
                    }
                    Text(status, color = Color.Gray, fontSize = 10.sp, modifier = Modifier.padding(start = 8.dp, top = 3.dp))
                }
            }
        ) { padding ->
            if (messages.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Привет! Я NEXUS AI", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Чат, фотографии, PDF, голос, поиск и генерация изображений.", color = Color.LightGray)
                    Spacer(Modifier.height(12.dp))
                    Text("Добавь API-ключ в настройках, чтобы начать.", color = Color(0xFF9B8CFF), fontSize = 13.sp)
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                    items(messages) { msg ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = if (msg.role == "user") Alignment.End else Alignment.Start) {
                            Text(if (msg.role == "user") "Ты" else "NEXUS AI", color = Color(0xFF9B8CFF), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Surface(color = if (msg.role == "user") Color(0xFF34304E) else Color(0xFF20202D), shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(msg.text, color = Color.White)
                                    msg.imageUrl?.let { url ->
                                        Spacer(Modifier.height(8.dp))
                                        AsyncImage(model = url, contentDescription = "Созданное изображение", modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp))
                                    }
                                    if (msg.role == "assistant" && msg.text.isNotBlank()) {
                                        TextButton(onClick = {
                                            tts?.language = Locale("ru", "RU")
                                            tts?.speak(msg.text, TextToSpeech.QUEUE_FLUSH, null, "nexus_reply")
                                        }) { Icon(Icons.Default.VolumeUp, null); Text("Озвучить") }
                                    }
                                }
                            }
                        }
                    }
                    if (busy) item { Text("NEXUS AI печатает…", color = Color.LightGray, modifier = Modifier.padding(12.dp)) }
                }
            }
        }

        if (showSettings) {
            var keyDraft by remember(apiKey) { mutableStateOf(apiKey) }
            var modelDraft by remember(model) { mutableStateOf(model) }
            var webDraft by remember(webSearch) { mutableStateOf(webSearch) }
            var imageDraft by remember(imageGeneration) { mutableStateOf(imageGeneration) }
            AlertDialog(
                onDismissRequest = { showSettings = false },
                title = { Text("Настройки NEXUS AI") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("OpenRouter API-ключ (хранится зашифрованно на телефоне)", fontSize = 12.sp)
                        OutlinedTextField(value = keyDraft, onValueChange = { keyDraft = it }, label = { Text("API-ключ") }, singleLine = true)
                        Text("Модель (openrouter/free автоматически выбирает бесплатную)", fontSize = 12.sp)
                        OutlinedTextField(value = modelDraft, onValueChange = { modelDraft = it }, label = { Text("ID модели") }, singleLine = true)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = webDraft, onCheckedChange = { webDraft = it })
                            Text("Поиск в интернете (может быть платным)", fontSize = 12.sp)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = imageDraft, onCheckedChange = { imageDraft = it })
                            Text("Генерация изображений (платная функция)", fontSize = 12.sp)
                        }
                        Text("Создать ключ: openrouter.ai/keys", fontSize = 11.sp, color = Color.Gray)
                    }
                },
                confirmButton = { TextButton(onClick = {
                    apiKey = keyDraft.trim(); model = modelDraft.trim().ifBlank { "openrouter/free" }
                    webSearch = webDraft; imageGeneration = imageDraft
                    prefs.edit().putString("api_key", apiKey).putString("model", model)
                        .putBoolean("web_search", webSearch).putBoolean("image_generation", imageGeneration).apply()
                    showSettings = false; status = "Настройки сохранены"
                }) { Text("Сохранить") } },
                dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Закрыть") } }
            )
        }
    }
}

private suspend fun askOpenRouter(
    key: String, model: String, history: List<ChatMessage>,
    webSearch: Boolean, imageGeneration: Boolean
): ChatMessage = withContext(Dispatchers.IO) {
    val arr = JSONArray()
    arr.put(JSONObject().put("role", "system").put("content",
        "Ты NEXUS AI — русскоязычный интеллектуальный помощник. Отвечай ясно, проверяй факты, обозначай неопределённость."))
    history.takeLast(24).forEach { m ->
        val content: Any = if (m.imageData != null) {
            JSONArray()
                .put(JSONObject().put("type", "text").put("text", m.text))
                .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", m.imageData)))
        } else m.text
        arr.put(JSONObject().put("role", m.role).put("content", content))
    }
    val bodyJson = JSONObject().put("model", model).put("messages", arr).put("temperature", 0.7)
    if (webSearch || imageGeneration) {
        val tools = JSONArray()
        if (webSearch) tools.put(JSONObject().put("type", "openrouter:web_search"))
        if (imageGeneration) tools.put(JSONObject().put("type", "openrouter:image_generation"))
        bodyJson.put("tools", tools)
    }
    val request = Request.Builder().url("https://openrouter.ai/api/v1/chat/completions")
        .addHeader("Authorization", "Bearer $key").addHeader("Content-Type", "application/json")
        .post(bodyJson.toString().toRequestBody("application/json".toMediaType())).build()
    client.newCall(request).execute().use { response ->
        val raw = response.body?.string().orEmpty()
        if (!response.isSuccessful) throw Exception("HTTP ${response.code}: ${raw.take(500)}")
        val message = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        val content = message.opt("content")
        var text = ""
        var imageUrl: String? = null
        if (content is String) text = content
        else if (content is JSONArray) {
            for (i in 0 until content.length()) {
                val part = content.optJSONObject(i) ?: continue
                if (part.optString("type") == "text") text += part.optString("text") + "\n"
                val img = part.optJSONObject("image_url")?.optString("url")
                if (!img.isNullOrBlank() && img.startsWith("http")) imageUrl = img
            }
        }
        val images = message.optJSONArray("images")
        if (imageUrl == null && images != null && images.length() > 0) {
            imageUrl = images.optJSONObject(0)?.optJSONObject("image_url")?.optString("url")
        }
        if (text.isBlank()) text = if (imageUrl != null) "Изображение создано." else "Модель вернула пустой ответ."
        ChatMessage("assistant", text.trim(), imageUrl = imageUrl)
    }
}
