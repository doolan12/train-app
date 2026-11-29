@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.doolan.train.coach.AppState
import com.doolan.train.coach.ChatMessage
import com.doolan.train.coach.CoachAction
import com.doolan.train.coach.CoachActions
import com.doolan.train.coach.Change
import com.doolan.train.coach.CoachApi
import com.doolan.train.coach.CoachContext
import com.doolan.train.coach.CoachData
import com.doolan.train.coach.Provider
import com.doolan.train.data.CoachStore
import com.doolan.train.data.FoodStore
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.training.ExerciseRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

/** Only services with a free tier are offered. "Other" is for any further free service. */
private val FREE_PROVIDERS = listOf(Provider.GEMINI, Provider.GROQ, Provider.OPENROUTER, Provider.CUSTOM)

private val SUGGESTIONS = listOf(
    "Review my last 2 weeks of training and food",
    "Which of my lifts has stalled, and what should I change?",
    "Am I on track for my bodyweight goal?",
    "Move my long run to the weekend",
    "Swap an exercise I don't like",
)

@Composable
fun CoachScreen(profileStore: ProfileStore, trainingStore: TrainingStore, repo: ExerciseRepo?, onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { CoachStore(context) }
    var showSettings by remember { mutableStateOf(!store.isSetUp) }

    if (showSettings) {
        CoachSettings(
            store = store,
            onBack = { if (store.isSetUp) showSettings = false else onBack() },
            onSaved = { showSettings = false },
        )
    } else {
        CoachChat(
            store = store,
            profileStore = profileStore,
            trainingStore = trainingStore,
            repo = repo,
            onBack = onBack,
            onSettings = { showSettings = true },
        )
    }
}

private fun gather(context: Context, profileStore: ProfileStore, trainingStore: TrainingStore, repo: ExerciseRepo?): CoachData {
    val today = LocalDate.now()
    return CoachData(
        today = today,
        profile = profileStore.loadProfile(),
        targets = savedTargets(profileStore, trainingStore, today),
        week = trainingStore.loadWeekPlan(),
        program = trainingStore.loadProgram(),
        sessions = trainingStore.loadSessions(),
        runPlan = trainingStore.loadRunProgram(),
        runs = trainingStore.loadRuns(),
        food = FoodStore(context).loadEntries(),
        weights = trainingStore.loadWeights(),
        swapOptions = { id -> repo?.alternatives(id)?.map { it.name } ?: emptyList() },
        exerciseName = { id -> repo?.name(id) ?: id.replace('_', ' ') },
    )
}

private fun exerciseName(repo: ExerciseRepo?, id: String) = repo?.name(id) ?: id.replace('_', ' ')

/** A library exercise id for a name the coach gave, lifting exercises only. */
private fun findExercise(repo: ExerciseRepo?, text: String): String? {
    repo ?: return null
    val ids = repo.all.filter { it.category in ExerciseRepo.LIFTING_CATEGORIES }.map { it.id }
    return CoachActions.matchName(text, ids) { repo.name(it) }
}

private fun currentState(profileStore: ProfileStore, trainingStore: TrainingStore) = AppState(
    program = trainingStore.loadProgram(),
    week = trainingStore.loadWeekPlan(),
    runPlan = trainingStore.loadRunProgram(),
    targets = savedTargets(profileStore, trainingStore, LocalDate.now()),
)

private fun save(change: Change, profileStore: ProfileStore, trainingStore: TrainingStore) {
    change.program?.let { trainingStore.saveProgram(it) }
    change.week?.let { trainingStore.saveWeekPlan(it) }
    change.runPlan?.let { trainingStore.saveRunProgram(it) }
    change.targets?.let {
        profileStore.saveCustom(it)
        profileStore.useCustom = true
    }
}

/** What the AI is told about its own earlier suggestions, so it remembers them. */
private fun forAi(m: ChatMessage): ChatMessage {
    val raw = m.actions ?: return m
    val applied = if (m.applied.isEmpty()) "none applied yet" else "applied: " + m.applied.joinToString { "#${it + 1}" }
    return m.copy(content = m.content + "\n[Changes I suggested: $raw ($applied)]")
}

@Composable
private fun CoachChat(
    store: CoachStore,
    profileStore: ProfileStore,
    trainingStore: TrainingStore,
    repo: ExerciseRepo?,
    onBack: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember { mutableStateOf(store.loadChat()) }
    var input by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var requestId by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, sending, error) {
        val count = listState.layoutInfo.totalItemsCount
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    fun ask(history: List<ChatMessage>) {
        sending = true
        error = null
        val myRequest = ++requestId
        scope.launch {
            val data = withContext(Dispatchers.IO) { gather(context, profileStore, trainingStore, repo) }
            runCatching {
                CoachApi.chat(
                    store.baseUrl,
                    store.apiKey,
                    store.model,
                    CoachContext.systemPrompt(data),
                    history.map(::forAi),
                    onAttempt = { m -> if (myRequest == requestId) status = "Asking $m…" },
                )
            }.also { if (myRequest != requestId) return@launch }.onSuccess { reply ->
                val (text, actions) = CoachActions.split(reply)
                val all = history + ChatMessage(
                    "assistant",
                    CoachApi.plainText(text),
                    LocalDateTime.now().format(STAMP),
                    actions = actions?.takeIf { CoachActions.parse(it).isNotEmpty() },
                )
                messages = all
                store.saveChat(all)
            }.onFailure {
                error = it.message ?: "Something went wrong. Try again."
            }
            sending = false
            status = null
        }
    }

    fun send(text: String) {
        val q = text.trim()
        if (q.isEmpty() || sending) return
        val updated = messages + ChatMessage("user", q, LocalDateTime.now().format(STAMP))
        messages = updated
        store.saveChat(updated)
        input = ""
        ask(updated)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Coach") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
                actions = {
                    if (messages.isNotEmpty()) TextButton(onClick = { confirmClear = true }) { Text("Clear") }
                    TextButton(onClick = onSettings) { Text("Settings") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (messages.isEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Ask about your training, running or food. The coach sees your plans, lift history, " +
                                    "runs, bodyweight and food log, so its answers are about you.",
                            )
                            Text(
                                "It can also change things for you: swap exercises, set your food targets, change or " +
                                    "move runs, and rearrange your week. Each change shows an Apply button, so nothing " +
                                    "changes until you tap it.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                "It gives general coaching, not medical advice. For pain or injury, see a GP or physio.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            SUGGESTIONS.forEach { s ->
                                OutlinedButton(onClick = { send(s) }, modifier = Modifier.fillMaxWidth()) { Text(s) }
                            }
                        }
                    }
                }
                itemsIndexed(messages) { i, m ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Bubble(m)
                        if (m.actions != null) {
                            ActionCards(
                                message = m,
                                prepare = { a ->
                                    CoachActions.prepare(
                                        a,
                                        currentState(profileStore, trainingStore),
                                        { findExercise(repo, it) },
                                        { exerciseName(repo, it) },
                                    )
                                },
                                onApply = { index, change ->
                                    save(change, profileStore, trainingStore)
                                    val updated = messages.toMutableList()
                                    updated[i] = m.copy(applied = (m.applied + index).distinct())
                                    messages = updated
                                    store.saveChat(updated)
                                },
                            )
                        }
                    }
                }
                if (sending) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                status ?: "Coach is thinking…",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {
                                requestId++
                                sending = false
                                status = null
                                error = "Cancelled."
                            }) { Text("Cancel") }
                        }
                    }
                }
                error?.let { e ->
                    item {
                        Column {
                            WarningText(e)
                            if (messages.lastOrNull()?.role == "user") {
                                TextButton(onClick = { ask(messages) }) { Text("Try again") }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Ask your coach…") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    maxLines = 4,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { send(input) }, enabled = input.isNotBlank() && !sending) { Text("Send") }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear the chat?") },
            text = { Text("This deletes the conversation from this phone.") },
            confirmButton = {
                TextButton(onClick = {
                    messages = emptyList()
                    store.saveChat(emptyList())
                    error = null
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ActionCards(
    message: ChatMessage,
    prepare: (CoachAction) -> com.doolan.train.coach.Prepared,
    onApply: (Int, Change) -> Unit,
) {
    val actions = remember(message.actions) { CoachActions.parse(message.actions) }
    actions.forEachIndexed { index, action ->
        val done = index in message.applied
        val prepared = remember(message.actions, message.applied, index) { prepare(action) }
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "Suggested change",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                val change = prepared.change
                when {
                    done -> {
                        Text(change?.summary ?: "Change applied.", color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Text("✓ Applied", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                    change != null -> {
                        Text(change.summary, color = MaterialTheme.colorScheme.onTertiaryContainer)
                        Button(onClick = { onApply(index, change) }) { Text("Apply") }
                    }
                    else -> Text(
                        prepared.problem ?: "This change can't be applied.",
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun Bubble(m: ChatMessage) {
    val mine = m.role == "user"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
    ) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
            ),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Text(m.content, modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
private fun CoachSettings(store: CoachStore, onBack: () -> Unit, onSaved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var provider by remember { mutableStateOf(store.provider) }
    var key by remember { mutableStateOf(store.apiKey) }
    var model by remember { mutableStateOf(store.model.ifBlank { store.provider.fallbackModel }) }
    var base by remember { mutableStateOf(store.customBaseUrl) }
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var choices by remember { mutableStateOf<List<String>>(emptyList()) }
    val effectiveBase = if (provider == Provider.CUSTOM) base.trim() else provider.baseUrl

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Coach settings") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Connect the coach to a free AI service using your own free key.")

            SectionTitle("AI service")
            ChipRow(FREE_PROVIDERS.map { it.label }, FREE_PROVIDERS.indexOf(provider).coerceAtLeast(0)) {
                val next = FREE_PROVIDERS[it]
                if (model.isBlank() || Provider.entries.any { p -> p.fallbackModel == model }) model = next.fallbackModel
                provider = next
                status = null
            }
            Text(provider.note, style = MaterialTheme.typography.bodySmall)

            if (provider == Provider.CUSTOM) {
                OutlinedTextField(
                    value = base,
                    onValueChange = { base = it },
                    label = { Text("Service address (usually ends in /v1/)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = key,
                onValueChange = { key = it.trim() },
                label = { Text("API key") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                enabled = key.isNotBlank() && effectiveBase.isNotBlank() && !checking,
                onClick = {
                    checking = true
                    status = "Checking…"
                    scope.launch {
                        runCatching { CoachApi.listModels(effectiveBase, key) }
                            .onSuccess { ids ->
                                val pick = CoachApi.chooseChatModel(provider, ids)
                                if (pick != null) model = pick
                                choices = CoachApi.modelChoices(provider, ids, pick)
                                status = "Key works." + (pick?.let { " Using $it." } ?: " Type a model name below.")
                            }
                            .onFailure { status = it.message ?: "Check failed." }
                        checking = false
                    }
                },
            ) { Text("Check key") }

            OutlinedTextField(
                value = model,
                onValueChange = { model = it.trim() },
                label = { Text("Model") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            status?.let { Text(it, fontWeight = FontWeight.SemiBold) }
            if (choices.isNotEmpty()) {
                Text(
                    "Pick your model (if it's often busy, try another):",
                    style = MaterialTheme.typography.bodySmall,
                )
                ChipRow(choices, choices.indexOf(model).coerceAtLeast(0)) { model = choices[it] }
            }

            WarningText(
                "Each question sends a summary of your training, runs and food to ${provider.label}. " +
                    "Your key is stored only on this phone and isn't included in backups.",
            )

            Button(
                enabled = key.isNotBlank() && model.isNotBlank() && effectiveBase.isNotBlank(),
                onClick = {
                    store.provider = provider
                    store.apiKey = key
                    store.model = model
                    store.customBaseUrl = base
                    onSaved()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Save") }
        }
    }
}
