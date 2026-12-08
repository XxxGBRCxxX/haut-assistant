package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 单号识别与状态归一（2026-12-08）。纯逻辑，不需要联网。 */
class CarrierTest {

    @Test
    fun 顺丰单号认成顺丰且排第一() {
        assertEquals(Carrier.SF, Carrier.detect("SF1234567890123").first())
    }

    @Test
    fun 京东单号认成京东() {
        assertEquals(Carrier.JD, Carrier.detect("JD0123456789").first())
    }

    @Test
    fun 圆通单号认成圆通() {
        assertEquals(Carrier.YTO, Carrier.detect("YT1234567890123").first())
    }

    @Test
    fun 申通七十七开头() {
        assertEquals(Carrier.STO, Carrier.detect("773012345678901").first())
    }

    @Test
    fun 十二位纯数字同时给顺丰与中通() {
        val list = Carrier.detect("123456789012")
        assertTrue(list.contains(Carrier.SF))
        assertTrue(list.contains(Carrier.ZTO))
        // 顺序有意义：顺丰在前（校园里最多）
        assertEquals(Carrier.SF, list.first())
    }

    @Test
    fun 十三位纯数字先给韵达() {
        assertEquals(Carrier.YUNDA, Carrier.detect("1234567890123").first())
    }

    @Test
    fun 太短的不猜() {
        assertTrue(Carrier.detect("123").isEmpty())
    }

    @Test
    fun 认不出来的字母组合回空表() {
        assertTrue(Carrier.detect("ABCXYZ123456").isEmpty())
    }

    @Test
    fun 清洗会去掉空格与连字符并大写() {
        assertEquals("SF1234567890123", Carrier.clean(" sf-1234 5678 90123 "))
    }

    @Test
    fun 快递100状态映射() {
        assertEquals(Stage.DELIVERED, Stage.ofKd100("3"))
        assertEquals(Stage.DELIVERING, Stage.ofKd100("5"))
        assertEquals(Stage.PICKED, Stage.ofKd100("1"))
        assertEquals(Stage.PROBLEM, Stage.ofKd100("2"))
        // 认不出的状态不许说成已签收
        assertEquals(Stage.IN_TRANSIT, Stage.ofKd100("99"))
        assertEquals(Stage.IN_TRANSIT, Stage.ofKd100(null))
    }

    @Test
    fun 快递鸟状态映射() {
        assertEquals(Stage.DELIVERED, Stage.ofKdniao("3"))
        assertEquals(Stage.DELIVERING, Stage.ofKdniao("5"))
        assertEquals(Stage.PROBLEM, Stage.ofKdniao("6"))
        assertEquals(Stage.IN_TRANSIT, Stage.ofKdniao(""))
    }

    @Test
    fun 文字里同时有签收和退回时算有问题() {
        assertEquals(Stage.PROBLEM, Stage.ofText("已签收，但因地址不详退回"))
        assertEquals(Stage.DELIVERED, Stage.ofText("快件已签收，签收人：本人"))
        assertEquals(Stage.DELIVERING, Stage.ofText("快递员正在派送"))
        assertEquals(Stage.PICKED, Stage.ofText("快件已揽收"))
    }

    @Test
    fun 轨迹倒序且去重() {
        val list = listOf(
            Track("2026-12-08 09:00:00", "派送中"),
            Track("2026-12-07 18:00:00", "已揽收"),
            Track("2026-12-08 09:00:00", "派送中")
        )
        val ordered = ExpressResult.order(list)
        assertEquals(2, ordered.size)
        assertEquals("派送中", ordered.first().text)
    }

    @Test
    fun 结果头条用最新一条轨迹() {
        val r = ExpressResult(
            Carrier.SF, "SF1", Stage.DELIVERING,
            listOf(Track("2026-12-08 09:00", "派送中")), "快递100"
        )
        assertEquals("派送中：派送中", r.headline)
    }
}
