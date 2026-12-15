package app.housethis.core.tagging

import kotlinx.serialization.Serializable

const val GLOBAL_SCOPE = "global"

@Serializable
data class Tag(val id: String, val name: String, val scope: String = GLOBAL_SCOPE)

/** All tags, persisted as one `tags.json` next to the captures. */
@Serializable
data class TagLibrary(
    val schemaVersion: Int = SCHEMA_VERSION,
    val tags: List<Tag> = emptyList(),
) {
    fun inScope(scope: String): List<Tag> = tags.filter { it.scope == scope }

    fun byId(id: String): Tag? = tags.firstOrNull { it.id == id }

    fun findByName(name: String, scope: String): Tag? =
        tags.firstOrNull { it.scope == scope && it.name.equals(name.trim(), ignoreCase = true) }

    /** `P<n>`, n = 1 + largest n already used in [scope]. */
    fun nextAutoName(scope: String): String {
        val max = inScope(scope).mapNotNull { AUTO_NAME.find(it.name)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return "P${max + 1}"
    }

    fun withTag(tag: Tag): TagLibrary = copy(tags = tags.filterNot { it.id == tag.id } + tag)

    companion object {
        const val SCHEMA_VERSION = 1
        private val AUTO_NAME = Regex("^P(\\d+)$")
    }
}
