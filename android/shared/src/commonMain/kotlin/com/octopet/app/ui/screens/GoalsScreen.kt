package com.octopet.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.octopet.app.data.Goal
import com.octopet.app.data.GoalKind
import com.octopet.app.data.Stats
import com.octopet.app.data.with
import com.octopet.app.ui.components.*
import com.octopet.app.ui.theme.*

@Composable
fun GoalsScreen(goals: List<Goal>, stats: Stats, onGoalsChange: (List<Goal>) -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Goal?>(null) }
    val unused = GoalKind.entries - goals.map { it.kind }.toSet()

    if (adding && unused.isNotEmpty()) {
        GoalDialog(
            kinds = unused,
            goal = null,
            onSave = { onGoalsChange(goals.with(it)); adding = false },
            onRemove = {},
            onDismiss = { adding = false },
        )
    }
    editing?.let { goal ->
        GoalDialog(
            kinds = listOf(goal.kind),
            goal = goal,
            onSave = { onGoalsChange(goals.with(it)); editing = null },
            onRemove = { onGoalsChange(goals - goal); editing = null },
            onDismiss = { editing = null },
        )
    }

    PaperBg {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .systemBarsPadding()
                .padding(bottom = 100.dp),
        ) {
            // Header
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp)) {
                Text(
                    "Your targets",
                    color = InkMuted,
                    fontFamily = JetBrainsMono,
                    fontSize = 13.sp,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Goals",
                    color = Ink,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp,
                )
            }

            goals.find { it.kind == GoalKind.WEEK_CONTRIBUTIONS }?.let {
                WeeklyHero(done = stats.thisWeek, target = it.target)
                Spacer(Modifier.height(16.dp))
            }

            // Goal cards
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (goals.isEmpty()) {
                    Text(
                        "No goals yet. Add one to give your pet something to cheer for.",
                        color = InkMuted,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                }
                goals.forEach { goal ->
                    GoalCard(goal, goal.kind.progress(stats), onClick = { editing = goal })
                }

                // Every kind can be used once, so there is nothing left to add after the last.
                if (unused.isNotEmpty()) OutlinedButton(
                    onClick = { adding = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(20.dp),
                    border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(
                        brush = androidx.compose.ui.graphics.SolidColor(PaperLine),
                    ),
                ) {
                    Text("+ Add a goal", color = InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun WeeklyHero(done: Int, target: Int) {
    OctoCard(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth(),
        tone = CardTone.BUTTER,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            RingProgress(
                value = done.toFloat() / target,
                size = 96.dp,
                strokeWidth = 10.dp,
                color = Butter,
                track = Butter.copy(alpha = 0.3f),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "$done",
                        color = Ink,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMono,
                        lineHeight = 22.sp,
                    )
                    Text(
                        "of $target",
                        color = InkMuted,
                        fontFamily = JetBrainsMono,
                        fontSize = 10.sp,
                    )
                }
            }
            Column {
                Text("Last 7 days", color = InkSoft, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Spacer(Modifier.height(2.dp))
                val weeklyHeadline = when {
                    done >= target -> "Goal crushed!"
                    done >= target * 0.8 -> "Nearly there"
                    done == 0 -> "Let's go!"
                    else -> "Keep going"
                }
                Text(
                    weeklyHeadline,
                    color = Ink,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                )
                Spacer(Modifier.height(4.dp))
                val remaining = (target - done).coerceAtLeast(0)
                Text(
                    if (remaining == 0) "You hit your weekly target!"
                    else "$remaining more to hit your goal.",
                    color = InkMuted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun GoalCard(goal: Goal, current: Int, onClick: () -> Unit) {
    val pct = (current.toFloat() / goal.target).coerceIn(0f, 1f)
    val done = current >= goal.target

    OctoCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Column {
                Text(goal.kind.label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(2.dp))
                Text(goal.kind.period, color = InkMuted, fontFamily = JetBrainsMono, fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        "$current",
                        color = Ink,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMono,
                    )
                    Text(
                        "/${goal.target}",
                        color = InkFaint,
                        fontSize = 18.sp,
                        fontFamily = JetBrainsMono,
                    )
                }
                Text(goal.kind.unit, color = InkMuted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        OctoProgressBar(
            value = pct,
            color = if (done) Moss else Ink,
        )
    }
}

private const val MAX_TARGET_DIGITS = 4

/** Adds a goal of one of [kinds], or edits [goal]. */
@Composable
private fun GoalDialog(
    kinds: List<GoalKind>,
    goal: Goal?,
    onSave: (Goal) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    var kind by remember { mutableStateOf(kinds.first()) }
    var text by remember { mutableStateOf("${goal?.target ?: kind.suggestedTarget}") }
    val target = text.toIntOrNull()?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Paper,
        title = { Text(if (goal == null) "Add a goal" else goal.kind.label, color = Ink) },
        text = {
            Column {
                if (goal == null) kinds.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(selected = option == kind, role = Role.RadioButton) {
                                kind = option
                                text = "${option.suggestedTarget}"
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        RadioButton(
                            selected = option == kind,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = Moss),
                        )
                        Text(option.label, color = Ink, fontSize = 15.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { typed -> text = typed.filter { it in '0'..'9' }.take(MAX_TARGET_DIGITS) },
                    label = { Text("Target (${kind.unit}, ${kind.period})") },
                    singleLine = true,
                    isError = target == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { target?.let { onSave(Goal(kind, it)) } }, enabled = target != null) {
                Text(if (goal == null) "Add" else "Save")
            }
        },
        dismissButton = {
            Row {
                if (goal != null) TextButton(onClick = onRemove) { Text("Remove", color = Coral) }
                TextButton(onClick = onDismiss) { Text("Cancel", color = InkMuted) }
            }
        },
    )
}
