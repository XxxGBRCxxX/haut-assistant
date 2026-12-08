package com.haut.assistant.run

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * L5 人脸那一层的纯逻辑。
 *
 * 签名那几条的期望值**不是照着实现抄出来的**：用参考实现（`07-shandong-run/lib/face.js`
 * 里的 `percentEncode` / `rpcSignature` / `ossSignature`，与 EasyRun 的 Go 版一致）
 * 对同一组固定输入算出真值，再钉在这里。这样「Kotlin 版写错了」会被抓出来，
 * 而「两边一起错」不会（那只能靠真机）。
 */
class FaceSignTest {

    // ────────────────────────── percentEncode ──────────────────────────

    @Test
    fun percentEncode_space_becomes_pct20_not_plus() {
        // 阿里云签名里出现 `+` 会算成另一个字符串：空格必须是 %20
        assertEquals("a%20b", FaceSign.percentEncode("a b"))
    }

    @Test
    fun percentEncode_star_and_quote_are_escaped() {
        assertEquals("a%2Ab%27c", FaceSign.percentEncode("a*b'c"))
    }

    @Test
    fun percentEncode_tilde_stays_raw() {
        // encodeURIComponent 不编码 ~，阿里云的规则也不编码
        assertEquals("a~b", FaceSign.percentEncode("a~b"))
    }

    @Test
    fun percentEncode_reserved_chars_are_escaped() {
        assertEquals("a%2Fb%3Dc%26d", FaceSign.percentEncode("a/b=c&d"))
    }

    @Test
    fun percentEncode_chinese_is_utf8() {
        assertEquals("%E9%83%91%E5%B7%9E", FaceSign.percentEncode("郑州"))
    }

    // ────────────────────────── OSS 上传签名 ──────────────────────────

    private val ossObject = "dir1/dir2/face/run/900150983cd24fb0d6963f7d28e17f72.jpg"
    private val ossDate = "Thu, 01 Jan 1970 00:00:00 GMT"

    @Test
    fun ossStringToSign_keeps_blank_line_and_header_line() {
        val expect = "PUT\n\nimage/jpeg\n" + ossDate + "\n" +
            "x-oss-security-token:STOKEN_TEST\n" +
            "/sd-campus-badge/" + ossObject
        assertEquals(
            expect,
            FaceSign.ossStringToSign("PUT", "image/jpeg", ossDate, "STOKEN_TEST", ossObject)
        )
    }

    @Test
    fun ossAuthorization_matches_reference_hmac() {
        // 参考实现算出来的值（node + face.js 的 ossSignature 同一套串）
        assertEquals(
            "OSS AKID_TEST:PJlcVH15+LLA9hCtgNIhYonIibY=",
            FaceSign.ossAuthorization(
                akId = "AKID_TEST",
                akSecret = "SECRET_TEST",
                method = "PUT",
                contentType = "image/jpeg",
                dateRfc1123 = ossDate,
                securityToken = "STOKEN_TEST",
                objectName = ossObject
            )
        )
    }

    // ────────────────────────── 阿里云 RPC 签名 ──────────────────────────

    /** 与 `compareFaceParams` 同构的一组参数（时间取 1700000000000 = 2023-11-14T22:13:20Z）。 */
    private fun sampleParams(): LinkedHashMap<String, String> {
        val p = LinkedHashMap<String, String>()
        p["AccessKeyId"] = "AKID_TEST"
        p["Action"] = "CompareFace"
        p["Format"] = "JSON"
        p["RegionId"] = "cn-shanghai"
        p["SignatureMethod"] = "HMAC-SHA1"
        p["SignatureNonce"] = "1700000000000-8f14e45fceea167a5a36dedd4bea2543"
        p["SignatureVersion"] = "1.0"
        p["Timestamp"] = "2023-11-14T22:13:20Z"
        p["Version"] = "2019-12-30"
        p["SecurityToken"] = "STOKEN_TEST"
        p["ImageURLA"] = "https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/a/face/run/aaa.jpg"
        p["ImageURLB"] = "https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/b/face/user/bbb.jpg"
        return p
    }

    @Test
    fun rpcSignature_matches_reference_hmac() {
        assertEquals(
            "aXyAR/igdx4X1FG1s/O0uStXxgk=",
            FaceSign.rpcSignature("POST", sampleParams(), "SECRET_TEST")
        )
    }

    @Test
    fun rpcSignature_ignores_its_own_signature_key() {
        val withSig = sampleParams()
        withSig["Signature"] = "不应该参与计算"
        assertEquals(
            FaceSign.rpcSignature("POST", sampleParams(), "SECRET_TEST"),
            FaceSign.rpcSignature("POST", withSig, "SECRET_TEST")
        )
    }

    @Test
    fun compareFaceParams_carries_timestamp_and_signature() {
        val p = FaceSign.compareFaceParams(
            akId = "AKID_TEST",
            akSecret = "SECRET_TEST",
            securityToken = "STOKEN_TEST",
            imageUrlA = "https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/a/face/run/aaa.jpg",
            imageUrlB = "https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/b/face/user/bbb.jpg",
            nonce = "1700000000000-8f14e45fceea167a5a36dedd4bea2543",
            atMs = 1700000000000L
        )
        assertEquals("2023-11-14T22:13:20Z", p["Timestamp"])
        assertEquals("2019-12-30", p["Version"])
        assertEquals("CompareFace", p["Action"])
        assertEquals("aXyAR/igdx4X1FG1s/O0uStXxgk=", p["Signature"])
    }

    @Test
    fun rpcFormBody_encodes_both_sides() {
        val body = FaceSign.rpcFormBody(linkedMapOf("Action" to "CompareFace", "ImageURLA" to "http://a/b c"))
        assertEquals("Action=CompareFace&ImageURLA=http%3A%2F%2Fa%2Fb%20c", body)
    }

    // ────────────────────────── 时间格式 ──────────────────────────

    @Test
    fun dateRfc1123_is_english_gmt() {
        assertEquals("Thu, 01 Jan 1970 00:00:00 GMT", FaceSign.dateRfc1123(0L))
    }

    @Test
    fun isoTimestamp_is_second_precision_utc() {
        assertEquals("1970-01-01T00:00:00Z", FaceSign.isoTimestamp(0L))
        assertEquals("2023-11-14T22:13:20Z", FaceSign.isoTimestamp(1700000000000L))
    }

    // ────────────────────────── 对象名 / 扩展名 / 类型识别 ──────────────────────────

    @Test
    fun objectName_trims_slashes_of_directory() {
        assertEquals(
            "dir1/dir2/face/run/abc.jpg",
            FaceSign.objectName("/dir1/dir2/", "abc", "image/jpeg")
        )
        assertEquals("face/run/abc.png", FaceSign.objectName("", "abc", "image/png"))
    }

    @Test
    fun objectUrl_falls_back_to_bucket_host() {
        assertEquals(
            "https://sd-campus-badge.oss-cn-hangzhou.aliyuncs.com/face/run/a.jpg",
            FaceSign.objectUrl("", "face/run/a.jpg")
        )
        assertEquals(
            "https://cdn.example.com/face/run/a.jpg",
            FaceSign.objectUrl("https://cdn.example.com/", "face/run/a.jpg")
        )
    }

    @Test
    fun extOf_falls_back_to_jpg() {
        assertEquals(".jpg", FaceSign.extOf("image/jpeg"))
        assertEquals(".png", FaceSign.extOf("image/png"))
        assertEquals(".webp", FaceSign.extOf("image/webp"))
        assertEquals(".jpg", FaceSign.extOf("application/octet-stream"))
    }

    @Test
    fun contentTypeOf_reads_magic_bytes() {
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(8)
        val png = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0
        )
        val webp = "RIFF".toByteArray() + byteArrayOf(0, 0, 0, 0) + "WEBP".toByteArray()
        assertEquals("image/jpeg", FaceSign.contentTypeOf(jpeg))
        assertEquals("image/png", FaceSign.contentTypeOf(png))
        assertEquals("image/webp", FaceSign.contentTypeOf(webp))
        assertEquals("", FaceSign.contentTypeOf("hello world!!".toByteArray()))
        assertEquals("", FaceSign.contentTypeOf(ByteArray(3)))
    }

    @Test
    fun md5Hex_is_lowercase_and_padded() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", FaceSign.md5Hex(ByteArray(0)))
        assertEquals("900150983cd24fb0d6963f7d28e17f72", FaceSign.md5Hex("abc"))
        assertEquals(FaceSign.md5Hex("abc"), FaceSign.md5Hex("abc".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun nonceOf_is_time_plus_url_digest() {
        val n = FaceSign.nonceOf(1700000000000L, "http://a", "http://b")
        assertTrue(n.startsWith("1700000000000-"))
        assertEquals("1700000000000-".length + 32, n.length)
    }

    // ────────────────────────── 阈值 / 计划 / 记录 ──────────────────────────

    @Test
    fun thresholdOf_defaults_to_50() {
        assertEquals(50, FaceSign.thresholdOf(0))
        assertEquals(50, FaceSign.thresholdOf(-3))
        assertEquals(75, FaceSign.thresholdOf(75))
    }

    @Test
    fun passed_is_inclusive_on_threshold() {
        assertTrue(FaceSign.passed(50.0, 50))
        assertTrue(FaceSign.passed(75.4, 75))
        assertFalse(FaceSign.passed(49.99, 50))
    }

    @Test
    fun plannedDistance_stays_inside_range() {
        val rnd = Random(42)
        repeat(200) {
            val d = FaceSign.plannedDistance(500, 1500, rnd)
            assertTrue("第 $d 米超出 500..1499", d in 500..1499)
        }
    }

    @Test
    fun plannedDistance_handles_bad_ranges() {
        val rnd = Random(1)
        // 写反了按顺序摆正
        assertTrue(FaceSign.plannedDistance(1500, 500, rnd) in 500..1499)
        // 上下界相等 / 负数：固定用下界，不抛
        assertEquals(800, FaceSign.plannedDistance(800, 800, rnd))
        assertEquals(0, FaceSign.plannedDistance(-5, -5, rnd))
    }

    @Test
    fun faceRecord_carries_every_field_the_server_checks() {
        val r = FaceSign.faceRecord(
            checkIndex = 1,
            randomDistance = 980,
            popTimeMs = 1700000000000L,
            checkDistanceM = 981,
            checkLng = 113.5640,
            checkLat = 34.8060,
            runFaceImg = "https://x/face/run/a.jpg",
            confidence = 99.5,
            requestId = "req-1"
        )
        assertEquals(1, r["checkIndex"])
        assertEquals(980, r["randomDistance"])
        assertEquals(1700000000000L, r["popTime"])
        assertEquals(981, r["checkDistance"])
        assertEquals(113.5640, r["checkLng"])
        assertEquals(34.8060, r["checkLat"])
        assertEquals("https://x/face/run/a.jpg", r["runFaceImg"])
        assertEquals(true, r["runFaceUpload"])
        assertEquals(99.5, r["confidence"])
        assertEquals(true, r["hasChecked"])
        assertEquals("req-1", r["faceRequestId"])
        assertEquals(true, r["finishFaceCheck"])
    }

    @Test
    fun faceRecord_without_upload_says_so() {
        val r = FaceSign.faceRecord(2, 500, 1L, 500, 0.0, 0.0, "", 0.0, "")
        assertEquals(false, r["runFaceUpload"])
        assertEquals(false, r["finishFaceCheck"])
        // 没有 RequestId 就**不写这个键**，不塞个空串进去冒充
        assertNull(r["faceRequestId"])
    }

    // ────────────────────────── 预检配置解析 ──────────────────────────

    @Test
    fun configOf_reads_auth_scene_and_checks() {
        val json = JSONObject(
            """
            {"data":{"faceAuth":true,"runScene":20,"similarityValue":75,"faceImg":"http://x/base.jpg",
             "faceModelType":1,
             "faceCheckConfigList":[{"lowerLimit":0,"upperLimit":1000},{"lowerLimit":1500,"upperLimit":1900}]}}
            """.trimIndent()
        )
        val c = SdFace.configOf(json)
        assertTrue(c.faceAuth)
        assertEquals(20, c.runScene)
        assertEquals(75, c.similarity)
        assertEquals("http://x/base.jpg", c.faceImg)
        assertEquals(1, c.faceModelType)
        assertEquals(2, c.checks.size)
        assertEquals(FaceCheckPoint(0, 1000), c.checks[0])
        assertEquals(FaceCheckPoint(1500, 1900), c.checks[1])
        assertTrue(c.required)
    }

    @Test
    fun configOf_without_faceAuth_means_not_required() {
        val c = SdFace.configOf(JSONObject("""{"data":{"faceEnabled":1,"runScene":20}}"""))
        assertFalse(c.faceAuth)
        assertFalse(c.required)
        assertEquals(50, c.similarity)
    }

    @Test
    fun configOf_non_sunshine_scene_is_not_required() {
        val c = SdFace.configOf(JSONObject("""{"faceAuth":true,"runScene":3}"""))
        assertTrue(c.faceAuth)
        assertFalse("活动跑等场景不进 faceCheckRecordList", c.required)
    }

    @Test
    fun configOf_null_is_safe() {
        val c = SdFace.configOf(null)
        assertFalse(c.faceAuth)
        assertFalse(c.required)
        assertTrue(c.checks.isEmpty())
    }

    @Test
    fun baseOf_reads_url_and_threshold() {
        val (url, th) = SdFace.baseOf(
            JSONObject("""{"data":{"faceImg":"http://x/base.jpg","similarityValue":75}}""")
        )
        assertEquals("http://x/base.jpg", url)
        assertEquals(75, th)
    }

    @Test
    fun baseOf_without_image_keeps_default_threshold() {
        val (url, th) = SdFace.baseOf(JSONObject("""{"data":{"faceImg":""}}"""))
        assertEquals("", url)
        assertEquals(FaceSign.DEFAULT_SIMILARITY, th)
    }

    // ────────────────────────── FacePlan ──────────────────────────

    @Test
    fun checksOrHalfway_falls_back_to_one_check() {
        val plan = FacePlan("http://x", ByteArray(4) { 1 }, "image/jpeg", 50, emptyList())
        val c = plan.checksOrHalfway(2000.0)
        assertEquals(1, c.size)
        assertEquals(0, c[0].lowerLimit)
        assertEquals(1000, c[0].upperLimit)
    }

    @Test
    fun checksOrHalfway_keeps_given_checks() {
        val plan = FacePlan(
            "http://x", ByteArray(4), "image/jpeg", 50,
            listOf(FaceCheckPoint(100, 200))
        )
        assertEquals(listOf(FaceCheckPoint(100, 200)), plan.checksOrHalfway(2000.0))
    }

    @Test
    fun facePlan_compares_bytes_by_content() {
        val a = FacePlan("http://x", byteArrayOf(1, 2, 3), "image/jpeg", 50, emptyList())
        val b = FacePlan("http://x", byteArrayOf(1, 2, 3), "image/jpeg", 50, emptyList())
        val c = FacePlan("http://x", byteArrayOf(1, 2, 4), "image/jpeg", 50, emptyList())
        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertFalse(a == c)
    }
}
