package org.murenacast.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import org.murenacast.app.data.AppSettings
import org.murenacast.app.data.EpisodeEntity
import org.murenacast.app.data.EpisodeFilter
import org.murenacast.app.data.PodcastEntity
import org.murenacast.app.network.ParsedFeed
import org.murenacast.app.network.PodcastSearchResult
import org.murenacast.app.player.PlayerUiState
import org.murenacast.app.ui.MainViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
    val context = LocalContext.current
    val podcasts by vm.podcasts.collectAsState()
    val episodes by vm.episodes.collectAsState()
    val settings by vm.settings.collectAsState()
    val searchResults by vm.searchResults.collectAsState()
    val previewFeed by vm.previewFeed.collectAsState()
    val statusMessage by vm.statusMessage.collectAsState()
    val isBusy by vm.isBusy.collectAsState()
    val playerState by vm.playerController.uiState.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedFilter by remember { mutableStateOf<EpisodeFilter?>(null) }
    val activeFilter = selectedFilter ?: settings.defaultEpisodeFilter
    val snackbarHostState = remember { SnackbarHostState() }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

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
                        onForward15 = { vm.playerController.seekForward15s() },
                        onSeekTo = { vm.playerController.seekTo(it) },
                        onCycleSpeed = { vm.playerController.cyclePlaybackSpeed() }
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
                    currentPlayingGuid = playerState.currentEpisode?.guid,
                    activeFilter = activeFilter,
                    onFilterSelected = { selectedFilter = it },
                    onPlay = { vm.playerController.playEpisode(it) },
                    onDownload = { vm.downloadEpisode(it) },
                    onDeleteDownload = { vm.deleteDownload(it.guid) },
                    onMarkPlayed = { vm.markPlayed(it.guid) }
                )
                1 -> DiscoverTab(
                    searchResults = searchResults,
                    previewFeed = previewFeed,
                    onSearch = { vm.searchDirectory(it) },
                    onViewShow = { vm.viewShow(it) },
                    onBackFromPreview = { vm.clearPreview() },
                    onStreamFromPreview = { episodesList, index ->
                        vm.playerController.playStreamQueue(episodesList, index)
                    },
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
                    onDefaultFilterChange = {
                        vm.setDefaultEpisodeFilter(it)
                        selectedFilter = it
                    },
                    onRunCleanupNow = { vm.runCleanupNow() }
                )
            }
        }
    }
}

@Composable
private fun EpisodesTab(
    episodes: List<EpisodeEntity>,
    currentPlayingGuid: String?,
    activeFilter: EpisodeFilter,
    onFilterSelected: (EpisodeFilter) -> Unit,
    onPlay: (EpisodeEntity) -> Unit,
    onDownload: (EpisodeEntity) -> Unit,
    onDeleteDownload: (EpisodeEntity) -> Unit,
    onMarkPlayed: (EpisodeEntity) -> Unit
) {
    val counts = remember(episodes) {
        mapOf(
            EpisodeFilter.NOT_PLAYED to episodes.count { !it.isPlayed },
            EpisodeFilter.ALL to episodes.size,
            EpisodeFilter.DOWNLOADED to episodes.count { it.localFilePath != null }
        )
    }
    val filteredEpisodes = remember(episodes, activeFilter) {
        when (activeFilter) {
            EpisodeFilter.NOT_PLAYED -> episodes.filter { !it.isPlayed }
            EpisodeFilter.ALL -> episodes
            EpisodeFilter.DOWNLOADED -> episodes.filter { it.localFilePath != null }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            EpisodeFilter.entries.forEach { filter ->
                FilterChip(
                    selected = activeFilter == filter,
                    onClick = { onFilterSelected(filter) },
                    label = { Text("${filter.label} (${counts[filter] ?: 0})") }
                )
            }
        }

        if (filteredEpisodes.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    when {
                        episodes.isEmpty() -> "No episodes yet. Go to Discover to add an RSS feed or search podcasts."
                        activeFilter == EpisodeFilter.NOT_PLAYED -> "All episodes have been played! Switch filter to All to see them."
                        activeFilter == EpisodeFilter.DOWNLOADED -> "No downloaded episodes yet."
                        else -> "No episodes found."
                    }
                )
            }
            return
        }

        val sorted = remember(filteredEpisodes) {
            filteredEpisodes.sortedByDescending { it.publishedAtMillis }
        }
        val grouped = remember(sorted) {
            sorted.groupBy { formatDateHeader(it.publishedAtMillis) }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
        grouped.forEach { (dateLabel, dayEpisodes) ->
            item(key = "header_$dateLabel") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    HorizontalDivider()
                }
            }
            items(dayEpisodes, key = { it.guid }) { ep ->
                val isCurrent = ep.guid == currentPlayingGuid
                val context = LocalContext.current
                val playedFraction = when {
                    ep.isPlayed -> 1f
                    ep.playbackPositionMs > 0L && ep.durationSeconds > 0L ->
                        (ep.playbackPositionMs.toFloat() / (ep.durationSeconds * 1000f)).coerceIn(0f, 1f)
                    else -> 0f
                }
                val progressBgColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                Card(
                    colors = if (isCurrent) {
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    } else {
                        CardDefaults.cardColors()
                    },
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
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (playedFraction > 0f) {
                                            Modifier.drawBehind {
                                                drawRect(
                                                    color = progressBgColor,
                                                    size = size.copy(width = size.width * playedFraction)
                                                )
                                            }
                                        } else {
                                            Modifier
                                        }
                                    )
                            )
                            Text(
                                text = buildString {
                                    append(ep.podcastTitle)
                                    if (ep.durationSeconds > 0L) append(" • ${ep.durationSeconds / 60}m")
                                    if (ep.localFilePath != null) append(" • Downloaded")
                                    if (ep.playbackPositionMs > 0L && !ep.isPlayed) {
                                        append(" • Resume ${formatDuration(ep.playbackPositionMs)}")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (ep.isPlayed) {
                                Spacer(Modifier.height(4.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = MaterialTheme.shapes.small
                                ) {
                                    Text(
                                        text = "Played",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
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
                        IconButton(onClick = {
                            val shareText = "${ep.title} — ${ep.podcastTitle}\n${ep.audioUrl}"
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, ep.title)
                                putExtra(Intent.EXTRA_TEXT, shareText)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share episode"))
                        }) {
                            Icon(Icons.Default.Share, contentDescription = "Share Episode")
                        }
                    }
                }
            }
        }
    }
    }
}

private fun formatDateHeader(timestampMillis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = timestampMillis }
    val today = Calendar.getInstance()
    val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    return when {
        cal.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            cal.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) -> "Today"
        cal.get(Calendar.YEAR) == yesterday.get(Calendar.YEAR) &&
            cal.get(Calendar.DAY_OF_YEAR) == yesterday.get(Calendar.DAY_OF_YEAR) -> "Yesterday"
        else -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date(timestampMillis))
    }
}

@Composable
private fun DiscoverTab(
    searchResults: List<PodcastSearchResult>,
    previewFeed: ParsedFeed?,
    onSearch: (String) -> Unit,
    onViewShow: (String) -> Unit,
    onBackFromPreview: () -> Unit,
    onStreamFromPreview: (List<EpisodeEntity>, Int) -> Unit,
    onSubscribe: (String) -> Unit
) {
    if (previewFeed != null) {
        val sortedEpisodes = remember(previewFeed) {
            previewFeed.episodes.sortedByDescending { it.publishedAtMillis }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackFromPreview) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = previewFeed.podcast.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Streaming preview (no download)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Button(onClick = { onSubscribe(previewFeed.podcast.feedUrl) }) {
                    Text("Subscribe")
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(sortedEpisodes, key = { _, ep -> ep.guid }) { index, ep ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = ep.artworkUrl,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp)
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
                                    text = formatDateHeader(ep.publishedAtMillis),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            IconButton(onClick = { onStreamFromPreview(sortedEpisodes, index) }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = "Stream Episode")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    var rssInput by remember { mutableStateOf("") }
    var searchQuery by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    fun submitSearch() {
        keyboardController?.hide()
        focusManager.clearFocus()
        onSearch(searchQuery)
    }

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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { submitSearch() }) {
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
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onViewShow(item.feedUrl) }) {
                                    Text("View")
                                }
                                Button(onClick = { onSubscribe(item.feedUrl) }) {
                                    Text("Subscribe")
                                }
                            }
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
    onDefaultFilterChange: (EpisodeFilter) -> Unit,
    onRunCleanupNow: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column {
            Text("Default Episodes Filter", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EpisodeFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = settings.defaultEpisodeFilter == filter,
                        onClick = { onDefaultFilterChange(filter) },
                        label = { Text(filter.label) }
                    )
                }
            }
        }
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
    onForward15: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onCycleSpeed: () -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableFloatStateOf(0f) }

    val durationMs = state.durationMs.coerceAtLeast(1L)
    val displayPosMs = if (isDragging) dragPositionMs.toLong() else state.positionMs

    Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(episode.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(episode.podcastTitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onCycleSpeed) {
                    Text("${"%.1f".format(state.playbackSpeed)}x")
                }
                TextButton(onClick = onBack15) {
                    Text("-15s")
                }
                FilledIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause"
                    )
                }
                TextButton(onClick = onForward15) {
                    Text("+15s")
                }
            }

            Slider(
                value = displayPosMs.toFloat().coerceIn(0f, durationMs.toFloat()),
                onValueChange = {
                    isDragging = true
                    dragPositionMs = it
                },
                onValueChangeFinished = {
                    onSeekTo(dragPositionMs.toLong())
                    isDragging = false
                },
                valueRange = 0f..durationMs.toFloat(),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(formatDuration(displayPosMs), style = MaterialTheme.typography.labelSmall)
                Text(formatDuration(state.durationMs), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, mins, secs)
    } else {
        "%02d:%02d".format(mins, secs)
    }
}
