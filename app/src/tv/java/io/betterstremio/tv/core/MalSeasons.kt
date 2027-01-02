package io.betterstremio.tv.core

import io.betterstremio.tv.core.MalPages.int
import io.betterstremio.tv.core.MalPages.map
import io.betterstremio.tv.core.MalPages.text
import io.betterstremio.tv.core.MalPages.texts
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

// MyAnimeList's seasons, from the user's MAL add-on.

/** A quarter of a year; [quarter] 0 is winter. */
data class Season(val year: Int, val quarter: Int) {
    private val name get() = NAMES[quarter]
    val quarterLabel get() = name.replaceFirstChar { it.uppercase() }
    val label get() = "$quarterLabel $year"
    val path get() = "$year/$name"

    operator fun plus(quarters: Int): Season = (year * 4 + quarter + quarters).let { Season(it / 4, it % 4) }

    companion object {
        private val NAMES = listOf("winter", "spring", "summer", "fall")

        /** The first year that MAL lists. */
        const val FIRST_YEAR = 1917

        /** Anime further ahead than this many seasons are in "Later". The add-on draws the same line. */
        const val AHEAD = 2

        fun of(date: LocalDate) = Season(date.year, (date.monthValue - 1) / 3)

        /** Newest year first, with the seasons of each. */
        fun archive(today: LocalDate): List<Pair<Int, List<Season>>> {
            val last = of(today) + AHEAD
            return (last.year downTo FIRST_YEAR).map { year -> year to (0..if (year == last.year) last.quarter else 3).map { Season(year, it) } }
        }
    }
}

data class SeasonAnime(
    val malId: Int,
    val title: String,
    val picture: String?,
    val type: String,
    /** Began in an earlier season. */
    val continuing: Boolean,
    val score: Double?,
    val members: Int,
    val genres: List<String>,
    val startDate: String?,
    val episodes: Int?,
    val entry: MalListEntry?,
)

enum class SeasonType(val label: String, private val type: String, private val continuing: Boolean? = null) {
    TV_NEW("TV (new)", "tv", false),
    TV_CONTINUING("TV (continuing)", "tv", true),
    ONA("ONA", "ona"),
    OVA("OVA", "ova"),
    MOVIE("Movie", "movie"),
    SPECIAL("Special", "special"),
    TV_SPECIAL("TV special", "tv_special"),
    ;

    fun holds(anime: SeasonAnime) = anime.type == type && (continuing == null || anime.continuing == continuing)
}

enum class SeasonSort(val label: String, val order: Comparator<SeasonAnime>) {
    MEMBERS("Members", compareByDescending { it.members }),

    // MAL leaves out the day, or the month too, when it isn't known.
    START_DATE("Start date", compareBy<SeasonAnime, String?>(nullsLast()) { it.startDate }.thenByDescending { it.members }),
    SCORE("Score", compareBy<SeasonAnime, Double?>(nullsLast(reverseOrder())) { it.score }.thenByDescending { it.members }),
}

object MalSeasons {
    private const val FRESH = 10 * 60_000L

    private class Loaded(val anime: List<SeasonAnime>, val at: Long)

    private val seasons = ConcurrentHashMap<String, Loaded>()

    private fun key(source: String, season: Season?) = "$source/seasons/${season?.path ?: "later"}.json"

    /** [season] null is "Later". */
    fun cached(source: String, season: Season?): List<SeasonAnime>? = seasons[key(source, season)]?.anime

    suspend fun load(source: String, season: Season?): Result<List<SeasonAnime>> {
        val key = key(source, season)
        seasons[key]?.takeIf { System.currentTimeMillis() - it.at < FRESH }?.let { return Result.success(it.anime) }
        return MalPages.attempt { parse(MalPages.request(key)).also { seasons[key] = Loaded(it, System.currentTimeMillis()) } }
    }

    /** After an edit on an anime's page. */
    fun changed(malId: Int, entry: MalListEntry) {
        seasons.replaceAll { _, loaded -> Loaded(loaded.anime.map { if (it.malId == malId) it.copy(entry = entry) else it }, loaded.at) }
    }

    fun parse(answer: JSONObject): List<SeasonAnime> = answer.optJSONArray("anime").map {
        SeasonAnime(
            malId = it.getInt("malId"),
            title = it.getString("title"),
            picture = it.text("picture"),
            type = it.optString("type"),
            continuing = it.optBoolean("continuing"),
            score = (it.opt("score") as? Number)?.toDouble(),
            members = it.optInt("members"),
            genres = it.texts("genres"),
            startDate = it.text("startDate"),
            episodes = it.int("episodes"),
            entry = MalPages.parseEntry(it.optJSONObject("list")),
        )
    }.distinctBy { it.malId }
}
