package com.joshlong.mogul.client.publications

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.joshlong.mogul.client.i18n.t
import com.joshlong.mogul.client.theme.TextSize
import com.joshlong.mogul.client.theme.palette
import com.joshlong.mogul.client.ui.ListenForNotification
import com.joshlong.mogul.client.ui.MogulIcon
import kotlinx.coroutines.launch
import kotlin.time.Instant

/**
 * publishes the post to any site with a Micropub endpoint (micro.blog, WordPress with the
 * Micropub plugin, a home-grown one). the endpoint and its bearer token are in the settings;
 * the first publish creates the post, and publishing again updates it in place
 */
internal class MicropubPlugin(scope: PublicationScope) : PublicationPlugin(scope, "micropub", PluginIcon.Svg(MogulIcon.Link)) {

    private var configured by mutableStateOf(false)

    private var loaded by mutableStateOf(false)

    private var publishing by mutableStateOf(false)

    override val label: String
        get() = t(if (this.publishing) "publications.plugins.micropub.publishing" else "publications.plugins.micropub.publish")

    override val enabled: Boolean get() = this.configured && !this.publishing

    // waits for the site to answer: a second press before then would make a second post
    override suspend fun publish(scheduled: Instant?) {
        this.publishing = true
        try {
            this.scope.publishAndAwait(emptyMap(), this.name, scheduled)
        } finally {
            this.publishing = false
        }
    }

    private suspend fun load() {
        this.configured = this.scope.isPluginReady(emptyMap(), this.name)
        this.loaded = true
    }

    @Composable
    override fun Effects() {
        val coroutines = rememberCoroutineScope()
        LaunchedEffect(this) { load() }
        // an endpoint or token saved on the settings page
        ListenForNotification("setting-written-event") { coroutines.launch { load() } }
    }

    @Composable
    override fun Panel() {
        if (!this.loaded) return
        Text(
            t(if (this.configured) "publications.plugins.micropub.updates" else "publications.plugins.micropub.disabled"),
            color = palette.muted,
            fontSize = TextSize.sm,
        )
    }
}
