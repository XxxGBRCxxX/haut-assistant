package com.haut.assistant.express

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsParserTest {

    @Test
    fun jdPickupMessageKeepsCodeTailAndProvider() {
        val p = SmsParser.parse(
            "【京东快递】取件码A1-5-7503，您的快件尾号7090已送达河南工业大学服务站，" +
                "地址：河南郑州市郑州高新技术产业开发区河南工业大学31号楼北校便利超市京东快递，取件和寄件可咨询 3.cn/3fZG-Sio"
        )
        assertEquals(SmsKind.PICKUP, p.kind)
        assertEquals("京东", p.provider)
        assertEquals("A1-5-7503", p.pickupCode)
        assertEquals("7090", p.parcelTail)
        assertTrue(p.pickupPlace.contains("河南工业大学服务站"))
    }

    @Test
    fun meituanMessageIsTakeoutNotExpress() {
        val p = SmsParser.parse(
            "【美团外卖】您的外卖预计将于3分钟后送达至：E03楼下聚合送架子上，ABCD其他区在楼下聚合送架子上，" +
                "请注意查收。骑手电话：mt.cn/FIaNp。 拒收请回复R"
        )
        assertEquals(SmsKind.TAKEOUT, p.kind)
        assertEquals("美团外卖", p.platform)
        assertEquals("3分钟后", p.eta)
        assertTrue(p.takeoutPlace.startsWith("E03楼下聚合送架子上"))
        assertEquals("mt.cn/FIaNp", p.rider)
        assertEquals("", p.trackingNo)
    }

    @Test
    fun unlabeledTrackingIsRecognizedOnlyInExpressContext() {
        val p = SmsParser.parse("【中通快递】您的包裹 75801234567890 已交由驿站代收，请及时领取。")
        assertEquals(SmsKind.EXPRESS, p.kind)
        assertEquals("75801234567890", p.trackingNo)

        val order = SmsParser.parse("【某商城】您的订单 75801234567890 已发货，感谢购买。")
        assertEquals("", order.trackingNo)
        assertEquals(SmsKind.UNKNOWN, order.kind)
    }

    @Test
    fun phoneAndVerificationCodesAreNeverTakenAsTracking() {
        val phone = SmsParser.parse("快递已到驿站，有问题联系 13800138000。")
        assertEquals("", phone.trackingNo)

        val code = SmsParser.parse("【顺丰】您的快递验证码 123456789012，请勿转发。")
        assertEquals("", code.trackingNo)
    }
}
