@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.doolan.train.data.FoodStore
import com.doolan.train.data.ProfileStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.food.AustralianFoods
import com.doolan.train.food.FatSecret
import com.doolan.train.food.FatSecretException
import com.doolan.train.food.FoodApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.doolan.train.food.FoodApiException
import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodItem
import com.doolan.train.food.FoodMath
import com.doolan.train.food.Meal
import com.doolan.train.food.Totals
import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.formatKm
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private sealed interface FoodView {
    data object Diary : FoodView
    data object Targets : FoodView
    data class Add(val meal: Meal) : FoodView
}

private val DAY_FORMAT = DateTimeFormatter.ofPattern("EEE d MMM")

private fun n(d: Double): String = d.roundToInt().toString()

@Composable
fun FoodScreen(profileStore: ProfileStore, trainingStore: TrainingStore) {
    val context = LocalContext.current
    val foodStore = remember { FoodStore(context) }
    var entries by remember { mutableStateOf(foodStore.loadEntries()) }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var view by remember { mutableStateOf<FoodView>(FoodView.Diary) }
    var targetsVersion by remember { mutableIntStateOf(0) }
    val targets = remember(targetsVersion) { savedTargets(profileStore, trainingStore, LocalDate.now()) }

    fun save(list: List<FoodEntry>) {
        entries = list
        foodStore.saveEntries(list)
    }

    androidx.activity.compose.BackHandler(enabled = view != FoodView.Diary) {
        if (view == FoodView.Targets) targetsVersion++
        view = FoodView.Diary
    }
    when (val v = view) {
        FoodView.Targets -> MacroScreen(profileStore, trainingStore, onBack = {
            targetsVersion++
            view = FoodView.Diary
        })
        is FoodView.Add -> AddFoodScreen(
            meal = v.meal,
            foodStore = foodStore,
            recent = FoodMath.recentFoods(entries),
            onBack = { view = FoodView.Diary },
            onAdd = { food, grams ->
                save(entries + FoodEntry(day, v.meal, food, grams))
                view = FoodView.Diary
            },
        )
        FoodView.Diary -> DiaryScreen(
            day = LocalDate.parse(day),
            entries = entries,
            targets = targets,
            onDayChange = { day = it.toString() },
            onEditTargets = { view = FoodView.Targets },
            onAdd = { meal -> view = FoodView.Add(meal) },
            onUpdate = { index, grams ->
                save(entries.mapIndexed { i, e -> if (i == index) e.copy(grams = grams) else e })
            },
            onDelete = { index -> save(entries.filterIndexed { i, _ -> i != index }) },
        )
    }
}

@Composable
private fun DiaryScreen(
    day: LocalDate,
    entries: List<FoodEntry>,
    targets: MacroTargets?,
    onDayChange: (LocalDate) -> Unit,
    onEditTargets: () -> Unit,
    onAdd: (Meal) -> Unit,
    onUpdate: (Int, Double) -> Unit,
    onDelete: (Int) -> Unit,
) {
    val today = LocalDate.now()
    val dayEntries = entries.withIndex().filter { it.value.date == day.toString() }
    val eaten = FoodMath.total(dayEntries.map { it.value })
    var editing by remember { mutableStateOf<Int?>(null) }
    val loggedDays = remember(entries) { entries.map { it.date }.toSet() }
    val streak = remember(entries) { FoodMath.streak(entries, today) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Food diary") },
                actions = { TextButton(onClick = onEditTargets) { Text("Targets") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onDayChange(day.minusDays(1)) }) { Text("‹", style = MaterialTheme.typography.titleLarge) }
                    Text(
                        when (day) {
                            today -> "Today"
                            today.minusDays(1) -> "Yesterday"
                            else -> day.format(DAY_FORMAT)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onDayChange(day.plusDays(1)) }, enabled = day < today) {
                        Text("›", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            item { WeekStrip(day, today, loggedDays, onDayChange) }
            if (streak > 0) {
                item {
                    Text(
                        "🔥 $streak-day food logging streak",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            item { SummaryCard(eaten, targets) }
            Meal.entries.forEach { meal ->
                val mealEntries = dayEntries.filter { it.value.meal == meal }
                item(key = "meal-${meal.name}") {
                    MealCard(
                        meal = meal,
                        entries = mealEntries,
                        dayKcal = targets?.calories,
                        onAdd = { onAdd(meal) },
                        onEdit = { editing = it },
                    )
                }
            }
        }
    }

    editing?.let { index ->
        val entry = entries.getOrNull(index)
        if (entry == null) {
            editing = null
        } else {
            AmountDialog(
                food = entry.food,
                startGrams = entry.grams,
                confirmLabel = "Save",
                onDismiss = { editing = null },
                onConfirm = { grams ->
                    onUpdate(index, grams)
                    editing = null
                },
                onDelete = {
                    onDelete(index)
                    editing = null
                },
            )
        }
    }
}

private val WEEK_LETTER = DateTimeFormatter.ofPattern("EEEEE")

/** Monday to Sunday of the shown week. A tick means food was logged that day. Tap a day to open it. */
@Composable
private fun WeekStrip(day: LocalDate, today: LocalDate, logged: Set<String>, onPick: (LocalDate) -> Unit) {
    val monday = day.minusDays((day.dayOfWeek.value - 1).toLong())
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        (0L..6L).map { monday.plusDays(it) }.forEach { d ->
            val selected = d == day
            val done = d.toString() in logged
            val future = d.isAfter(today)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(enabled = !future) { onPick(d) }
                    .padding(4.dp),
            ) {
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                selected -> MaterialTheme.colorScheme.primary
                                done -> MaterialTheme.colorScheme.primaryContainer
                                else -> Color.Transparent
                            },
                        )
                        .border(
                            1.5.dp,
                            if (selected || done) Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        done -> Icon(
                            Icons.Filled.Check, contentDescription = "Logged",
                            tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        selected -> Text(
                            "${d.dayOfMonth}", color = MaterialTheme.colorScheme.onPrimary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                        else -> Text(
                            "${d.dayOfMonth}",
                            color = if (future) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                Text(
                    d.format(WEEK_LETTER),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** One line of numbers like a nutrition label: fat, carbs, protein, % of daily calories, calories. */
@Composable
private fun MacroRow(t: Totals, dayKcal: Int?, big: Boolean, modifier: Modifier = Modifier) {
    val pct = dayKcal?.takeIf { it > 0 }?.let { "${(t.kcal / it * 100).roundToInt()}%" } ?: "–"
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        listOf("Fat" to n1(t.fat), "Carbs" to n1(t.carbs), "Protein" to n1(t.protein), "Of day" to pct).forEach { (label, value) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (big) Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MaterialTheme.typography.bodySmall)
            }
        }
        Column(Modifier.weight(1.2f), horizontalAlignment = Alignment.End) {
            if (big) Text("Calories", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                n(t.kcal),
                style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodySmall,
                fontWeight = if (big) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

private fun n1(d: Double): String = if (d >= 100) n(d) else String.format(java.util.Locale.ROOT, "%.1f", d)

@Composable
private fun SummaryCard(eaten: Totals, targets: MacroTargets?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MacroRow(eaten, targets?.calories, big = true)
            if (targets == null) {
                Text("Tap Targets to set your calories and macros.", style = MaterialTheme.typography.bodySmall)
            } else {
                val left = targets.calories - eaten.kcal
                LinearProgressIndicator(
                    progress = { if (targets.calories > 0) (eaten.kcal / targets.calories).toFloat().coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = if (left < 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Text(
                    (if (left >= 0) "${n(left)} kcal left of ${targets.calories}" else "${n(-left)} kcal over your ${targets.calories}") +
                        " · protein ${n(eaten.protein)} of ${targets.proteinG} g",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun mealIcon(m: Meal): String = when (m) {
    Meal.BREAKFAST -> "🌅"
    Meal.LUNCH -> "☀️"
    Meal.DINNER -> "🌇"
    Meal.SNACKS -> "🌙"
}

@Composable
private fun MealCard(
    meal: Meal,
    entries: List<IndexedValue<FoodEntry>>,
    dayKcal: Int?,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
) {
    val total = FoodMath.total(entries.map { it.value })
    var open by rememberSaveable(meal.name) { mutableStateOf(true) }
    Card(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(mealIcon(meal), style = MaterialTheme.typography.titleMedium)
            Text(
                meal.label,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = 10.dp).weight(1f),
            )
            if (entries.isNotEmpty()) {
                Column(horizontalAlignment = Alignment.End) {
                    Text(n(total.kcal), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("Calories", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = "Add to ${meal.label}", tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (entries.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    .clickable { open = !open }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MacroRow(total, dayKcal, big = false, modifier = Modifier.weight(1f))
                Icon(
                    if (open) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (open) "Hide foods" else "Show foods",
                    modifier = Modifier.padding(start = 6.dp).size(20.dp),
                )
            }
            if (open) {
                entries.forEach { (index, entry) ->
                    EntryRow(entry) { onEdit(index) }
                    HorizontalDivider(Modifier.padding(horizontal = 14.dp))
                }
            }
        }
    }
}

@Composable
private fun EntryRow(entry: FoodEntry, onClick: () -> Unit) {
    val t = FoodMath.entry(entry)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(entry.food.name, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
            Text(
                "${formatKm(entry.grams)} g · P ${n(t.protein)} · F ${n(t.fat)} · C ${n(t.carbs)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(n(t.kcal), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun AddFoodScreen(
    meal: Meal,
    foodStore: FoodStore,
    recent: List<FoodItem>,
    onBack: () -> Unit,
    onAdd: (FoodItem, Double) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoodItem>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf<FoodItem?>(null) }
    var manual by remember { mutableStateOf(false) }
    var keyDialog by remember { mutableStateOf(false) }
    var fsDialog by remember { mutableStateOf(false) }
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current

    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun search() {
        // Put the keyboard away so the results (and the bottom menu) can be seen.
        keyboard?.hide()
        val q = query.trim()
        if (q.isEmpty() || loading) return
        loading = true
        message = null
        scope.launch {
            // Australian foods first: built into the app, so they show straight away, even offline.
            val au = withContext(Dispatchers.Default) { AustralianFoods.search(AustralianFoods.load(context), q) }
            results = au
            coroutineScope {
                val useFs = foodStore.hasFatSecret
                val fs = async {
                    if (useFs) runCatching { FatSecret.search(q, foodStore.fatSecretKey, foodStore.fatSecretSecret) } else null
                }
                // fatsecret already includes the USDA foods, so USDA is only used without it.
                val usda = async { if (useFs) Result.success(emptyList()) else runCatching { FoodApi.searchUsda(q, foodStore.usdaKey) } }
                val off = async { runCatching { FoodApi.searchOpenFoodFacts(q) } }
                val f = fs.await()
                val u = usda.await()
                val o = off.await()
                results = au + f?.getOrDefault(emptyList()).orEmpty() + o.getOrDefault(emptyList()) + u.getOrDefault(emptyList())
                message = when {
                    f != null && f.isFailure && results.isNullOrEmpty() ->
                        (f.exceptionOrNull() as? FatSecretException)?.message
                            ?: "Couldn't reach fatsecret. Check your internet."
                    f != null && f.exceptionOrNull() is FatSecretException -> f.exceptionOrNull()!!.message
                    (f == null || f.isFailure) && u.isFailure && o.isFailure && au.isEmpty() ->
                        "No Australian match, and the online databases couldn't be reached. Check your internet."
                    u.isFailure && (u.exceptionOrNull() as? FoodApiException)?.code.let { it == 403 || it == 429 } ->
                        "USDA search limit reached for now. Add your fatsecret keys or a USDA key in Settings (⚙ on the Week screen)."
                    results.isNullOrEmpty() -> "No matches. Try fewer words, or enter it manually."
                    else -> null
                }
                loading = false
            }
        }
    }

    fun scan() {
        message = null
        GmsBarcodeScanning.getClient(context).startScan()
            .addOnSuccessListener { barcode ->
                val code = barcode.rawValue ?: return@addOnSuccessListener
                loading = true
                scope.launch {
                    runCatching { FoodApi.lookupBarcode(code) }
                        .onSuccess { item ->
                            if (item == null) {
                                message = "Barcode $code isn't in Open Food Facts yet. Enter it manually from the label."
                            } else {
                                chosen = item
                            }
                        }
                        .onFailure { message = "Couldn't look up the barcode. Check your internet and try again." }
                    loading = false
                }
            }
            .addOnFailureListener { message = "The scanner couldn't start: ${it.message ?: "unknown error"}" }
    }

    val searchFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(meal.label, fontWeight = FontWeight.SemiBold)
                        Text("Add food", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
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
            // Search bar: rounded, with a search icon and a clear button.
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search foods, brands, meals") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = {
                            query = ""
                            results = null
                            message = null
                        }) { Icon(Icons.Filled.Clear, contentDescription = "Clear") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .focusRequester(searchFocus),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickAction("▦", "Scan barcode", Modifier.weight(1f)) { scan() }
                QuickAction("✎", "Quick add", Modifier.weight(1f)) { manual = true }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            message?.let { Box(Modifier.padding(horizontal = 16.dp)) { WarningText(it) } }

            val list = results ?: recent
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                        Text(
                            when {
                                results != null -> "${list.size} results"
                                recent.isEmpty() -> "Search, scan or quick add"
                                else -> "Recent"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        if (list.isNotEmpty()) {
                            Text("kcal per serving", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (results == null && recent.isEmpty()) {
                    item {
                        Text(
                            "Type a food and tap search on your keyboard. Try \"weet-bix\", \"banana\" or \"chicken breast\".",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(list) { food ->
                    FoodResultRow(food, onOpen = { chosen = food }, onQuickAdd = { onAdd(food, food.servingG ?: 100.0) })
                }
                item {
                    Text(
                        AustralianFoods.CREDIT + " Other foods: " +
                            (if (foodStore.hasFatSecret) "fatsecret and Open Food Facts." else "Open Food Facts and USDA FoodData Central."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                if (foodStore.hasFatSecret) {
                    item {
                        Text(
                            FatSecret.CREDIT,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { uriHandler.openUri(FatSecret.CREDIT_URL) }.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }

    chosen?.let { food ->
        AmountDialog(
            food = food,
            startGrams = food.servingG ?: 100.0,
            confirmLabel = "Add",
            onDismiss = { chosen = null },
            onConfirm = { grams ->
                chosen = null
                onAdd(food, grams)
            },
            onDelete = null,
        )
    }
    if (manual) {
        ManualFoodDialog(
            onDismiss = { manual = false },
            onSave = { food ->
                manual = false
                chosen = food
            },
        )
    }
    if (fsDialog) {
        FatSecretKeyDialog(
            key = foodStore.fatSecretKey,
            secret = foodStore.fatSecretSecret,
            onDismiss = { fsDialog = false },
            onSave = { k, s ->
                foodStore.fatSecretKey = k
                foodStore.fatSecretSecret = s
                fsDialog = false
            },
        )
    }
    if (keyDialog) {
        UsdaKeyDialog(
            current = foodStore.usdaKey,
            onDismiss = { keyDialog = false },
            onSave = {
                foodStore.usdaKey = it
                keyDialog = false
            },
        )
    }
}

@Composable
private fun QuickAction(icon: String, label: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(icon, style = MaterialTheme.typography.titleMedium)
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

/** Short label for where a food came from. */
private fun sourceTag(source: String): String = when {
    source.contains("Australia", ignoreCase = true) || source.contains("AFCD", ignoreCase = true) -> "Australian"
    source.equals("Open Food Facts", ignoreCase = true) -> "Packaged"
    else -> source.replaceFirstChar { it.uppercase() }
}

/** One food: name, source and macros on the left; calories and a quick-add button on the right. */
@Composable
private fun FoodResultRow(food: FoodItem, onOpen: () -> Unit, onQuickAdd: () -> Unit) {
    val grams = food.servingG ?: 100.0
    val t = FoodMath.forGrams(food, grams)
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(food.name, maxLines = 2, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        sourceTag(food.source),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                    Text(
                        "${formatKm(grams)} g · P ${n(t.protein)} · C ${n(t.carbs)} · F ${n(t.fat)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
                Text(n(t.kcal), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("kcal", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = onQuickAdd) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add ${formatKm(grams)} g", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun AmountDialog(
    food: FoodItem,
    startGrams: Double,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var grams by remember { mutableStateOf(formatKm(startGrams)) }
    val g = grams.toDoubleOrNull() ?: 0.0
    val t = FoodMath.forGrams(food, g)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(food.name, maxLines = 3) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = grams,
                    onValueChange = { input -> grams = input.filter { it.isDigit() || it == '.' }.take(6) },
                    label = { Text("Amount") },
                    suffix = { Text("g") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                food.servingG?.let { s ->
                    TextButton(onClick = { grams = formatKm(s) }) { Text("Use 1 serving (${formatKm(s)} g)") }
                }
                Text(
                    "${n(t.kcal)} kcal · Protein ${n(t.protein)} g · Fat ${n(t.fat)} g · Carbs ${n(t.carbs)} g",
                    fontWeight = FontWeight.SemiBold,
                )
                if (onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Remove from diary", color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(g) }, enabled = g > 0) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ManualFoodDialog(onDismiss: () -> Unit, onSave: (FoodItem) -> Unit) {
    var name by remember { mutableStateOf("") }
    var kcal by remember { mutableStateOf("") }
    var protein by remember { mutableStateOf("") }
    var fat by remember { mutableStateOf("") }
    var carbs by remember { mutableStateOf("") }
    var serving by remember { mutableStateOf("") }
    val p = protein.toDoubleOrNull() ?: 0.0
    val f = fat.toDoubleOrNull() ?: 0.0
    val c = carbs.toDoubleOrNull() ?: 0.0
    val k = kcal.toDoubleOrNull() ?: FoodMath.kcalFromMacros(p, f, c)
    val valid = name.isNotBlank() && (k > 0 || p + f + c > 0)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter from the label") },
        text = {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text("Use the \"per 100 g\" column on the nutrition label.", style = MaterialTheme.typography.bodySmall)
                }
                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it.take(80) },
                        label = { Text("Food name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item { numberBox("Energy per 100 g (leave blank to work out)", kcal, "kcal") { kcal = it } }
                item { numberBox("Protein per 100 g", protein, "g") { protein = it } }
                item { numberBox("Fat per 100 g", fat, "g") { fat = it } }
                item { numberBox("Carbs per 100 g", carbs, "g") { carbs = it } }
                item { numberBox("Serving size (optional)", serving, "g") { serving = it } }
                item {
                    Text(
                        "Labels in kJ: divide by 4.2 to get kcal.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onSave(
                        FoodItem(
                            name = name.trim(),
                            source = "My food",
                            kcal100 = k,
                            protein100 = p,
                            fat100 = f,
                            carbs100 = c,
                            servingG = serving.toDoubleOrNull()?.takeIf { it > 0 },
                        ),
                    )
                },
            ) { Text("Next") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun numberBox(label: String, value: String, unit: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onChange(input.filter { it.isDigit() || it == '.' }.take(6)) },
        label = { Text(label) },
        suffix = { Text(unit) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun FatSecretKeyDialog(key: String, secret: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var k by remember { mutableStateOf(key) }
    var s by remember { mutableStateOf(secret) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("fatsecret keys") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "On the fatsecret API key page, copy the two OAuth 1.0 keys: the Consumer Key and the " +
                        "Consumer Secret. (The OAuth 2.0 ones won't work from a phone.) They're stored only on " +
                        "this phone and left out of backups. Clear both boxes to stop using fatsecret.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = k, onValueChange = { k = it.trim() },
                    label = { Text("Consumer Key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = s, onValueChange = { s = it.trim() },
                    label = { Text("Consumer Secret") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(k, s) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
internal fun UsdaKeyDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var key by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("USDA key") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Plain foods (like eggs, rice and chicken) come from USDA. Without your own key, the shared " +
                        "demo key allows about 50 searches a day. A free key from the FoodData Central website " +
                        "(API key signup) allows far more. It's stored only on this phone.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it.trim() },
                    label = { Text("Your key") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(key) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
