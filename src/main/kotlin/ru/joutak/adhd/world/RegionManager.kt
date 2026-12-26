package ru.joutak.adhd.world

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtIo
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.chunk.storage.RegionFile
import net.minecraft.world.level.chunk.storage.RegionStorageInfo
import ru.joutak.adhd.ADHDPlugin
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object RegionManager {

    private val executor: ExecutorService = Executors.newFixedThreadPool((Runtime.getRuntime().availableProcessors() - 2).coerceAtLeast(1))

    private val VOID_NAMES = setOf("minecraft:air", "minecraft:cave_air", "minecraft:void_air")

    fun copy(worldName: String, regionsFolder: File, arenaPointers: Map<Int, Int>) {
        val futures = arenaPointers.map { (regionZ, amount) ->
            CompletableFuture.runAsync({
                val source = File(regionsFolder, "r.0.$regionZ.mca")
                if (!source.isFile) {
                    ADHDPlugin.instance.logger.warning("Arena $regionZ in $worldName: missing source region ${source.name}")
                    return@runAsync
                }
                if (amount <= 1) return@runAsync

                val chunks = readRegion(source, regionZ, worldName)
                for (regionX in 1..<amount) {
                    val target = File(regionsFolder, "r.$regionX.$regionZ.mca")
                    copySingleRegion(target, worldName, chunks, regionX * 32)
                }
            }, executor)
        }

        CompletableFuture.allOf(*futures.toTypedArray()).join()
    }

    private fun copySingleRegion(
        target: File,
        worldName: String,
        chunks: Map<ChunkPos, CompoundTag>,
        shiftChunksX: Int,
    ) {
        Files.deleteIfExists(target.toPath())
        RegionFile(
            RegionStorageInfo(
                worldName,
                Level.OVERWORLD,
                "region"
            ),
            target.toPath(),
            target.parentFile.toPath(),
            true
        ).use { region ->
            for ((oldPos, oTag) in chunks) {
                val tag = oTag.copy()
                val newPos = ChunkPos(oldPos.x + shiftChunksX, oldPos.z)

                tag.putInt("xPos", newPos.x)
                tag.putInt("zPos", newPos.z)

                tag.getList("block_entities")
                    .ifPresent { list ->
                        for (i in list.indices) {
                            list.getCompound(i)
                                .ifPresent { be ->
                                    be.putInt(
                                        "x",
                                        be.getInt("x").orElseThrow() +
                                                shiftChunksX * 16
                                    )
                                }
                        }
                    }

                region.getChunkDataOutputStream(newPos).use { out ->
                    NbtIo.write(tag, out)
                }
            }
        }
    }

    private fun readRegion(source: File, regionZ: Int, worldName: String): Map<ChunkPos, CompoundTag> {
        val chunks = mutableMapOf<ChunkPos, CompoundTag>()

        RegionFile(
            RegionStorageInfo(
                worldName,
                Level.OVERWORLD,
                "region"
            ),
            source.toPath(),
            source.parentFile.toPath(),
            true
        ).use { region ->
            for (x in 0 until 32) {
                for (z in 0 until 32) {
                    val pos = ChunkPos(x, regionZ * 32 + z)

                    val tag = region.getChunkDataInputStream(pos)?.use { NbtIo.read(it) } ?: continue

                    if (!isEmptyChunk(tag)) {
                        chunks[pos] = tag
                    }
                }
            }
        }

        return chunks
    }

    private fun isEmptyChunk(chunk: CompoundTag): Boolean {
        val bEs = chunk.getList("block_entities").orElse(null)

        if (bEs != null) {
            if (!bEs.isEmpty) {
                return false
            }
        }

        for (i in chunk.getList("sections").stream()) {
            for (j in i.stream()) {
                val section = j.asCompound().orElse(null) ?: continue

                val palette = section.getCompound("block_states").orElse(null)?.getList("palette")?.orElse(null) ?: continue

                for (bTag in palette.stream()) {
                    val block = bTag.asCompound().orElse(null) ?: continue

                    val name = block.getString("Name").orElse(null) ?: continue

                    if (name !in VOID_NAMES) {
                        return false
                    }
                }
            }
        }

        return true
    }
}
