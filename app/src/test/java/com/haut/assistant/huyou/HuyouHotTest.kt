package com.haut.assistant.huyou

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HuyouHotTest {
    @Test
    fun `热门动态解析头像图片转发数`() {
        val json = """
            {"data":{"feedList":[{"sourceFeed":{
              "feedId":"1001","content":"图文帖","userName":"作者","avatar":"//cdn.example.com/a.png",
              "exposureCount":12,"commentCount":3,"repostCount":2,"score":1760000000000,
              "userId":"u1","circle":{"circleName":"河南工业大学"},
              "picFeed":{"pics":[
                {"tp":"https://cdn.example.com/small.jpg","bp":"https://cdn.example.com/big.jpg"},
                {"tp":"https://cdn.example.com/t2.jpg"}
              ]}
            }}]}}
        """.trimIndent()
        val list = HuyouHot.feeds(json)
        assertEquals(1, list.size)
        val f = list[0]
        assertEquals("1001", f.id)
        assertEquals("图文帖", f.content)
        assertEquals("https://cdn.example.com/a.png", f.avatar)
        assertEquals(12, f.exposure)
        assertEquals(3, f.comments)
        assertEquals(2, f.reposts)
        assertEquals("u1", f.userId)
        assertEquals(listOf("https://cdn.example.com/big.jpg", "https://cdn.example.com/t2.jpg"), f.images)
    }

    @Test
    fun `纯图片帖列表不会被丢掉且详情可读取`() {
        val listJson = """{"data":{"feedList":[{"sourceFeed":{"feedId":"2001","content":"","picFeed":{"pics":[{"rp":"https://cdn.example.com/x.jpg"}]}}}]}}"""
        val list = HuyouHot.feeds(listJson)
        assertEquals(1, list.size)
        assertEquals(listOf("https://cdn.example.com/x.jpg"), list[0].images)

        val detail = HuyouHot.detail("""{"status":1,"data":{"sourceFeed":{"feedId":"2001","content":"详情","userName":"某同学","picFeed":{"pics":[{"tp":"https://cdn.example.com/t.jpg"}]}}}}""")
        assertNotNull(detail)
        assertEquals("详情", detail!!.content)
        assertTrue(detail.images.contains("https://cdn.example.com/t.jpg"))
        assertNull(HuyouHot.detail("""{"status":0}"""))
    }

    @Test
    fun `内容缺失的文字帖仍可解析头像但空 id 丢弃`() {
        val json = """{"data":{"feedList":[{"sourceFeed":{"feedId":"","content":"x"}},{"sourceFeed":{"feedId":"3001","content":"","userName":"图文作者"}}]}}"""
        val list = HuyouHot.feeds(json)
        assertEquals(1, list.size)
        assertEquals("图文作者", list[0].author)
        assertEquals("狐友", list[0].circle)
    }
}
