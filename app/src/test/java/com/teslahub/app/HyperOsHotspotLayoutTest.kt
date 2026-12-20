package com.teslahub.app

import org.junit.Assert.*
import org.junit.Test

class HyperOsHotspotLayoutTest {
    private val settings = "com.android.settings"
    private val switchClass = "android.widget.Switch"
    private val textClass = "android.widget.TextView"
    private class Node(var info: HyperOsHotspotLayout.Info) {
        var parent: Node? = null
        val children = mutableListOf<Node>()
        fun add(child: Node): Node { child.parent = this; children.add(child); return child }
        fun all(): List<Node> = listOf(this) + children.flatMap { it.all() }
    }
    private val access = object : HyperOsHotspotLayout.Access<Node> {
        override fun info(node: Node) = node.info
        override fun parent(node: Node) = node.parent
        override fun findById(node: Node, id: String) = node.all().filter { it.info.id == id }
    }
    private fun node(id: String? = null, cls: String = "android.view.ViewGroup", text: String? = null,
                     clickable: Boolean = false, checkable: Boolean = false, checked: Boolean = false,
                     enabled: Boolean = true, pkg: String = settings) = Node(
        HyperOsHotspotLayout.Info(pkg, id, cls, text, enabled, clickable, checkable, checked)
    )
    private data class Fixture(val root: Node, val header: Node, val list: Node, val row: Node, val title: Node,
                               val main: Node, val configure: Node, val other: Node)
    private fun fixture(on: Boolean = true): Fixture {
        val root = node(cls = "android.widget.FrameLayout")
        val header = root.add(node("$settings:id/action_bar_title_expand", textClass, "Ponto de Acesso Móvel"))
        val list = root.add(node("$settings:id/recycler_view", "androidx.recyclerview.widget.RecyclerView"))
        val row = list.add(node(cls = switchClass, clickable = true, checkable = true, checked = on))
        val title = row.add(node("android:id/title", textClass, "Ponto de Acesso Móvel"))
        val main = row.add(node("android:id/widget_frame")).add(node("android:id/checkbox", switchClass,
            clickable = true, checkable = true, checked = on))
        val configure = list.add(node(clickable = true)).add(node("android:id/title", textClass, "Configurar Ponto de Acesso Móvel"))
        val otherRow = list.add(node(cls = switchClass, clickable = true, checkable = true, checked = !on))
        otherRow.add(node("android:id/title", textClass, "Desligar P.A. móvel automaticamente"))
        val other = otherRow.add(node("android:id/widget_frame")).add(node("android:id/checkbox", switchClass,
            clickable = true, checkable = true, checked = !on))
        return Fixture(root, header, list, row, title, main, configure, other)
    }
    private fun find(f: Fixture, maker: String = "Xiaomi") = HyperOsHotspotLayout.find(f.root, maker, access)

    @Test fun selectsOnlyMainRowAndReadsBothStates() {
        for (on in listOf(true, false)) {
            val f = fixture(on)
            val match = find(f) ?: error("expected the main hotspot switch")
            assertSame(f.row, match.row)
            assertEquals(on, match.checked)
        }
    }
    @Test fun rejectsWrongManufacturerOrPackage() {
        val f = fixture()
        assertNull(find(f, "OPPO"))
        f.root.info = f.root.info.copy(packageName = "com.android.systemui")
        assertNull(find(f))
    }
    @Test fun requiresExactPageHeaderAndConfigureMarker() {
        val f = fixture()
        f.header.info = f.header.info.copy(text = "Definições")
        assertNull(find(f))
        f.header.info = f.header.info.copy(text = "Ponto de Acesso Móvel")
        f.configure.info = f.configure.info.copy(text = "Configurar")
        assertNull(find(f))
    }
    @Test fun rejectsOtherSwitchEvenIfItSharesCheckboxId() {
        val f = fixture()
        f.title.info = f.title.info.copy(text = "Desligar P.A. móvel automaticamente")
        assertNull(find(f))
    }
    @Test fun missingOrDuplicateMainSwitchFailsClosed() {
        val f = fixture()
        f.main.info = f.main.info.copy(id = "android:id/some_other_switch")
        assertNull(find(f))
        f.main.info = f.main.info.copy(id = "android:id/checkbox")
        f.row.add(node("android:id/checkbox", switchClass, clickable = true, checkable = true, checked = true))
        assertNull(find(f))
    }
    @Test fun rejectsAmbiguousMainLabel() {
        val f = fixture()
        f.list.add(node("android:id/title", textClass, "Ponto de Acesso Móvel"))
        assertNull(find(f))
    }
    @Test fun requiresCorrectListAndClickableEnabledCheckableRow() {
        val f = fixture()
        f.list.info = f.list.info.copy(id = "android:id/list")
        assertNull(find(f))
        f.list.info = f.list.info.copy(id = "$settings:id/recycler_view")
        val original = f.row.info
        for (wrong in listOf(original.copy(clickable = false), original.copy(enabled = false), original.copy(checkable = false), original.copy(className = "android.view.ViewGroup"))) {
            f.row.info = wrong
            assertNull(find(f))
        }
    }
    @Test fun rejectsDisabledOrInconsistentCheckboxState() {
        val f = fixture()
        val original = f.main.info
        for (wrong in listOf(original.copy(enabled = false), original.copy(checkable = false), original.copy(clickable = false), original.copy(checked = false), original.copy(packageName = "com.other"))) {
            f.main.info = wrong
            assertNull(find(f))
        }
    }
}
