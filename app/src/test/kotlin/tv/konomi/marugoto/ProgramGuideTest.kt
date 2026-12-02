package tv.konomi.marugoto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class ProgramGuideTest {
    @Test
    fun matchesHlsNamesAcrossApiOrderAndSkipsNonMosaicChannels() {
        val guide = ProgramGuide.parse(
            """
            {"GR":[
              {"id":"NID20-SID2","name":"局B","channel_number":"021","remocon_id":10},
              {"id":"NID10-SID2","name":"サブ","channel_number":"012","is_subchannel":true},
              {"id":"NID10-SID3","name":"ラジオ","channel_number":"013","is_radiochannel":true},
              {"id":"NID10-SID4","name":"対象外","channel_number":"014","is_watchable":false},
              {"id":"NID10-SID1","name":"局\"A\n東京","channel_number":"011"}
            ],"BS":[{"id":"NID1-SID1","name":"BS","channel_number":"101"}]}
            """.trimIndent(),
        )
        assertEquals(setOf("局B (021)", "局”A 東京 (011)"), guide.keys)
        assertEquals("NID10-SID1", guide["局”A 東京 (011)"]?.id)
        assertEquals("NID20-SID2", guide["局B (021)"]?.id)
        assertEquals(10, guide["局B (021)"]?.remoconId)
        assertNull(guide["局”A 東京 (011)"]?.remoconId)
    }

    @Test
    fun changesToNextProgramAtItsStartAndFormatsJstAirtime() {
        val guide = ProgramGuide.parse(
            """
            {"GR":[{"id":"NID10-SID1","name":"局A","channel_number":"011",
              "program_present":{"title":"ニュース","start_time":"2026-12-03T19:25:00+09:00",
                "end_time":"2026-12-03T20:00:00+09:00"},
              "program_following":{"title":"特集","start_time":"2026-12-03T20:00:00+09:00",
                "end_time":"2026-12-03T21:00:00+09:00"}
            }]}
            """.trimIndent(),
        ).getValue("局A (011)")
        val boundary = Instant.parse("2026-12-03T11:00:00Z")
        val before = boundary.minusSeconds(1)
        assertEquals("ニュース", guide.programAt(before)?.title)
        assertEquals("19:25 – 20:00", guide.programAt(before)?.airtime())
        assertEquals(boundary, guide.nextChangeAfter(before))
        assertEquals("特集", guide.programAt(boundary)?.title)
        assertNull(guide.programAt(boundary.plusSeconds(3600)))
    }

    @Test
    fun leavesAmbiguousRenditionsUnmatchedAndKeepsChannelsWithInvalidProgram() {
        val guide = ProgramGuide.parse(
            """
            {"GR":[
              {"id":"NID10-SID1","name":"局A","channel_number":"011"},
              {"id":"NID20-SID1","name":"局A","channel_number":"011"},
              {"id":"NID30-SID1","name":"局C","channel_number":"031",
                "program_present":{"title":"番組","start_time":"invalid","end_time":"invalid"}}
            ]}
            """.trimIndent(),
        )
        assertEquals(setOf("局C (031)"), guide.keys)
        assertNull(guide.getValue("局C (031)").programAt(Instant.parse("2026-12-03T11:00:00Z")))
    }
}
