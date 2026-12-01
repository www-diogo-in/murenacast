package org.murenacast.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import org.murenacast.app.data.AppSettings
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.PodcastEntity
import org.murenacast.app.network.PodcastSearchResult
import org.murenacast.app.player.PlayerUiState
import org.murenacast.app.ui.MainViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                MurenaCastScreen()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MurenaCastScreen(vm: MainViewModel = viewModel()) {
    val podcasts by vm.podcasts.collectAsState()
    val episodes by vm.episodes.collectAsState()
    val settings by vm.settings.collectAsState()
    val searchResults by vm.searchResults.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val isBusy by vm.isBusy.collectAsState()
    val playerState by vm.playerController.uiState.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearStatus()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MurenaCast") },
                actions = {
                    IconButton(onClick = { vm.syncNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Sync Now")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            Column {
                playerState.currentEpisode?.let { ep ->
                    MiniPlayerBar(
                        state = playerState,
                        episode = ep,
                        onTogglePlay = { vm.playerController.togglePlayPause() },
                        onBack15 = { vm.playerController.seekBack15s() },
                        onForward30 = { vm.playerController.seekForward30s() }
                    )
                }
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        icon = { Icon(Icons.Default.Home, contentDescription = "Episodes") },
                        label = { Text("Episodes") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        icon = { Icon(Icons.Default.Search, contentDescription = "Discover") },
                        label = { Text("Discover") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 2,
                        onClick = { selectedTab = 2 },
                        icon = { Icon(Icons.Default.Podcasts, contentDescription = "Shows") },
                        label = { Text("Shows") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == 3,
                        onClick = { selectedTab = 3 },
                        icon = { Icon(Icons.Default.Settings, contentDescription = "Settings") },
                        label = { Text("Settings") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (isBusy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            when (selectedTab) {
                0 -> EpisodesTab(
                    episodes = episodes,
                    onPlay = { vm.playerController.playEpisode(it) },
                    onDownload = { vm.downloadEpisode(it) },
                    onDeleteDownload = { vm.deleteDownload(it.guid) },
                    onMarkPlayed = { vm.markPlayed(it.guid) }
                )
                1 -> DiscoverTab(
                    searchResults = searchResults,
                    onSearch = { vm.searchDirectory(it) },
                    onSubscribe = { vm.subscribeByRss(it) }
                )
                2 -> ShowsTab(
                    podcasts = podcasts,
                    onUnsubscribe = { vm.unsubscribe(it.feedUrl) }
                )
                3 -> SettingsTab(
                    settings = settings,
                    onToggleCellular = { vm.setAllowCellular(it) },
                    onNightlyHourChange = { vm.setNightlyHour(it) },
                    onToggleDeleteAfterListen = { vm.setDeleteAfterListen(it) },
                    onAutoDeleteDaysChange = { vm.setAutoDeleteDays(it) },
                    onRunCleanupNow = { vm.runCleanupNow() }
                )
            }
        }
    }
}

@Composable
private fun EpisodesTab(
    episodes: List<EpisodeEntity>,
    onPlay: (EpisodeEntity) -> Unit,
    onDownload: (EpisodeEntity) -> Unit,
    onDeleteDownload: (EpisodeEntity) -> Unit,
    onMarkPlayed: (EpisodeEntity) -> Unit
) {
    if (episodes.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No episodes yet. Go to Discover to add an RSS feed or search podcasts.")
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(episodes, key = { it.guid }) { ep ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = ep.artworkUrl,
                        contentDescription = null,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = ep.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = ep.podcastTitle + if (ep.localFilePath != null) " • Downloaded" else "",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { onPlay(ep) }) {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Play")
                    }
                    if (ep.localFilePath == null) {
                        IconButton(onClick = { onDownload(ep) }) {
                            Icon(Icons.Default.Download, contentDescription = "Download")
                        }
                    } else {
                        IconButton(onClick = { onDeleteDownload(ep) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete File")
                        }
                    }
                    if (!ep.isPlayed) {
                        IconButton(onClick = { onMarkPlayed(ep) }) {
                            Icon(Icons.Default.Check, contentDescription = "Mark Played")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiscoverTab(
    searchResults: List<PodcastSearchResult>,
    onSearch: (String) -> Unit,
    onSubscribe: (String) -> Unit
) {
    var rssInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp)
    ) {
        Text("Add RSS Feed Directly", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = rssInput,
                onValueChange = { rssInput = it },
                label = { Text("https://example.com/feed.xml") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = {
                onSubscribe(rssInput)
                rssInput = ""
            }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Add")
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Search Podcast Database", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search podcasts...") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { onSearch(searchQuery) }) {
                Text("Search")
            }
        }

        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(searchResults, key = { it.feedUrl }) { item ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = item.artworkUrl,
                            contentDescription = null,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(item.author, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(onClick = { onSubscribe(item.feedUrl) }) {
                            Text("Subscribe")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShowsTab(
    podcasts: List<PodcastEntity>,
    onUnsubscribe: (PodcastEntity) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(podcasts, key = { it.feedUrl }) { show ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        model = show.artworkUrl,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(show.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(show.feedUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onUnsubscribe(show) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Unsubscribe")
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: AppSettings,
    onToggleCellular: (Boolean) -> Unit,
    onNightlyHourChange: (Int) -> Unit,
    onToggleDeleteAfterListen: (Boolean) -> Unit,
    onAutoDeleteDaysChange: (Int) -> Unit,
    onRunCleanupNow: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Download without Wi-Fi (Mobile Data)", style = MaterialTheme.typography.titleSmall)
                Text("Allow automatic & manual downloads on cellular", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = settings.allowCellularDownloads, onCheckedChange = onToggleCellular)
        }

        Column {
            Text("Nightly Download Hour: ${"%02d:00".format(settings.nightlyHour)}", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = settings.nightlyHour.toFloat(),
                onValueChange = { onNightlyHourChange(it.toInt()) },
                valueRange = 0f..5f,
                steps = 4
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Delete Episode After Listening", style = MaterialTheme.typography.titleSmall)
                Text("Automatically erase local file once finished", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = settings.deleteAfterListen, onCheckedChange = onToggleDeleteAfterListen)
        }

        Column {
            Text("Auto-delete auto-downloads older than ${settings.autoDeleteDays} days", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = settings.autoDeleteDays.toFloat(),
                onValueChange = { onAutoDeleteDaysChange(it.toInt()) },
                valueRange = 7f..60f
            )
        }

        Button(onClick = onRunCleanupNow, modifier = Modifier.fillMaxWidth()) {
            Text("Clean Up Expired Auto-Downloads Now")
        }
    }
}

@Composable
private fun MiniPlayerBar(
    state: PlayerUiState,
    episode: EpisodeEntity,
    onTogglePlay: () -> Unit,
    onBack15: () -> Unit,
    onForward30: () -> Unit
) {
    Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(episode.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(episode.podcastTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onBack15) {
                Icon(Icons.Default.Replay10, contentDescription = "Back")
            }
            IconButton(onClick = onTogglePlay) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play/Pause"
                )
            }
            IconButton(onClick = onForward30) {
                Icon(Icons.Default.Forward30, contentDescription = "Forward 30s")
            }
        }
    }
}
