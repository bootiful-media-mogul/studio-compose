package com.joshlong.mogul.client.writing

// the rewrites whose answers can be checked: a model can't count characters, and will
// happily drop a link to save some, so what comes back is held to what was asked

private const val RULE = "=========================================="

// a URL ends at whitespace or at whatever usually closes around one: a markdown link's
// parenthesis, a bracket, an angle bracket, a quote
private val URL = Regex("""https?://[^\s()\[\]<>"']+""")

/**
 * the links in [text], in order, each once. punctuation that ends a sentence right after a
 * link is the sentence's, not the link's
 */
fun linksIn(text: String): List<String> =
    URL.findAll(text).map { it.value.trimEnd('.', ',', ';', ':', '!', '?') }.distinct().toList()

/** the links in [original] that [rewritten] lost or changed */
fun linksLost(original: String, rewritten: String): List<String> = linksIn(original).filter { it !in rewritten }

/**
 * a length a field's text has to fit, which the field offers to Rewrite > Concise as a
 * one-tap choice: "Fits {label} · {max}". [label] says what it's for, like the platforms a
 * post goes to
 */
data class CharacterLimit(val label: String, val max: Int)

// more choices than this and the row stops being a glance
private const val MAX_LIMIT_CHOICES = 3

/**
 * the limits worth offering for [text], strictest first: only those it doesn't already fit,
 * limits of the same length as one choice labelled with everything they're for, and only
 * the strictest few
 */
fun limitChoices(text: String, limits: List<CharacterLimit>): List<CharacterLimit> =
    limits.filter { text.trim().length > it.max }
        .groupBy { it.max }
        .entries
        .sortedBy { it.key }
        .map { (max, same) -> CharacterLimit(same.map { it.label }.distinct().joinToString(", "), max) }
        .take(MAX_LIMIT_CHOICES)

/** Rewrite > Concise > Half: a limit of half what's there, for text long enough to halve */
fun halfOf(text: String): Int? = (text.trim().length / 2).takeIf { it >= MIN_HALF }

private const val MIN_HALF = 20

/**
 * Rewrite > Concise: shorter, and, when [maxCharacters] is given, shorter than that. links
 * survive either way: dropping one is the easiest way to save characters, and the worst
 */
fun concisePrompt(text: String, maxCharacters: Int?): String {
    val limit = if (maxCharacters != null) " The rewritten text MUST be less than $maxCharacters characters long, counting every character, including spaces, punctuation, and links." else ""
    return """Please rewrite the text following the line made of "="'s to be more concise.$limit It MUST preserve every link exactly as it appears in the original text: do not drop, shorten, or change any URL. Return only the new text, and nothing else.
$RULE
$text"""
}

/**
 * Rewrite > Call to action (#354): an abstract, turned into the invitation that gets someone
 * to read, watch, or listen to the thing it describes
 */
fun callToActionPrompt(text: String): String =
    """The text following the line made of "="'s is an abstract: a summary of a blog post, a podcast episode, a talk, or a video. Please rewrite it as a short, engaging call to action that makes someone want to read, watch, or listen to it. Lead with why it matters to the reader, keep the facts from the abstract and don't invent new ones, write in the same language as the abstract, and end with a clear invitation. It MUST preserve every link exactly as it appears in the original text: do not drop, shorten, or change any URL. Return only the new text, and nothing else.
$RULE
$text"""

/**
 * what's wrong with [rewritten] as a rewrite of [original] held to [maxCharacters], said the
 * way the model is told about it when it's asked again; null when nothing is
 */
fun rewriteProblems(original: String, rewritten: String, maxCharacters: Int?): String? {
    val problems = buildList {
        if (maxCharacters != null && rewritten.length > maxCharacters) add("It is ${rewritten.length} characters long, but it MUST be less than $maxCharacters characters.")
        val lost = linksLost(original, rewritten)
        if (lost.isNotEmpty()) add("It is missing these links from the original, which MUST appear exactly as they are: ${lost.joinToString(", ")}.")
    }
    return if (problems.isEmpty()) null else problems.joinToString(" ")
}

/** the same request, with what was wrong with the last answer to it */
fun retryPrompt(prompt: String, previous: String, problems: String): String =
    """Your last answer to the request below was not acceptable. $problems Try again, and return only the new text, and nothing else.

Your last answer was:
$previous

The request was:
$prompt"""
