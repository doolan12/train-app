@file:OptIn(ExperimentalMaterial3Api::class)

package com.doolan.train.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.doolan.train.coach.ChatMessage
import com.doolan.train.coach.CoachApi
import com.doolan.train.coach.MealPlan
import com.doolan.train.coach.MealPlanner
import com.doolan.train.coach.PlannedFood
import com.doolan.train.data.CoachStore
import com.doolan.train.data.FoodStore
import com.doolan.train.data.TrainingStore
import com.doolan.train.food.AustralianFoods
import com.doolan.train.food.FoodApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.doolan.train.food.FoodApiException
import com.doolan.train.food.FoodEntry
import com.doolan.train.food.FoodMath
import com.doolan.train.food.Meal
import com.doolan.train.macros.MacroTargets
import com.doolan.train.training.RunPlanner
import com.doolan.train.training.SessionKind
import com.doolan.train.training.formatKm
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** What training is planned for [day], in words, or null. */
private fun trainingOn(day: LocalDate, trainingStore: TrainingStore): String? {
    val week = trainingStore.loadWeekPlan() ?: return null
    val planned = week.days.firstOrNull { it.dayOfWeek == day.dayOfWeek.value } ?: return null
    val kind = planned.kind
    return when (kind) {
        null -> "rest day"
        SessionKind.LIFT -> {
            val days = trainingStore.loadProgram()?.days.orEmpty()
            "weights" + if (days.isEmpty()) "" else " (${days[(planned.liftOrder ?: 0) % days.size].name})"
        }
        else -> {
            val plan = trainingStore.loadRunProgram()
            val run = plan?.let {
                val wk = RunPlanner.weekNumber(it, day).coerceIn(1, it.weeks.size)
                planned.runIndex?.let { i -> it.weeks[wk - 1].runs.getOrNull(i) }
            }
            run?.let { "${it.type.label.lowercase()}, ${formatKm(it.distanceKm)} km" } ?: kind.label.lowercase()
        }
    }
}

private fun n(d: Double) = d.roundToInt().toString()

@Composable
fun MealPlanScreen(
    day: LocalDate,
    dayEntries: List<FoodEntry>,
    targets: MacroTargets?,
    foodStore: FoodStore,
    trainingStore: TrainingStore,
    onBack: () -> Unit,
    onSave: (List<FoodEntry>) -> Unit,
) {
    val context = LocalContext.current
    val coach = remember { CoachStore(context) }
    val scope = rememberCoroutineScope()
    val training = remember(day) { trainingOn(day, trainingStore) }

    val eaten = FoodMath.total(dayEntries)
    val emptyMeals = Meal.entries.filter { m -> dayEntries.none { it.meal == m } }
    val canPlanRest = dayEntries.isNotEmpty() && emptyMeals.isNotEmpty()

    var restOnly by remember { mutableStateOf(canPlanRest) }
    var prefs by remember { mutableStateOf(foodStore.mealPrefs) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var plan by remember { mutableStateOf<MealPlan?>(null) }
    var factor by remember { mutableStateOf(1.0) }
    var attempt by remember { mutableIntStateOf(0) }
    var usedModel by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var checkStatus by remember { mutableStateOf<String?>(null) }
    var requestId by remember { mutableIntStateOf(0) }

    val meals = if (restOnly) emptyMeals else Meal.entries
    val target: MacroTargets? = targets?.let { t ->
        if (!restOnly) {
            t
        } else {
            MacroTargets(
                calories = max(0, (t.calories - eaten.kcal).roundToInt()),
                proteinG = max(0, (t.proteinG - eaten.protein).roundToInt()),
                fatG = max(0, (t.fatG - eaten.fat).roundToInt()),
                carbsG = max(0, (t.carbsG - eaten.carbs).roundToInt()),
            )
        }
    }

    fun makePlan() {
        val t = target
        when {
            t == null -> error = "Set your targets first: tap Edit targets on the Food tab."
            !coach.isSetUp -> error = "Connect the AI first: Week tab, then Coach, then Settings."
            meals.isEmpty() -> error = "Every meal already has food logged for this day."
            t.calories < 100 -> error = "There's almost nothing left to plan for today."
            else -> {
                foodStore.mealPrefs = prefs
                loading = true
                error = null
                attempt++
                val myRequest = ++requestId
                scope.launch {
                    runCatching {
                        CoachApi.chatDetailed(
                            coach.baseUrl,
                            coach.apiKey,
                            coach.model,
                            MealPlanner.systemPrompt(t, meals, prefs, training),
                            listOf(ChatMessage("user", "Plan my meals. Make it different from any earlier plan (try $attempt).")),
                            onAttempt = { m -> if (myRequest == requestId) status = "Asking $m…" },
                        )
                    }.also { if (myRequest != requestId) return@launch }.onSuccess { result ->
                        usedModel = result.model.takeIf { it != coach.model }
                        val parsed = MealPlanner.parsePlan(result.text)
                        if (parsed == null) {
                            error = "The AI's answer couldn't be read. Tap Make a plan to try again."
                        } else {
                            val (fitted, f) = MealPlanner.fitToCalories(parsed, t.calories)
                            plan = fitted
                            factor = f
                        }
                    }.onFailure {
                        error = it.message ?: "Something went wrong. Try again."
                    }
                    loading = false
                    status = null
                }
            }
        }
    }

    fun checkWithUsda() {
        val p = plan ?: return
        val t = target ?: return
        checking = true
        error = null
        scope.launch {
            val key = foodStore.usdaKey
            val auFoods = withContext(Dispatchers.Default) { AustralianFoods.load(context) }
            var limitHit = false
            var failures = 0
            val toCheck = p.items.count { !it.checked }
            var done = 0
            val updated = p.items.map { item ->
                if (item.checked || limitHit) return@map item
                done++
                checkStatus = "Checking $done of $toCheck…"
                // Australian database first (offline, no limits); USDA only if nothing close is found.
                val au = MealPlanner.chooseMatch(item.food, AustralianFoods.bestMatches(auFoods, item.food.name))
                if (au != null) return@map MealPlanner.applyMatch(item, au)
                val result = runCatching { FoodApi.searchUsda(MealPlanner.usdaQuery(item.food.name), key) }
                val code = (result.exceptionOrNull() as? FoodApiException)?.code
                if (code == 403 || code == 429) limitHit = true
                if (result.isFailure) failures++
                result.getOrNull()?.let { MealPlanner.applyMatch(item, MealPlanner.chooseMatch(item.food, it)) } ?: item
            }
            val (fitted, f) = MealPlanner.fitToCalories(MealPlan(updated, p.note), t.calories)
            plan = fitted
            factor = f
            checking = false
            checkStatus = null
            error = when {
                limitHit -> "USDA's search limit was reached, so some foods weren't checked. " +
                    "Add your own free USDA key on the food search screen (Food tab, + Add)."
                failures == toCheck && toCheck > 0 -> "Couldn't reach USDA. Check your internet and try again."
                else -> null
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Plan my meals") },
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
            if (canPlanRest) {
                SectionTitle("Plan for")
                ChipRow(listOf("What's left today", "The whole day"), if (restOnly) 0 else 1) {
                    restOnly = it == 0
                    plan = null
                }
            }
            target?.let { t ->
                Text(
                    "Aiming for ${t.calories} kcal · protein ${t.proteinG} g · fat ${t.fatG} g · carbs ${t.carbsG} g " +
                        "across ${meals.joinToString(", ") { it.label.lowercase() }}.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            training?.let { Text("Training that day: $it.", style = MaterialTheme.typography.bodySmall) }

            OutlinedTextField(
                value = prefs,
                onValueChange = { prefs = it.take(500) },
                label = { Text("Food preferences (likes, dislikes, things to avoid)") },
                placeholder = { Text("e.g. no berries, like salmon, quick breakfasts") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            Button(onClick = { makePlan() }, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
                Text(if (plan == null) "Make a plan" else "Make a different plan")
            }
            if (loading) {
                Text(
                    (status ?: "Planning your meals…") + " This can take up to a minute.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = {
                    requestId++ // the answer, if it still comes, is ignored
                    loading = false
                    status = null
                }) { Text("Cancel") }
            }
            error?.let { WarningText(it) }
            usedModel?.let {
                Text("Your usual model was busy, so $it answered.", style = MaterialTheme.typography.bodySmall)
            }

            plan?.let { p ->
                PlanPreview(
                    plan = p,
                    target = target,
                    factor = factor,
                    onRemove = { item -> plan = p.copy(items = p.items - item) },
                )
                if (p.items.any { !it.checked }) {
                    OutlinedButton(
                        onClick = { checkWithUsda() },
                        enabled = !checking && !loading,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Check values") }
                    Text(
                        "Swaps the AI's guesses for figures from the Australian food database, or USDA if there's " +
                            "no Australian match. Only USDA lookups use your daily USDA searches.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                checkStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Button(
                    onClick = { onSave(MealPlanner.toEntries(p, day.toString())) },
                    enabled = p.items.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Save to diary") }
                Text(
                    "Nutrition values are AI estimates. For packaged foods, the label is more accurate. " +
                        "You can change amounts in the diary afterwards.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun PlanPreview(
    plan: MealPlan,
    target: MacroTargets?,
    factor: Double,
    onRemove: (PlannedFood) -> Unit,
) {
    val t = MealPlanner.totals(plan)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Plan total", fontWeight = FontWeight.Bold)
            Text(
                "${n(t.kcal)} kcal · protein ${n(t.protein)} g · fat ${n(t.fat)} g · carbs ${n(t.carbs)} g",
                fontWeight = FontWeight.SemiBold,
            )
            target?.let {
                Text(
                    "Target: ${it.calories} kcal · protein ${it.proteinG} g · fat ${it.fatG} g · carbs ${it.carbsG} g",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (factor != 1.0) {
                Text(
                    "Amounts were ${if (factor > 1) "increased" else "reduced"} by ${n(abs(factor - 1) * 100)}% " +
                        "to match your calories.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            plan.note?.let { Text("Tip: $it", style = MaterialTheme.typography.bodySmall) }
        }
    }
    Meal.entries.forEach { meal ->
        val items = plan.items.filter { it.meal == meal }
        if (items.isNotEmpty()) {
            val mealKcal = items.sumOf { FoodMath.forGrams(it.food, it.grams).kcal }
            Text("${meal.label} · ${n(mealKcal)} kcal", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            items.forEach { item ->
                val m = FoodMath.forGrams(item.food, item.grams)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${item.food.name} · ${formatKm(item.grams)} g")
                        Text(
                            "${n(m.kcal)} kcal · P ${n(m.protein)} · F ${n(m.fat)} · C ${n(m.carbs)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (item.checked) {
                            Text(
                                item.usdaMatch ?: "AI estimate (no close database match)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    OutlinedButton(onClick = { onRemove(item) }) { Text("Remove") }
                }
            }
        }
    }
}
