package com.teslahub.app

/** Small-screen and font-scale breakpoints; pure so they can be regression-tested without Android. */
internal data class PremiumLayout(val widthDp: Int, val fontScale: Float) {
    val inlineQuickActions get() = widthDp >= 350 && fontScale <= 1.15f
    val overlaidVehicle get() = inlineQuickActions
    val paintColumns get() = if (widthDp >= 360 && fontScale <= 1.3f) 6 else 3
}

/** Bluetooth names can include the model, which is already displayed under the name. */
internal fun vehicleDisplayName(savedName: String?): String {
    val name = savedName?.trim().orEmpty()
    if (name.isEmpty()) return "Gervásio"
    val modelPrefix = "Tesla Model 3 "
    val nickname = if (name.startsWith(modelPrefix, ignoreCase = true)) name.drop(modelPrefix.length).trim() else name
    return nickname.ifEmpty { name }
}
