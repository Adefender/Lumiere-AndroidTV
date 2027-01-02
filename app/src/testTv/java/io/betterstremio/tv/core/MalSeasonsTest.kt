package io.betterstremio.tv.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class MalSeasonsTest {
    private val today = LocalDate.of(2027, 1, 2)

    @Test
    fun countsSeasonsAcrossYears() {
        val now = Season.of(today)
        assertEquals("Winter 2027", now.label)
        assertEquals("Fall 2026", (now + -1).label)
        assertEquals("2027/spring", (now + 1).path)
        assertEquals("Fall 2026", Season.of(LocalDate.of(2026, 12, 31)).label)
    }

    @Test
    fun archiveEndsTwoSeasonsAhead() {
        val archive = Season.archive(today)
        assertEquals(listOf("Winter", "Spring", "Summer"), archive.first().second.map { it.quarterLabel })
        assertEquals(4, archive[1].second.size)
        assertEquals(Season.FIRST_YEAR, archive.last().first)
        // In the second half, next year's seasons are there too.
        assertEquals(2028 to 2, Season.archive(LocalDate.of(2027, 10, 1)).first().let { it.first to it.second.size })
    }

    private val anime = MalSeasons.parse(
        JSONObject(
            """{"anime":[
            {"malId":1,"title":"A","type":"tv","continuing":false,"score":7.5,"members":10,"genres":["Drama"],"startDate":"2027-01-09","episodes":12,"list":{"status":"watching","score":9,"watched":10}},
            {"malId":2,"title":"B","type":"tv","continuing":true,"score":null,"members":30,"genres":[],"startDate":null,"episodes":null,"list":null},
            {"malId":3,"title":"C","type":"ona","continuing":true,"score":8.1,"members":20,"genres":[],"startDate":"2027-01"},
            {"malId":3,"title":"C","type":"ona","continuing":true,"score":8.1,"members":20,"genres":[],"startDate":"2027-01"}]}""",
        ),
    )

    @Test
    fun readsAndSorts() {
        assertEquals(3, anime.size)
        assertEquals(MalListEntry(MalStatus.WATCHING, 9, 10), anime[0].entry)
        assertNull(anime[1].entry)
        assertNull(anime[1].score)
        fun sorted(sort: SeasonSort) = anime.sortedWith(sort.order).map { it.title }.joinToString("")
        assertEquals("BCA", sorted(SeasonSort.MEMBERS))
        // Unknown ones come last.
        assertEquals("CAB", sorted(SeasonSort.START_DATE))
        assertEquals("CAB", sorted(SeasonSort.SCORE))
    }

    @Test
    fun splitsTypes() {
        fun of(type: SeasonType) = anime.filter(type::holds).map { it.title }
        assertEquals(listOf("A"), of(SeasonType.TV_NEW))
        assertEquals(listOf("B"), of(SeasonType.TV_CONTINUING))
        assertEquals(listOf("C"), of(SeasonType.ONA))
        assertEquals(emptyList<String>(), of(SeasonType.MOVIE))
    }
}
