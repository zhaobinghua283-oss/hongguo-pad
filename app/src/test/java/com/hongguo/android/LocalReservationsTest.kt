package com.hongguo.android

import com.hongguo.account.AccountSection
import com.hongguo.account.AccountState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalReservationsTest {
    private fun card(id: String = "7100000000000000001", title: String = "待上线新剧") =
        DramaCard(id, title, "https://example.invalid/$id.jpg", 24, "简介 $id")

    private fun reservation(id: String = "7100000000000000001", release: String = "预计12月31日上线", created: Long = 1000) =
        LocalReservation(id, card(id), release, publishAt = 0L, createdAt = created)

    @Test fun codecRoundTripsUnicodeLongIdsAndReleaseText() {
        val original = listOf(
            reservation("184467440737095516159007199254740993", "预计12月31日上线", 2000),
            reservation("7100000000000000002", "", 1000),
        )
        val decoded = LocalReservationCodec.decode(LocalReservationCodec.encode(original))
        assertEquals(original, decoded)
        assertEquals("184467440737095516159007199254740993", decoded.first().card.id)
        assertEquals("待上线新剧", decoded.first().card.title)
        assertEquals(24, decoded.first().card.episodeCount)
    }

    @Test fun codecDropsInvalidDuplicateAndCorruptRows() {
        val raw = """
            {"version":1,"entries":[
              {"id":"123","title":"A","cover":"","episodeCount":3,"summary":"","releaseText":"即将上线","publishAt":5,"createdAt":9},
              {"id":"123","title":"重复","cover":"","episodeCount":3,"summary":"","releaseText":"","publishAt":0,"createdAt":1},
              {"id":"0","title":"零","cover":"","episodeCount":0,"summary":"","releaseText":"","publishAt":0,"createdAt":0},
              {"id":"abc","title":"非数字","cover":"","episodeCount":0,"summary":"","releaseText":"","publishAt":0,"createdAt":0},
              "not-an-object"
            ]}
        """.trimIndent()
        val decoded = LocalReservationCodec.decode(raw)
        assertEquals(listOf("123"), decoded.map { it.id })
        assertEquals("A", decoded.single().card.title)
        assertEquals("即将上线", decoded.single().releaseText)
    }

    @Test fun codecToleratesGarbageWithoutThrowing() {
        for (raw in listOf("", "{", "[]", "null", "{\"entries\":\"x\"}", "{\"entries\":[null]}", "x".repeat(200))) {
            assertEquals(emptyList<LocalReservation>(), LocalReservationCodec.decode(raw))
        }
    }

    @Test fun guestStateShowsLocalReservationsWithReleaseText() {
        val local = listOf(reservation("7100000000000000001", "预计12月31日上线", 3000), reservation("7100000000000000002", "", 2000))
        val merged = AccountState().withLocalReservations(local)
        assertEquals(listOf("7100000000000000001", "7100000000000000002"), merged.reservations.map { it.card.id })
        assertEquals(3000L, merged.reservations.first().updatedAt)
        assertEquals("预计12月31日上线", merged.reservationReleaseTexts["7100000000000000001"])
        assertEquals(mapOf("7100000000000000001" to "7100000000000000001", "7100000000000000002" to "7100000000000000002"), merged.localReservationIds)
        assertEquals(AccountSection.FAVORITES, merged.selectedSection)
        assertTrue(merged.reservationsError == null)
    }

    @Test fun cloudEntryWinsWhenTheSameSeriesIsAlsoReservedLocally() {
        val cloud = LibraryEntry(card("7100000000000000001", "云端标题"), updatedAt = 500)
        val account = AccountState(
            reservations = listOf(cloud),
            reservationOnlineIds = setOf("7100000000000000001"),
            reservationReleaseTexts = mapOf("7100000000000000001" to "云端的上线时间"),
        )
        val merged = account.withLocalReservations(listOf(reservation("7100000000000000001", "本机时间"), reservation("7100000000000000002")))
        assertEquals(listOf("7100000000000000002", "7100000000000000001"), merged.reservations.map { it.card.id })
        assertEquals("云端标题", merged.reservations.last().card.title)
        assertEquals(setOf("7100000000000000002"), merged.localReservationIds.keys)
        assertEquals("云端的上线时间", merged.reservationReleaseTexts["7100000000000000001"])
        assertTrue("7100000000000000001" in merged.reservationOnlineIds)
    }

    @Test fun emptyLocalListLeavesAccountStateUntouched() {
        val account = AccountState(reservations = listOf(LibraryEntry(card("7100000000000000001"))))
        assertSame(account, account.withLocalReservations(emptyList()))
        val localOnly = listOf(reservation("7100000000000000002"))
        val merged = account.withLocalReservations(localOnly)
        assertFalse(merged === account)
        assertEquals(2, merged.reservations.size)
        assertEquals(1, merged.localReservationIds.size)
    }
}
