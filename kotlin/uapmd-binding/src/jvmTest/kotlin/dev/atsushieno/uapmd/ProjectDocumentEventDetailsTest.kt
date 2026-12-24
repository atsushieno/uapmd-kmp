package dev.atsushieno.uapmd

import com.sun.jna.Memory
import com.sun.jna.Native
import dev.atsushieno.uapmd.jna.UapmdProjectDocumentEvent
import dev.atsushieno.uapmd.jna.UapmdProjectDocumentEventDetail
import kotlin.test.Test
import kotlin.test.assertEquals

/** uapmd itself sends only numbers and strings so far, so the other types are covered here. */
class ProjectDocumentEventDetailsTest {
    @Test
    fun everyValueTypeKeepsItsType() {
        val items = listOf("a\nb", "c").map { text -> Memory(text.length + 1L).apply { setString(0, text) } }
        val list = Memory(Native.POINTER_SIZE * 2L)
        items.forEachIndexed { index, item -> list.setPointer(Native.POINTER_SIZE * index.toLong(), item) }

        val details = UapmdProjectDocumentEventDetail().toArray(5).map { it as UapmdProjectDocumentEventDetail }
        fun set(index: Int, key: String, type: Int, setValue: UapmdProjectDocumentEventDetail.() -> Unit) {
            val detail = details[index]
            detail.key = key
            detail.type = type
            detail.setValue()
            detail.write()
        }
        set(0, "bool", ProjectDocumentEventValueType.Bool) { bool_value = 1 }
        set(1, "int64", ProjectDocumentEventValueType.Int64) { int64_value = -5_000_000_001L }
        set(2, "double", ProjectDocumentEventValueType.Double) { double_value = 0.25 }
        set(3, "string", ProjectDocumentEventValueType.String) { string_value = "x\ny" }
        set(4, "list", ProjectDocumentEventValueType.StringList) {
            string_list_count = 2
            string_list_value = list
        }

        val event = UapmdProjectDocumentEvent()
        event.detail_count = 5
        event.details = details[0].pointer
        val expected = mapOf<String, Any>("bool" to true, "int64" to -5_000_000_001L, "double" to 0.25,
            "string" to "x\ny", "list" to listOf("a\nb", "c"))
        assertEquals(expected, event.toKotlin().details)
    }
}
