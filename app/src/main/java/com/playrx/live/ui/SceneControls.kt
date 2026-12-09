package com.playrx.live.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun SceneLaunchBar(state: PlayRxState, actions: PlayRxActions, showManager: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (scene in state.liveScenes) {
            val queued = scene.id == state.queuedSceneId
            ConsoleButton(
                if (queued) "${scene.name} · Queued" else scene.name,
                highlighted = scene.id == state.activeSceneId || queued,
                highlightColor = if (queued) AccentAmber else PlayingTeal,
            ) { if (queued) actions.onCancelScene() else actions.onLaunchScene(scene.id) }
        }
        if (showManager && state.liveScenes.isNotEmpty()) ConsoleButton("Scenes", onClick = actions.onScenesToggle)
    }
}

@Composable
internal fun ScenePanel(state: PlayRxState, actions: PlayRxActions) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scenes", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            ConsoleButton("Done", onClick = actions.onScenesToggle)
        }
        SceneLaunchBar(state, actions, showManager = false)
        Text("Capture the selected sequence and playing loops. Scenes launch on the next bar during playback.",
            color = TextDim, fontSize = 12.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextField(
                state.sceneName, actions.onSceneName, label = { Text("Scene name") },
                singleLine = true, modifier = Modifier.weight(1f),
            )
            ConsoleButton("Capture scene", onClick = actions.onSaveScene)
        }
        for (scene in state.liveScenes) {
            val pattern = state.sequences.firstOrNull { it.first == scene.sequenceId }?.second ?: "Missing sequence"
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${scene.name} · $pattern · ${scene.loopPads.size} loops", Modifier.weight(1f))
                TextButton(onClick = { actions.onRemoveScene(scene.id) }) { Text("Remove") }
            }
        }
    }
}
