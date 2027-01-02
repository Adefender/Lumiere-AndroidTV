package io.betterstremio.tv.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import io.betterstremio.tv.core.MalListEntry
import io.betterstremio.tv.core.MalPages
import io.betterstremio.tv.core.MalSeasons
import io.betterstremio.tv.core.MalStatus
import io.betterstremio.tv.core.Season
import io.betterstremio.tv.core.SeasonAnime
import io.betterstremio.tv.core.SeasonSort
import io.betterstremio.tv.core.SeasonType
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.Locale

/** The Library's two pages. */
@Composable
internal fun LibraryTabs(seasons: Boolean, onSelect: (seasons: Boolean) -> Unit, modifier: (selected: Boolean) -> Modifier) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(false to "Library", true to "Anime Seasons").forEach { (value, label) ->
            val selected = value == seasons
            var focused by remember { mutableStateOf(false) }
            Surface(
                onClick = { if (!selected) onSelect(value) },
                modifier = modifier(selected).onFocusChanged { focused = it.isFocused },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                colors = ClickableSurfaceDefaults.colors(Color.Transparent, if (selected) Palette.text else Palette.textFaint, Color.White, Color.Black),
            ) {
                Text(
                    label,
                    style = Type.heroTitle.copy(fontSize = 21.sp, color = Color.Unspecified),
                    modifier = Modifier
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                        .drawWithContent {
                            drawContent()
                            if (selected && !focused) drawRect(Palette.accent, Offset(0f, size.height + 1.dp.toPx()), Size(size.width, 2.5.dp.toPx()))
                        }
                        .padding(bottom = 2.dp),
                )
            }
        }
    }
}

private enum class View(val label: String) { LAST("Last"), THIS("This season"), NEXT("Next"), ARCHIVE("Archive") }

/** In the archive, for what has no season yet. */
private const val LATER = "later"
private const val DEFAULT_COLUMNS = 6
private val COLUMNS = 3..8

private fun prefs(context: Context) = context.getSharedPreferences("seasons", Context.MODE_PRIVATE)

/** Shows the focused row as a whole; the first one below the buttons when both fit. */
@OptIn(ExperimentalFoundationApi::class)
private class RowIntoView(private val margin: Float) : BringIntoViewSpec {
    var headerHeight = 0
    var firstRow = false
    var header = false

    @Suppress("OVERRIDE_DEPRECATION")
    override val scrollAnimationSpec: AnimationSpec<Float> = spring(Spring.DampingRatioNoBouncy, 260f)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        header -> 0f
        firstRow && headerHeight + size + margin <= containerSize -> offset - headerHeight
        else -> offset - margin
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SeasonsView(source: String, switched: Boolean, tabs: @Composable (Modifier) -> Unit) {
    val nav = navigator()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val now = remember { Season.of(LocalDate.now()) }
    var view by rememberSaveable { mutableStateOf(View.THIS) }
    // A season's number, or LATER.
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var type by rememberSaveable { mutableStateOf(SeasonType.TV_NEW) }
    var sort by remember { mutableStateOf(SeasonSort.entries.firstOrNull { it.name == prefs(context).getString("sort", null) } ?: SeasonSort.MEMBERS) }
    var columns by remember { mutableIntStateOf(prefs(context).getInt("columns", DEFAULT_COLUMNS).coerceIn(COLUMNS)) }
    var menu by remember { mutableStateOf<String?>(null) }

    val choosing = view == View.ARCHIVE && picked == null
    val season = when (view) {
        View.LAST -> now + -1
        View.THIS -> now
        View.NEXT -> now + 1
        View.ARCHIVE -> picked?.toIntOrNull()?.let { Season(0, 0) + it }
    }

    val viewButton = remember { FocusRequester() }
    var attempt by remember { mutableIntStateOf(0) }
    var anime by remember(season, picked) { mutableStateOf(if (choosing) null else MalSeasons.cached(source, season)) }
    var error by remember(season, picked) { mutableStateOf<String?>(null) }
    // The message stays meanwhile, so that its button keeps the focus.
    var retrying by remember { mutableStateOf(false) }
    LaunchedEffect(source, season, picked, attempt) {
        if (choosing) return@LaunchedEffect
        MalSeasons.load(source, season).onSuccess {
            anime = it
            // Its button goes away.
            if (error != null) runCatching { viewButton.requestFocus() }
            error = null
        }.onFailure { if (anime == null) error = it.message }
        retrying = false
    }
    val shown = remember(anime, type, sort) { anime.orEmpty().filter(type::holds).sortedWith(sort.order) }

    val memory = rememberFocusMemory()
    // Keeps the next rows ready, so that moving down doesn't have to build them.
    val grid = rememberLazyGridState(remember { LazyLayoutCacheWindow(1f, 1f) })
    val intoView = with(LocalDensity.current) { remember { RowIntoView(16.dp.toPx()) } }
    var headerFocused by remember { mutableStateOf(false) }
    LaunchedEffect(headerFocused, view, picked) { if (headerFocused) grid.animateScrollToItem(0) }

    /** The chosen season's button goes away, so the focus moves to one that stays. */
    fun pick(value: String?) {
        runCatching { viewButton.requestFocus() }
        picked = value
    }

    /** The button may be far above the screen. */
    fun toTop(then: () -> Unit) {
        grid.requestScrollToItem(0)
        scope.launch {
            withFrameNanos {}
            then()
        }
    }
    BackHandler(view == View.ARCHIVE && picked != null) {
        toTop { pick(null) }
    }

    memory.Restore(ready = true) { grid.scrollToItem(0) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (choosing) 1 else columns),
            state = grid,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 48.dp, end = 48.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("header", span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    Modifier
                        .onSizeChanged { intoView.headerHeight = it.height + 14 * 2 }
                        .onFocusChanged {
                            intoView.header = it.hasFocus
                            headerFocused = it.hasFocus
                        }
                        .padding(top = 28.dp),
                ) {
                    tabs(Modifier.focusMemory(memory, "tab", switched))
                    Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                        View.entries.forEach { entry ->
                            val selected = entry == view
                            ChipButton(
                                entry.label,
                                onClick = { view = entry; picked = null },
                                modifier = Modifier
                                    .then(if (selected) Modifier.focusRequester(viewButton) else Modifier)
                                    .focusMemory(memory, entry.name, !switched && entry == View.THIS)
                                    .then(if (selected) Modifier.border(1.5.dp, Palette.accent, RoundedCornerShape(10.dp)) else Modifier),
                                selected = selected,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (!choosing) {
                            ChipButton(type.label, { menu = "type" }, Modifier.focusMemory(memory, "type", false), Icons.Outlined.FilterList)
                            ChipButton(sort.label, { menu = "sort" }, Modifier.focusMemory(memory, "sort", false), Icons.Outlined.Sort)
                            ChipButton("$columns per row", { menu = "columns" }, Modifier.focusMemory(memory, "columns", false), Icons.Outlined.GridView)
                        }
                    }
                    if (!choosing) Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.Bottom) {
                        Text(season?.label ?: "Later", style = Type.rowTitle)
                        if (anime != null) Text(if (shown.size == 1) "1 anime" else "${shown.size} anime", style = Type.meta, modifier = Modifier.padding(start = 10.dp, bottom = 2.dp))
                    }
                }
            }
            when {
                choosing -> archive(now, memory) { value -> toTop { pick(value) } }
                error != null -> item("error", span = { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.fillMaxWidth().padding(top = 90.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("The season couldn't be loaded", style = Type.rowTitle)
                        Text(if (retrying) "Trying again…" else error.orEmpty(), style = Type.body.copy(color = Palette.textDim), modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
                        ChipButton("Try again", { retrying = true; attempt++ })
                    }
                }
                shown.isEmpty() -> item("message", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(top = 110.dp), Alignment.Center) {
                        Text(if (anime == null) "Loading from MyAnimeList…" else "Nothing of this type in this season.", style = Type.body.copy(color = Palette.textDim))
                    }
                }
                else -> itemsIndexed(shown, key = { _, item -> item.malId }, contentType = { _, _ -> "anime" }) { index, item ->
                    AnimeCard(
                        item, columns,
                        onClick = { nav.push(Screen.MalPage(item.malId, item.picture, toShow = true)) },
                        modifier = Modifier.onFocusChanged { if (it.hasFocus) intoView.firstRow = index < columns }.focusMemory(memory, "anime:${item.malId}", false),
                    )
                }
            }
        }
    }

    when (menu) {
        "type" -> OptionsDialog("Type", SeasonType.entries.map { it.name to it.label }, type.name, onPick = { type = SeasonType.valueOf(it); menu = null }, onDismiss = { menu = null })
        "sort" -> OptionsDialog("Sort by", SeasonSort.entries.map { it.name to it.label }, sort.name, onPick = {
            sort = SeasonSort.valueOf(it)
            prefs(context).edit().putString("sort", it).apply()
            menu = null
        }, onDismiss = { menu = null })
        "columns" -> OptionsDialog("Posters per row", COLUMNS.map { "$it" to "$it" }, "$columns", onPick = {
            columns = it.toInt()
            prefs(context).edit().putInt("columns", columns).apply()
            menu = null
        }, onDismiss = { menu = null })
    }
}

private fun androidx.compose.foundation.lazy.grid.LazyGridScope.archive(now: Season, memory: FocusMemory, onPick: (String) -> Unit) {
    item(LATER) { ArchiveRow("") { ArchiveButton("Later", memory) { onPick(LATER) } } }
    val years = Season.archive(LocalDate.of(now.year, now.quarter * 3 + 1, 1))
    itemsIndexed(years, key = { _, (year, _) -> "year:$year" }) { _, (year, seasons) ->
        ArchiveRow("$year") {
            seasons.forEach { season -> ArchiveButton(season.quarterLabel, memory, "$year:${season.quarter}") { onPick("${season.year * 4 + season.quarter}") } }
        }
    }
}

@Composable
private fun ArchiveRow(label: String, buttons: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.rowTitle, modifier = Modifier.width(64.dp))
        buttons()
    }
}

@Composable
private fun ArchiveButton(label: String, memory: FocusMemory, key: String = label, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.width(132.dp).height(38.dp).focusMemory(memory, key, false),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(Palette.surface, Palette.text, Color.White, Color.Black),
    ) {
        Box(Modifier.fillMaxSize(), Alignment.Center) { Text(label, style = Type.label.copy(color = Color.Unspecified, fontSize = 14.sp)) }
    }
}

private const val RATIO = 0.7f

/** What the corner says about an anime on the user's list. */
private fun badge(entry: MalListEntry, episodes: Int?) = when (entry.status) {
    MalStatus.WATCHING -> "${entry.watched}/${episodes ?: "?"}"
    MalStatus.PLAN_TO_WATCH -> "Planned"
    else -> entry.status.label
}

@Composable
private fun AnimeCard(anime: SeasonAnime, columns: Int, onClick: () -> Unit, modifier: Modifier) {
    val art = remember(columns) {
        // The pixels that the card fills on a 1920 pixels wide screen.
        val width = (1920 - 140 - 192 - 28 * (columns - 1)) / columns
        CardArt("season", width, (width / RATIO).toInt(), shadeFrom = 0.55f)
    }
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier
            .onFocusChanged { focused = it.isFocused }
            .graphicsLayer {
                // Drawn once into a picture, which then only moves. The focused one stays sharp while it is larger.
                compositingStrategy = if (focused) CompositingStrategy.Auto else CompositingStrategy.Offscreen
                scaleX = if (focused) 1.05f else 1f
                scaleY = scaleX
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(RATIO).drawWithContent {
                drawContent()
                if (focused) {
                    val line = 3.dp.toPx()
                    drawRoundRect(Palette.focusBorder, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), CornerRadius(10.dp.toPx() - line / 2), Stroke(line))
                }
            },
        ) {
            CardPicture(anime.picture, art, Modifier.fillMaxSize())
            if (anime.entry != null) {
                val watching = anime.entry.status == MalStatus.WATCHING
                Text(
                    badge(anime.entry, anime.episodes),
                    style = Type.label.copy(color = Color.White, fontSize = 11.sp),
                    modifier = Modifier.align(Alignment.TopEnd).padding(7.dp).background(if (watching) Palette.accent else Color(0xE63A3747), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 9.dp, bottom = 7.dp)) {
                if (anime.score != null) Row {
                    Text("★ ", style = Type.label.copy(color = Star))
                    Text(String.format(Locale.US, "%.2f", anime.score), style = Type.label.copy(color = Color.White))
                }
                Text("${MalPages.grouped(anime.members)} members", style = Type.small.copy(color = Color(0xFFE2E0EA)), maxLines = 1)
            }
        }
        Text(anime.title, style = Type.label.copy(fontSize = 12.sp, lineHeight = 15.sp), maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 6.dp))
        Text(anime.genres.take(3).joinToString(", "), style = Type.small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp, end = 2.dp, top = 1.dp))
    }
}
