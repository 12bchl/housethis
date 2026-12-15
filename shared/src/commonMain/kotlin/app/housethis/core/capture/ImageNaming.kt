package app.housethis.core.capture

/** Image names `<scope>_<order>`; order = 1 + largest order already used in the scope. */
object ImageNaming {
    fun next(existing: Iterable<String?>, scope: String): String {
        val pattern = Regex("^" + Regex.escape(scope) + "_(\\d+)$")
        val max = existing.mapNotNull { it?.let(pattern::find)?.groupValues?.get(1)?.toIntOrNull() }.maxOrNull() ?: 0
        return "${scope}_${max + 1}"
    }
}
