package com.octopet.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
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

    ScreenColumn {
        ScreenHeader("Your targets", "Goals", Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 20.dp))
        goals.find { it.kind == GoalKind.WEEK_CONTRIBUTIONS }?.let {
            WeeklyHero(done = stats.thisWeek, target = it.target)
            Spacer(Modifier.height(16.dp))
        }
        Column(Modifier.padding(horizontal = 16.dp), Arrangement.spacedBy(10.dp)) {
            if (goals.isEmpty()) Text(
                "No goals yet. Add one to give your pet something to cheer for.",
                modifier = Modifier.padding(horizontal = 8.dp),
                color = InkMuted,
                fontSize = 14.sp,
            )
            goals.forEach { goal ->
                GoalCard(goal, goal.kind.progress(stats), onClick = { editing = goal })
            }
            if (unused.isNotEmpty()) OutlinedButton(
                onClick = { adding = true },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, PaperLine),
            ) {
                Text("+ Add a goal", color = InkMuted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun WeeklyHero(done: Int, target: Int) {
    val headline = when {
        done >= target       -> "Goal crushed!"
        done >= target * 0.8 -> "Nearly there"
        done == 0            -> "Let's go!"
        else                 -> "Keep going"
    }
    OctoCard(Modifier.screenWidth(), CardTone.BUTTER) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            RingProgress(done.toFloat() / target, Butter) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$done", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = JetBrainsMono, lineHeight = 22.sp)
                    MonoText("of $target", 10.sp)
                }
            }
            Column {
                Text("Last 7 days", color = InkSoft, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                Spacer(Modifier.height(2.dp))
                Text(headline, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    if (done >= target) "You hit your weekly target!" else "${target - done} more to hit your goal.",
                    color = InkMuted,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun GoalCard(goal: Goal, current: Int, onClick: () -> Unit) {
    OctoCard(Modifier.fillMaxWidth(), onClick = onClick) {
        SpreadRow(verticalAlignment = Alignment.Top) {
            Column {
                CardTitle(goal.kind.label)
                Spacer(Modifier.height(2.dp))
                MonoText(goal.kind.period, 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.Bottom) {
                    StatNumber("$current", 18.sp)
                    MonoText("/${goal.target}", 18.sp, color = InkFaint)
                }
                Text(goal.kind.unit, color = InkMuted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(10.dp))
        OctoProgressBar(current.toFloat() / goal.target, if (current >= goal.target) Moss else Ink)
    }
}

private const val MAX_TARGET_DIGITS = 4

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
                if (goal != null) QuietButton("Remove", color = Coral, onClick = onRemove)
                QuietButton("Cancel", onClick = onDismiss)
            }
        },
    )
}
