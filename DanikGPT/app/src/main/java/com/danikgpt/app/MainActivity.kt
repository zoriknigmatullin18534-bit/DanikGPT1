package com.danikgpt.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Bg = Color(0xFF171717)
private val Panel = Color(0xFF212121)
private val Panel2 = Color(0xFF2B2B2B)
private val Accent = Color(0xFFE53945)
private val MainText = Color(0xFFF4F4F4)
private val Muted = Color(0xFFAAAAAA)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("danik_gpt", MODE_PRIVATE)
        setContent {
            DanikGPTApp(
                initialServer = prefs.getString("server", "http://192.168.1.124:11434") ?: "http://192.168.1.124:11434",
                initialModel = prefs.getString("model", "qwen3-local") ?: "qwen3-local",
                saveSettings = { server, model ->
                    prefs.edit().putString("server", server).putString("model", model).apply()
                }
            )
        }
    }
}

private data class ChatMessage(val role: String, val content: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DanikGPTApp(
    initialServer: String,
    initialModel: String,
    saveSettings: (String, String) -> Unit
) {
    var server by remember { mutableStateOf(initialServer) }
    var model by remember { mutableStateOf(initialModel) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val messages = remember {
        mutableStateListOf(ChatMessage("assistant", "Привет! Я Danik GPT. Чем могу помочь?"))
    }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            background = Bg,
            surface = Panel,
            onBackground = MainText,
            onSurface = MainText
        )
    ) {
        Scaffold(
            containerColor = Bg,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Danik GPT", color = MainText, fontWeight = FontWeight.SemiBold, fontSize = 19.sp)
                            Text("Локальный помощник", color = Muted, fontSize = 11.sp)
                        }
                    },
                    navigationIcon = {
                        Box(
                            Modifier.padding(start = 12.dp, end = 8.dp)
                                .size(34.dp).background(Accent, RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("D", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            if (!busy) {
                                messages.clear()
                                messages.add(ChatMessage("assistant", "Новый чат начат. Чем могу помочь?"))
                                error = null
                            }
                        }) {
                            Icon(Icons.Default.Add, contentDescription = "Новый чат", tint = MainText)
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Настройки", tint = MainText)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
                )
            },
            bottomBar = {
                Column(Modifier.fillMaxWidth().background(Bg).navigationBarsPadding()) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                            .background(Panel2, RoundedCornerShape(26.dp)).padding(start = 16.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                            textStyle = androidx.compose.ui.text.TextStyle(color = MainText, fontSize = 15.sp),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(Accent),
                            decorationBox = { inner ->
                                Box {
                                    if (draft.isEmpty()) Text("Спросите что-нибудь", color = Muted, fontSize = 15.sp)
                                    inner()
                                }
                            },
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = {
                                submitMessage(draft, messages, server, model, scope,
                                    { draft = it }, { busy = it }, { error = it })
                            })
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            enabled = draft.isNotBlank() && !busy,
                            onClick = {
                                submitMessage(draft, messages, server, model, scope,
                                    { draft = it }, { busy = it }, { error = it })
                            },
                            modifier = Modifier.size(42.dp).background(if (draft.isNotBlank() && !busy) Accent else Color(0xFF555555), CircleShape)
                        ) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Отправить", tint = Color.White)
                        }
                    }
                    Text(
                        "Ответы создаёт модель ${model}. Компьютер должен быть включён.",
                        color = Muted, fontSize = 10.sp,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp)
                    )
                }
            }
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    itemsIndexed(messages) { _, msg ->
                        if (msg.role == "user") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                Text(
                                    msg.content,
                                    color = MainText,
                                    fontSize = 15.sp,
                                    modifier = Modifier.widthIn(max = 310.dp)
                                        .background(Panel2, RoundedCornerShape(20.dp))
                                        .padding(horizontal = 15.dp, vertical = 12.dp)
                                )
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                Box(
                                    Modifier.padding(top = 2.dp, end = 10.dp).size(28.dp)
                                        .background(Accent, RoundedCornerShape(9.dp)),
                                    contentAlignment = Alignment.Center
                                ) { Text("D", color = Color.White, fontWeight = FontWeight.Bold) }
                                Text(
                                    msg.content,
                                    color = MainText,
                                    fontSize = 15.sp,
                                    lineHeight = 22.sp,
                                    modifier = Modifier.weight(1f).padding(top = 4.dp)
                                )
                            }
                        }
                    }
                    if (busy) item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(16.dp), color = Accent, strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text("Danik GPT думает…", color = Muted, fontSize = 13.sp)
                        }
                    }
                }
                LaunchedEffect(messages.size, busy) {
                    if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
                }
                error?.let {
                    Text(it, color = Color(0xFFFF7777), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
        }

        if (showSettings) {
            AlertDialog(
                onDismissRequest = { showSettings = false },
                containerColor = Panel,
                title = { Text("Подключение к компьютеру", color = MainText) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Адрес Ollama", color = Muted, fontSize = 12.sp)
                        OutlinedTextField(
                            value = server, onValueChange = { server = it },
                            singleLine = true, placeholder = { Text("http://192.168.1.124:11434") }
                        )
                        Text("Модель Ollama", color = Muted, fontSize = 12.sp)
                        OutlinedTextField(value = model, onValueChange = { model = it }, singleLine = true)
                        Text("Телефон и компьютер должны быть в одной Wi-Fi сети.", color = Muted, fontSize = 11.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        server = server.trim().removeSuffix("/")
                        model = model.trim()
                        saveSettings(server, model)
                        showSettings = false
                    }) { Text("Сохранить", color = Accent) }
                },
                dismissButton = {
                    TextButton(onClick = { showSettings = false }) { Text("Отмена", color = Muted) }
                }
            )
        }
    }
}

private fun submitMessage(
    currentDraft: String,
    messages: MutableList<ChatMessage>,
    server: String,
    model: String,
    scope: kotlinx.coroutines.CoroutineScope,
    setDraft: (String) -> Unit,
    setBusy: (Boolean) -> Unit,
    setError: (String?) -> Unit
) {
    val prompt = currentDraft.trim()
    if (prompt.isEmpty() || server.isBlank() || model.isBlank()) return
    setDraft("")
    messages.add(ChatMessage("user", prompt))
    val history = messages.toList()
    setBusy(true)
    setError(null)
    scope.launch {
        try {
            val answer = withContext(Dispatchers.IO) { askOllama(server, model, history) }
            messages.add(ChatMessage("assistant", answer))
        } catch (e: Exception) {
            setError(e.message ?: "Не удалось подключиться к Ollama")
        } finally {
            setBusy(false)
        }
    }
}

private fun askOllama(server: String, model: String, history: List<ChatMessage>): String {
    val url = URL("${server.trimEnd('/')}/api/chat")
    val connection = (url.openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 180000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
    }
    try {
        val jsonMessages = JSONArray()
        history.forEach { msg ->
            jsonMessages.put(JSONObject().put("role", msg.role).put("content", msg.content))
        }
        val payload = JSONObject()
            .put("model", model)
            .put("messages", jsonMessages)
            .put("stream", false)
        connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (code !in 200..299) throw IllegalStateException("Ollama вернула ошибку HTTP $code: $response")
        val root = JSONObject(response)
        return root.optJSONObject("message")?.optString("content")
            ?.takeIf { it.isNotBlank() } ?: "Модель вернула пустой ответ."
    } finally {
        connection.disconnect()
    }
}
