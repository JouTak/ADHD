package ru.joutak.adhd.config.map.meta.concrete

import org.bukkit.Material
import ru.joutak.adhd.config.map.meta.MapMeta

class GiftsMapMeta(
    val material: Material,
    val size: Int,
    val y: Int?,
) : MapMeta()
