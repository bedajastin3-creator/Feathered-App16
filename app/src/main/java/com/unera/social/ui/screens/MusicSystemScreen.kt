package com.unera.social.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import com.unera.social.ui.components.FeatheredIcons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.unera.social.ui.components.VerifiedBadge
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import coil.compose.AsyncImage
import com.unera.social.data.FeatheredMediaCache
import com.unera.social.data.MusicPlaybackUtils
import com.unera.social.model.Album
import com.unera.social.model.AlbumTrackInput
import com.unera.social.model.AudioTrack
import com.unera.social.model.Song
import com.unera.social.model.User
import com.unera.social.ui.theme.AppColors
import com.unera.social.ui.theme.InterFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

private const val DEFAULT_MUSIC_COVER = "https://media.featheredsocial.site/task_01kftb3024ed7bm84gy6j485fh_1769336848_img_0.webp"

enum class MusicView {
    MUSIC,
    ALBUMS,
    ALBUM,
    DASHBOARD,
    UPLOAD,
    ARTIST
}

@Composable
fun MusicSystemScreen(
    currentUser: User,
    users: List<User>,
    songs: List<Song>,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    myTotalPlays: Long,
    trackPlays: Map<String, Long>,
    uploadProgress: Int?,
    uploadStatus: String?,
    isLoading: Boolean = false,
    downloadingTrackId: String? = null,
    downloadProgress: Int = 0,
    downloadedTrackIds: Set<String> = emptySet(),
    onRefresh: () -> Unit = {},
    onSyncReactions: ((Long?) -> Unit)? = null,
    onPlayTrack: (AudioTrack) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLikeTrack: (String) -> Unit,
    onDownloadSong: (String) -> Unit = {},
    onUploadSong: (title: String, artist: String, genre: String, album: String, coverUrl: String, audioUrl: String) -> Unit,
    onPublishSingle: ((title: String, artist: String, genre: String, album: String, coverUri: Uri, audioUri: Uri) -> Unit)? = null,
    onPublishAlbum: ((albumTitle: String, artist: String, genre: String, sharedCoverUri: Uri, tracks: List<AlbumTrackInput>) -> Unit)? = null,
    onDeleteUploadedSong: (String) -> Unit,
    onProfileClick: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeView by remember { mutableStateOf(MusicView.MUSIC) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedArtistId by remember { mutableStateOf<Long?>(null) }
    var selectedAlbumName by remember { mutableStateOf<String?>(null) }
    var selectedGenreChip by remember { mutableStateOf<String?>(null) }

    // Intercept back navigation
    BackHandler {
        if (activeView != MusicView.MUSIC) {
            if (activeView == MusicView.ALBUM) {
                activeView = MusicView.ALBUMS
            } else {
                activeView = MusicView.MUSIC
            }
        } else {
            onBack()
        }
    }

    // Enrich songs with verified badge from known users & currentUser so every tick stays accurate
    val resolvedSongs = remember(songs, users, currentUser.id, currentUser.isVerified) {
        val verifiedMap = users.associate { it.id to it.isVerified }
        songs.map { song ->
            val verified = song.isVerified ||
                (verifiedMap[song.uploaderId] == true) ||
                (song.uploaderId == currentUser.id && currentUser.isVerified)
            if (verified != song.isVerified) song.copy(isVerified = verified) else song
        }
    }

    LaunchedEffect(Unit) {
        onSyncReactions?.invoke(null)
    }

    // Albums computation
    val albums = remember(resolvedSongs, users) {
        val grouped = mutableMapOf<String, MutableList<Song>>()
        resolvedSongs.forEach { song ->
            val alb = song.album.ifBlank { "Single" }
            grouped.getOrPut(alb) { mutableListOf() }.add(song)
        }
        grouped.map { (name, albumSongs) ->
            val first = albumSongs.first()
            val uploader = users.find { it.id == first.uploaderId }
            Album(
                name = name,
                songs = albumSongs,
                cover = first.cover.ifBlank { DEFAULT_MUSIC_COVER },
                artist = uploader?.name ?: first.artist,
                totalTracks = albumSongs.size
            )
        }
    }

    val selectedAlbum = remember(albums, selectedAlbumName) {
        albums.find { it.name == selectedAlbumName }
    }

    // Hero rotating index
    var heroIndex by remember { mutableIntStateOf(0) }
    val featuredSongs = remember(resolvedSongs) { resolvedSongs.take(5) }
    val heroSong = featuredSongs.getOrNull(heroIndex) ?: resolvedSongs.firstOrNull()

    LaunchedEffect(featuredSongs) {
        while (true) {
            delay(5000L)
            if (featuredSongs.isNotEmpty()) {
                heroIndex = (heroIndex + 1) % featuredSongs.size
            }
        }
    }

    // Search & Filtered songs
    val filteredSongs = remember(resolvedSongs, searchQuery, selectedGenreChip) {
        var list = resolvedSongs
        if (!selectedGenreChip.isNullOrBlank()) {
            list = list.filter { it.genre.equals(selectedGenreChip, ignoreCase = true) }
        }
        if (searchQuery.isNotBlank()) {
            val q = searchQuery.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.genre.lowercase().contains(q)
            }
        }
        list
    }

    // Sections for the feed (full ranked lists so horizontal infinite scroll pages 6 at a time)
    val trendingSongs = remember(resolvedSongs, trackPlays) {
        resolvedSongs.sortedByDescending { MusicPlaybackUtils.resolveSongPlays(it, trackPlays) }
    }
    val handpickedGems = remember(resolvedSongs) {
        resolvedSongs.sortedByDescending { it.stats.likes }
    }
    val bestPicks = remember(resolvedSongs) {
        MusicPlaybackUtils.computeBestPicks(resolvedSongs, resolvedSongs.size.coerceAtLeast(10))
    }
    val freshReleases = remember(resolvedSongs) {
        resolvedSongs.asReversed()
    }

    fun playSongItem(song: Song) {
        val isVerifiedArtist = song.isVerified ||
            users.any { it.id == song.uploaderId && it.isVerified } ||
            (song.uploaderId == currentUser.id && currentUser.isVerified)
        val audioTrack = AudioTrack(
            id = song.id,
            title = song.title,
            artist = song.artist,
            duration = song.durationSeconds,
            url = song.audioUrl,
            uploaderId = song.uploaderId,
            cover = song.cover,
            type = "music",
            isVerified = isVerifiedArtist,
            likesCount = song.stats.likes
        )
        onPlayTrack(audioTrack)
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = AppColors.bgScreen,
        topBar = {
            // Sticky Top Navigation Tabs (Flat Facebook Style)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AppColors.headerBg)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Back button (48.dp touch target)
                    IconButton(
                        onClick = {
                            if (activeView != MusicView.MUSIC) {
                                if (activeView == MusicView.ALBUM) activeView = MusicView.ALBUMS
                                else activeView = MusicView.MUSIC
                            } else {
                                onBack()
                            }
                        },
                        modifier = Modifier.testTag("music_back_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(AppColors.headerIconBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back",
                                tint = AppColors.headerIconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Tabs (single-line, never wrapping vertically)
                    ScrollableTabRow(
                        selectedTabIndex = when (activeView) {
                            MusicView.MUSIC -> 0
                            MusicView.ALBUMS, MusicView.ALBUM -> 1
                            MusicView.DASHBOARD, MusicView.UPLOAD -> 2
                            MusicView.ARTIST -> 3
                        },
                        edgePadding = 0.dp,
                        containerColor = Color.Transparent,
                        contentColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                        divider = {},
                        modifier = Modifier.weight(1f)
                    ) {
                        Tab(
                            selected = activeView == MusicView.MUSIC,
                            onClick = { activeView = MusicView.MUSIC },
                            text = {
                                Text(
                                    text = "MUSIC",
                                    maxLines = 1,
                                    softWrap = false,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (activeView == MusicView.MUSIC) FontWeight.ExtraBold else FontWeight.Bold,
                                    fontSize = 14.sp,
                                    letterSpacing = 0.4.sp,
                                    color = if (activeView == MusicView.MUSIC) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        Tab(
                            selected = activeView == MusicView.ALBUMS || activeView == MusicView.ALBUM,
                            onClick = { activeView = MusicView.ALBUMS },
                            text = {
                                Text(
                                    text = "ALBUMS",
                                    maxLines = 1,
                                    softWrap = false,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (activeView == MusicView.ALBUMS || activeView == MusicView.ALBUM) FontWeight.ExtraBold else FontWeight.Bold,
                                    fontSize = 14.sp,
                                    letterSpacing = 0.4.sp,
                                    color = if (activeView == MusicView.ALBUMS || activeView == MusicView.ALBUM) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        Tab(
                            selected = activeView == MusicView.DASHBOARD || activeView == MusicView.UPLOAD,
                            onClick = { activeView = MusicView.DASHBOARD },
                            text = {
                                Text(
                                    text = "STUDIO",
                                    maxLines = 1,
                                    softWrap = false,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (activeView == MusicView.DASHBOARD || activeView == MusicView.UPLOAD) FontWeight.ExtraBold else FontWeight.Bold,
                                    fontSize = 14.sp,
                                    letterSpacing = 0.4.sp,
                                    color = if (activeView == MusicView.DASHBOARD || activeView == MusicView.UPLOAD) {
                                        if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                    } else {
                                        if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                    }
                                )
                            }
                        )

                        if (selectedArtistId != null) {
                            Tab(
                                selected = activeView == MusicView.ARTIST,
                                onClick = { activeView = MusicView.ARTIST },
                                text = {
                                    Text(
                                        text = "ARTIST",
                                        maxLines = 1,
                                        softWrap = false,
                                        fontFamily = InterFontFamily,
                                        fontWeight = if (activeView == MusicView.ARTIST) FontWeight.ExtraBold else FontWeight.Bold,
                                        fontSize = 14.sp,
                                        letterSpacing = 0.4.sp,
                                        color = if (activeView == MusicView.ARTIST) {
                                            if (AppColors.isLight) Color.White else AppColors.primaryBlue
                                        } else {
                                            if (AppColors.isLight) AppColors.headerSubtext else AppColors.textSecondary
                                        }
                                    )
                                }
                            )
                        }
                    }
                }
                HorizontalDivider(color = AppColors.headerDivider, thickness = 0.8.dp)
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (activeView) {
                MusicView.MUSIC -> {
                    MusicFeedContent(
                        heroSong = heroSong,
                        searchQuery = searchQuery,
                        selectedGenre = selectedGenreChip,
                        trendingSongs = trendingSongs,
                        handpickedGems = handpickedGems,
                        bestPicks = bestPicks,
                        freshReleases = freshReleases,
                        filteredSongs = filteredSongs,
                        allSongs = resolvedSongs,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        likedTrackKeys = likedTrackKeys,
                        trackPlays = trackPlays,
                        onSearchQueryChange = {
                            searchQuery = it
                            if (it.isNotBlank()) selectedGenreChip = null
                        },
                        onSelectGenre = { genre ->
                            if (selectedGenreChip == genre) {
                                selectedGenreChip = null
                            } else {
                                selectedGenreChip = genre
                                searchQuery = ""
                            }
                        },
                        isLoading = isLoading,
                        downloadingTrackId = downloadingTrackId,
                        downloadProgress = downloadProgress,
                        downloadedTrackIds = downloadedTrackIds,
                        onRefresh = onRefresh,
                        onPlaySong = { playSongItem(it) },
                        onTogglePlay = onTogglePlay,
                        onToggleLikeSong = { onToggleLikeTrack(it.id) },
                        onDownloadSong = onDownloadSong,
                        onOpenStudio = { activeView = MusicView.DASHBOARD },
                        onOpenAlbums = { activeView = MusicView.ALBUMS },
                        onArtistClick = { artistId ->
                            if (artistId > 0L) {
                                onProfileClick(artistId)
                            }
                        }
                    )
                }

                MusicView.ALBUMS -> {
                    AlbumsListContent(
                        albums = albums,
                        onSelectAlbum = { album ->
                            selectedAlbumName = album.name
                            activeView = MusicView.ALBUM
                        },
                        onArtistClick = { artistId ->
                            if (artistId > 0L) onProfileClick(artistId)
                        }
                    )
                }

                MusicView.ALBUM -> {
                    if (selectedAlbum != null) {
                        AlbumDetailContent(
                            album = selectedAlbum,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            likedTrackKeys = likedTrackKeys,
                            trackPlays = trackPlays,
                            downloadingTrackId = downloadingTrackId,
                            downloadProgress = downloadProgress,
                            downloadedTrackIds = downloadedTrackIds,
                            onPlaySong = { playSongItem(it) },
                            onPlayAll = {
                                val first = selectedAlbum.songs.firstOrNull()
                                if (first != null) playSongItem(first)
                            },
                            onToggleLikeSong = { onToggleLikeTrack(it.id) },
                            onDownloadSong = onDownloadSong,
                            onBackToAlbums = { activeView = MusicView.ALBUMS },
                            onArtistClick = { artistId ->
                                if (artistId > 0L) onProfileClick(artistId)
                            }
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Album not found", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
                        }
                    }
                }

                MusicView.DASHBOARD -> {
                    CreatorStudioDashboard(
                        currentUser = currentUser,
                        userSongs = resolvedSongs.filter { it.uploaderId == currentUser.id },
                        myTotalPlays = myTotalPlays,
                        trackPlays = trackPlays,
                        onSyncReactions = { onSyncReactions?.invoke(currentUser.id) },
                        onOpenUpload = { activeView = MusicView.UPLOAD },
                        onPlaySong = { playSongItem(it) },
                        onDeleteSong = onDeleteUploadedSong
                    )
                }

                MusicView.UPLOAD -> {
                    UploadSongStudio(
                        currentUser = currentUser,
                        uploadProgress = uploadProgress,
                        uploadStatus = uploadStatus,
                        onBack = { activeView = MusicView.DASHBOARD },
                        onSubmitUpload = { title, artist, genre, album, cover, audio ->
                            onUploadSong(title, artist, genre, album, cover, audio)
                            activeView = MusicView.DASHBOARD
                        },
                        onPublishSingle = onPublishSingle?.let { publishFn ->
                            { title, artist, genre, album, coverUri, audioUri ->
                                publishFn(title, artist, genre, album, coverUri, audioUri)
                                activeView = MusicView.DASHBOARD
                            }
                        },
                        onPublishAlbum = onPublishAlbum?.let { publishFn ->
                            { albumTitle, artist, genre, coverUri, tracks ->
                                publishFn(albumTitle, artist, genre, coverUri, tracks)
                                activeView = MusicView.DASHBOARD
                            }
                        }
                    )
                }

                MusicView.ARTIST -> {
                    val artistUser = users.find { it.id == selectedArtistId }
                    val artistSongs = resolvedSongs.filter { it.uploaderId == selectedArtistId }
                    ArtistProfileReleasesContent(
                        artistUser = artistUser,
                        artistSongs = artistSongs,
                        likedTrackKeys = likedTrackKeys,
                        trackPlays = trackPlays,
                        downloadingTrackId = downloadingTrackId,
                        downloadProgress = downloadProgress,
                        downloadedTrackIds = downloadedTrackIds,
                        onPlaySong = { playSongItem(it) },
                        onToggleLikeSong = { onToggleLikeTrack(it.id) },
                        onDownloadSong = onDownloadSong,
                        onBack = { activeView = MusicView.MUSIC }
                    )
                }
            }
        }
    }
}

// ==========================================
// 1. MUSIC FEED VIEW CONTENT
// ==========================================

@Composable
private fun MusicFeedContent(
    heroSong: Song?,
    searchQuery: String,
    selectedGenre: String?,
    trendingSongs: List<Song>,
    handpickedGems: List<Song>,
    bestPicks: List<Song>,
    freshReleases: List<Song>,
    filteredSongs: List<Song>,
    allSongs: List<Song>,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    trackPlays: Map<String, Long>,
    isLoading: Boolean = false,
    downloadingTrackId: String? = null,
    downloadProgress: Int = 0,
    downloadedTrackIds: Set<String> = emptySet(),
    onRefresh: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit,
    onSelectGenre: (String) -> Unit,
    onPlaySong: (Song) -> Unit,
    onTogglePlay: () -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onDownloadSong: (String) -> Unit = {},
    onOpenStudio: () -> Unit,
    onOpenAlbums: () -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val genres = remember { listOf("Bongo Fleva", "Amapiano", "Afrobeats", "Hip Hop", "RnB", "Gospel") }

    // Progressive infinite scroll window (10 items per batch — keeps off-screen covers at 0 KB)
    var visibleAllSongsCount by remember { mutableIntStateOf(10) }
    var visibleFilteredCount by remember(searchQuery, selectedGenre) { mutableIntStateOf(10) }

    val isFiltering = searchQuery.isNotBlank() || selectedGenre != null

    LaunchedEffect(listState, isFiltering, allSongs.size, filteredSongs.size) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val totalItems = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= totalItems - 3
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (isFiltering) {
                    if (visibleFilteredCount < filteredSongs.size) {
                        visibleFilteredCount = MusicPlaybackUtils.nextVisibleCount(visibleFilteredCount, filteredSongs.size, 10)
                    }
                } else {
                    if (visibleAllSongsCount < allSongs.size) {
                        visibleAllSongsCount = MusicPlaybackUtils.nextVisibleCount(visibleAllSongsCount, allSongs.size, 10)
                    }
                }
            }
    }

    val visibleFilteredSongs = remember(filteredSongs, visibleFilteredCount) {
        filteredSongs.take(visibleFilteredCount)
    }
    val visibleAllSongs = remember(allSongs, visibleAllSongsCount) {
        allSongs.take(visibleAllSongsCount)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Clean Discovery Header with compact wide search bar
        item(key = "music_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp)
            ) {
                // Compact Search Bar extending wider left and right
                Surface(
                    color = AppColors.bgCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, AppColors.borderStrong),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .height(42.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, end = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = AppColors.textMuted,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChange,
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 14.5.sp,
                                color = AppColors.textPrimary
                            ),
                            cursorBrush = SolidColor(AppColors.primaryBlue),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("music_search_bar"),
                            decorationBox = { innerTextField ->
                                Box(
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            text = "Search songs, artists...",
                                            color = AppColors.textMuted,
                                            fontSize = 14.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    innerTextField()
                                }
                            }
                        )
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { onSearchQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear",
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            IconButton(onClick = onRefresh) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Refresh songs",
                                    tint = AppColors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    // Hero Banner Card
                    if (heroSong != null && searchQuery.isBlank()) {
                        Spacer(modifier = Modifier.height(14.dp))
                        HeroBannerCard(
                            song = heroSong,
                            trackPlays = trackPlays,
                            onPlay = { onPlaySong(heroSong) },
                            onArtistClick = { onArtistClick(heroSong.uploaderId) }
                        )
                    }

                Spacer(modifier = Modifier.height(14.dp))

                // Quick Action Circles (all wired to real actions — zero dead ends)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    QuickActionItem(
                        icon = Icons.Default.Whatshot,
                        label = "Trending",
                        onClick = {
                            if (searchQuery.isNotBlank()) onSearchQueryChange("")
                            coroutineScope.launch {
                                val targetIndex = if (currentTrack != null) 2 else 1
                                listState.animateScrollToItem(targetIndex)
                            }
                        }
                    )
                    QuickActionItem(
                        icon = Icons.Default.Album,
                        label = "Albums",
                        onClick = onOpenAlbums
                    )
                    QuickActionItem(
                        icon = Icons.Default.BarChart,
                        label = "Charts",
                        onClick = {
                            if (searchQuery.isNotBlank()) onSearchQueryChange("")
                            coroutineScope.launch {
                                val targetIndex = if (currentTrack != null) 6 else 5
                                listState.animateScrollToItem(targetIndex)
                            }
                        }
                    )
                    QuickActionItem(
                        icon = Icons.Default.CloudUpload,
                        label = "Upload",
                        onClick = onOpenStudio
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Genre Filter Chips (shaded borderless pills matching MarketPoint categories)
                LazyRow(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(genres, key = { it }) { genre ->
                        val isSelected = selectedGenre == genre
                        Surface(
                            onClick = { onSelectGenre(genre) },
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSelected) AppColors.primaryBlue else AppColors.bgChip,
                            modifier = Modifier.height(36.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = genre,
                                    color = if (isSelected) Color.White else AppColors.textPrimary,
                                    fontSize = 13.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                }
                HorizontalDivider(color = AppColors.border, thickness = 0.8.dp)
            }
        }

        // Mini Now Playing Strip (if playing)
        if (currentTrack != null) {
            item(key = "now_playing_strip") {
                val trackCover = if (currentTrack.cover.isNotBlank()) currentTrack.cover else DEFAULT_MUSIC_COVER
                val coverRequest = remember(trackCover) { FeatheredMediaCache.buildThumbRequest(context, trackCover) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(AppColors.bgCard)
                        .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            AsyncImage(
                                model = coverRequest,
                                contentDescription = currentTrack.title,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape),
                                contentScale = ContentScale.Crop
                            )
                            Column {
                                Text("Now Playing", color = AppColors.textMuted, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                                Text(
                                    currentTrack.title,
                                    color = AppColors.textPrimary,
                                    fontSize = 14.5.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.clickable(enabled = currentTrack.uploaderId > 0L) {
                                        onArtistClick(currentTrack.uploaderId)
                                    }
                                ) {
                                    Text(
                                        currentTrack.artist,
                                        color = AppColors.textSecondary,
                                        fontSize = 12.5.sp,
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (currentTrack.isVerified) {
                                        VerifiedBadge(size = 13.dp)
                                    }
                                }
                            }
                        }

                        IconButton(onClick = onTogglePlay) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (isPlaying) AppColors.primaryBlue else AppColors.bgChip),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = if (isPlaying) Color.White else AppColors.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Feed content: Search/Genre filtered results with infinite scroll, or curated discovery + infinite All Songs
        if (isFiltering) {
            item(key = "filtered_header") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = if (searchQuery.isNotBlank()) "Search Results (${filteredSongs.size})" else "$selectedGenre Tracks (${filteredSongs.size})",
                        color = AppColors.textPrimary,
                        fontSize = 20.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            items(visibleFilteredSongs, key = { "filtered_${it.id}" }) { song ->
                val livePlays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
                SongRowItem(
                    song = song,
                    livePlays = livePlays,
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    isDownloading = downloadingTrackId == song.id,
                    downloadProgress = downloadProgress,
                    isDownloaded = song.id in downloadedTrackIds,
                    onPlay = { onPlaySong(song) },
                    onToggleLike = { onToggleLikeSong(song) },
                    onDownload = { onDownloadSong(song.id) },
                    onArtistClick = { onArtistClick(song.uploaderId) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            if (visibleFilteredCount < filteredSongs.size) {
                item(key = "filtered_loading_more") {
                    LaunchedEffect(visibleFilteredCount, filteredSongs.size) {
                        visibleFilteredCount = MusicPlaybackUtils.nextVisibleCount(visibleFilteredCount, filteredSongs.size, 10)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Loading more songs...",
                            fontSize = 13.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.textSecondary
                        )
                    }
                }
            }
        } else if (allSongs.isEmpty()) {
            item(key = "empty_catalog") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                color = AppColors.primaryBlue,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Text("Loading music catalog...", color = AppColors.textPrimary, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(AppColors.bgBlueTint),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = AppColors.primaryBlue,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No Songs Available Yet",
                                color = AppColors.textPrimary,
                                fontSize = 18.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Be the first creator to distribute your music to the Feathered community!",
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onOpenStudio,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = AppColors.primaryBlue,
                                        contentColor = Color.White
                                    )
                                ) {
                                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Creator Studio", fontFamily = InterFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onRefresh,
                                    shape = RoundedCornerShape(12.dp),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, AppColors.borderStrong),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = AppColors.textPrimary
                                    )
                                ) {
                                    Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Refresh", fontFamily = InterFontFamily, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Horizontal Music Row: Trending
            item(key = "section_trending") {
                HorizontalMusicSection(
                    title = "Trending",
                    subtitle = "Popular tracks with strong listener momentum",
                    songs = trendingSongs,
                    trackPlays = trackPlays,
                    badgeText = { index -> if (index == 0) "HOT" else "#${index + 1}" },
                    badgeColor = { index -> if (index == 0) Color(0xFFFF7A00) else Color.Black.copy(alpha = 0.65f) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Handpicked Gems
            item(key = "section_gems") {
                HorizontalMusicSection(
                    title = "Handpicked User Gems",
                    subtitle = "Quality tracks from Feathered creators",
                    songs = handpickedGems,
                    trackPlays = trackPlays,
                    badgeText = { "GEM" },
                    badgeColor = { Color(0xFF1877F2) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Best Picks For You
            item(key = "section_best_picks") {
                HorizontalMusicSection(
                    title = "Best Picks For You",
                    subtitle = "Balanced by plays, likes, freshness and creator fairness",
                    songs = bestPicks,
                    trackPlays = trackPlays,
                    badgeText = { "TOP" },
                    badgeColor = { Color(0xFF1877F2) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // Horizontal Music Row: Fresh Releases
            item(key = "section_fresh") {
                HorizontalMusicSection(
                    title = "Fresh Releases",
                    subtitle = "New music with early listener signals",
                    songs = freshReleases,
                    trackPlays = trackPlays,
                    badgeText = { "NEW" },
                    badgeColor = { Color(0xFF10B981) },
                    likedTrackKeys = likedTrackKeys,
                    onPlaySong = onPlaySong,
                    onToggleLikeSong = onToggleLikeSong,
                    onArtistClick = onArtistClick
                )
            }

            // All Songs Ranked List with Infinite Scroll
            item(key = "section_all_songs_header") {
                Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                    Text(
                        text = "All Songs",
                        color = AppColors.textPrimary,
                        fontSize = 22.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "A fresh ranked mix from all Feathered creators (${allSongs.size} tracks)",
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            itemsIndexed(visibleAllSongs, key = { _, s -> "all_${s.id}" }) { index, song ->
                val livePlays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
                SongRankedListItem(
                    index = index + 1,
                    song = song,
                    livePlays = livePlays,
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    isCurrent = currentTrack?.id == song.id,
                    isDownloading = downloadingTrackId == song.id,
                    downloadProgress = downloadProgress,
                    isDownloaded = song.id in downloadedTrackIds,
                    onPlay = { onPlaySong(song) },
                    onToggleLike = { onToggleLikeSong(song) },
                    onDownload = { onDownloadSong(song.id) },
                    onArtistClick = { onArtistClick(song.uploaderId) },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }

            if (visibleAllSongsCount < allSongs.size) {
                item(key = "all_songs_loading_more") {
                    LaunchedEffect(visibleAllSongsCount, allSongs.size) {
                        visibleAllSongsCount = MusicPlaybackUtils.nextVisibleCount(visibleAllSongsCount, allSongs.size, 10)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp)
                            .testTag("music_all_songs_infinite_loader"),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Loading more songs...",
                            fontSize = 13.5.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium,
                            color = AppColors.textSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    song: Song,
    trackPlays: Map<String, Long>,
    onPlay: () -> Unit,
    onArtistClick: () -> Unit = {}
) {
    val context = LocalContext.current
    val plays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
    val coverUrl = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER
    val heroRequest = remember(coverUrl) {
        FeatheredMediaCache.buildFeedRequest(context, coverUrl, coverUrl, 640)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onPlay)
    ) {
        AsyncImage(
            model = heroRequest,
            contentDescription = song.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        // Gradient overlay
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.85f),
                            Color.Black.copy(alpha = 0.4f),
                            Color.Transparent
                        )
                    )
                )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.8f)
                        )
                    )
                )
        )

        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FEATURED",
                    color = if (AppColors.isLight) Color(0xFF93C5FD) else AppColors.primaryBlue,
                    fontSize = 11.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = song.title,
                    color = Color.White,
                    fontSize = 21.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                        .padding(vertical = 2.dp)
                ) {
                    Text(
                        text = song.artist,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (song.isVerified) {
                        VerifiedBadge(size = 14.dp)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = "${formatCompactNumber(plays)} plays",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Play",
                    tint = Color.Black,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun QuickActionItem(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(AppColors.primaryBlue),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(24.dp)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            color = AppColors.textPrimary,
            fontSize = 12.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun HorizontalMusicSection(
    title: String,
    subtitle: String,
    songs: List<Song>,
    trackPlays: Map<String, Long>,
    badgeText: (Int) -> String,
    badgeColor: (Int) -> Color,
    likedTrackKeys: Set<String>,
    onPlaySong: (Song) -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onArtistClick: (Long) -> Unit
) {
    val rowState = rememberLazyListState()
    var visibleCount by remember(title) { mutableIntStateOf(6) }
    val visibleSongs = remember(songs, visibleCount) {
        if (songs.size <= visibleCount) songs else songs.take(visibleCount)
    }
    val hasMore = visibleCount < songs.size

    LaunchedEffect(rowState, songs.size) {
        snapshotFlow {
            val layout = rowState.layoutInfo
            val totalItems = layout.totalItemsCount
            val lastVisible = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            totalItems > 0 && lastVisible >= (totalItems - 2).coerceAtLeast(0)
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (visibleCount < songs.size) {
                    visibleCount = MusicPlaybackUtils.nextVisibleCount(visibleCount, songs.size, 6)
                }
            }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = title,
                color = AppColors.textPrimary,
                fontSize = 21.sp,
                letterSpacing = (-0.2).sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                color = AppColors.textSecondary,
                fontSize = 13.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            itemsIndexed(visibleSongs, key = { _, s -> s.id }) { index, song ->
                MusicFeedCard(
                    song = song,
                    livePlays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays),
                    isLiked = "music:${song.id}" in likedTrackKeys,
                    badge = badgeText(index),
                    badgeColor = badgeColor(index),
                    onPlay = { onPlaySong(song) },
                    onLike = { onToggleLikeSong(song) },
                    onArtistClick = { onArtistClick(song.uploaderId) }
                )
            }

            if (hasMore) {
                item(key = "${title}_loading_more") {
                    LaunchedEffect(visibleCount, songs.size) {
                        visibleCount = MusicPlaybackUtils.nextVisibleCount(visibleCount, songs.size, 6)
                    }
                    Box(
                        modifier = Modifier
                            .width(64.dp)
                            .height(156.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicFeedCard(
    song: Song,
    livePlays: Long,
    isLiked: Boolean,
    badge: String,
    badgeColor: Color,
    onPlay: () -> Unit,
    onLike: () -> Unit,
    onArtistClick: () -> Unit
) {
    val context = LocalContext.current
    val coverUrl = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER
    val thumbRequest = remember(coverUrl) { FeatheredMediaCache.buildThumbRequest(context, coverUrl) }

    Column(
        modifier = Modifier
            .width(160.dp)
            .clickable(onClick = onPlay)
    ) {
        // Artwork square with badge & like overlay
        Box(
            modifier = Modifier
                .size(160.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0B1120))
        ) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = song.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )

            // Badge top-left
            if (badge.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeColor)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = badge,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Like heart button top-right
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { onLike() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else Color.White,
                    modifier = Modifier.size(16.dp)
                )
            }

            // Bottom gradient overlay with plays and duration
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.9f)
                            )
                        )
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(11.dp)
                        )
                        Text(
                            text = formatCompactNumber(livePlays),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                    Text(
                        text = song.duration,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Title
        Text(
            text = song.title,
            color = AppColors.textPrimary,
            fontSize = 14.sp,
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        // Artist row with verified badge
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
        ) {
            Text(
                text = song.artist,
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (song.isVerified) {
                VerifiedBadge(size = 12.dp)
            }
        }
    }
}

@Composable
private fun SongRankedListItem(
    index: Int,
    song: Song,
    livePlays: Long,
    isLiked: Boolean,
    isCurrent: Boolean,
    isDownloading: Boolean = false,
    downloadProgress: Int = 0,
    isDownloaded: Boolean = false,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onArtistClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverUrl = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER
    val thumbRequest = remember(coverUrl) { FeatheredMediaCache.buildThumbRequest(context, coverUrl) }

    Surface(
        onClick = onPlay,
        color = if (isCurrent) AppColors.bgBlueTint else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "$index",
                color = AppColors.textSecondary,
                fontSize = 14.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(22.dp),
                textAlign = TextAlign.Center
            )

            AsyncImage(
                model = thumbRequest,
                contentDescription = song.title,
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = AppColors.textPrimary,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = song.artist,
                        color = AppColors.textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                            .padding(vertical = 2.dp)
                    )
                    if (song.isVerified) {
                        VerifiedBadge(size = 13.dp)
                    }
                    Text(
                        text = "• ${formatCompactNumber(livePlays)} plays",
                        color = AppColors.textMuted,
                        fontSize = 11.5.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }

            if (onDownload != null) {
                IconButton(
                    onClick = onDownload,
                    enabled = !isDownloading,
                    modifier = Modifier.testTag("download_song_${song.id}")
                ) {
                    when {
                        isDownloading -> CircularProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.size(18.dp),
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.dp
                        )
                        isDownloaded -> Icon(
                            imageVector = Icons.Default.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(19.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Download song",
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else AppColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun SongRowItem(
    song: Song,
    livePlays: Long,
    isLiked: Boolean,
    isDownloading: Boolean = false,
    downloadProgress: Int = 0,
    isDownloaded: Boolean = false,
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onDownload: (() -> Unit)? = null,
    onArtistClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coverUrl = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER
    val thumbRequest = remember(coverUrl) { FeatheredMediaCache.buildThumbRequest(context, coverUrl) }

    Surface(
        onClick = onPlay,
        color = Color.Transparent,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            AsyncImage(
                model = thumbRequest,
                contentDescription = song.title,
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(8.dp)),
                contentScale = ContentScale.Crop
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    color = AppColors.textPrimary,
                    fontSize = 15.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = song.artist,
                        color = AppColors.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clickable(enabled = song.uploaderId > 0L) { onArtistClick() }
                            .padding(vertical = 2.dp)
                    )
                    if (song.isVerified) {
                        VerifiedBadge(size = 13.dp)
                    }
                    Text(
                        text = " • ${formatCompactNumber(livePlays)} plays",
                        color = AppColors.textSecondary,
                        fontSize = 12.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (onDownload != null) {
                IconButton(
                    onClick = onDownload,
                    enabled = !isDownloading
                ) {
                    when {
                        isDownloading -> CircularProgressIndicator(
                            progress = { downloadProgress / 100f },
                            modifier = Modifier.size(18.dp),
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.dp
                        )
                        isDownloaded -> Icon(
                            imageVector = Icons.Default.DownloadDone,
                            contentDescription = "Downloaded",
                            tint = Color(0xFF10B981),
                            modifier = Modifier.size(19.dp)
                        )
                        else -> Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = "Download song",
                            tint = AppColors.textSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            IconButton(onClick = onToggleLike) {
                Icon(
                    imageVector = if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Like",
                    tint = if (isLiked) Color(0xFFFF4D8D) else AppColors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

// ==========================================
// 2. ALBUMS VIEW CONTENT
// ==========================================

@Composable
private fun AlbumsListContent(
    albums: List<Album>,
    onSelectAlbum: (Album) -> Unit,
    onArtistClick: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var visibleAlbumsCount by remember(albums.size) { mutableIntStateOf(minOf(12, albums.size)) }

    LaunchedEffect(listState, albums.size) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 3
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (visibleAlbumsCount < albums.size) {
                    visibleAlbumsCount = MusicPlaybackUtils.nextVisibleCount(visibleAlbumsCount, albums.size, 12)
                }
            }
    }

    val featuredAlbums = remember(albums) { albums.take(10) }
    val visibleAlbums = remember(albums, visibleAlbumsCount) { albums.take(visibleAlbumsCount) }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "albums_header") {
            Column {
                Text(
                    text = "Albums",
                    color = AppColors.textPrimary,
                    fontSize = 28.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Browse music projects from Feathered creators",
                    color = AppColors.textSecondary,
                    fontSize = 14.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal
                )
            }
        }

        item(key = "albums_featured_row") {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(featuredAlbums, key = { it.name }) { album ->
                    val coverReq = remember(album.cover) { FeatheredMediaCache.buildThumbRequest(context, album.cover) }
                    Column(
                        modifier = Modifier
                            .width(170.dp)
                            .clickable { onSelectAlbum(album) }
                    ) {
                        AsyncImage(
                            model = coverReq,
                            contentDescription = album.name,
                            modifier = Modifier
                                .size(170.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(AppColors.bgCardElevated),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = album.name,
                            color = AppColors.textPrimary,
                            fontSize = 15.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val albumUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                        val albumArtistVerified = album.songs.firstOrNull()?.isVerified == true
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clickable(enabled = albumUploaderId > 0L) { onArtistClick(albumUploaderId) }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = album.artist,
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (albumArtistVerified) {
                                VerifiedBadge(size = 13.dp)
                            }
                        }
                        Text(
                            text = "${album.totalTracks} songs",
                            color = AppColors.textMuted,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }
                }
            }
        }

        item(key = "albums_all_header") {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "All Projects",
                color = AppColors.textPrimary,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold
            )
        }

        items(visibleAlbums, key = { "item_" + it.name }) { album ->
            val coverReq = remember(album.cover) { FeatheredMediaCache.buildThumbRequest(context, album.cover) }
            Surface(
                onClick = { onSelectAlbum(album) },
                color = Color.Transparent,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AsyncImage(
                        model = coverReq,
                        contentDescription = album.name,
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(10.dp)),
                        contentScale = ContentScale.Crop
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = album.name,
                            color = AppColors.textPrimary,
                            fontSize = 16.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold
                        )
                        val albumRowUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                        val albumRowVerified = album.songs.firstOrNull()?.isVerified == true
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clickable(enabled = albumRowUploaderId > 0L) { onArtistClick(albumRowUploaderId) }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = album.artist,
                                color = AppColors.textSecondary,
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (albumRowVerified) {
                                VerifiedBadge(size = 13.dp)
                            }
                        }
                        Text(
                            text = "${album.totalTracks} tracks",
                            color = AppColors.textMuted,
                            fontSize = 12.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Normal
                        )
                    }

                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = null,
                        tint = AppColors.textMuted
                    )
                }
            }
        }

        if (visibleAlbumsCount < albums.size) {
            item(key = "albums_loading_more") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(
                        color = AppColors.primaryBlue,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}

// ==========================================
// 3. ALBUM DETAIL VIEW CONTENT
// ==========================================

@Composable
private fun AlbumDetailContent(
    album: Album,
    currentTrack: AudioTrack?,
    isPlaying: Boolean,
    likedTrackKeys: Set<String>,
    trackPlays: Map<String, Long>,
    downloadingTrackId: String? = null,
    downloadProgress: Int = 0,
    downloadedTrackIds: Set<String> = emptySet(),
    onPlaySong: (Song) -> Unit,
    onPlayAll: () -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onDownloadSong: (String) -> Unit = {},
    onBackToAlbums: () -> Unit,
    onArtistClick: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val albumCoverReq = remember(album.cover) { FeatheredMediaCache.buildThumbRequest(context, album.cover) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Banner
        item(key = "album_banner") {
            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = if (AppColors.isLight) {
                                    listOf(AppColors.headerBg, AppColors.headerBgEnd)
                                } else {
                                    listOf(Color(0xFF0B1528), Color(0xFF070D1D))
                                }
                            )
                        )
                        .padding(16.dp)
                ) {
                    IconButton(onClick = onBackToAlbums) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(AppColors.headerIconBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = FeatheredIcons.BackChevron,
                                contentDescription = "Back to Albums",
                                tint = AppColors.headerIconTint
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        AsyncImage(
                            model = albumCoverReq,
                            contentDescription = album.name,
                            modifier = Modifier
                                .size(110.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = album.name,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val albumDetailUploaderId = album.songs.firstOrNull()?.uploaderId ?: 0L
                            val albumDetailVerified = album.songs.firstOrNull()?.isVerified == true
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier
                                    .clickable(enabled = albumDetailUploaderId > 0L) { onArtistClick(albumDetailUploaderId) }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = album.artist,
                                    color = Color.White.copy(alpha = 0.9f),
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (albumDetailVerified) {
                                    VerifiedBadge(size = 15.dp)
                                }
                            }
                            Text(
                                text = "${album.totalTracks} songs",
                                color = Color.White.copy(alpha = 0.7f),
                                fontSize = 13.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Normal
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Button(
                        onClick = onPlayAll,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (AppColors.isLight) Color.White else AppColors.primaryBlue,
                            contentColor = if (AppColors.isLight) AppColors.primaryBlue else Color.White
                        )
                    ) {
                        Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Play All (${album.totalTracks})", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Track items
        itemsIndexed(album.songs, key = { _, s -> s.id }) { index, song ->
            val livePlays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
            SongRankedListItem(
                index = index + 1,
                song = song,
                livePlays = livePlays,
                isLiked = "music:${song.id}" in likedTrackKeys,
                isCurrent = currentTrack?.id == song.id,
                isDownloading = downloadingTrackId == song.id,
                downloadProgress = downloadProgress,
                isDownloaded = song.id in downloadedTrackIds,
                onPlay = { onPlaySong(song) },
                onToggleLike = { onToggleLikeSong(song) },
                onDownload = { onDownloadSong(song.id) },
                onArtistClick = { onArtistClick(song.uploaderId) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

// ==========================================
// 4. CREATOR STUDIO DASHBOARD
// ==========================================

@Composable
private fun CreatorStudioDashboard(
    currentUser: User,
    userSongs: List<Song>,
    myTotalPlays: Long,
    trackPlays: Map<String, Long>,
    onSyncReactions: (() -> Unit)? = null,
    onOpenUpload: () -> Unit,
    onPlaySong: (Song) -> Unit,
    onDeleteSong: (String) -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    var visibleCatalogCount by remember(userSongs.size) { mutableIntStateOf(minOf(15, userSongs.size)) }

    LaunchedEffect(currentUser.id) {
        onSyncReactions?.invoke()
    }

    LaunchedEffect(listState, userSongs.size) {
        snapshotFlow {
            val layout = listState.layoutInfo
            val total = layout.totalItemsCount
            val last = layout.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 3
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                if (visibleCatalogCount < userSongs.size) {
                    visibleCatalogCount = MusicPlaybackUtils.nextVisibleCount(visibleCatalogCount, userSongs.size, 15)
                }
            }
    }

    val totalReactions = remember(userSongs) {
        userSongs.sumOf { it.stats.likes }
    }
    val liveCreatorPlays = remember(userSongs, trackPlays, currentUser.id) {
        MusicPlaybackUtils.computeCreatorTotalPlays(userSongs, currentUser.id, trackPlays)
    }
    val visibleUserSongs = remember(userSongs, visibleCatalogCount) {
        userSongs.take(visibleCatalogCount)
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Banner
        item(key = "studio_banner") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Creator Studio",
                    color = AppColors.textPrimary,
                    fontSize = 26.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Upload your music and albums. Monitor your listener analytics.",
                    color = AppColors.textSecondary,
                    fontSize = 13.sp,
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Normal,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                Button(
                    onClick = onOpenUpload,
                    shape = RoundedCornerShape(24.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AppColors.primaryBlue,
                        contentColor = Color.White
                    ),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp)
                ) {
                    Icon(imageVector = Icons.Default.CloudUpload, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Upload New Content", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }
        }

        // Metrics Row (strictly live counts — zero fake defaults)
        item(key = "studio_metrics") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetricStatCard(
                    title = "Your Uploads",
                    value = "${userSongs.size}",
                    icon = Icons.Default.Upload,
                    iconTint = if (AppColors.isLight) Color(0xFF059669) else Color(0xFF45BD62),
                    modifier = Modifier.weight(1f)
                )

                MetricStatCard(
                    title = "Total Plays",
                    value = formatCompactNumber(liveCreatorPlays),
                    icon = Icons.Default.PlayCircle,
                    iconTint = if (AppColors.isLight) AppColors.primaryBlue else Color(0xFF07E8F8),
                    modifier = Modifier.weight(1f)
                )

                MetricStatCard(
                    title = "Reactions",
                    value = formatCompactNumber(totalReactions),
                    icon = Icons.Default.Favorite,
                    iconTint = Color(0xFFFF4D8D),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Catalog Header
        item(key = "studio_catalog_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text("Your Catalog", color = AppColors.textPrimary, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
                Text("Manage your uploaded music tracks", color = AppColors.textSecondary, fontSize = 12.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Normal)
            }
        }

        if (userSongs.isEmpty()) {
            item(key = "studio_empty") {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "No uploads yet. Tap 'Upload New Content' above to distribute your first song!",
                        color = AppColors.textMuted,
                        textAlign = TextAlign.Center,
                        fontSize = 13.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Normal
                    )
                }
            }
        } else {
            items(visibleUserSongs, key = { it.id }) { song ->
                val plays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
                val coverUrl = if (song.cover.isNotBlank()) song.cover else DEFAULT_MUSIC_COVER
                val thumbReq = remember(coverUrl) { FeatheredMediaCache.buildThumbRequest(context, coverUrl) }

                Surface(
                    onClick = { onPlaySong(song) },
                    color = Color.Transparent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        AsyncImage(
                            model = thumbReq,
                            contentDescription = song.title,
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop
                        )

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                song.title,
                                color = AppColors.textPrimary,
                                fontSize = 14.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    "${song.artist} • ${song.album}",
                                    color = AppColors.textSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (song.isVerified) {
                                    VerifiedBadge(size = 12.dp)
                                }
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text("${formatCompactNumber(plays)} plays", color = AppColors.textPrimary, fontSize = 12.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Bold)
                            Text("${formatCompactNumber(song.stats.likes)} reactions", color = AppColors.textSecondary, fontSize = 11.5.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                        }

                        IconButton(onClick = { onDeleteSong(song.id) }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete",
                                tint = AppColors.dangerText,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            if (visibleCatalogCount < userSongs.size) {
                item(key = "studio_loading_more") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = AppColors.primaryBlue,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricStatCard(
    title: String,
    value: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.bgCard)
            .border(1.dp, AppColors.border, RoundedCornerShape(12.dp))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, color = AppColors.textSecondary, fontSize = 11.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.Medium)
                Icon(imageVector = icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(16.dp))
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(value, color = AppColors.textPrimary, fontSize = 18.sp, fontFamily = InterFontFamily, fontWeight = FontWeight.SemiBold)
        }
    }
}

// ==========================================
// 5. UPLOAD SONG STUDIO VIEW
// ==========================================

@Composable
private fun UploadSongStudio(
    currentUser: User,
    uploadProgress: Int?,
    uploadStatus: String?,
    onBack: () -> Unit,
    onSubmitUpload: (title: String, artist: String, genre: String, album: String, coverUrl: String, audioUrl: String) -> Unit,
    onPublishSingle: ((title: String, artist: String, genre: String, album: String, coverUri: Uri, audioUri: Uri) -> Unit)? = null,
    onPublishAlbum: ((albumTitle: String, artist: String, genre: String, sharedCoverUri: Uri, tracks: List<AlbumTrackInput>) -> Unit)? = null
) {
    var mode by remember { mutableStateOf("single") } // "single" vs "album"
    var artistName by remember { mutableStateOf(currentUser.name) }
    var genre by remember { mutableStateOf("Afrobeats") }
    var selectedCoverUri by remember { mutableStateOf<Uri?>(null) }
    var songTitle by remember { mutableStateOf("") }
    var singleAudioUri by remember { mutableStateOf<Uri?>(null) }
    var singleAudioName by remember { mutableStateOf<String?>(null) }

    // Album mode states
    var albumTitle by remember { mutableStateOf("") }
    var albumTracksList by remember { mutableStateOf(listOf<AlbumTrackInput>()) }
    var pendingTrackTitle by remember { mutableStateOf("") }
    var pendingTrackAudioUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrackAudioName by remember { mutableStateOf<String?>(null) }
    var pendingTrackCoverUri by remember { mutableStateOf<Uri?>(null) }
    var editingTrackCoverIndex by remember { mutableStateOf<Int?>(null) }

    var formError by remember { mutableStateOf<String?>(null) }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedCoverUri = uri
            formError = null
        }
    }

    val pendingTrackCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingTrackCoverUri = uri
            formError = null
        }
    }

    val existingTrackCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val idx = editingTrackCoverIndex
        if (uri != null && idx != null) {
            albumTracksList = albumTracksList.mapIndexed { i, t ->
                if (i == idx) t.copy(coverUri = uri) else t
            }
            formError = null
        }
        editingTrackCoverIndex = null
    }

    val singleAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            singleAudioUri = uri
            singleAudioName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track.mp3"
            formError = null
        }
    }

    val albumTrackAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            pendingTrackAudioUri = uri
            pendingTrackAudioName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio_track.mp3"
            formError = null
        }
    }

    val inputBg = if (AppColors.isLight) AppColors.bgCard else Color(0xFF1E293B)
    val brandBlue = Color(0xFF1877F2)
    val uploadGreen = if (AppColors.isLight) Color(0xFF059669) else Color(0xFF10B981)

    fun submitMusic() {
        if (selectedCoverUri == null) {
            formError = "Cover artwork is required"
            return
        }
        if (mode == "single") {
            if (songTitle.isBlank()) {
                formError = "Song title is required"
                return
            }
            if (singleAudioUri == null) {
                formError = "Audio file is required"
                return
            }
            if (onPublishSingle != null) {
                onPublishSingle(
                    songTitle.trim(),
                    artistName.trim().ifBlank { currentUser.name },
                    genre.trim().ifBlank { "Afrobeats" },
                    "Single",
                    selectedCoverUri!!,
                    singleAudioUri!!
                )
            } else {
                onSubmitUpload(
                    songTitle.trim(),
                    artistName.trim().ifBlank { currentUser.name },
                    genre.trim().ifBlank { "Afrobeats" },
                    "Single",
                    selectedCoverUri.toString(),
                    singleAudioUri.toString()
                )
            }
        } else {
            if (albumTitle.isBlank()) {
                formError = "Album name is required"
                return
            }
            if (albumTracksList.isEmpty()) {
                formError = "Add at least one track"
                return
            }
            val normalizedTracks = albumTracksList.map { track ->
                if (track.coverUri == null) track.copy(coverUri = selectedCoverUri) else track
            }
            if (onPublishAlbum != null) {
                onPublishAlbum(
                    albumTitle.trim(),
                    artistName.trim().ifBlank { currentUser.name },
                    genre.trim().ifBlank { "Afrobeats" },
                    selectedCoverUri!!,
                    normalizedTracks
                )
            } else {
                val firstTrack = albumTracksList.first()
                onSubmitUpload(
                    firstTrack.title,
                    artistName.trim().ifBlank { currentUser.name },
                    genre.trim().ifBlank { "Afrobeats" },
                    albumTitle.trim(),
                    selectedCoverUri.toString(),
                    firstTrack.audioUri.toString()
                )
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bgScreen)
            .testTag("create_music_screen")
    ) {
        // Elevated Header Top Bar matching CreateProductModal
        Surface(
            color = AppColors.headerBg,
            modifier = Modifier.fillMaxWidth(),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("create_music_back_btn")
                ) {
                    Icon(
                        imageVector = FeatheredIcons.BackChevron,
                        contentDescription = "Back",
                        tint = AppColors.headerIconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Text(
                    text = "Create Music",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 19.sp,
                    letterSpacing = (-0.2).sp,
                    color = AppColors.headerText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )

                TextButton(
                    onClick = { submitMusic() },
                    modifier = Modifier.testTag("create_music_publish_top_btn")
                ) {
                    Text(
                        text = "Publish",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        color = if (AppColors.isLight) Color.White else brandBlue
                    )
                }
            }
        }
        HorizontalDivider(color = AppColors.headerDivider, thickness = 1.dp)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Upload progress banner
            if (uploadProgress != null) {
                item {
                    Surface(
                        color = AppColors.bgCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, AppColors.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    uploadStatus ?: "Uploading...",
                                    color = AppColors.textPrimary,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    "$uploadProgress%",
                                    color = brandBlue,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            LinearProgressIndicator(
                                progress = { uploadProgress / 100f },
                                color = brandBlue,
                                trackColor = AppColors.bgChip,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                            )
                        }
                    }
                }
            }

            // Error Banner
            if (formError != null) {
                item {
                    Surface(
                        color = AppColors.dangerBg,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, AppColors.dangerText.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Error",
                                tint = AppColors.dangerText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = formError!!,
                                color = AppColors.dangerText,
                                fontSize = 13.5.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // Single / Album Segmented Toggle
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AppColors.bgCard,
                    border = BorderStroke(1.dp, AppColors.borderStrong),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Button(
                            onClick = {
                                mode = "single"
                                formError = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (mode == "single") brandBlue else Color.Transparent,
                                contentColor = if (mode == "single") Color.White else AppColors.textSecondary
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("music_mode_single_btn")
                        ) {
                            Text("Single", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = {
                                mode = "album"
                                formError = null
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (mode == "album") brandBlue else Color.Transparent,
                                contentColor = if (mode == "album") Color.White else AppColors.textSecondary
                            ),
                            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .testTag("music_mode_album_btn")
                        ) {
                            Text("Album", fontFamily = InterFontFamily, fontSize = 15.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Cover Artwork Section matching CreateProductModal Photo Picker
            item {
                Column {
                    Text(
                        text = "Cover Artwork",
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        letterSpacing = (-0.1).sp,
                        color = AppColors.textPrimary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    if (selectedCoverUri != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, AppColors.borderStrong, RoundedCornerShape(16.dp))
                                .background(AppColors.bgCard)
                                .clickable {
                                    coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                .testTag("music_cover_picker")
                        ) {
                            AsyncImage(
                                model = selectedCoverUri,
                                contentDescription = "Cover preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                                        )
                                    )
                            )
                            Surface(
                                color = Color.Black.copy(alpha = 0.68f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = "Change Cover",
                                    fontFamily = InterFontFamily,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                )
                            }
                            IconButton(
                                onClick = { selectedCoverUri = null },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .background(Color.Black.copy(alpha = 0.68f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Remove cover",
                                        tint = Color.White,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(190.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, AppColors.borderStrong, RoundedCornerShape(16.dp))
                                .background(AppColors.bgCard)
                                .clickable {
                                    coverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }
                                .testTag("music_cover_picker")
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .background(AppColors.bgChip, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AddPhotoAlternate,
                                        contentDescription = "Add Cover Artwork",
                                        tint = brandBlue,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = "Add Cover Artwork",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.5.sp,
                                    color = AppColors.textPrimary
                                )
                            }
                        }
                    }
                }
            }

            // Title / Album & Audio Section
            item {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    if (mode == "single") {
                        Column {
                            Text(
                                text = "Song Title",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = (-0.1).sp,
                                color = AppColors.textPrimary,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            OutlinedTextField(
                                value = songTitle,
                                onValueChange = {
                                    songTitle = it
                                    formError = null
                                },
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp
                                ),
                                placeholder = {
                                    Text(
                                        "Track title",
                                        color = AppColors.textSecondary.copy(alpha = 0.75f),
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.5.sp
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("music_song_title_input"),
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = AppColors.textPrimary,
                                    unfocusedTextColor = AppColors.textPrimary,
                                    focusedContainerColor = inputBg,
                                    unfocusedContainerColor = inputBg,
                                    focusedBorderColor = brandBlue,
                                    unfocusedBorderColor = AppColors.borderStrong,
                                    cursorColor = brandBlue
                                )
                            )
                        }

                        Column {
                            Text(
                                text = "Audio File",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = (-0.1).sp,
                                color = AppColors.textPrimary,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            Surface(
                                onClick = { singleAudioPicker.launch("audio/*") },
                                shape = RoundedCornerShape(16.dp),
                                color = AppColors.bgCard,
                                border = BorderStroke(
                                    width = if (singleAudioUri != null) 1.5.dp else 1.dp,
                                    color = if (singleAudioUri != null) uploadGreen else AppColors.borderStrong
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("music_audio_picker")
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(46.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (singleAudioUri != null) uploadGreen.copy(alpha = 0.14f)
                                                else AppColors.bgChip
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (singleAudioUri != null) Icons.Default.Audiotrack else Icons.Default.CloudUpload,
                                            contentDescription = null,
                                            tint = if (singleAudioUri != null) uploadGreen else brandBlue,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (singleAudioUri != null) (singleAudioName ?: "Audio Attached") else "Select Audio File",
                                            color = AppColors.textPrimary,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (singleAudioUri != null) {
                                            Text(
                                                text = "Ready to publish",
                                                color = uploadGreen,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.5.sp
                                            )
                                        }
                                    }
                                    if (singleAudioUri != null) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = AppColors.bgChip
                                        ) {
                                            Text(
                                                text = "Change",
                                                color = brandBlue,
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = Icons.Default.ChevronRight,
                                            contentDescription = null,
                                            tint = AppColors.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Column {
                            Text(
                                text = "Album Name",
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                letterSpacing = (-0.1).sp,
                                color = AppColors.textPrimary,
                                modifier = Modifier.padding(bottom = 8.dp)
                            )
                            OutlinedTextField(
                                value = albumTitle,
                                onValueChange = {
                                    albumTitle = it
                                    formError = null
                                },
                                textStyle = LocalTextStyle.current.copy(
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 15.sp
                                ),
                                placeholder = {
                                    Text(
                                        "Album name",
                                        color = AppColors.textSecondary.copy(alpha = 0.75f),
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.5.sp
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("music_album_title_input"),
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = AppColors.textPrimary,
                                    unfocusedTextColor = AppColors.textPrimary,
                                    focusedContainerColor = inputBg,
                                    unfocusedContainerColor = inputBg,
                                    focusedBorderColor = brandBlue,
                                    unfocusedBorderColor = AppColors.borderStrong,
                                    cursorColor = brandBlue
                                )
                            )
                        }

                        if (albumTracksList.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Tracks (${albumTracksList.size})",
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = AppColors.textPrimary
                                )
                                albumTracksList.forEachIndexed { idx, track ->
                                    val displayTrackCover = track.coverUri ?: selectedCoverUri
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = AppColors.bgCard,
                                        border = BorderStroke(1.dp, AppColors.borderStrong),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    "${idx + 1}",
                                                    color = brandBlue,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.5.sp
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .size(44.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                        .background(inputBg)
                                                        .border(1.dp, AppColors.borderStrong, RoundedCornerShape(10.dp))
                                                        .clickable {
                                                            editingTrackCoverIndex = idx
                                                            existingTrackCoverPicker.launch(
                                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                            )
                                                        }
                                                        .testTag("album_track_cover_btn_$idx"),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    if (displayTrackCover != null) {
                                                        AsyncImage(
                                                            model = displayTrackCover,
                                                            contentDescription = "${track.title} cover",
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize()
                                                        )
                                                    } else {
                                                        Icon(
                                                            imageVector = Icons.Default.AddPhotoAlternate,
                                                            contentDescription = "Add track cover",
                                                            tint = brandBlue,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    track.title,
                                                    color = AppColors.textPrimary,
                                                    fontSize = 14.5.sp,
                                                    fontFamily = InterFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                            IconButton(
                                                onClick = { albumTracksList = albumTracksList.filterIndexed { i, _ -> i != idx } }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Remove track",
                                                    tint = AppColors.dangerText,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Add Track Card with per-song Cover Picker
                        Surface(
                            color = AppColors.bgCard,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, AppColors.borderStrong),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    "Add Track",
                                    color = AppColors.textPrimary,
                                    fontSize = 15.sp,
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    val previewCover = pendingTrackCoverUri ?: selectedCoverUri
                                    Box(
                                        modifier = Modifier
                                            .size(54.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(inputBg)
                                            .border(
                                                1.dp,
                                                if (pendingTrackCoverUri != null) uploadGreen else AppColors.borderStrong,
                                                RoundedCornerShape(12.dp)
                                            )
                                            .clickable {
                                                pendingTrackCoverPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            }
                                            .testTag("pending_track_cover_picker"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (previewCover != null) {
                                            AsyncImage(
                                                model = previewCover,
                                                contentDescription = "Track cover",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(3.dp)
                                                    .size(18.dp)
                                                    .clip(CircleShape)
                                                    .background(Color.Black.copy(alpha = 0.65f)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Edit,
                                                    contentDescription = null,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(10.dp)
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = Icons.Default.AddPhotoAlternate,
                                                contentDescription = "Track cover",
                                                tint = brandBlue,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = pendingTrackTitle,
                                        onValueChange = { pendingTrackTitle = it },
                                        textStyle = LocalTextStyle.current.copy(
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 15.sp
                                        ),
                                        placeholder = {
                                            Text(
                                                "Track title",
                                                color = AppColors.textSecondary.copy(alpha = 0.75f),
                                                fontFamily = InterFontFamily,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 14.5.sp
                                            )
                                        },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp),
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = AppColors.textPrimary,
                                            unfocusedTextColor = AppColors.textPrimary,
                                            focusedContainerColor = inputBg,
                                            unfocusedContainerColor = inputBg,
                                            focusedBorderColor = brandBlue,
                                            unfocusedBorderColor = AppColors.borderStrong,
                                            cursorColor = brandBlue
                                        )
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { albumTrackAudioPicker.launch("audio/*") },
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, if (pendingTrackAudioUri != null) uploadGreen else AppColors.borderStrong),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = if (pendingTrackAudioUri != null) uploadGreen else brandBlue
                                        )
                                    ) {
                                        Icon(
                                            imageVector = if (pendingTrackAudioUri != null) Icons.Default.Check else Icons.Default.AudioFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            if (pendingTrackAudioUri != null) pendingTrackAudioName ?: "Audio Ready" else "Choose Audio",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            fontSize = 13.5.sp,
                                            fontFamily = InterFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            val resolvedTrackCover = pendingTrackCoverUri ?: selectedCoverUri
                                            if (pendingTrackTitle.isBlank() || pendingTrackAudioUri == null) {
                                                formError = "Enter track title and choose audio"
                                            } else if (resolvedTrackCover == null) {
                                                formError = "Add a cover image for this track"
                                            } else {
                                                albumTracksList = albumTracksList + AlbumTrackInput(
                                                    title = pendingTrackTitle.trim(),
                                                    audioUri = pendingTrackAudioUri!!,
                                                    coverUri = resolvedTrackCover,
                                                    artist = artistName.trim().ifBlank { currentUser.name }
                                                )
                                                pendingTrackTitle = ""
                                                pendingTrackAudioUri = null
                                                pendingTrackAudioName = null
                                                pendingTrackCoverUri = null
                                                formError = null
                                            }
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = brandBlue, contentColor = Color.White),
                                        modifier = Modifier.height(44.dp)
                                    ) {
                                        Text("Add", fontFamily = InterFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Artist Name & Genre Fields
            item {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Column {
                        Text(
                            text = "Artist Name",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = (-0.1).sp,
                            color = AppColors.textPrimary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        OutlinedTextField(
                            value = artistName,
                            onValueChange = { artistName = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "Artist",
                                    tint = brandBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_artist_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedContainerColor = inputBg,
                                unfocusedContainerColor = inputBg,
                                focusedBorderColor = brandBlue,
                                unfocusedBorderColor = AppColors.borderStrong,
                                cursorColor = brandBlue
                            )
                        )
                    }

                    Column {
                        Text(
                            text = "Genre",
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            letterSpacing = (-0.1).sp,
                            color = AppColors.textPrimary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        OutlinedTextField(
                            value = genre,
                            onValueChange = { genre = it },
                            textStyle = LocalTextStyle.current.copy(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            ),
                            placeholder = {
                                Text(
                                    "Afrobeats, Bongo Fleva, Amapiano",
                                    color = AppColors.textSecondary.copy(alpha = 0.75f),
                                    fontFamily = InterFontFamily,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.5.sp
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = "Genre",
                                    tint = brandBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                            },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("music_genre_input"),
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = AppColors.textPrimary,
                                unfocusedTextColor = AppColors.textPrimary,
                                focusedContainerColor = inputBg,
                                unfocusedContainerColor = inputBg,
                                focusedBorderColor = brandBlue,
                                unfocusedBorderColor = AppColors.borderStrong,
                                cursorColor = brandBlue
                            )
                        )
                    }
                }
            }

            // Bottom Publish Button matching CreateProductModal
            item {
                Button(
                    onClick = { submitMusic() },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = brandBlue,
                        contentColor = Color.White
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("submit_music_btn")
                ) {
                    Text(
                        if (mode == "single") "Publish Single" else "Publish Album (${albumTracksList.size})",
                        fontSize = 16.sp,
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

// ==========================================
// 6. ARTIST PROFILE RELEASES VIEW
// ==========================================

@Composable
private fun ArtistProfileReleasesContent(
    artistUser: User?,
    artistSongs: List<Song>,
    likedTrackKeys: Set<String>,
    trackPlays: Map<String, Long>,
    downloadingTrackId: String? = null,
    downloadProgress: Int = 0,
    downloadedTrackIds: Set<String> = emptySet(),
    onPlaySong: (Song) -> Unit,
    onToggleLikeSong: (Song) -> Unit,
    onDownloadSong: (String) -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val artistName = artistUser?.name ?: "Artist"
    val artistAvatar = artistUser?.profileImageUrl ?: DEFAULT_MUSIC_COVER
    val avatarReq = remember(artistAvatar) { FeatheredMediaCache.buildThumbRequest(context, artistAvatar) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "artist_banner") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                AsyncImage(
                    model = avatarReq,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                )

                IconButton(
                    onClick = onBack,
                    modifier = Modifier.padding(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(imageVector = FeatheredIcons.BackChevron, contentDescription = "Back", tint = Color.White)
                    }
                }

                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(16.dp),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    AsyncImage(
                        model = avatarReq,
                        contentDescription = artistName,
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .border(3.dp, AppColors.bgScreen, CircleShape),
                        contentScale = ContentScale.Crop
                    )

                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = artistName,
                                color = Color.White,
                                fontSize = 24.sp,
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            if (artistUser?.isVerified == true || artistSongs.any { it.isVerified }) {
                                VerifiedBadge(size = 18.dp)
                            }
                        }
                        Text(
                            text = "${artistSongs.size} releases",
                            color = Color(0xFFE2E8F0),
                            fontSize = 13.sp,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }

        item(key = "artist_releases_header") {
            Text(
                text = "Popular Releases",
                color = AppColors.textPrimary,
                fontSize = 20.sp,
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        itemsIndexed(artistSongs, key = { _, s -> s.id }) { index, song ->
            val livePlays = MusicPlaybackUtils.resolveSongPlays(song, trackPlays)
            SongRankedListItem(
                index = index + 1,
                song = song,
                livePlays = livePlays,
                isLiked = "music:${song.id}" in likedTrackKeys,
                isCurrent = false,
                isDownloading = downloadingTrackId == song.id,
                downloadProgress = downloadProgress,
                isDownloaded = song.id in downloadedTrackIds,
                onPlay = { onPlaySong(song) },
                onToggleLike = { onToggleLikeSong(song) },
                onDownload = { onDownloadSong(song.id) },
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
    }
}

private fun formatCompactNumber(count: Long): String {
    return when {
        count >= 1_000_000 -> String.format("%.1fm", count / 1_000_000.0)
        count >= 1_000 -> String.format("%.1fk", count / 1_000.0)
        else -> count.toString()
    }
}
