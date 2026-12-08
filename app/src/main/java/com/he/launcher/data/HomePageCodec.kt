package com.he.launcher.data

import org.json.JSONArray
import org.json.JSONObject

/** 主屏布局的 JSON 编解码：本地存储与 WebDAV 同步共用，保证两端格式一致。 */
object HomePageCodec {

    fun encode(page: List<HomeItem?>): JSONArray {
        val slots = JSONArray()
        page.take(DesktopGrid.SLOT_COUNT).forEach { item ->
            slots.put(item?.toJson() ?: JSONObject.NULL)
        }
        return slots
    }

    fun decode(slots: JSONArray?): List<HomeItem?> {
        if (slots == null) return DesktopGrid.emptyPage()
        return List(DesktopGrid.SLOT_COUNT) { i -> slots.optJSONObject(i)?.let(::decodeItem) }
    }

    private fun HomeItem.toJson(): JSONObject = when (this) {
        is HomeItem.Shortcut -> app.toJson().put("t", "s")
        is HomeItem.Folder -> JSONObject()
            .put("t", "f")
            .put("id", id)
            .put("name", name)
            .put("children", JSONArray().apply { children.forEach { put(it.toJson()) } })
    }

    private fun AppEntry.toJson(): JSONObject = JSONObject()
        .put("pkg", packageName)
        .put("cls", className)
        .put("label", label)

    private fun decodeItem(o: JSONObject): HomeItem? = when (o.optString("t")) {
        "s" -> decodeApp(o)?.let(HomeItem::Shortcut)
        "f" -> {
            val id = o.optString("id").takeIf { it.isNotBlank() }
            val children = mutableListOf<AppEntry>()
            o.optJSONArray("children")?.let { arr ->
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { decodeApp(it)?.let(children::add) }
                }
            }
            when {
                id == null -> null
                children.isEmpty() -> null
                else -> HomeItem.Folder(id, o.optString("name").ifBlank { "文件夹" }, children)
            }
        }
        else -> null
    }

    private fun decodeApp(o: JSONObject?): AppEntry? {
        if (o == null) return null
        val pkg = o.optString("pkg").takeIf { it.isNotBlank() } ?: return null
        val cls = o.optString("cls").takeIf { it.isNotBlank() } ?: return null
        return AppEntry(pkg, cls, o.optString("label").ifBlank { pkg })
    }
}
