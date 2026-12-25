package com.example.ui.screens

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.MediaItem
import com.example.helpers.MascotSongDropTargetRegistry
import com.example.helpers.WifiDirectTransferEngine
import com.example.helpers.mascotSongDropTarget
import com.example.ui.components.GuaranteedAlbumArt
import com.example.ui.components.LiquidGlassBox
import com.example.ui.components.SimpleModeUiState
import com.example.ui.menus.MediaSevenActionDialog
import com.example.ui.theme.*
import com.example.viewmodel.PlayerViewModel
import java.util.Locale

private enum class SearchCategoryFilter {
    ALL, VIDEOS, AUDIO
}

private enum class SearchQuickTag(val id: String, val labelEn: String, val labelHi: String) {
    ALL("all", "All", "सभी"),
    HD_4K("hd4k", "4K / HD", "4K / HD"),
    FAVORITES("fav", "Favorites", "पसंदीदा"),
    SHORT("short", "Short (<3m)", "शॉर्ट (<3m)"),
    LONG("long", "Long (10m+)", "लंबे (10m+)")
}

/**
 * Bottom-Docked Hybrid Search Studio ("Search bar niche"):
 * - Compact result counter / reset header sits at the TOP.
 * - Live matching results & recent searches scroll cleanly in the MIDDLE (`weight(1f)`).
 * - Category Tabs, Quick Smart Tags, and Search Input Bar sit docked cleanly at the BOTTOM
 *   right above the Bottom Navigation Bar (or directly above the keyboard when typing!).
 */
@Composable
fun SmartSearchScreen(
    viewModel: PlayerViewModel,
    onPlayVideo: (MediaItem) -> Unit,
    onPlayMusic: (MediaItem) -> Unit = { viewModel.playMusic(it) },
    onOpenMusicPlayer: () -> Unit = {},
    onOpenHybridShare: ((MediaItem) -> Unit)? = null
) {
    val context = LocalContext.current
    val allItems by viewModel.allMediaItems.collectAsState()
    val videoItems by viewModel.videoItems.collectAsState()
    val musicItems by viewModel.musicItems.collectAsState()
    val favoriteItems by viewModel.favoriteItems.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val selectedLanguage by viewModel.selectedLanguage.collectAsState()

    val isHindi = remember(selectedLanguage) {
        com.example.ui.i18n.WorldLanguageEngine.isHindiActive(selectedLanguage)
    }

    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val isTablet = configuration.screenWidthDp >= 600
    val gridColumns = if (isTablet || isLandscape) 2 else 1

    val focusManager = LocalFocusManager.current
    var query by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf(SearchCategoryFilter.ALL) }
    var quickTag by remember { mutableStateOf(SearchQuickTag.ALL) }
    var sevenMenuTargetItem by remember { mutableStateOf<MediaItem?>(null) }

    val favoriteIds = remember(favoriteItems) {
        favoriteItems.map { it.id }.toSet()
    }

    DisposableEffect(Unit) {
        val handler: (MediaItem) -> Unit = { dropped ->
            if (dropped.isVideo) {
                onPlayVideo(dropped)
            } else {
                onPlayMusic(dropped)
                onOpenMusicPlayer()
            }
        }
        MascotSongDropTargetRegistry.registerPlaySongHandler(handler)
        onDispose {
            MascotSongDropTargetRegistry.clearPlaySongHandler(handler)
        }
    }

    val basePool = remember(categoryFilter, quickTag, allItems, videoItems, musicItems, favoriteIds) {
        val categoryPool = when (categoryFilter) {
            SearchCategoryFilter.ALL -> allItems
            SearchCategoryFilter.VIDEOS -> videoItems
            SearchCategoryFilter.AUDIO -> musicItems
        }
        when (quickTag) {
            SearchQuickTag.ALL -> categoryPool
            SearchQuickTag.HD_4K -> categoryPool.filter { item ->
                val res = item.resolution.lowercase(Locale.US)
                res.contains("8k") || res.contains("4k") || res.contains("2160") ||
                    res.contains("1080") || res.contains("720") || res.contains("hd")
            }
            SearchQuickTag.FAVORITES -> categoryPool.filter { it.id in favoriteIds }
            SearchQuickTag.SHORT -> categoryPool.filter { it.duration in 1L..180_000L }
            SearchQuickTag.LONG -> categoryPool.filter { it.duration >= 600_000L }
        }
    }

    val results = remember(query, basePool) {
        val q = query.trim().lowercase(Locale.US)
        if (q.isBlank()) {
            basePool
        } else {
            val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            basePool
                .mapNotNull { item ->
                    val titleLower = item.cleanTitle.lowercase(Locale.US)
                    val rawLower = item.title.lowercase(Locale.US)
                    val artistLower = item.artist.lowercase(Locale.US)
                    val folderLower = item.folderName.lowercase(Locale.US)
                    val formatLower = item.format.lowercase(Locale.US)
                    val resLower = item.resolution.lowercase(Locale.US)

                    var score = 0
                    if (titleLower == q) score += 120
                    if (titleLower.startsWith(q)) score += 80
                    if (titleLower.contains(q) || rawLower.contains(q)) score += 50
                    if (artistLower.contains(q)) score += 35
                    if (folderLower.contains(q)) score += 30
                    if (formatLower == q || resLower.contains(q)) score += 45

                    val matchedAllTokens = tokens.all { tok ->
                        titleLower.contains(tok) ||
                            rawLower.contains(tok) ||
                            artistLower.contains(tok) ||
                            folderLower.contains(tok) ||
                            formatLower.contains(tok) ||
                            resLower.contains(tok)
                    }
                    if (matchedAllTokens) score += 40

                    if (score > 0) item to score else null
                }
                .sortedByDescending { it.second }
                .map { it.first }
        }
    }

    val displayResults = remember(query, quickTag, results) {
        if (query.isBlank() && quickTag == SearchQuickTag.ALL) results.take(40) else results
    }

    val isSimpleMode = com.example.ui.components.SimpleModeUiState.isEnabled
    val simpleAccent = com.example.ui.components.SimpleModeUiState.accentColor()
    val simpleMuted = com.example.ui.components.SimpleModeUiState.secondaryTextColor()
    val simpleDivider = com.example.ui.components.SimpleModeUiState.dividerColor()

    val voiceSuggestions = remember(basePool, recentSearches) {
        (recentSearches + basePool.take(10).map { it.cleanTitle.take(22) })
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(8)
    }

    val listState = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    LaunchedEffect(query, categoryFilter, quickTag) {
        if (displayResults.isNotEmpty()) {
            listState.scrollToItem(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = if (isSimpleMode) 0.dp else if (isTablet) 22.dp else 14.dp)
            .padding(top = 6.dp, bottom = 0.dp)
    ) {
        // 1. COMPACT TOP STATUS HEADER (Title + Live Result Count + Reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (isSimpleMode) 16.dp else 4.dp,
                    vertical = if (isSimpleMode) 6.dp else 4.dp
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSimpleMode) Brush.linearGradient(listOf(simpleAccent, simpleAccent))
                            else Brush.linearGradient(listOf(HybridEmerald, HybridCyan))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = contrastContentColor(if (isSimpleMode) simpleAccent else HybridEmerald),
                        modifier = Modifier.size(15.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isHindi) "हाइब्रिड स्मार्ट सर्च" else "Hybrid Search",
                        color = Color.White,
                        fontWeight = if (isSimpleMode) FontWeight.Bold else FontWeight.Black,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (query.isBlank()) {
                            when (categoryFilter) {
                                SearchCategoryFilter.VIDEOS -> if (isHindi) "वीडियो (${displayResults.size}/${results.size})" else "Videos (${displayResults.size}/${results.size})"
                                SearchCategoryFilter.AUDIO -> if (isHindi) "गाने (${displayResults.size}/${results.size})" else "Songs (${displayResults.size}/${results.size})"
                                SearchCategoryFilter.ALL -> if (isHindi) "सभी मीडिया (${displayResults.size}/${results.size})" else "All Media (${displayResults.size}/${results.size})"
                            }
                        } else {
                            if (isHindi) "\"${query.trim()}\" के ${results.size} परिणाम" else "${results.size} results for \"${query.trim()}\""
                        },
                        color = if (isSimpleMode) simpleMuted else HybridEmerald,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (query.isNotBlank() || quickTag != SearchQuickTag.ALL || categoryFilter != SearchCategoryFilter.ALL) {
                Text(
                    text = if (isHindi) "रीसेट" else "Reset",
                    color = if (isSimpleMode) simpleAccent else HybridCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            query = ""
                            quickTag = SearchQuickTag.ALL
                            categoryFilter = SearchCategoryFilter.ALL
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
        if (isSimpleMode) {
            HorizontalDivider(thickness = 0.7.dp, color = simpleDivider)
        }

        // 2. INSTANT SCROLLABLE RESULTS AREA ABOVE THE BOTTOM SEARCH BAR
        LazyVerticalGrid(
            state = listState,
            columns = GridCells.Fixed(gridColumns),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(if (isSimpleMode) 0.dp else 8.dp),
            horizontalArrangement = Arrangement.spacedBy(if (isSimpleMode) 0.dp else 10.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 10.dp)
        ) {
            if (query.isBlank() && recentSearches.isNotEmpty()) {
                item(key = "recent_searches_header", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (isSimpleMode) 14.dp else 2.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (isHindi) "हाल की खोजें" else "Recent Searches",
                                color = if (isSimpleMode) simpleMuted else HybridTextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (isHindi) "हटाएं" else "Clear",
                                color = if (isSimpleMode) simpleAccent else HybridCoralRed,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { viewModel.clearRecentSearches() }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            recentSearches.forEach { term ->
                                AssistChip(
                                    onClick = { query = term },
                                    label = { Text(term, color = Color.White, fontSize = 12.sp) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.History,
                                            contentDescription = null,
                                            tint = if (isSimpleMode) simpleAccent else HybridCyan,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (displayResults.isEmpty()) {
                item(key = "search_empty_state", span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.SearchOff,
                            contentDescription = null,
                            tint = if (isSimpleMode) simpleMuted else HybridTextSecondary,
                            modifier = Modifier.size(42.dp)
                        )
                        Text(
                            text = if (isHindi) "कोई वीडियो या गाना नहीं मिला" else "No matching videos or songs found",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.5.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (isHindi) "नीचे दूसरा शब्द लिखें या फ़िल्टर बदलें" else "Try another keyword or change filters below",
                            color = if (isSimpleMode) simpleMuted else HybridTextSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                items(displayResults, key = { it.id }) { item ->
                    val accent = if (item.isVideo) HybridCyan else HybridEmerald
                    val onOpenItem = {
                        if (query.isNotBlank()) {
                            viewModel.addRecentSearch(query)
                        }
                        focusManager.clearFocus()
                        if (item.isVideo) {
                            onPlayVideo(item)
                        } else {
                            onPlayMusic(item)
                            onOpenMusicPlayer()
                        }
                    }
                    if (isSimpleMode) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onOpenItem)
                                    .padding(start = 14.dp, end = 6.dp, top = 9.dp, bottom = 9.dp)
                                    .testTag("search_result_${item.id}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                GuaranteedAlbumArt(
                                    mediaPath = item.path,
                                    title = item.cleanTitle,
                                    isVideo = item.isVideo,
                                    modifier = Modifier.size(46.dp),
                                    cornerRadius = 6.dp,
                                    accentColor = simpleAccent
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${if (item.isVideo) (if (isHindi) "वीडियो" else "Video") else (if (isHindi) "ऑडियो" else "Audio")} • ${item.folderName} • ${item.formattedDuration}",
                                        color = simpleMuted,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { sevenMenuTargetItem = item },
                                    modifier = Modifier.testTag("search_result_more_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = simpleMuted,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 72.dp),
                                thickness = 0.6.dp,
                                color = simpleDivider
                            )
                        }
                    } else {
                        LiquidGlassBox(
                            modifier = Modifier
                                .fillMaxWidth()
                                .mascotSongDropTarget(item)
                                .testTag("search_result_${item.id}"),
                            cornerRadius = 16.dp,
                            tintColor = accent,
                            glassAlpha = 0.16f,
                            onClick = onOpenItem
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(modifier = Modifier.size(50.dp)) {
                                    GuaranteedAlbumArt(
                                        mediaPath = item.path,
                                        title = item.cleanTitle,
                                        isVideo = item.isVideo,
                                        modifier = Modifier.fillMaxSize(),
                                        cornerRadius = 12.dp,
                                        accentColor = accent
                                    )
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xD9050B14))
                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                    ) {
                                        Text(
                                            text = if (item.isVideo) item.resolution.ifBlank { "HD" } else "MP3",
                                            color = accent,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.cleanTitle,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${if (item.isVideo) (if (isHindi) "वीडियो" else "Video") else (if (isHindi) "ऑडियो" else "Audio")} • ${item.folderName} • ${item.formattedDuration}",
                                        color = HybridTextSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(
                                    onClick = { sevenMenuTargetItem = item },
                                    modifier = Modifier.testTag("search_result_more_${item.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = "Options",
                                        tint = HybridTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. BOTTOM-DOCKED SEARCH BAR + FILTERS (Sits cleanly above Bottom Bar / Open Keyboard!)
        if (isSimpleMode) {
            HorizontalDivider(thickness = 0.7.dp, color = simpleDivider)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(com.example.ui.components.SimpleModeUiState.bgColor())
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TopSearchFilterTab(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "सभी (${allItems.size})" else "All (${allItems.size})",
                        selected = categoryFilter == SearchCategoryFilter.ALL,
                        accent = simpleAccent,
                        testTag = "search_filter_all",
                        onClick = { categoryFilter = SearchCategoryFilter.ALL }
                    )
                    TopSearchFilterTab(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "वीडियो (${videoItems.size})" else "Videos (${videoItems.size})",
                        selected = categoryFilter == SearchCategoryFilter.VIDEOS,
                        accent = simpleAccent,
                        testTag = "search_filter_videos",
                        onClick = { categoryFilter = SearchCategoryFilter.VIDEOS }
                    )
                    TopSearchFilterTab(
                        modifier = Modifier.weight(1f),
                        label = if (isHindi) "ऑडियो (${musicItems.size})" else "Audio (${musicItems.size})",
                        selected = categoryFilter == SearchCategoryFilter.AUDIO,
                        accent = simpleAccent,
                        testTag = "search_filter_audio",
                        onClick = { categoryFilter = SearchCategoryFilter.AUDIO }
                    )
                }

                // Quick Smart Filter Chips (also available in Simple Mode)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SearchQuickTag.entries.forEach { tag ->
                        val active = quickTag == tag
                        val label = when (tag) {
                            SearchQuickTag.ALL -> if (isHindi) "सभी" else "All"
                            SearchQuickTag.HD_4K -> "4K / HD"
                            SearchQuickTag.FAVORITES -> if (isHindi) "पसंदीदा" else "Favorites"
                            SearchQuickTag.SHORT -> if (isHindi) "छोटे" else "Short"
                            SearchQuickTag.LONG -> if (isHindi) "लंबे" else "Long"
                        }
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(50))
                                .background(if (active) simpleAccent.copy(alpha = 0.2f) else SimpleModeUiState.surfaceColor())
                                .border(
                                    1.dp,
                                    if (active) simpleAccent else simpleDivider,
                                    RoundedCornerShape(50)
                                )
                                .clickable { quickTag = tag }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) simpleAccent else simpleMuted,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = when (categoryFilter) {
                                SearchCategoryFilter.VIDEOS -> if (isHindi) "यहाँ वीडियो खोजें..." else "Search videos here..."
                                SearchCategoryFilter.AUDIO -> if (isHindi) "यहाँ गाना खोजें..." else "Search songs here..."
                                SearchCategoryFilter.ALL -> if (isHindi) "यहाँ वीडियो या गाना खोजें..." else "Search videos & songs..."
                            },
                            color = simpleMuted,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = simpleAccent)
                    },
                    trailingIcon = {
                        com.example.helpers.VoiceAndTtsSearchBarActions(
                            currentQuery = query,
                            onQueryChange = { query = it },
                            onSearchConfirmed = { spoken ->
                                viewModel.addRecentSearch(spoken)
                                focusManager.clearFocus()
                            },
                            isHindi = isHindi,
                            matchingCount = results.size,
                            topMatchTitle = results.firstOrNull()?.cleanTitle,
                            suggestedVoiceTerms = voiceSuggestions,
                            accentColor = simpleAccent
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            if (query.isNotBlank()) viewModel.addRecentSearch(query)
                            focusManager.clearFocus()
                        }
                    ),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = simpleAccent,
                        unfocusedBorderColor = simpleDivider,
                        focusedContainerColor = com.example.ui.components.SimpleModeUiState.surfaceColor(),
                        unfocusedContainerColor = com.example.ui.components.SimpleModeUiState.surfaceColor(),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = simpleAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("smart_search_input")
                )
            }
        } else {
            Spacer(modifier = Modifier.height(6.dp))
            LiquidGlassBox(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                cornerRadius = 22.dp,
                tintColor = HybridCyan,
                glassAlpha = 0.24f
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Category Filter Row (All / Videos / Audio)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TopSearchFilterTab(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "सभी (${allItems.size})" else "All (${allItems.size})",
                            selected = categoryFilter == SearchCategoryFilter.ALL,
                            accent = HybridEmerald,
                            testTag = "search_filter_all",
                            onClick = { categoryFilter = SearchCategoryFilter.ALL }
                        )
                        TopSearchFilterTab(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "वीडियो (${videoItems.size})" else "Videos (${videoItems.size})",
                            selected = categoryFilter == SearchCategoryFilter.VIDEOS,
                            accent = HybridCyan,
                            testTag = "search_filter_videos",
                            onClick = { categoryFilter = SearchCategoryFilter.VIDEOS }
                        )
                        TopSearchFilterTab(
                            modifier = Modifier.weight(1f),
                            label = if (isHindi) "ऑडियो (${musicItems.size})" else "Audio (${musicItems.size})",
                            selected = categoryFilter == SearchCategoryFilter.AUDIO,
                            accent = HybridGold,
                            testTag = "search_filter_audio",
                            onClick = { categoryFilter = SearchCategoryFilter.AUDIO }
                        )
                    }

                    // Quick Smart Filter Chips Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SearchQuickTag.entries.forEach { tag ->
                            val isTagActive = quickTag == tag
                            val tagColor = when (tag) {
                                SearchQuickTag.ALL -> HybridEmerald
                                SearchQuickTag.HD_4K -> HybridCyan
                                SearchQuickTag.FAVORITES -> HybridCoralRed
                                SearchQuickTag.SHORT -> HybridGold
                                SearchQuickTag.LONG -> Color(0xFFB388FF)
                            }
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (isTagActive) tagColor.copy(alpha = 0.24f)
                                        else Color.White.copy(alpha = 0.06f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (isTagActive) tagColor else Color.White.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(50)
                                    )
                                    .clickable { quickTag = tag }
                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                                    .testTag("search_quick_tag_${tag.id}")
                            ) {
                                Text(
                                    text = if (isHindi) tag.labelHi else tag.labelEn,
                                    color = if (isTagActive) tagColor else Color.White.copy(alpha = 0.85f),
                                    fontWeight = if (isTagActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Prominent Bottom-Docked Search Input Box
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                text = when (categoryFilter) {
                                    SearchCategoryFilter.VIDEOS -> if (isHindi) "यहाँ वीडियो या फ़ोल्डर खोजें..." else "Search videos or folders..."
                                    SearchCategoryFilter.AUDIO -> if (isHindi) "यहाँ गाने या गायक खोजें..." else "Search songs or artists..."
                                    SearchCategoryFilter.ALL -> if (isHindi) "यहाँ वीडियो या गाना खोजें..." else "Search videos & songs..."
                                },
                                color = HybridTextSecondary,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Search, contentDescription = null, tint = HybridEmerald)
                        },
                        trailingIcon = {
                            com.example.helpers.VoiceAndTtsSearchBarActions(
                                currentQuery = query,
                                onQueryChange = { query = it },
                                onSearchConfirmed = { spoken ->
                                    viewModel.addRecentSearch(spoken)
                                    focusManager.clearFocus()
                                },
                                isHindi = isHindi,
                                matchingCount = results.size,
                                topMatchTitle = results.firstOrNull()?.cleanTitle,
                                suggestedVoiceTerms = voiceSuggestions,
                                accentColor = HybridCyan
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (query.isNotBlank()) viewModel.addRecentSearch(query)
                                focusManager.clearFocus()
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = HybridEmerald,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                            focusedContainerColor = Color(0x9906101B),
                            unfocusedContainerColor = Color(0x7706101B),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            cursorColor = HybridEmerald
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("smart_search_input")
                    )
                }
            }
        }
    }

    sevenMenuTargetItem?.let { item ->
        val isFav = favoriteItems.any { it.id == item.id }
        MediaSevenActionDialog(
            item = item,
            isFavorite = isFav,
            isHindi = isHindi,
            onDismiss = { sevenMenuTargetItem = null },
            onHybridShare = {
                if (onOpenHybridShare != null) {
                    onOpenHybridShare(it)
                } else {
                    WifiDirectTransferEngine.shareRealFilesViaSystem(context, listOf(it))
                }
            },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onLockInVault = { viewModel.toggleVaultLock(it) },
            onPermanentDeleteConfirmed = {
                viewModel.notifyExternalPermanentDeleteSuccess(listOf(it))
                sevenMenuTargetItem = null
            },
            onMoveToRecycleBin = {
                viewModel.moveToRecycleBin(it)
                sevenMenuTargetItem = null
            },
            onPlayBackgroundAudio = if (item.isVideo) {
                { videoTrack ->
                    viewModel.playVideoInBackground(videoTrack, 0L)
                }
            } else null,
            onRenameCompleted = {
                viewModel.loadMedia()
            }
        )
    }
}

@Composable
private fun TopSearchFilterTab(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    accent: Color,
    testTag: String,
    onClick: () -> Unit
) {
    if (com.example.ui.components.SimpleModeUiState.isEnabled) {
        val simpleMuted = com.example.ui.components.SimpleModeUiState.secondaryTextColor()
        Column(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .clickable(onClick = onClick)
                .padding(vertical = 7.dp)
                .testTag(testTag),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                color = if (selected) accent else simpleMuted,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(5.dp))
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .height(2.5.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (selected) accent else Color.Transparent)
            )
        }
        return
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (selected) {
                    Brush.horizontalGradient(listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.18f)))
                } else {
                    Brush.horizontalGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.04f)))
                }
            )
            .border(
                width = if (selected) 1.4.dp else 1.dp,
                color = if (selected) accent else Color.White.copy(alpha = 0.16f),
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 6.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else Color.White,
            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
