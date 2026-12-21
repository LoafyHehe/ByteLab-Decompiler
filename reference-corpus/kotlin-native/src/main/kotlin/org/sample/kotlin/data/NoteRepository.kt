package org.sample.kotlin.data

import kotlinx.coroutines.delay
import org.sample.kotlin.model.NoteRecord

fun NoteRecord.shortLabel(): String = "${title.take(12)}#${id.take(4)}"

class NoteRepository {
    suspend fun fetchSample(): List<NoteRecord> {
        delay(5L)
        return listOf(NoteRecord("n1", "ByteLab Fixture", listOf("kotlin", "coroutines")))
    }
}
