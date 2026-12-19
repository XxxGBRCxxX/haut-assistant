package com.haut.assistant.cet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CetApiTest {
    private val sample = """
        var config=config||{};
        config.CET_LATEST_CONFIG={
          "STATUS":1,
          "NAME":"2026年上半年全国大学英语四、六级考试（笔试）",
          "ALLOW_THIRD_NON_LOGIN":1,
          "FTIME":"2026/08/24 06:00:00","FTIMESTAMP":1000,
          "DTIME":"2026/08/24 10:00:00","DTIMESTAMP":2000,
          "XTIME":"2026/08/31 09:00:00","XTIMESTAMP":3000,
          "TAB":"CET_202606_DANGCI"
        };
    """.trimIndent()

    @Test fun parsesOfficialConfig() {
        val c = CetApi.parseConfig(sample, now = 500)
        assertNotNull(c)
        assertEquals("2026年上半年全国大学英语四、六级考试（笔试）", c!!.name)
        assertEquals(1, c.status)
        assertTrue(c.allowThird)
        assertEquals(1000L, c.ftime)
        assertEquals(2000L, c.dtime)
        assertEquals(3000L, c.xtime)
        assertEquals(CetApi.Stage.NOT_OPEN, c.stage)
    }

    @Test fun stagesFollowOfficialWindows() {
        assertEquals(CetApi.Stage.CLOSED, CetApi.stageOf(0, 500, 1000, 2000, 3000, true))
        assertEquals(CetApi.Stage.NOT_OPEN, CetApi.stageOf(1, 999, 1000, 2000, 3000, true))
        assertEquals(CetApi.Stage.PUBLIC, CetApi.stageOf(1, 1000, 1000, 2000, 3000, true))
        assertEquals(CetApi.Stage.LOGIN, CetApi.stageOf(1, 1000, 1000, 2000, 3000, false))
        assertEquals(CetApi.Stage.LOGIN, CetApi.stageOf(1, 2000, 1000, 2000, 3000, true))
        assertEquals(CetApi.Stage.OFFLINE, CetApi.stageOf(1, 3000, 1000, 2000, 3000, true))
    }

    @Test fun configFallbackParsesDateStringsWhenTimestampsMissing() {
        val noTs = sample.replace("\"FTIMESTAMP\":1000,", "").replace("\"DTIMESTAMP\":2000,", "")
            .replace("\"XTIMESTAMP\":3000,", "")
        val c = CetApi.parseConfig(noTs, now = 0)
        assertNotNull(c)
        assertEquals(CetApi.Stage.NOT_OPEN, c!!.stage)
        assertTrue(c.ftime > 0L)
    }

    @Test fun badConfigReturnsNull() {
        assertNull(CetApi.parseConfig("", 0))
        assertNull(CetApi.parseConfig("{}", 0))
        assertNull(CetApi.parseConfig("{\"NAME\":\"x\"}", 0))
        assertFalse(CetApi.parseConfig(sample, 5000) == null)
        assertEquals(CetApi.Stage.OFFLINE, CetApi.parseConfig(sample, 5000)!!.stage)
    }
}
