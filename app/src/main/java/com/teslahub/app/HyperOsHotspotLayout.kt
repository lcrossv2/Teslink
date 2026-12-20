package com.teslahub.app

/** Matches only the Portuguese Xiaomi HyperOS hotspot page and its main switch row.
 * Unknown layouts remain manual. A generic adapter keeps the matcher JVM-testable.
 */
internal object HyperOsHotspotLayout {
    private const val SETTINGS = "com.android.settings"
    private const val HEADER_ID = "$SETTINGS:id/action_bar_title_expand"
    private const val LIST_ID = "$SETTINGS:id/recycler_view"
    private const val TITLE_ID = "android:id/title"
    private const val CHECKBOX_ID = "android:id/checkbox"
    private const val SWITCH = "android.widget.Switch"
    private const val TEXT_VIEW = "android.widget.TextView"
    private const val HOTSPOT = "Ponto de Acesso Móvel"
    private const val CONFIGURE = "Configurar Ponto de Acesso Móvel"

    data class Info(
        val packageName: String?, val id: String?, val className: String?, val text: String?,
        val enabled: Boolean, val clickable: Boolean, val checkable: Boolean, val checked: Boolean
    )

    interface Access<N : Any> {
        fun info(node: N): Info
        fun parent(node: N): N?
        fun findById(node: N, id: String): List<N>
    }

    data class Match<N : Any>(val row: N, val checked: Boolean)

    fun <N : Any> find(root: N, manufacturer: String, access: Access<N>): Match<N>? {
        if (!manufacturer.equals("Xiaomi", ignoreCase = true) || access.info(root).packageName != SETTINGS) return null
        fun label(node: N, id: String, text: String): Boolean = access.info(node).let {
            it.packageName == SETTINGS && it.id == id && it.className == TEXT_VIEW && it.enabled && it.text == text
        }
        val header = access.findById(root, HEADER_ID).singleOrNull() ?: return null
        if (!label(header, HEADER_ID, HOTSPOT)) return null
        val list = access.findById(root, LIST_ID).singleOrNull() ?: return null
        val listInfo = access.info(list)
        if (listInfo.packageName != SETTINGS || listInfo.id != LIST_ID ||
            listInfo.className != "androidx.recyclerview.widget.RecyclerView") return null
        val titles = access.findById(list, TITLE_ID)
        if (titles.singleOrNull { label(it, TITLE_ID, CONFIGURE) } == null) return null
        val title = titles.singleOrNull { label(it, TITLE_ID, HOTSPOT) } ?: return null
        // The title must be a direct child of the clickable switch row inside the verified list.
        val row = access.parent(title) ?: return null
        val parentInfo = access.parent(row)?.let(access::info) ?: return null
        if (parentInfo.packageName != SETTINGS || parentInfo.id != LIST_ID ||
            parentInfo.className != listInfo.className) return null
        val rowInfo = access.info(row)
        if (rowInfo.packageName != SETTINGS || rowInfo.className != SWITCH ||
            !rowInfo.enabled || !rowInfo.clickable || !rowInfo.checkable) return null
        // Several other switches use the same checkbox ID; only search within this exact row.
        val target = access.findById(row, CHECKBOX_ID).singleOrNull() ?: return null
        val targetInfo = access.info(target)
        if (targetInfo.packageName != SETTINGS || targetInfo.id != CHECKBOX_ID || targetInfo.className != SWITCH ||
            !targetInfo.enabled || !targetInfo.clickable || !targetInfo.checkable || targetInfo.checked != rowInfo.checked) return null
        return Match(row, targetInfo.checked)
    }
}
