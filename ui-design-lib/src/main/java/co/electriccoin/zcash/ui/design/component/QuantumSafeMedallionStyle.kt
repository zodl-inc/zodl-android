package co.electriccoin.zcash.ui.design.component

import androidx.annotation.RawRes
import co.electriccoin.zcash.ui.design.R

/** The moments of the Post Quantum move that show the medallion, each with its light and dark animation. */
enum class QuantumSafeMedallionStyle(
    @param:RawRes val light: Int,
    @param:RawRes val dark: Int,
    val heightDp: Int,
) {
    HERO(R.raw.quantum_safe_hero, R.raw.quantum_safe_hero_dark, HERO_HEIGHT_DP),
    MOVING(R.raw.quantum_safe_moving, R.raw.quantum_safe_moving_dark, MOVING_HEIGHT_DP),
    MOVED(R.raw.quantum_safe_moved, R.raw.quantum_safe_moved_dark, MOVED_HEIGHT_DP),
}

private const val HERO_HEIGHT_DP = 180
private const val MOVING_HEIGHT_DP = 232
private const val MOVED_HEIGHT_DP = 184
