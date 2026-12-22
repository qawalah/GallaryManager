package com.photomanager.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.photomanager.client.AppViewModel
import kotlinx.coroutines.delay

/**
 * What the server is doing, and what it just finished.
 *
 * Polled only while this screen is open. A background poll is the next step and
 * is deliberately not here yet: a phone that wakes every minute to ask a NAS
 * whether it is busy is a phone whose battery you notice, and it should be a
 * choice rather than a surprise.
 */
@Composable
fun RunsScreen(model: AppViewModel, modifier: Modifier = Modifier) {
    val jobs by model.jobs.collectAsStateWithLifecycle()
    val server by model.server.collectAsStateWithLifecycle()

    LaunchedEffect(server?.id) {
        while (true) {
            model.loadJobs()
            delay(4000)
        }
    }

    Column(modifier.fillMaxSize()) {
        LazyColumn(contentPadding = PaddingValues(14.dp),
                   verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text("Runs", style = MaterialTheme.typography.headlineSmall)
                Text(server?.name.orEmpty(),
                     style = MaterialTheme.typography.bodySmall,
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (jobs.isEmpty()) item {
                Text("Nothing running, and nothing has finished since this " +
                     "server started.",
                     style = MaterialTheme.typography.bodyMedium,
                     color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(jobs, key = { it.id + it.running.toString() }) { job ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(job.title,
                                 style = MaterialTheme.typography.titleSmall)
                            Text(job.note,
                                 style = MaterialTheme.typography.bodySmall,
                                 color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (job.running) TextButton(onClick = { model.stop(job.id) }) {
                            Text("Stop")
                        }
                    }
                }
            }
        }
    }
}
