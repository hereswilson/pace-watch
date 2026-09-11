package dev.wilson.pacewatch.contracts

data class MusicState(
    val access: Boolean = false,
    val player: String = "",
    val title: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val canToggle: Boolean = false,
    val canPrevious: Boolean = false,
    val canNext: Boolean = false,
    val message: String = "",
)

enum class MusicAction {
    TOGGLE,
    PREVIOUS,
    NEXT,
    ACCESS,
    OPEN_PLAYER,
    SPOTIFY,
    YOUTUBE_MUSIC,
}
