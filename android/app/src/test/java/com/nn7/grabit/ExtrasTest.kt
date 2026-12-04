package com.nn7.grabit

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** الميزات المتقدمة (SponsorBlock، ترجمات، قص، قوالب…) تُترجَم لأوامر yt-dlp الصحيحة وتُصفّى المدخلات الخطرة. */
class ExtrasTest {
    // ── القص ──
    @Test fun parseTimeAcceptsSecondsAndClock() {
        assertEquals(90.0, ExtraArgs.parseTime("1:30")!!, 0.001)
        assertEquals(3723.0, ExtraArgs.parseTime("01:02:03")!!, 0.001)
        assertEquals(12.5, ExtraArgs.parseTime("12.5")!!, 0.001)
        assertNull(ExtraArgs.parseTime("1:2:3:4"))
        assertNull(ExtraArgs.parseTime("abc"))
        assertNull(ExtraArgs.parseTime(""))
    }

    @Test fun parseCutRequiresEndAfterStart() {
        assertEquals(10.0 to 30.0, ExtraArgs.parseCut("10-30"))
        assertEquals(65.0 to 90.0, ExtraArgs.parseCut("1:05-1:30"))
        assertNull(ExtraArgs.parseCut("30-10"))
        assertNull(ExtraArgs.parseCut("10-"))
        assertNull(ExtraArgs.parseCut("-5"))
        assertNull(ExtraArgs.parseCut("1-2-3"))
    }

    // ── القوالب واللغات ──
    @Test fun filenameTemplateValidation() {
        assertTrue(ExtraArgs.validTemplate("%(title)s"))
        assertTrue(ExtraArgs.validTemplate(ExtraArgs.DEFAULT_TEMPLATE))
        assertFalse(ExtraArgs.validTemplate("%(ext)s"))
        assertFalse(ExtraArgs.validTemplate("../x"))
        assertFalse(ExtraArgs.validTemplate("a/b"))
        assertFalse(ExtraArgs.validTemplate(""))
    }

    @Test fun subtitleLanguagesExpandToRegionalVariants() {
        assertEquals("ar.*,en.*", ExtraArgs.subLangs("ar,en"))
        assertEquals("en.*", ExtraArgs.subLangs(""))
        assertEquals("en.*", ExtraArgs.subLangs("en.*"))
        assertEquals("all,-live_chat", ExtraArgs.subLangs("all,-live_chat"))
        assertTrue(ExtraArgs.validLangs("ar,en"))
        assertFalse(ExtraArgs.validLangs("ar;rm"))
    }

    @Test fun tokenizeHandlesQuotesAndComments() {
        assertEquals(listOf("--format", "bv*+ba", "-x"), ExtraArgs.tokenize("--format \"bv*+ba\" -x"))
        assertEquals(listOf("--a", "b c"), ExtraArgs.tokenize("# comment\n--a 'b c'"))
    }

    @Test fun dangerousTemplateFlagsAreBlocked() {
        val f = ExtraArgs.filterTemplate(listOf("--exec", "rm -rf /", "-x", "-o", "evil", "--embed-chapters", "--output=foo", "--cookies", "c.txt"))
        assertEquals(listOf("-x", "--embed-chapters"), f.args)
        assertTrue("--exec" in f.blocked)
        assertTrue("-o" in f.blocked)
        assertTrue("--output" in f.blocked)
        assertTrue("--cookies" in f.blocked)
    }

    @Test fun configTextQuotesEveryToken() {
        assertEquals("'--sponsorblock-remove' 'sponsor'\n'-x'\n", ExtraArgs.configText(listOf(listOf("--sponsorblock-remove", "sponsor"), listOf("-x"))))
        assertEquals("'--a' 'it'\\''s'\n", ExtraArgs.configText(listOf(listOf("--a", "it's"))))
    }

    // ── خيارات الميزات ──
    @Test fun sponsorBlockModesAndCuts() {
        val e = Extras(sbMode = "remove", sbCats = listOf("sponsor", "intro"))
        assertTrue(listOf("--sponsorblock-remove", "sponsor,intro") in ExtraArgs.extraOptions("v:720", e))
        assertTrue(listOf("--sponsorblock-mark", "sponsor") in ExtraArgs.extraOptions("v:720", Extras(sbMode = "mark", sbCats = listOf("sponsor"))))
        // مع القص بالمقاطع تتغير الأزمنة فلا يُطبَّق
        assertTrue(ExtraArgs.extraOptions("v:720", e.copy(cuts = listOf("1-2"))).none { it[0].startsWith("--sponsorblock") })
        assertTrue(ExtraArgs.extraOptions("v:720", Extras(sbMode = "remove")).isEmpty())
    }

    @Test fun subtitlesOnlyForVideo() {
        val e = Extras(subsEmbed = true)
        assertTrue(ExtraArgs.extraOptions("a:best", e).none { it[0] == "--write-subs" })
        val v = ExtraArgs.extraOptions("v:720", e)
        assertTrue(listOf("--write-subs") in v)
        assertTrue(listOf("--sub-langs", "en.*") in v)
        assertTrue(listOf("--embed-subs") in v)
        assertTrue(v.none { it[0] == "--convert-subs" })
        val f = ExtraArgs.extraOptions("v:best", Extras(subsFile = true, subsAuto = true, subsLangs = "ar"))
        assertTrue(listOf("--write-auto-subs") in f)
        assertTrue(listOf("--convert-subs", "srt") in f)
        assertTrue(listOf("--sub-langs", "ar.*") in f)
    }

    @Test fun thumbnailChaptersAndCompat() {
        val e = Extras(embedThumb = true, embedChapters = true, splitChapters = true, recode = true)
        val v = ExtraArgs.extraOptions("v:1080", e)
        assertTrue(listOf("--embed-thumbnail") in v)
        assertTrue(listOf("--embed-chapters") in v)
        assertTrue(listOf("--split-chapters") in v)
        assertTrue(listOf("-S", "vcodec:h264,acodec:aac") in v)
        val a = ExtraArgs.extraOptions("a:mp3:192", e)
        assertTrue(a.none { it[0] == "--split-chapters" || it[0] == "-S" })
    }

    @Test fun titleAndArtistOverridesEscapeBackslashes() {
        val o = ExtraArgs.extraOptions("a:best", Extras(title = "a\\b", artist = "Me"))
        assertTrue(listOf("--replace-in-metadata", "title", "^.*$", "a\\\\b") in o)
        assertTrue(listOf("--replace-in-metadata", "artist", "^.*$", "Me") in o)
        assertTrue(listOf("--parse-metadata", "%(uploader|)s:%(artist)s") in o)
    }

    // ── Extras JSON ──
    @Test fun extrasRoundTrip() {
        val e = Extras(
            sbMode = "mark", sbCats = listOf("sponsor"), subsLangs = "ar,en", subsAuto = true, subsEmbed = true, subsFile = true,
            embedThumb = true, embedChapters = true, splitChapters = true, cuts = listOf("10-30"), forceKeyframes = true,
            recode = true, lyrics = true, title = "T", artist = "A", template = "%(title)s", schedule = 123L,
        )
        assertEquals(e, Extras.fromJson(e.toJson()))
    }

    @Test fun extrasSanitizesBadInput() {
        val o = JSONObject()
            .put("sb", JSONObject().put("mode", "remove").put("cats", JSONArray(listOf("sponsor", "bogus", "sponsor"))))
            .put("cuts", JSONArray(listOf("10-30", "bad", "9-1")))
            .put("template", "../evil")
            .put("subs", JSONObject().put("langs", "ar;rm"))
            .put("title", "x\u0000y")
        val e = Extras.fromJson(o)
        assertEquals(listOf("sponsor"), e.sbCats)
        assertEquals(listOf("10-30"), e.cuts)
        assertEquals("", e.template)
        assertEquals("", e.subsLangs)
        assertEquals("xy", e.title)
        assertEquals(Extras(), Extras.fromJson(null))
        assertEquals(Extras(), Extras.fromJson(JSONObject("{\"sb\":{\"mode\":\"weird\"}}")))
    }

    @Test fun defaultsDropPerDownloadFields() {
        val d = Extras(cuts = listOf("1-2"), title = "x", artist = "y", schedule = 5, embedThumb = true).asDefaults()
        assertTrue(d.cuts.isEmpty() && d.title.isEmpty() && d.artist.isEmpty() && d.schedule == 0L)
        assertTrue(d.embedThumb)
    }

    // ── خطة الأوامر ──
    @Test fun planForPlainVideo() {
        val p = Engine.plan("v:720", Extras(), "/t", 0, "", null, 1, null)
        assertEquals(listOf("--no-playlist"), p.cli.first())
        assertTrue(p.cli.any { it[0] == "-f" })
        assertTrue(listOf("--merge-output-format", "mp4") in p.cli)
        assertTrue(listOf("-o", "/t/%(title).100B [%(id).20B].%(ext)s") in p.cli)
        assertTrue(p.cli.none { it[0] == "--download-sections" || it[0] == "--limit-rate" })
        // الخيار المكرر بقيم مختلفة يمرّ عبر ملف الإعداد
        assertEquals(3, p.config.count { it[0] == "--retry-sleep" })
        assertEquals(0, p.cli.count { it[0] == "--retry-sleep" })
    }

    @Test fun planForCutPassUsesSectionsAndNumbering() {
        val e = Extras(cuts = listOf("10-30", "1:00-1:10"), forceKeyframes = true)
        val p = Engine.plan("v:best", e, "/t", 500, "", "1:00-1:10", 2, null)
        assertTrue(listOf("--download-sections", "*1:00-1:10") in p.cli)
        assertTrue(listOf("--force-keyframes-at-cuts") in p.cli)
        assertTrue(listOf("--limit-rate", "500K") in p.cli)
        assertTrue(p.cli.any { it[0] == "-o" && it[1].contains("(cut 2)") })
    }

    @Test fun planForCustomTemplateSkipsBuiltInFormat() {
        val p = Engine.plan("x:0123456789ab", Extras(), "/t", 0, "", null, 1, listOf("-f", "ba", "-x"))
        assertTrue(p.cli.none { it[0] == "-f" })
        assertTrue(listOf("-f", "ba", "-x") in p.config)
    }

    @Test fun planUsesUserFilenameTemplate() {
        val p = Engine.plan("a:best", Extras(), "/t", 0, "%(uploader)s - %(title)s", null, 1, null)
        assertTrue(listOf("-o", "/t/%(uploader)s - %(title)s.%(ext)s") in p.cli)
        val q = Engine.plan("a:best", Extras(template = "%(id)s"), "/t", 0, "%(uploader)s", null, 1, null)
        assertTrue(listOf("-o", "/t/%(id)s.%(ext)s") in q.cli)
    }

    @Test fun optionValidationAcceptsTemplatesOnly12Hex() {
        assertTrue(Engine.validOption("x:0123456789ab"))
        assertFalse(Engine.validOption("x:xyz"))
        assertFalse(Engine.validOption("x:0123456789abc"))
        assertTrue(Engine.validOption("a:mp3:192"))
        assertEquals("قالب مخصص", Engine.fallbackLabel("x:0123456789ab"))
    }

    // ── قوائم التشغيل والروابط ──
    @Test fun playlistEntriesAreNormalized() {
        val full = Engine.entryOf(JSONObject().put("id", "abc").put("ie_key", "Youtube").put("url", "https://www.youtube.com/watch?v=abc").put("title", "T").put("duration", 12.0), 3)!!
        assertEquals("https://www.youtube.com/watch?v=abc", full.getString("url"))
        assertEquals(3, full.getInt("index"))
        assertEquals("T", full.getString("title"))
        val idOnly = Engine.entryOf(JSONObject().put("id", "zzz").put("ie_key", "Youtube").put("url", "zzz"), 1)!!
        assertEquals("https://www.youtube.com/watch?v=zzz", idOnly.getString("url"))
        assertEquals("https://i.ytimg.com/vi/zzz/mqdefault.jpg", idOnly.getString("thumbnail"))
        assertNull(Engine.entryOf(JSONObject().put("id", "tab").put("ie_key", "YoutubeTab").put("url", "https://www.youtube.com/@x/videos"), 1))
        assertNull(Engine.entryOf(JSONObject().put("id", "q").put("url", "relative/path"), 1))
    }

    @Test fun channelUrlsNormalizeToVideosTab() {
        assertEquals("https://www.youtube.com/@abc/videos", ExtraArgs.normalizeSourceUrl("https://www.youtube.com/@abc"))
        assertEquals("https://www.youtube.com/@abc/videos", ExtraArgs.normalizeSourceUrl(" https://www.youtube.com/@abc/ "))
        assertEquals("https://www.youtube.com/channel/UC123/videos", ExtraArgs.normalizeSourceUrl("https://www.youtube.com/channel/UC123"))
        assertEquals("https://www.youtube.com/@abc/videos", ExtraArgs.normalizeSourceUrl("https://www.youtube.com/@abc/videos"))
        assertEquals("https://youtu.be/xyz", ExtraArgs.normalizeSourceUrl("https://youtu.be/xyz"))
    }

    // ── كلمات الأغاني ──
    @Test fun lyricsTitleCleanup() {
        assertEquals("Song", Lyrics.tidy("Song (Official Video)"))
        assertEquals("Chan", Lyrics.tidy("Chan - Topic"))
        assertEquals("Artist" to "Song", Lyrics.split("Artist - Song (Lyrics)", "chan"))
        assertEquals("Chan" to "Song", Lyrics.split("Song", "Chan - Topic"))
        assertNotNull(Lyrics.split("", ""))
    }
}
