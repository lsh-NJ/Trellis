package dev.trellis.app.desktop

import androidx.compose.ui.graphics.Color
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
private data class PlanColors(val version: Int = 1, val colors: Map<String, String> = emptyMap())

internal class PlanColorCatalog(private val file: File) {
    private val palette = listOf("#194350", "#2F6B75", "#4F726B", "#9DBEB8", "#FF8882", "#E06B63", "#FFC2B4", "#B38B5E")
    private var colors = read()

    @Synchronized
    fun colorOf(planId: String?, activeIds: List<String>): Color {
        if (planId == null) return Color(0xFF6B7280)
        val color = colors[planId]?.takeIf { it in palette } ?: run {
            if (planId !in activeIds) return Color(0xFF6B7280)
            val next = palette.minBy { candidate -> activeIds.count { colors[it] == candidate } }
            colors = colors + (planId to next)
            save()
            next
        }
        return Color(("FF" + color.removePrefix("#")).toLong(16).toInt())
    }

    @Synchronized
    fun reload() {
        colors = read()
    }

    private fun read(): Map<String, String> = runCatching {
        if (!file.isFile) emptyMap() else Json.decodeFromString<PlanColors>(file.readText()).colors
    }.getOrDefault(emptyMap())

    private fun save() {
        runCatching {
            val parent = file.parentFile ?: return@runCatching
            parent.mkdirs()
            val temp = Files.createTempFile(parent.toPath(), "colors-", ".tmp")
            try {
                Files.write(temp, Json.encodeToString(PlanColors.serializer(), PlanColors(colors = colors)).toByteArray(Charsets.UTF_8))
                Files.move(temp, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } finally {
                Files.deleteIfExists(temp)
            }
        }
    }
}
