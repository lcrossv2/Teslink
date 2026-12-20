package com.teslahub.app

/** Stable keys are independent of labels so existing installations survive future copy changes. */
enum class VehiclePaint(val key: String, val label: String, val swatch: Int) {
    STEALTH_GREY("stealth_grey", "Stealth Grey", 0xFF515157.toInt()),
    PEARL_WHITE("pearl_white", "Pearl White Multi-Coat", 0xFFF0F0EE.toInt()),
    DIAMOND_BLACK("diamond_black", "Diamond Black", 0xFF151517.toInt()),
    MARINE_BLUE("marine_blue", "Marine Blue", 0xFF1F3D68.toInt()),
    QUICKSILVER("quicksilver", "Quicksilver", 0xFFB6BAC1.toInt()),
    ULTRA_RED("ultra_red", "Ultra Red", 0xFFA9081B.toInt());

    val asset: String get() = "vehicles/$key.jpg"

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: STEALTH_GREY
    }
}
