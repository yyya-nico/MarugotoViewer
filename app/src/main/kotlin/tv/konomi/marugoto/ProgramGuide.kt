package tv.konomi.marugoto

import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

internal data class GuideChannel(
    val id: String,
    val renditionName: String,
    val remoconId: Int?,
    val present: GuideProgram?,
    val following: GuideProgram?,
) {
    fun programAt(now: Instant): GuideProgram? =
        listOfNotNull(present, following).firstOrNull { now >= it.start && now < it.end }

    fun nextChangeAfter(now: Instant): Instant? =
        listOfNotNull(present?.start, present?.end, following?.start, following?.end)
            .filter { it > now }
            .minOrNull()
}

internal data class GuideProgram(val title: String, val start: Instant, val end: Instant) {
    fun airtime(): String = "${timeFormat.format(start)} – ${timeFormat.format(end)}"

    private companion object {
        val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.JAPAN)
            .withZone(ZoneId.of("Asia/Tokyo"))
    }
}

internal object ProgramGuide {
    const val REFRESH_INTERVAL_MS = 30_000L

    fun fetch(origin: String): Map<String, GuideChannel> {
        val request = URI("$origin/api/channels").toURL().openConnection() as HttpsURLConnection
        try {
            request.connectTimeout = 8_000
            request.readTimeout = 10_000
            request.setRequestProperty("Accept", "application/json")
            if (request.responseCode != 200) {
                throw IOException("Channels API returned HTTP ${request.responseCode}")
            }
            return request.inputStream.bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
        } finally {
            request.disconnect()
        }
    }

    fun parse(body: String): Map<String, GuideChannel> {
        val channels = JSONObject(body).getJSONArray("GR")
        val mainChannels = (0 until channels.length()).mapNotNull { index ->
            val channel = channels.optJSONObject(index) ?: return@mapNotNull null
            if (!channel.optBoolean("is_watchable", true) || channel.optBoolean("is_radiochannel") ||
                channel.optBoolean("is_subchannel")
            ) return@mapNotNull null

            val id = channel.optString("id")
            val name = channel.optString("name")
            val number = channel.optString("channel_number")
            if (id.isBlank() || name.isBlank() || number.isBlank()) return@mapNotNull null

            // Use the same spelling as the server's HLS NAME, since the playlist defines tile order.
            val escapedName = name.replace('"', '”').replace('\r', ' ').replace('\n', ' ')
            GuideChannel(
                id = id,
                renditionName = "$escapedName ($number)",
                remoconId = channel.optInt("remocon_id").takeIf { it > 0 },
                present = readProgram(channel.optJSONObject("program_present")),
                following = readProgram(channel.optJSONObject("program_following")),
            )
        }
        return mainChannels.groupBy(GuideChannel::renditionName)
            .mapNotNull { (name, matches) -> matches.singleOrNull()?.let { name to it } }
            .toMap()
    }

    private fun readProgram(program: JSONObject?): GuideProgram? {
        if (program == null) return null
        val title = program.optString("title")
        if (title.isBlank()) return null
        return try {
            val start = OffsetDateTime.parse(program.getString("start_time")).toInstant()
            val end = OffsetDateTime.parse(program.getString("end_time")).toInstant()
            if (end > start) GuideProgram(title, start, end) else null
        } catch (_: java.time.DateTimeException) {
            null
        } catch (_: org.json.JSONException) {
            null
        }
    }
}
