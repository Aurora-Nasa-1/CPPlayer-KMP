package cp.player.app.ui.theme

enum class FluidBackgroundStyle(internal val preference: String) {
    CLASSIC("classic"),
    FROSTED_COVER("frosted_cover");

    companion object {
        internal fun fromPreference(value: String?): FluidBackgroundStyle =
            entries.firstOrNull { it.preference == value } ?: CLASSIC
    }
}
