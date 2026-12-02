package com.joshlong.mogul.client.api

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PagerTest {

    /**
     * the server: rows newest first, where a bigger number is newer, paged as the api's
     * NewestFirst does it. a cursor is the row's value, not its place in the list, so a
     * page after a row that's since gone still starts in the right place.
     */
    private class Rows(var rows: List<Int>) {
        val requests = mutableListOf<Pair<String?, Int>>()
        var failing = false

        fun page(after: String?, first: Int): Connection<Int> {
            this.requests += after to first
            if (this.failing) error("no network")
            val older = if (after == null) this.rows else this.rows.filter { it < after.toInt() }
            val page = older.take(first)
            return Connection(
                edges = page.map { Edge(it, it.toString()) },
                pageInfo = PageInfo(hasNextPage = older.size > first, endCursor = page.lastOrNull()?.toString()),
                totalCount = if (after == null) this.rows.size else null,
            )
        }
    }

    private fun pager(rows: Rows, pageSize: Int = 3) = Pager<Int>(pageSize, { it }) { after, first -> rows.page(after, first) }

    /** runs a suspending block that never really suspends, which none of these fetches do */
    private fun <T> now(block: suspend () -> T): T {
        var result: Result<T>? = null
        block.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return (result ?: error("the block suspended")).getOrThrow()
    }

    @Test
    fun eachPageStartsAfterTheLastRowOfThePageBefore() {
        val rows = Rows((10 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        assertEquals(listOf(10, 9, 8), pager.items)
        assertEquals(listOf<Pair<String?, Int>>(null to 3), rows.requests)
        assertTrue(pager.hasMore)
        now { pager.loadMore() }
        assertEquals(listOf(10, 9, 8, 7, 6, 5), pager.items)
        assertEquals("8" to 3, rows.requests.last())
        assertFalse(pager.loading)
    }

    @Test
    fun theFirstPageCountsAndTheCountIsKept() {
        val rows = Rows((10 downTo 1).toList())
        val pager = pager(rows)
        assertNull(pager.totalCount)
        now { pager.loadMore() }
        assertEquals(10, pager.totalCount)
        now { pager.loadMore() }
        assertEquals(10, pager.totalCount, "the later pages, which don't count, don't forget it")
    }

    @Test
    fun theLastPageIsTheEnd() {
        val rows = Rows((5 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        now { pager.loadMore() }
        assertEquals((5 downTo 1).toList(), pager.items)
        assertFalse(pager.hasMore)
        now { pager.loadMore() }
        assertEquals(2, rows.requests.size)
    }

    @Test
    fun anExactMultipleEndsWithoutAnEmptyRequest() {
        val rows = Rows((6 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        assertTrue(pager.hasMore)
        now { pager.loadMore() }
        assertEquals((6 downTo 1).toList(), pager.items)
        assertFalse(pager.hasMore)
        now { pager.loadMore() }
        assertEquals(2, rows.requests.size)
    }

    @Test
    fun anEmptyListIsTheEnd() {
        val rows = Rows(emptyList())
        val pager = pager(rows)
        now { pager.loadMore() }
        assertEquals(emptyList(), pager.items)
        assertFalse(pager.hasMore)
        assertEquals(0, pager.totalCount)
        assertNull(pager.error)
    }

    @Test
    fun aFailureKeepsTheRowsAndIsRetriedFromTheSameCursor() {
        val rows = Rows((10 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        rows.failing = true
        now { pager.loadMore() }
        assertEquals("no network", pager.error)
        assertEquals(listOf(10, 9, 8), pager.items)
        assertTrue(pager.hasMore)
        assertFalse(pager.loading)
        rows.failing = false
        now { pager.loadMore() }
        assertNull(pager.error)
        assertEquals(listOf(10, 9, 8, 7, 6, 5), pager.items)
        assertEquals(listOf(null to 3, "8" to 3, "8" to 3), rows.requests)
    }

    @Test
    fun aSecondLoadWhileOneIsInFlightDoesNothing() {
        var requests = 0
        var waiting: Continuation<Connection<Int>>? = null
        val pager = Pager<Int>(3, { it }) { _, _ ->
            requests++
            suspendCoroutine { waiting = it }
        }
        suspend { pager.loadMore() }.startCoroutine(Continuation(EmptyCoroutineContext) {})
        assertTrue(pager.loading)
        now { pager.loadMore() }
        assertEquals(1, requests)
        waiting!!.resume(Connection(listOf(Edge(2, "2"), Edge(1, "1")), PageInfo(false, "1"), 2))
        assertFalse(pager.loading)
        assertEquals(listOf(2, 1), pager.items)
        assertFalse(pager.hasMore)
    }

    @Test
    fun deletingTheLastRowLoadedLosesNoRowsAndLowersTheCount() {
        val rows = Rows((10 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        // deleted on the server, and dropped here: the row the next page starts after
        rows.rows = rows.rows - 8
        pager.remove(8)
        assertEquals(listOf(10, 9), pager.items)
        assertEquals(9, pager.totalCount)
        now { pager.loadMore() }
        assertEquals(listOf(10, 9, 7, 6, 5), pager.items)
        pager.remove(42)
        assertEquals(9, pager.totalCount, "a row that isn't here doesn't change the count")
    }

    @Test
    fun aRowCreatedSinceTheFirstPageDoesNotShiftTheNext() {
        val rows = Rows((10 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        rows.rows = listOf(11) + rows.rows
        now { pager.loadMore() }
        assertEquals(listOf(10, 9, 8, 7, 6, 5), pager.items)
    }

    @Test
    fun aRowSeenBeforeIsNotAddedTwice() {
        val pages = ArrayDeque(
            listOf(
                Connection(listOf(Edge(3, "3"), Edge(2, "2")), PageInfo(true, "2"), 4),
                // 3 had its date moved back, so it's on the next page too
                Connection(listOf(Edge(3, "1.5"), Edge(1, "1")), PageInfo(false, "1")),
            )
        )
        val pager = Pager<Int>(2, { it }) { _, _ -> pages.removeFirst() }
        now { pager.loadMore() }
        now { pager.loadMore() }
        assertEquals(listOf(3, 2, 1), pager.items)
        assertFalse(pager.hasMore)
    }

    @Test
    fun refreshStartsAgainFromTheFirstPage() {
        val rows = Rows((5 downTo 1).toList())
        val pager = pager(rows)
        now { pager.loadMore() }
        now { pager.loadMore() }
        rows.rows = (6 downTo 1).toList()
        now { pager.refresh() }
        assertEquals(listOf(6, 5, 4), pager.items)
        assertEquals(null to 3, rows.requests.last())
        assertEquals(6, pager.totalCount)
        assertTrue(pager.hasMore)
    }
}
