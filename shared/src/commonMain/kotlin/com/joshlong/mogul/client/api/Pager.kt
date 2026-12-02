package com.joshlong.mogul.client.api

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlin.coroutines.cancellation.CancellationException

/**
 * a page of a list, newest first, as the api's `*Connection` types have it: the rows, each
 * with the cursor that the page after it starts from, and a count of every row, there only
 * when it was asked for
 */
@Serializable
data class Connection<T>(
    val edges: List<Edge<T>> = emptyList(),
    val pageInfo: PageInfo = PageInfo(),
    val totalCount: Int? = null,
)

@Serializable
data class Edge<T>(val node: T, val cursor: String)

@Serializable
data class PageInfo(val hasNextPage: Boolean = false, val endCursor: String? = null)

/**
 * a list that arrives a page at a time. [fetch] answers the [pageSize] rows after a cursor
 * (none for the first page), newest first; the page after it starts from its last row's
 * cursor. the server counts every row on the first page only, and the count is kept here
 * from then on.
 */
class Pager<T>(
    private val pageSize: Int = 50,
    private val key: (T) -> Any,
    private val fetch: suspend (after: String?, first: Int) -> Connection<T>,
) {
    var items: List<T> by mutableStateOf(emptyList())
        private set
    var loading: Boolean by mutableStateOf(false)
        private set
    var hasMore: Boolean by mutableStateOf(true)
        private set
    var error: String? by mutableStateOf(null)
        private set

    /** how many rows there are in all, once the first page has said */
    var totalCount: Int? by mutableStateOf(null)
        private set

    // where the next page starts. a cursor is the last row's (created, id), not the row, so
    // it still works after that row is deleted
    private var after: String? = null

    // a refresh abandons whatever page was in flight
    private var generation = 0

    /** loads the next page; does nothing while one is loading or when there are no more */
    suspend fun loadMore() {
        if (this.loading || !this.hasMore) return
        val generation = this.generation
        this.loading = true
        this.error = null
        try {
            val page = this.fetch(this.after, this.pageSize)
            if (generation != this.generation) return
            // a row whose date was changed between pages could turn up on a later one too
            val known = this.items.mapTo(HashSet()) { this.key(it) }
            val fresh = page.edges.map { it.node }.filter { known.add(this.key(it)) }
            this.items = this.items + fresh
            page.totalCount?.let { this.totalCount = it }
            this.after = page.pageInfo.endCursor ?: this.after
            this.hasMore = page.pageInfo.hasNextPage && page.pageInfo.endCursor != null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (generation == this.generation) this.error = e.message ?: e.toString()
        } finally {
            if (generation == this.generation) this.loading = false
        }
    }

    /** forgets everything and loads the first page again */
    suspend fun refresh() {
        this.generation++
        this.items = emptyList()
        this.after = null
        this.totalCount = null
        this.hasMore = true
        this.error = null
        this.loading = false
        this.loadMore()
    }

    /** drops a row that's gone from the server too */
    fun remove(key: Any) {
        val before = this.items.size
        this.items = this.items.filterNot { this.key(it) == key }
        if (this.items.size < before) this.totalCount = this.totalCount?.minus(1)
    }
}
