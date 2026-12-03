package com.nn7.grabit

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختيار الجودة: لا تُعرض إلا الخيارات الموجودة فعلًا في المصدر، وكل خيار يُترجَم لأوامر yt-dlp الصحيحة. */
class OptionsTest {
    private fun fmt(vararg kv: Pair<String, Any>) = JSONObject().also { o -> kv.forEach { (k, v) -> o.put(k, v) } }
    private fun info(dur: Int, vararg f: JSONObject) =
        JSONObject().put("duration", dur).put("formats", JSONArray().also { a -> f.forEach { a.put(it) } })

    private fun ids(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it).getString("id") }
    private fun byId(a: JSONArray, id: String) = (0 until a.length()).map { a.getJSONObject(it) }.first { it.getString("id") == id }

    private val youtubeLike = info(
        100,
        fmt("format_id" to "140", "ext" to "m4a", "vcodec" to "none", "acodec" to "mp4a", "abr" to 128, "filesize" to 32_600_000),
        fmt("format_id" to "251", "ext" to "webm", "vcodec" to "none", "acodec" to "opus", "abr" to 160, "filesize" to 33_000_000),
        fmt("format_id" to "18", "ext" to "mp4", "vcodec" to "avc1", "acodec" to "mp4a", "height" to 360, "filesize" to 80_000_000),
        fmt("format_id" to "136", "ext" to "mp4", "vcodec" to "avc1", "acodec" to "none", "height" to 720, "filesize" to 330_000_000),
        fmt("format_id" to "137", "ext" to "mp4", "vcodec" to "avc1", "acodec" to "none", "height" to 1080, "filesize" to 700_000_000),
    )

    @Test fun audioOptionsOrderedAndOpusOnlyWhenSourceHasIt() {
        val o = Engine.buildOptions(youtubeLike)
        val a = ids(o).filter { it.startsWith("a:") }
        assertEquals(listOf("a:best", "a:m4a", "a:opus", "a:mp3:128", "a:mp3:192", "a:mp3:320", "a:aac", "a:flac", "a:wav"), a)

        val noOpus = info(100, fmt("format_id" to "m", "ext" to "m4a", "vcodec" to "none", "acodec" to "mp4a", "abr" to 128))
        assertFalse("a:opus" in ids(Engine.buildOptions(noOpus)))
    }

    @Test fun videoListStartsWithBestAndHasOnlyRealHeights() {
        val o = Engine.buildOptions(youtubeLike)
        val v = ids(o).filter { it.startsWith("v:") }
        assertEquals(listOf("v:best", "v:1080", "v:720", "v:360"), v)
        assertTrue(byId(o, "v:best").getString("label").contains("1080p"))
        assertFalse("v:2160" in ids(o))
        // فيديو منفصل عن الصوت يحتاج دمجًا؛ الصيغة المدمجة لا تحتاج
        assertTrue(byId(o, "v:720").getBoolean("merge"))
        assertFalse(byId(o, "v:360").getBoolean("merge"))
    }

    @Test fun fourKShowsOnlyWhenAvailable() {
        val hi = info(60, *(listOf(360, 1440, 2160).map {
            fmt("format_id" to "p$it", "ext" to "mp4", "vcodec" to "avc1", "acodec" to "mp4a", "height" to it)
        }.toTypedArray()))
        val o = Engine.buildOptions(hi)
        assertEquals(listOf("v:best", "v:2160", "v:1440", "v:360"), ids(o).filter { it.startsWith("v:") })
        assertTrue(byId(o, "v:2160").getString("label").contains("4K"))
        assertTrue(byId(o, "v:1440").getString("label").contains("2K"))
    }

    @Test fun audioOnlySourceHasNoVideoOptions() {
        val o = Engine.buildOptions(info(100, fmt("format_id" to "m", "ext" to "mp3", "vcodec" to "none", "acodec" to "mp3", "abr" to 128)))
        assertTrue(ids(o).any { it.startsWith("a:") })
        assertFalse(ids(o).any { it.startsWith("v:") })
    }

    @Test fun silentVideoHasNoAudioOptions() {
        val o = Engine.buildOptions(info(100, fmt("format_id" to "v", "ext" to "mp4", "vcodec" to "avc1", "acodec" to "none", "height" to 720, "filesize" to 10)))
        assertEquals(listOf("v:best", "v:720"), ids(o))
    }

    @Test fun validOptionAcceptsOnlyKnownIds() {
        for (ok in listOf("a:best", "a:m4a", "a:opus", "a:aac", "a:flac", "a:wav", "a:mp3:128", "a:mp3:192", "a:mp3:320", "v:best", "v:480", "v:2160"))
            assertTrue(ok, Engine.validOption(ok))
        for (bad in listOf("a:mp3", "a:mp3:64", "a:ogg", "v:", "v:12", "a:best;rm", "x:best", "v:best "))
            assertFalse(bad, Engine.validOption(bad))
    }

    private fun flat(option: String) = Engine.optionArgs(option).flatten()

    @Test fun audioArgsPerOption() {
        assertEquals(listOf("-f", "bestaudio/best", "-x", "--audio-format", "best"), flat("a:best"))
        assertTrue(flat("a:opus").contains("bestaudio[acodec^=opus]/bestaudio/best"))
        assertTrue(flat("a:m4a").contains("bestaudio[ext=m4a]/bestaudio/best"))
        assertEquals(listOf("--audio-format", "mp3", "--audio-quality", "320K"), flat("a:mp3:320").takeLast(4))
        for (f in listOf("aac", "flac", "wav")) assertEquals(f, flat("a:$f").last())
    }

    @Test fun videoArgsPerOption() {
        assertEquals(listOf("-f", "bv*+ba/b", "--merge-output-format", "mp4"), flat("v:best"))
        val f1080 = flat("v:1080")
        assertTrue(f1080[1].contains("height<=1080")); assertEquals("mp4", f1080.last())
    }

    @Test fun fallbackLabelsAreReadable() {
        assertEquals("أفضل جودة", Engine.fallbackLabel("v:best"))
        assertEquals("1080p", Engine.fallbackLabel("v:1080"))
        assertEquals("أفضل جودة صوت", Engine.fallbackLabel("a:best"))
        assertEquals("MP3 192K", Engine.fallbackLabel("a:mp3:192"))
        assertEquals("OPUS", Engine.fallbackLabel("a:opus"))
    }
}
