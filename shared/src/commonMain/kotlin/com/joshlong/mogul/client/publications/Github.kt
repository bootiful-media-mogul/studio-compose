package com.joshlong.mogul.client.publications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.joshlong.mogul.client.api.GithubRepository
import com.joshlong.mogul.client.api.Mogul
import com.joshlong.mogul.client.i18n.t
import com.joshlong.mogul.client.platform.browser
import com.joshlong.mogul.client.theme.Gutter
import com.joshlong.mogul.client.theme.TextSize
import com.joshlong.mogul.client.theme.palette
import com.joshlong.mogul.client.ui.ListenForNotification
import com.joshlong.mogul.client.ui.MogulIcon
import com.joshlong.mogul.client.ui.MogulSelect
import com.joshlong.mogul.client.ui.MogulTextField
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.todayIn
import kotlin.time.Clock
import kotlin.time.Instant

// a post goes into a repository as it's written, at a path the user gives. these say what a
// sensible path is; the server checks it again before anything's written

private val DATED = Regex("""^\d{4}-\d{2}-\d{2}-""")

/** a title as a filename: lowercase letters and digits, words joined by hyphens */
fun slugify(title: String): String =
    title.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "post" }

/**
 * a path for a post called [title], published [today], that follows the last one used: the
 * same folder, a date in front if it had one, the same extension. with nothing to follow,
 * it's Jekyll's, which is what GitHub Pages builds: `_posts/YYYY-MM-DD-title.md`
 */
fun suggestGithubPath(previous: String?, title: String, today: LocalDate): String {
    val last = previous?.let { normalizeGithubPath(it) }
    val folder = if (last == null) "_posts" else last.substringBeforeLast('/', "")
    val name = last?.substringAfterLast('/')
    val dated = name == null || DATED.containsMatchIn(name)
    val extension = name?.substringAfterLast('.', "")?.takeIf { it.isNotEmpty() && it != name } ?: "md"
    val file = (if (dated) "$today-" else "") + slugify(title) + "." + extension
    return if (folder.isEmpty()) file else "$folder/$file"
}

/** a typed path, tidied, or null if it isn't a plain path to a file (the api's rule too) */
fun normalizeGithubPath(path: String): String? {
    val segments = path.trim().split('/').filter { it.isNotBlank() }
    if (segments.isEmpty() || segments.any { it == "." || it == ".." }) return null
    return segments.joinToString("/")
}

/**
 * writes the post, exactly as it's written, to a file in a GitHub repository: a repository
 * the token in the settings can write to, and the path the user gives. GitHub Pages, or
 * whatever builds the site, does the rest. the last repository and path are remembered, and
 * the next post's path is suggested from them
 */
internal class GithubPlugin(scope: PublicationScope) : PublicationPlugin(scope, "github", PluginIcon.Svg(MogulIcon.Git)) {

    private var configured by mutableStateOf(false)

    private var loaded by mutableStateOf(false)

    private var repositories by mutableStateOf<List<GithubRepository>>(emptyList())

    private var repository by mutableStateOf<String?>(browser.localGet(REPOSITORY_KEY))

    private var path by mutableStateOf("")

    private var publishing by mutableStateOf(false)

    override val label: String
        get() = t(if (this.publishing) "publications.plugins.github.publishing" else "publications.plugins.github.publish")

    override val enabled: Boolean
        get() = this.configured && !this.publishing && this.repository in this.repositories.map { it.fullName } &&
            normalizeGithubPath(this.path) != null

    private fun context() = mapOf("repository" to this.repository, "path" to normalizeGithubPath(this.path))

    // waits for the file to be written: a second press before then would write it twice
    override suspend fun publish(scheduled: Instant?) {
        val path = normalizeGithubPath(this.path) ?: return
        val repository = this.repository ?: return
        this.publishing = true
        try {
            browser.localSet(REPOSITORY_KEY, repository)
            browser.localSet(PATH_KEY, path)
            this.scope.publishAndAwait(context(), this.name, scheduled)
        } finally {
            this.publishing = false
        }
    }

    // configured means there's a token. not isPluginReady: the api can't publish without a
    // repository and a path too, so asked with neither it always says no
    private suspend fun load() {
        this.configured = runCatching { Mogul.settings.settings() }.getOrNull()?.firstOrNull { it.category == this.name }?.valid == true
        this.repositories = if (this.configured) runCatching { Mogul.github.repositories() }.getOrDefault(emptyList()) else emptyList()
        this.loaded = true
    }

    @Composable
    override fun Effects() {
        val coroutines = rememberCoroutineScope()
        LaunchedEffect(this) {
            load()
            if (this@GithubPlugin.path.isEmpty()) {
                val title = runCatching { Mogul.blogs.postById(this@GithubPlugin.scope.publishableId).title }.getOrDefault("")
                this@GithubPlugin.path = suggestGithubPath(browser.localGet(PATH_KEY), title, Clock.System.todayIn(TimeZone.currentSystemDefault()))
            }
        }
        // a token saved on the settings page changes what can be written to
        ListenForNotification("setting-written-event") { coroutines.launch { load() } }
    }

    @Composable
    override fun Panel() {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Gutter.half)) {
            if (this@GithubPlugin.loaded && !this@GithubPlugin.configured) {
                Note(t("publications.plugins.github.disabled"))
                return@Column
            }
            MogulSelect(
                options = this@GithubPlugin.repositories,
                selected = this@GithubPlugin.repositories.firstOrNull { it.fullName == this@GithubPlugin.repository },
                onSelect = { this@GithubPlugin.repository = it.fullName },
                optionLabel = { if (it.isPrivate) t("publications.plugins.github.private", "repository" to it.fullName) else it.fullName },
                label = t("publications.plugins.github.repository"),
                placeholder = t(if (this@GithubPlugin.loaded && this@GithubPlugin.repositories.isEmpty()) "publications.plugins.github.no-repositories" else "publications.plugins.github.choose-repository"),
                enabled = !this@GithubPlugin.publishing,
            )
            MogulTextField(
                this@GithubPlugin.path,
                { this@GithubPlugin.path = it },
                label = t("publications.plugins.github.path"),
                enabled = !this@GithubPlugin.publishing,
                withWritingTools = false,
            )
            Note(t(if (normalizeGithubPath(this@GithubPlugin.path) == null) "publications.plugins.github.bad-path" else "publications.plugins.github.as-is"))
        }
    }

    @Composable
    private fun Note(text: String) = Text(text, color = palette.muted, fontSize = TextSize.sm)

    private companion object {
        const val REPOSITORY_KEY = "github-publish-repository"
        const val PATH_KEY = "github-publish-path"
    }
}
