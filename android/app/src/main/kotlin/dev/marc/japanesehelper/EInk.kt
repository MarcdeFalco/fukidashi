package dev.marc.japanesehelper

import android.os.Build

/**
 * Liseuses e-ink Onyx Boox : affichage sans couleurs ni animations (chaque image
 * intermédiaire d'une animation redessine l'écran, lentement et avec de la rémanence).
 */
object EInk {
    val isEInk: Boolean = Build.MANUFACTURER.equals("ONYX", ignoreCase = true)
}
