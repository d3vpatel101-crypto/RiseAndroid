package app.rise

import android.app.Application
import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Toast
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.*
import androidx.lifecycle.compose.*
import kotlinx.coroutines.*

class RiseModel(app: Application) : AndroidViewModel(app) {
    val repo = (app as App).repo
    val state = repo.dao.stateFlow()
    val items = repo.dao.itemsFlow()
    val stages = repo.dao.stagesFlow()
    val logs = repo.dao.logs()

    fun refreshState() {
        viewModelScope.launch {
            repo.sync()
            refreshWidgets(getApplication<Application>())
        }
    }
    fun run(block: suspend Repo.() -> Unit) {
        viewModelScope.launch {
            repo.block()
            refreshWidgets(getApplication<Application>())
        }
    }
}

class MainActivity : ComponentActivity() {
    private val model: RiseModel by viewModels()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { MaterialTheme(darkColorScheme()) { Surface(Modifier.fillMaxSize()) { Screen(model) } } }
    }
}

@Composable
fun Screen(m: RiseModel) {
    val context = LocalContext.current
    val state by m.state.collectAsStateWithLifecycle(null)
    val items by m.items.collectAsStateWithLifecycle(emptyList())
    val stages by m.stages.collectAsStateWithLifecycle(emptyList())
    val logs by m.logs.collectAsStateWithLifecycle(emptyList())
    var tab by remember { mutableStateOf("Today") }
    var edit by remember { mutableStateOf<Pair<String, (String) -> Unit>?>(null) }
    var full by remember { mutableStateOf(false) }
    var pickingId by androidx.compose.runtime.saveable.rememberSaveable { mutableLongStateOf(0L) }
    var minutes by remember { mutableLongStateOf(0L) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        val stage = stages.find { it.id == pickingId }
        if (uri != null && stage != null) m.run {
            if (!setImage(stage, uri)) Toast.makeText(context, "Could not read that image", Toast.LENGTH_LONG).show()
        }
    }
    LifecycleResumeEffect(Unit) {
        m.refreshState()
        onPauseOrDispose { }
    }
    LaunchedEffect(state?.last) {
        while (true) {
            minutes = (midnight() - System.currentTimeMillis()) / 60000
            if (state?.last?.let { it < java.time.LocalDate.now().toString() } == true) m.refreshState()
            delay(1000)
        }
    }
    val s = state ?: return

    LazyColumn(Modifier.safeDrawingPadding().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row { listOf("Today", "History", "Settings").forEach { name -> TextButton({ tab = name }, enabled = tab != name) { Text(name) } } }
        }
        when (tab) {
            "Today" -> {
                item {
                    val stage = stages.getOrNull(s.level)
                    if (stage != null) StageImage(stage, Modifier.fillMaxWidth().height(320.dp).clickable { full = true })
                    Text("${stage?.name} · Stage ${s.level + 1}/${stages.size}", style = MaterialTheme.typography.headlineSmall)
                    Text("Streak ${s.streak} · ${risk(items)} · ${minutes / 60}h ${minutes % 60}m left")
                }
                for (avoid in listOf(false, true)) {
                    item { Text(if (avoid) "Habits to avoid (tick = avoided)" else "Tasks to do", style = MaterialTheme.typography.titleMedium) }
                    items(items.filter { it.avoid == avoid }, key = { it.id }) { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(item.done, { done -> m.run { act { st -> putItem(item.copy(done = done)); putState(st.copy(touched = true)) } } })
                            Text(item.text, Modifier.weight(1f))
                            TextButton({ edit = item.text to { t -> m.run { act { putItem(item.copy(text = t)) } } } }) { Text("Edit") }
                            TextButton({ m.run { act { deleteItem(item) } } }) { Text("Delete") }
                        }
                    }
                    item { OutlinedButton({ edit = "" to { t -> m.run { act { putItem(Item(text = t, avoid = avoid)) } } } }) { Text("Add") } }
                }
            }
            "History" -> items(logs, key = { it.id }) {
                Text("${it.date}: ${it.outcome}\nStage ${it.before} → ${it.after}, streak ${it.streak}")
            }
            else -> {
                items(stages, key = { it.id }) { stage ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Text("${stage.pos + 1}. ${stage.name}")
                            StageImage(stage, Modifier.size(72.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton({ pickingId = stage.id; picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) { Text("Image") }
                                TextButton({ edit = stage.name to { t -> m.run { act { putStage(stage.copy(name = t)) } } } }) { Text("Rename") }
                                TextButton({
                                    m.run { act { val other = stages().getOrNull(stage.pos - 1) ?: return@act
                                        putStage(other.copy(pos = stage.pos)); putStage(stage.copy(pos = other.pos)) } }
                                }) { Text("Move down rank") }
                                TextButton({ m.run { act { putState(it.copy(level = stage.pos)) } } }) { Text("Set current") }
                                TextButton({ m.run { deleteStage(stage) } }) { Text("Delete") }
                            }
                        }
                    }
                }
                item {
                    Button({ m.run { act { putStage(Stage(pos = stages().size, name = "New stage")) } } }) { Text("Add stage") }
                    Toggle("Forgotten day = hard reset", s.hardOnForgot) { v -> m.run { act { putState(it.copy(hardOnForgot = v)) } } }
                    Toggle("Missed task: streak −1 instead of reset", s.decayStreak) { v -> m.run { act { putState(it.copy(decayStreak = v)) } } }
                    OutlinedButton({ m.run { simulate() } }) { Text("Simulate next day (test)") }
                }
            }
        }
    }
    edit?.let { (initial, save) ->
        var text by remember(edit) { mutableStateOf(initial) }
        AlertDialog(onDismissRequest = { edit = null },
            text = { OutlinedTextField(text, { text = it }) },
            confirmButton = { TextButton({ if (text.isNotBlank()) save(text.trim()); edit = null }) { Text("Save") } })
    }
    val current = stages.getOrNull(s.level)
    if (full && current != null) Dialog({ full = false }) {
        StageImage(current, Modifier.fillMaxSize().clickable { full = false }, ContentScale.Fit)
    }
}

@Composable
fun StageImage(stage: Stage, modifier: Modifier, scale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val bitmap = remember(stage.id, stage.version) { BitmapFactory.decodeFile(imageFile(context, stage.id).path)?.asImageBitmap() }
    if (bitmap != null) Image(bitmap, stage.name, modifier, contentScale = scale)
    else Box(modifier, Alignment.Center) { Text("No image") }
}

@Composable
fun Toggle(label: String, value: Boolean, change: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, change)
    }
}
