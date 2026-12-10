package com.joshlong.mogul.client.publications

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GithubTest {

    private val today = LocalDate(2026, 12, 10)

    @Test
    fun startsWithJekyllsConventionWhichIsWhatGithubPagesBuilds() {
        assertEquals("_posts/2026-12-10-spring-boot-4-is-here.md", suggestGithubPath(null, "Spring Boot 4 is here!", this.today))
    }

    @Test
    fun followsTheFolderDateAndExtensionOfTheLastPath() {
        assertEquals("_posts/2026-12-10-new-post.markdown", suggestGithubPath("_posts/2026-11-01-old.markdown", "New post", this.today))
        // a site without dates in its filenames gets none
        assertEquals("content/blog/new-post.mdx", suggestGithubPath("content/blog/old-post.mdx", "New post", this.today))
        assertEquals("new-post.md", suggestGithubPath("old-post.md", "New post", this.today))
        assertEquals("notes/new-post.md", suggestGithubPath("notes/README", "New post", this.today))
    }

    @Test
    fun makesAFilenameOfAnyTitle() {
        assertEquals("caf-cr-me-br-l-e", slugify("Café Crème Brûlée"))
        assertEquals("post", slugify("!!!"))
    }

    @Test
    fun takesOnlyAPlainPathToAFileAsTheApiDoes() {
        assertEquals("_posts/a.md", normalizeGithubPath(" /_posts//a.md/ "))
        assertNull(normalizeGithubPath("../secrets"))
        assertNull(normalizeGithubPath("_posts/./a.md"))
        assertNull(normalizeGithubPath(" / "))
    }

    @Test
    fun splitsAPathIntoItsFolderAndNameAndBackAgain() {
        assertEquals("_posts" to "2026-12-10-a.md", splitGithubPath("_posts/2026-12-10-a.md"))
        assertEquals("content/blog" to "a.md", splitGithubPath("/content//blog/a.md"))
        assertEquals("" to "README.md", splitGithubPath("README.md"))
        assertEquals("_posts/a.md", joinGithubPath("_posts", "a.md"))
        assertEquals("a.md", joinGithubPath("", "a.md"))
        // a name can carry folders of its own
        assertEquals("_posts/2026/a.md", joinGithubPath("_posts", "2026/a.md"))
    }
}
