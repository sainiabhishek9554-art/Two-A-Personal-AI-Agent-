package com.Two.assistant.persona

import androidx.annotation.DrawableRes
import com.example.R

data class PersonaItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val personalityName: String,
    @DrawableRes val drawableRes: Int
)

object PersonaAssets {
    val ALL_PERSONAS: List<PersonaItem> = listOf(
        PersonaItem("two_pearl", "Pearl (Default)", "Balanced, perceptive & dependable companion", "NORMAL", R.drawable.pearl_network),
        PersonaItem("two_gf_riya", "Riya (GF Mode)", "Real GF emotion, care, loyalty, own feelings & cute jealousy", "GF_MODE", R.drawable.energy_3d),
        PersonaItem("two_archer", "Archer 3D", "Sharp wit, playful banter & clever humor", "FUNNY", R.drawable.archer_3d),
        PersonaItem("two_energy", "Energy Core", "Warm best-friend energy, upbeat & encouraging", "FRIENDLY", R.drawable.energy_3d),
        PersonaItem("two_cosmic", "Cosmic Orb", "Principal engineer — architecture, code & systems", "DEVELOPER", R.drawable.orb_k),
        PersonaItem("two_galaxy", "Galaxy", "Executive precision, structured & business-ready", "PROFESSIONAL", R.drawable.galaxy_orb),
        PersonaItem("two_companion", "Companion", "Deeply empathetic confidant & mindful listener", "COMPANION", R.drawable.pearl_network)
    )

    fun getPersona(id: String): PersonaItem {
        return ALL_PERSONAS.firstOrNull { it.id == id } ?: ALL_PERSONAS.first()
    }

    @DrawableRes
    fun getDrawableForPersona(id: String): Int {
        return getPersona(id).drawableRes
    }
}
