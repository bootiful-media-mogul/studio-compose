package com.joshlong.mogul.client.publications

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.joshlong.mogul.client.api.GithubEntry
import com.joshlong.mogul.client.api.GithubOwner
import com.joshlong.mogul.client.ui.FieldLabel
import com.joshlong.mogul.client.ui.Icon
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

/** a path as the folder it's in (blank for the top) and the file's name */
fun splitGithubPath(path: String): Pair<String, String> {
    val normalized = normalizeGithubPath(path) ?: return "" to path.trim()
    return normalized.substringBeforeLast('/', "") to normalized.substringAfterLast('/')
}

/** a folder (blank for the top) and a file name, as a path; the name may hold folders of its own */
fun joinGithubPath(folder: String, name: String): String =
    listOf(folder, name).filter { it.isNotBlank() }.joinToString("/")

/**
 * writes the post, exactly as it's written, to a file in a GitHub repository: a repository
 * the token in the settings can write to, a folder found by browsing it, and a file name.
 * GitHub Pages, or whatever builds the site, does the rest. the last repository and path are
 * remembered, and the next post's path is suggested from them
 */
internal class GithubPlugin(scope: PublicationScope) : PublicationPlugin(scope, "github", PluginIcon.Svg(MogulIcon.Git)) {

    private var configured by mutableStateOf(false)

    private var loaded by mutableStateOf(false)

    /** who the token can write as, and the one whose repositories are listed */
    private var owners by mutableStateOf<List<GithubOwner>>(emptyList())

    private var owner by mutableStateOf<String?>(browser.localGet(REPOSITORY_KEY)?.substringBefore('/'))

    /** the owner's repositories the token can write to, or null while they're being read */
    private var repositories by mutableStateOf<List<GithubRepository>?>(null)

    private var repository by mutableStateOf<String?>(browser.localGet(REPOSITORY_KEY))

    /** whether the repository list is open: always, until a repository is chosen */
    private var choosingRepository by mutableStateOf(false)

    private var repositoryFilter by mutableStateOf("")

    /** the folder being looked at, and that the file goes in; blank for the top */
    private var folder by mutableStateOf("")

    private var fileName by mutableStateOf("")

    /** what's in [folder], or null while it's being read */
    private var entries by mutableStateOf<List<GithubEntry>?>(null)

    private var publishing by mutableStateOf(false)

    private val path: String? get() = normalizeGithubPath(joinGithubPath(this.folder, this.fileName))

    override val label: String
        get() = t(if (this.publishing) "publications.plugins.github.publishing" else "publications.plugins.github.publish")

    override val enabled: Boolean
        get() = this.configured && !this.publishing && this.chosen != null && this.path != null

    /** the repository, once it's been chosen and the token can still write to it */
    private val chosen: GithubRepository? get() = this.repositories?.firstOrNull { it.fullName == this.repository }

    // waits for the file to be written: a second press before then would write it twice
    override suspend fun publish(scheduled: Instant?) {
        val path = this.path ?: return
        val repository = this.repository ?: return
        this.publishing = true
        try {
            browser.localSet(REPOSITORY_KEY, repository)
            browser.localSet(PATH_KEY, path)
            this.scope.publishAndAwait(mapOf("repository" to repository, "path" to path), this.name, scheduled)
        } finally {
            this.publishing = false
        }
    }

    // configured means there's a token. not isPluginReady: the api can't publish without a
    // repository and a path too, so asked with neither it always says no
    private suspend fun load() {
        this.configured = runCatching { Mogul.settings.settings() }.getOrNull()?.firstOrNull { it.category == this.name }?.valid == true
        this.owners = if (this.configured) runCatching { Mogul.github.owners() }.getOrDefault(emptyList()) else emptyList()
        // the token's own account, until there's a choice or one's remembered
        if (this.owners.none { it.login == this.owner }) this.owner = this.owners.firstOrNull()?.login
        this.loaded = true
    }

    @Composable
    override fun Effects() {
        val coroutines = rememberCoroutineScope()
        LaunchedEffect(this) {
            load()
            if (this@GithubPlugin.fileName.isEmpty()) {
                val title = runCatching { Mogul.blogs.postById(this@GithubPlugin.scope.publishableId).title }.getOrDefault("")
                val (folder, name) = splitGithubPath(suggestGithubPath(browser.localGet(PATH_KEY), title, Clock.System.todayIn(TimeZone.currentSystemDefault())))
                this@GithubPlugin.folder = folder
                this@GithubPlugin.fileName = name
            }
        }
        // the repositories are read again whenever the owner changes: only theirs, so the list stays short
        LaunchedEffect(this.owner, this.owners) {
            val owner = this@GithubPlugin.owners.firstOrNull { it.login == this@GithubPlugin.owner }
            this@GithubPlugin.repositories = null
            if (owner != null) {
                val repositories = runCatching { Mogul.github.repositories(owner) }.getOrDefault(emptyList())
                this@GithubPlugin.repositories = repositories
                if (repositories.none { it.fullName == this@GithubPlugin.repository }) this@GithubPlugin.choosingRepository = true
            }
        }
        // the folder's read again whenever the repository or the folder changes
        LaunchedEffect(this.chosen, this.folder) {
            val repository = this@GithubPlugin.chosen?.fullName
            this@GithubPlugin.entries = null
            if (repository != null) {
                this@GithubPlugin.entries = runCatching { Mogul.github.folder(repository, this@GithubPlugin.folder) }.getOrDefault(emptyList())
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
            // first who, then which of their repositories, then where in it
            MogulSelect(
                options = this@GithubPlugin.owners,
                selected = this@GithubPlugin.owners.firstOrNull { it.login == this@GithubPlugin.owner },
                onSelect = {
                    if (it.login != this@GithubPlugin.owner) {
                        this@GithubPlugin.owner = it.login
                        this@GithubPlugin.repositoryFilter = ""
                        this@GithubPlugin.choosingRepository = true
                    }
                },
                optionLabel = { if (it.organization) it.login else t("publications.plugins.github.you", "login" to it.login) },
                label = t("publications.plugins.github.owner"),
                placeholder = t("publications.plugins.github.choose-owner"),
                enabled = !this@GithubPlugin.publishing,
            )
            if (this@GithubPlugin.owner != null) RepositoryStep()
            val chosen = this@GithubPlugin.chosen
            if (chosen != null && !this@GithubPlugin.choosingRepository) {
                FieldLabel(t("publications.plugins.github.folder"))
                Breadcrumbs(chosen.fullName.substringAfter('/'))
                FolderList()
            } else return@Column
            MogulTextField(
                this@GithubPlugin.fileName,
                { this@GithubPlugin.fileName = it },
                label = t("publications.plugins.github.file-name"),
                enabled = !this@GithubPlugin.publishing,
                withWritingTools = false,
            )
            val path = this@GithubPlugin.path
            Note(if (path == null) t("publications.plugins.github.bad-path") else t("publications.plugins.github.as-is", "path" to path))
        }
    }

    /**
     * the owner's repositories: a list to filter and pick from, or, once one's picked, that one
     * with a way to pick again
     */
    @Composable
    private fun RepositoryStep() {
        FieldLabel(t("publications.plugins.github.repository"))
        val chosen = this.chosen
        if (chosen != null && !this.choosingRepository) {
            Row(horizontalArrangement = Arrangement.spacedBy(Gutter.half), verticalAlignment = Alignment.CenterVertically) {
                Text(repositoryLabel(chosen), color = palette.ink, fontWeight = FontWeight.SemiBold)
                Crumb(t("publications.plugins.github.change"), current = false) {
                    this@GithubPlugin.repositoryFilter = ""
                    this@GithubPlugin.choosingRepository = true
                }
            }
            return
        }
        val repositories = this.repositories
        if (repositories != null && repositories.size > FILTER_AFTER) {
            MogulTextField(
                this.repositoryFilter,
                { this@GithubPlugin.repositoryFilter = it },
                placeholder = t("publications.plugins.github.filter-repositories", "count" to repositories.size),
                withWritingTools = false,
            )
        }
        val matching = repositories?.filter { it.fullName.substringAfter('/').contains(this.repositoryFilter.trim(), ignoreCase = true) }
        ScrollingList {
            when {
                matching == null -> ListNote(t("publications.plugins.github.reading-repositories"))
                repositories.isNullOrEmpty() -> ListNote(t("publications.plugins.github.no-repositories"))
                matching.isEmpty() -> ListNote(t("publications.plugins.github.no-matching-repositories"))
                else -> matching.forEach { repository ->
                    Entry(MogulIcon.Git, repositoryLabel(repository), muted = false) {
                        this@GithubPlugin.repository = repository.fullName
                        this@GithubPlugin.choosingRepository = false
                    }
                }
            }
        }
    }

    private fun repositoryLabel(repository: GithubRepository): String {
        val name = repository.fullName.substringAfter('/')
        return if (repository.isPrivate) t("publications.plugins.github.private", "repository" to name) else name
    }

    /** a list in a box that scrolls once it's taller than a handful of rows */
    @Composable
    private fun ScrollingList(content: @Composable () -> Unit) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .clip(RoundedCornerShape(Gutter.radius))
                .background(palette.raised)
                .verticalScroll(rememberScrollState())
                .padding(vertical = Gutter.third),
        ) { content() }
    }

    @Composable
    private fun ListNote(text: String) = Row(Modifier.padding(horizontal = Gutter.half, vertical = Gutter.third)) { Note(text) }

    /** where the folder is: the repository, then each folder down to it, each a way back up */
    @Composable
    private fun Breadcrumbs(repositoryName: String) {
        val segments = this.folder.split('/').filter { it.isNotBlank() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Gutter.third), verticalArrangement = Arrangement.spacedBy(Gutter.third)) {
            Crumb(repositoryName, current = segments.isEmpty()) { this@GithubPlugin.folder = "" }
            segments.forEachIndexed { i, segment ->
                Text("/", color = palette.muted, fontSize = TextSize.sm)
                Crumb(segment, current = i == segments.lastIndex) { this@GithubPlugin.folder = segments.take(i + 1).joinToString("/") }
            }
        }
    }

    @Composable
    private fun Crumb(label: String, current: Boolean, onClick: () -> Unit) {
        Text(
            label,
            Modifier.then(if (current) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick).pointerHoverIcon(PointerIcon.Hand)),
            color = if (current) palette.ink else palette.accent,
            fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = TextSize.sm,
        )
    }

    /** the folder's folders, to go into, and its files, to see how they're named or to write over */
    @Composable
    private fun FolderList() {
        val entries = this.entries
        ScrollingList {
            if (this@GithubPlugin.folder.isNotEmpty()) {
                Entry(MogulIcon.Folder, "..", muted = false) { this@GithubPlugin.folder = this@GithubPlugin.folder.substringBeforeLast('/', "") }
            }
            when {
                entries == null -> ListNote(t("publications.plugins.github.reading"))
                entries.isEmpty() -> ListNote(t("publications.plugins.github.empty-folder"))
                else -> entries.forEach { entry ->
                    if (entry.type == "dir") Entry(MogulIcon.Folder, entry.name, muted = false) { this@GithubPlugin.folder = entry.path }
                    else Entry(null, entry.name, muted = true) { this@GithubPlugin.fileName = entry.name }
                }
            }
        }
    }

    @Composable
    private fun Entry(icon: MogulIcon?, name: String, muted: Boolean, onClick: () -> Unit) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(enabled = !this.publishing, role = Role.Button, onClick = onClick)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = Gutter.half, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(Gutter.third),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { if (icon != null) Icon(icon, null, size = 18.dp, tint = palette.ink) }
            Text(name, color = if (muted) palette.muted else palette.ink, fontSize = TextSize.sm)
        }
    }

    @Composable
    private fun Note(text: String) = Text(text, color = palette.muted, fontSize = TextSize.sm)

    private companion object {
        const val REPOSITORY_KEY = "github-publish-repository"
        const val PATH_KEY = "github-publish-path"

        // a list longer than this gets a box to filter it with
        const val FILTER_AFTER = 8
    }
}
