package com.joshlong.mogul.client.publications

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.joshlong.mogul.client.platform.browser
import com.joshlong.mogul.client.settings.SettingsScreen
import com.joshlong.mogul.client.theme.MogulTheme
import com.joshlong.mogul.client.theme.palette
import com.sun.net.httpserver.HttpServer
import java.awt.image.BufferedImage
import java.io.File
import java.net.InetSocketAddress
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * pictures of the GitHub publisher as it really draws: the settings page and a post's
 * publish section, against a stand-in for the api answering with sample data. it only runs
 * when told where to put them, and the desktop build has to be pointed at the stand-in:
 *
 * ```
 * MOGUL_SCREENSHOTS=/some/dir ./gradlew :shared:desktopTest --tests '*GithubScreenshots*' -Pmogul.server=http://127.0.0.1:18710
 * ```
 */
@OptIn(ExperimentalTestApi::class)
class GithubScreenshots {

    private val out = System.getenv("MOGUL_SCREENSHOTS")?.let { File(it) }

    private fun answer(query: String): String = when {
        "githubFolder" in query && "\"path\":\"_posts\"" in query -> """{ "githubFolder": [
            { "name": "drafts", "path": "_posts/drafts", "type": "dir" },
            { "name": "2026-11-01-spring-ai-1-1.md", "path": "_posts/2026-11-01-spring-ai-1-1.md", "type": "file" },
            { "name": "2026-11-20-this-week-in-spring.md", "path": "_posts/2026-11-20-this-week-in-spring.md", "type": "file" },
            { "name": "2026-12-08-twis-dec-8th.md", "path": "_posts/2026-12-08-twis-dec-8th.md", "type": "file" } ] }"""
        "githubFolder" in query -> """{ "githubFolder": [
            { "name": "_layouts", "path": "_layouts", "type": "dir" },
            { "name": "_posts", "path": "_posts", "type": "dir" },
            { "name": "assets", "path": "assets", "type": "dir" },
            { "name": "_config.yml", "path": "_config.yml", "type": "file" },
            { "name": "index.md", "path": "index.md", "type": "file" } ] }"""
        "githubOwners" in query -> """{ "githubOwners": [
            { "login": "joshlong", "organization": false },
            { "login": "bootiful-media-mogul", "organization": true },
            { "login": "spring-projects", "organization": true } ] }"""
        "githubRepositories" in query && "spring-projects" in query -> """{ "githubRepositories": [ ${
            listOf("spring-boot", "spring-framework", "spring-ai", "spring-security", "spring-data-jpa", "spring-integration", "spring-batch",
                "spring-session", "spring-graphql", "spring-modulith", "spring-cloud-gateway", "spring-io", "spring-io-blog", "spring-petclinic",
                "spring-amqp", "spring-kafka", "spring-shell", "spring-vault", "spring-ws", "spring-hateoas", "spring-restdocs",
                "spring-authorization-server", "spring-grpc", "spring-pulsar", "spring-ldap", "spring-retry", "spring-statemachine",
                "spring-webflow", "spring-data-redis", "spring-data-mongodb")
                .joinToString(",") { """{ "fullName": "spring-projects/$it", "defaultBranch": "main", "isPrivate": ${it == "spring-io-blog"} }""" }
        } ] }"""
        "githubRepositories" in query -> """{ "githubRepositories": [
            { "fullName": "joshlong/joshlong.github.io", "defaultBranch": "main", "isPrivate": false },
            { "fullName": "joshlong/mogul-github-publisher-test", "defaultBranch": "main", "isPrivate": true },
            { "fullName": "joshlong/notes", "defaultBranch": "main", "isPrivate": false } ] }"""
        "publisherPlugins" in query -> """{ "publisherPlugins": [
            { "name": "blogPostMarkdownFile", "publishableType": "post", "schedulable": false },
            { "name": "wordpress", "publishableType": "post", "schedulable": true },
            { "name": "github", "publishableType": "post", "schedulable": true },
            { "name": "blogPostAyrshare", "publishableType": "post", "schedulable": true } ] }"""
        "publicationsForPublishable" in query -> """{ "publicationsForPublishable": [] }"""
        // as the api answers: the GitHub plugin can publish only with a repository and a path
        "canPublish" in query -> """{ "canPublish": ${"repository" in query && "path" in query} }"""
        "postById" in query -> """{ "postById": { "id": 1, "title": "Spring Boot 4 is here", "content": "", "summary": "", "complete": true, "visible": true } }"""
        "settings" in query -> """{ "settings": [
            { "valid": true, "category": "github", "settings": [
              { "name": "token", "valid": true, "value": "github_pat_11AAAAexample", "required": true, "type": "SECRET", "defaultValue": null } ] } ] }"""
        else -> null
    }?.let { """{ "data": $it }""" } ?: """{ "errors": [ { "message": "not in the stand-in" } ] }"""

    private fun <T> withStandIn(block: () -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 18710), 0)
        server.createContext("/") { exchange ->
            val body = this.answer(exchange.requestBody.readBytes().decodeToString()).encodeToByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            return block()
        } finally {
            server.stop(0)
        }
    }

    // the window, with any popup open over it (a dropdown's menu is a root of its own) drawn
    // where it sits
    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val roots = onAllNodes(isRoot())
        val count = roots.fetchSemanticsNodes().size
        val window = roots[0].captureToImage().toAwtImage()
        val image = BufferedImage(window.width, window.height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.drawImage(window, 0, 0, null)
        for (i in 1 until count) {
            val bounds = roots[i].fetchSemanticsNode().boundsInWindow
            g.drawImage(roots[i].captureToImage().toAwtImage(), bounds.left.toInt(), bounds.top.toInt(), null)
        }
        g.dispose()
        val file = File(this@GithubScreenshots.out, "$name.png")
        ImageIO.write(image, "png", file)
        println("wrote $file")
    }

    @Test
    fun settings() {
        if (this.out == null) return
        withStandIn {
            runDesktopComposeUiTest(1000, 1500) {
                setContent { MogulTheme { Box(Modifier.fillMaxSize().background(palette.bg).padding(24.dp)) { SettingsScreen() } } }
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Personal access token", substring = true)).fetchSemanticsNodes().isNotEmpty() }
                save("github-settings")
            }
        }
    }

    @Test
    fun publishPanel() {
        if (this.out == null) return
        withStandIn {
            runDesktopComposeUiTest(1000, 900) {
                // nothing remembered from an earlier run: it starts at the token's own account
                browser.localSet("github-publish-repository", "")
                browser.localSet("github-publish-path", "")
                setContent {
                    MogulTheme { Box(Modifier.fillMaxSize().background(palette.bg).padding(24.dp)) { PublicationsSection("post", 1L, showExistingPublications = false) } }
                }
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("GitHub")).fetchSemanticsNodes().isNotEmpty() }
                onAllNodes(hasContentDescription("GitHub"))[0].performClick()
                // step one is the token's own account, and its repositories
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("notes")).fetchSemanticsNodes().isNotEmpty() }
                save("github-1-repositories")
                // the accounts and organizations
                onAllNodes(hasText("joshlong (you)"))[0].performClick()
                waitForIdle()
                save("github-2-owners")
                onAllNodes(hasText("spring-projects"))[0].performClick()
                // a long list gets a filter
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("spring-boot")).fetchSemanticsNodes().isNotEmpty() }
                save("github-3-many-repositories")
                onAllNodes(hasSetTextAction())[0].performTextInput("io")
                waitForIdle()
                save("github-4-filtered")
                onAllNodes(hasText("spring-io-blog (private)"))[0].performClick()
                waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("2026-12-08-twis-dec-8th.md")).fetchSemanticsNodes().isNotEmpty() }
                save("github-5-folder")
            }
        }
    }
}
