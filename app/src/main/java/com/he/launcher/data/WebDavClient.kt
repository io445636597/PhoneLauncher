package com.he.launcher.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

class WebDavException(message: String) : Exception(message)

/**
 * 最小 WebDAV 客户端：测试连接、读取、写入、自动创建远程目录。
 * 只用到 PROPFIND / MKCOL / GET / PUT，主流 WebDAV 服务（坚果云、Nextcloud、群晖）均支持。
 */
class WebDavClient(private val client: OkHttpClient = defaultClient()) {

    suspend fun testConnection(config: WebDavConfig): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val request = authorized(config, collectionUrl(config.serverUrl))
                .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML))
                .header("Depth", "0")
                .build()
            client.newCall(request).execute().use { resp ->
                when {
                    resp.isSuccessful || resp.code == 207 -> Unit
                    resp.code == 401 -> throw WebDavException("认证失败：用户名或密码不正确")
                    resp.code == 403 -> throw WebDavException("无权限访问该地址（HTTP 403）")
                    resp.code == 404 -> throw WebDavException("地址不存在（HTTP 404），请检查服务器地址")
                    // 个别服务不允许对根目录 PROPFIND，但读写仍可能可用
                    resp.code == 405 -> Unit
                    else -> throw WebDavException("连接失败：HTTP ${resp.code}")
                }
            }
        }
    }

    /** 返回 null 表示远端文件不存在。 */
    suspend fun download(config: WebDavConfig): String? = withContext(Dispatchers.IO) {
        val request = authorized(config, fileUrl(config.serverUrl, config.remotePath)).get().build()
        client.newCall(request).execute().use { resp ->
            when {
                resp.isSuccessful -> resp.body?.string() ?: throw WebDavException("服务器返回了空内容")
                // 有的服务（如坚果云）在父目录不存在时对 GET 返回 409，等同文件不存在
                resp.code == 404 || resp.code == 409 -> null
                resp.code == 401 -> throw WebDavException("认证失败：用户名或密码不正确")
                resp.code == 403 -> throw WebDavException("无权限读取同步文件（HTTP 403）")
                else -> throw WebDavException("下载失败：HTTP ${resp.code}")
            }
        }
    }

    suspend fun upload(config: WebDavConfig, content: String) = withContext(Dispatchers.IO) {
        ensureCollections(config)
        val request = authorized(config, fileUrl(config.serverUrl, config.remotePath))
            .put(content.toRequestBody(JSON))
            .build()
        client.newCall(request).execute().use { resp ->
            when {
                resp.isSuccessful -> Unit
                resp.code == 401 -> throw WebDavException("认证失败：用户名或密码不正确")
                resp.code == 403 -> throw WebDavException("无权限写入（HTTP 403）")
                resp.code == 404 -> throw WebDavException("远程目录不存在（HTTP 404）")
                else -> throw WebDavException("上传失败：HTTP ${resp.code}")
            }
        }
    }

    /** 逐级创建远程目录；已存在（405）视为成功。 */
    private fun ensureCollections(config: WebDavConfig) {
        val dirs = config.remotePath.split('/').filter { it.isNotBlank() }.dropLast(1)
        var path = ""
        for (dir in dirs) {
            path = "$path/$dir"
            val request = authorized(config, fileUrl(config.serverUrl, path))
                .method("MKCOL", ByteArray(0).toRequestBody(null))
                .build()
            client.newCall(request).execute().use { resp ->
                if (resp.code == 401) throw WebDavException("认证失败：用户名或密码不正确")
                // 405=已存在，403/409 等交给后续 PUT 报出更准确的错误
            }
        }
    }

    private fun authorized(config: WebDavConfig, url: HttpUrl): Request.Builder {
        val builder = Request.Builder().url(url)
        if (config.username.isNotBlank()) {
            builder.header(
                "Authorization",
                Credentials.basic(config.username, config.password, Charsets.UTF_8),
            )
        }
        return builder
    }

    private fun collectionUrl(serverUrl: String): HttpUrl {
        val base = parseBase(serverUrl)
        // 补上结尾斜杠，保证 PROPFIND 作用在目录本身
        return base.newBuilder().addPathSegment("").build()
    }

    private fun fileUrl(serverUrl: String, remotePath: String): HttpUrl {
        val builder = parseBase(serverUrl).newBuilder()
        remotePath.split('/').filter { it.isNotBlank() }.forEach { builder.addPathSegment(it) }
        return builder.build()
    }

    private fun parseBase(serverUrl: String): HttpUrl {
        val trimmed = serverUrl.trim()
        if (trimmed.isEmpty()) throw WebDavException("请先填写服务器地址")
        return trimmed.toHttpUrlOrNull()
            ?: throw WebDavException("服务器地址无效，需以 http:// 或 https:// 开头")
    }

    companion object {
        private val XML = "application/xml; charset=utf-8".toMediaType()
        private val JSON = "application/json; charset=utf-8".toMediaType()

        private const val PROPFIND_BODY =
            """<?xml version="1.0" encoding="utf-8"?>
               <d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/></d:prop></d:propfind>"""

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
