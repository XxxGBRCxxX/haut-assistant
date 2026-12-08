package com.haut.assistant.ai

import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient

/**
 * **AI 协议用的 HTTP 客户端（共享连接池）**（2026-12-02）。
 *
 * 以前 `AiChat` 里每个函数都 `OkHttpClient.Builder()...build()` —— 每发一条消息就新建一个客户端，
 * 连接池、TLS 会话、HTTP/2 全是新的，首字延迟里有一大截是重复握手。
 * 现在只建一个 base，其余按用途 `newBuilder()` 改超时（共享连接池与 dispatcher）。
 */
object AiHttp {

    val base: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .addInterceptor(com.haut.assistant.net.NetLogInterceptor("工大AI"))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .callTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .connectionPool(okhttp3.ConnectionPool(8, 5, TimeUnit.MINUTES))
            .build()
    }

    fun chat(): OkHttpClient = base

    fun json(): OkHttpClient = base.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    fun short(): OkHttpClient = base.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    fun upload(): OkHttpClient = base.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    fun withCookies(store: okhttp3.CookieJar?): OkHttpClient {
        val b = json()
        return if (store == null) b else b.newBuilder().cookieJar(store).build()
    }
}
