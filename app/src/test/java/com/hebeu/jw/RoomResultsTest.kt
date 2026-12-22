package com.hebeu.jw

import com.hebeu.jw.data.model.FreeRoom
import com.hebeu.jw.data.model.LoadResult
import com.hebeu.jw.data.model.RoomOption
import com.hebeu.jw.data.model.RoomQuery
import com.hebeu.jw.data.model.Term
import com.hebeu.jw.ui.RoomsUiState
import com.hebeu.jw.ui.mergeRoomResults
import com.hebeu.jw.ui.roomBuildingOptions
import org.junit.Assert.*
import org.junit.Test

class RoomResultsTest {
    private val query = RoomQuery(Term(2026, 1), 4, 1, listOf(1, 2))
    private val campuses = listOf(RoomOption("a", "东区"), RoomOption("b", "西区"))
    private val ok = LoadResult.Ok(listOf(FreeRoom("101")), updatedAt = 100)
    private val failure = LoadResult.Err("离线")

    @Test fun roomsWithIdenticalNumbersRemainDistinctAcrossCampuses() {
        val state = mergeRoomResults(query, campuses, listOf(ok, ok.copy(updatedAt = 90)), RoomsUiState())
        assertEquals(listOf("东区", "西区"), state.rooms.map { it.campus })
        assertEquals(90L, state.updatedAt)
        assertNull(state.warning)
    }

    @Test fun partialFailureIsVisibleAndOtherQueriesCannotReuseOldRooms() {
        val partial = mergeRoomResults(query, campuses, listOf(failure, ok), RoomsUiState())
        assertTrue(partial.warning.orEmpty().contains("东区"))
        assertEquals("西区", partial.rooms.single().campus)
        val retry = mergeRoomResults(query, campuses, listOf(failure, failure), partial)
        assertEquals(partial.rooms, retry.rooms)
        val changed = mergeRoomResults(query.copy(weekday = 2), campuses, listOf(failure, failure), partial)
        assertTrue(changed.rooms.isEmpty())
        assertEquals("离线", changed.error)
    }

    @Test fun onlyBuildingsFromRequestedCampusAppearInFilter() {
        val response = LoadResult.Ok(listOf(
            FreeRoom("101", campus = "东区", building = "东教学楼"),
            FreeRoom("102", campus = "西区", building = "西教学楼"),
            FreeRoom("103", campus = "a", building = "东教学楼"),
        ))
        val east = mergeRoomResults(query.copy(campusId = "a"), campuses, listOf(response), RoomsUiState())
        assertEquals(listOf("101", "103"), east.rooms.map { it.name })
        assertEquals(listOf(RoomOption("东教学楼", "东教学楼")), roomBuildingOptions(east.rooms))
        assertNotNull(east.warning)
        val west = mergeRoomResults(query.copy(campusId = "b"), campuses, listOf(response), RoomsUiState())
        assertEquals(listOf(RoomOption("西教学楼", "西教学楼")), roomBuildingOptions(west.rooms))
    }
}
