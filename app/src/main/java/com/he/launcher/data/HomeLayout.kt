package com.he.launcher.data

/** 桌面网格规格：4 列 × 5 行，每屏 20 个位置。 */
object DesktopGrid {
    const val COLS = 4
    const val ROWS = 5
    const val SLOT_COUNT = COLS * ROWS

    fun emptyPage(): List<HomeItem?> = List(SLOT_COUNT) { null }
}

/** 桌面上的一个元素：应用快捷方式或文件夹。 */
sealed interface HomeItem {
    val key: String

    data class Shortcut(val app: AppEntry) : HomeItem {
        override val key: String get() = "s:${app.key}"
    }

    data class Folder(
        val id: String,
        val name: String,
        val children: List<AppEntry>,
    ) : HomeItem {
        override val key: String get() = "f:$id"
    }
}
