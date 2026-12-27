package com.joshuajhill.googlehealthlogger

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QueryHistoryFilterTest {

    private fun sampleItem(name: String) = NutritionItem(
        name = name,
        quantity = "1",
        unit = "serving",
        calories = "200",
        protein = "10",
        carbs = "20",
        fat = "5",
        fiber = "2",
    )

    private val history = listOf(
        QueryHistoryItem(
            id = "1",
            promptText = "Chipotle lunch bowl",
            imageUris = emptyList(),
            items = listOf(sampleItem("Grilled Chicken"), sampleItem("Brown Rice")),
        ),
        QueryHistoryItem(
            id = "2",
            promptText = "",
            imageUris = listOf("content://photo/1"),
            items = listOf(sampleItem("Greek Yogurt"), sampleItem("Blueberries")),
        ),
        QueryHistoryItem(
            id = "3",
            promptText = "Morning espresso",
            imageUris = emptyList(),
            items = emptyList(),
        ),
    )

    @Test
    fun blankQuery_returnsAllEntries() {
        assertEquals(history, filterQueryHistory(history, ""))
        assertEquals(history, filterQueryHistory(history, "   "))
    }

    @Test
    fun matchesPromptText_caseInsensitive() {
        val result = filterQueryHistory(history, "CHIPOTLE")
        assertEquals(listOf("1"), result.map { it.id })
    }

    @Test
    fun matchesFoodName_includingPhotoOnlySubmissions() {
        val result = filterQueryHistory(history, "yogurt")
        assertEquals(listOf("2"), result.map { it.id })
    }

    @Test
    fun matchesMultipleTermsAcrossPromptAndFoodNames() {
        val result = filterQueryHistory(history, "bowl chicken")
        assertEquals(listOf("1"), result.map { it.id })

        assertTrue(matchesHistoryQuery(history[1], "greek blue"))
        assertFalse(matchesHistoryQuery(history[1], "greek chicken"))
    }

    @Test
    fun nonMatchingQuery_returnsEmptyList() {
        val result = filterQueryHistory(history, "pizza")
        assertTrue(result.isEmpty())
    }
}
