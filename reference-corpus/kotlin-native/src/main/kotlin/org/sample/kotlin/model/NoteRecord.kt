package org.sample.kotlin.model

interface Identifiable {
    val id: String
    fun summary(): String
}

open class BaseRecord(override val id: String) : Identifiable {
    override fun summary(): String = "Record($id)"
}

data class NoteRecord(
    val recordId: String,
    val title: String,
    val tags: List<String> = emptyList()
) : BaseRecord(recordId) {
    override fun summary(): String = "$title [${tags.joinToString()}]"
}
