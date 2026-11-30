@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.clickable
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Food") },
                actions = { TextButton(onClick = onEditTargets) { Text("Edit targets") } },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { onDayChange(day.minusDays(1)) }) { Text("‹ Back") }
                    Text(
                        when (day) {
                            today -> "Today"
                            today.minusDays(1) -> "Yesterday"
                            else -> day.format(DAY_FORMAT)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onDayChange(day.plusDays(1)) }, enabled = day < today) { Text("Next ›") }
                }
            }
            item { TotalsCard(eaten, targets) }
            Meal.entries.forEach { meal ->
                val mealEntries = dayEntries.filter { it.value.meal == meal }
                item(key = "header-${meal.name}") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(meal.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${n(FoodMath.total(mealEntries.map { it.value }).kcal)} kcal")
                        TextButton(onClick = { onAdd(meal) }) { Text("+ Add") }
                    }
                }
                items(mealEntries, key = { "entry-${it.index}" }) { (index, entry) ->
                    EntryRow(entry) { editing = index }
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

@Composable
private fun TotalsCard(eaten: Totals, targets: MacroTargets?) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (targets == null) {
                Text("${n(eaten.kcal)} kcal eaten", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("Tap Edit targets to set your calories and macros.", style = MaterialTheme.typography.bodySmall)
            } else {
                val left = targets.calories - eaten.kcal
                val over = left < 0
                val fraction = if (targets.calories > 0) (eaten.kcal / targets.calories).toFloat().coerceIn(0f, 1f) else 0f
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.size(104.dp),
                            strokeWidth = 10.dp,
                            color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            strokeCap = StrokeCap.Round,
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                n(if (over) -left else left),
                                style = MaterialTheme.typography.titleLarge,
                                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                if (over) "kcal over" else "kcal left",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("${n(eaten.kcal)} of ${targets.calories} kcal", style = MaterialTheme.typography.titleMedium)
                        ProgressLine("Protein", eaten.protein, targets.proteinG.toDouble(), "g")
                        ProgressLine("Fat", eaten.fat, targets.fatG.toDouble(), "g")
                        ProgressLine("Carbs", eaten.carbs, targets.carbsG.toDouble(), "g")
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressLine(label: String, eaten: Double, target: Double, unit: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row {
            Text(label, modifier = Modifier.weight(1f))
            Text("${n(eaten)} / ${n(target)} $unit", fontWeight = FontWeight.SemiBold)
        }
        LinearProgressIndicator(
            progress = { if (target > 0) (eaten / target).toFloat().coerceIn(0f, 1f) else 0f },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun EntryRow(entry: FoodEntry, onClick: () -> Unit) {
    val t = FoodMath.entry(entry)
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Text(entry.food.name, maxLines = 2)
        Text(
            "${formatKm(entry.grams)} g · ${n(t.kcal)} kcal · P ${n(t.protein)} · F ${n(t.fat)} · C ${n(t.carbs)}",
            style = MaterialTheme.typography.bodySmall,
        )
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

    fun search() {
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
                        "USDA search limit reached for now. Add your own free key (below) for more searches."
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add to ${meal.label}") },
                navigationIcon = { TextButton(onClick = onBack) { Text("‹ Back") } },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search, e.g. chicken breast") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { search() }, enabled = !loading) { Text("Search") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { scan() }, modifier = Modifier.weight(1f)) { Text("Scan barcode") }
                OutlinedButton(onClick = { manual = true }, modifier = Modifier.weight(1f)) { Text("Enter manually") }
            }
            if (loading) Text("Searching…", style = MaterialTheme.typography.bodySmall)
            message?.let { WarningText(it) }

            val list = results ?: recent
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Text(
                        if (results == null) {
                            if (recent.isEmpty()) "Search above, scan a barcode, or enter a food from its label." else "Recent foods"
                        } else {
                            "Results (values per 100 g)"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                items(list) { food ->
                    Column {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { chosen = food }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(food.name, maxLines = 2)
                            Text(
                                "${food.source} · ${n(food.kcal100)} kcal · P ${formatKm(food.protein100)} · " +
                                    "F ${formatKm(food.fat100)} · C ${formatKm(food.carbs100)} per 100 g",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        HorizontalDivider()
                    }
                }
                item {
                    Text(
                        AustralianFoods.CREDIT + " Other foods: " +
                            (if (foodStore.hasFatSecret) "fatsecret and Open Food Facts." else "Open Food Facts and USDA FoodData Central."),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                if (foodStore.hasFatSecret) {
                    item {
                        TextButton(onClick = { uriHandler.openUri(FatSecret.CREDIT_URL) }) { Text(FatSecret.CREDIT) }
                    }
                }
                item {
                    TextButton(onClick = { fsDialog = true }) {
                        Text(if (foodStore.hasFatSecret) "fatsecret keys added. Change them" else "Add your fatsecret keys")
                    }
                }
                if (!foodStore.hasFatSecret) {
                    item {
                        TextButton(onClick = { keyDialog = true }) {
                            Text(if (foodStore.usdaKey.isBlank()) "Using USDA's shared demo key. Add your own free key" else "USDA key added. Change it")
                        }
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
private fun FatSecretKeyDialog(key: String, secret: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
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
private fun UsdaKeyDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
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
