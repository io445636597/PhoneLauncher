package com.he.launcher.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

sealed interface SyncOutcome {
    data class Success(val message: String, val downloaded: Boolean) : SyncOutcome
    data class Failure(val message: String) : SyncOutcome
}

/**
 * 基础数据同步引擎（WebDAV 单文件快照）。
 *
 * 同步内容：主屏布局 + 自动同步偏好（不含 WebDAV 账号密码）。
 * 冲突策略：按 updatedAt 时间戳「新者胜」，避免覆盖另一台设备更新的数据。
 */
class SyncEngine(
    private val store: LocalStore,
    private val client: WebDavClient = WebDavClient(),
) {

    suspend fun testConnection(config: WebDavConfig): Result<Unit> =
        if (!config.isConfigured()) {
            Result.failure(WebDavException("请先填写服务器地址"))
        } else {
            client.testConnection(config)
        }

    suspend fun sync(): SyncOutcome = withContext(Dispatchers.IO) {
        val config = store.webdav
        if (!config.isConfigured()) {
            return@withContext SyncOutcome.Failure("请先填写 WebDAV 服务器地址")
        }
        try {
            val remoteRaw = client.download(config)
            val localAt = store.dataUpdatedAt

            if (remoteRaw == null) {
                val now = if (localAt > 0) localAt else System.currentTimeMillis()
                client.upload(config, buildDocument(now).toString(2))
                store.dataUpdatedAt = now
                store.lastSyncAt = System.currentTimeMillis()
                SyncOutcome.Success("已完成首次上传", downloaded = false)
            } else {
                val remote = parseDocument(remoteRaw)
                when {
                    remote == null -> {
                        // 远端文件损坏：用本机数据覆盖，避免同步流程卡死
                        val now = System.currentTimeMillis()
                        client.upload(config, buildDocument(now).toString(2))
                        store.dataUpdatedAt = now
                        store.lastSyncAt = now
                        SyncOutcome.Success("云端文件无法解析，已用本机数据覆盖", downloaded = false)
                    }

                    remote.updatedAt > localAt -> {
                        applyRemote(remote)
                        store.lastSyncAt = System.currentTimeMillis()
                        SyncOutcome.Success("已从云端恢复最新数据", downloaded = true)
                    }

                    localAt > remote.updatedAt -> {
                        client.upload(config, buildDocument(localAt).toString(2))
                        store.lastSyncAt = System.currentTimeMillis()
                        SyncOutcome.Success("本机数据已上传", downloaded = false)
                    }

                    else -> {
                        store.lastSyncAt = System.currentTimeMillis()
                        SyncOutcome.Success("已是最新，无需同步", downloaded = false)
                    }
                }
            }
        } catch (e: WebDavException) {
            SyncOutcome.Failure(e.message ?: "同步失败")
        } catch (e: IOException) {
            SyncOutcome.Failure("网络错误：${e.message ?: "无法连接服务器"}")
        }
    }

    private fun buildDocument(updatedAt: Long): JSONObject {
        val homePage = store.savedHomePage() ?: DesktopGrid.emptyPage()
        return JSONObject()
            .put("schema", SCHEMA_VERSION)
            .put("deviceId", store.deviceId)
            .put("updatedAt", updatedAt)
            .put("autoSyncEnabled", store.autoSyncEnabled)
            .put("intervalMinutes", store.syncIntervalMinutes)
            .put("homePage", HomePageCodec.encode(homePage))
    }

    private fun parseDocument(raw: String): RemoteDocument? = runCatching {
        val o = JSONObject(raw)
        RemoteDocument(
            updatedAt = o.optLong("updatedAt"),
            autoSyncEnabled = o.optBoolean("autoSyncEnabled", false),
            intervalMinutes = o.optInt("intervalMinutes", 30),
            // 旧版云端文件没有 homePage，保持本机布局不变
            homePage = o.optJSONArray("homePage")?.let(HomePageCodec::decode),
        )
    }.getOrNull()

    private fun applyRemote(doc: RemoteDocument) {
        doc.homePage?.let { store.saveHomePage(it) }
        store.autoSyncEnabled = doc.autoSyncEnabled
        store.syncIntervalMinutes = doc.intervalMinutes.coerceIn(5, 24 * 60)
        store.dataUpdatedAt = doc.updatedAt
    }

    private data class RemoteDocument(
        val updatedAt: Long,
        val autoSyncEnabled: Boolean,
        val intervalMinutes: Int,
        val homePage: List<HomeItem?>?,
    )

    private companion object {
        const val SCHEMA_VERSION = 2
    }
}
