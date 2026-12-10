package com.joshlong.mogul.client.writing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RewritesTest {

    private val abstract = "Spring Boot 4 is out! Read https://spring.io/blog/boot-4. Also see [the docs](https://docs.spring.io/boot), and https://spring.io/blog/boot-4 again."

    @Test
    fun findsEachLinkOnceAndLeavesTheSentenceItsPunctuation() {
        assertEquals(listOf("https://spring.io/blog/boot-4", "https://docs.spring.io/boot"), linksIn(this.abstract))
    }

    @Test
    fun saysWhichLinksARewriteLost() {
        assertEquals(listOf("https://docs.spring.io/boot"), linksLost(this.abstract, "Boot 4: https://spring.io/blog/boot-4"))
        assertEquals(emptyList(), linksLost(this.abstract, "https://spring.io/blog/boot-4 https://docs.spring.io/boot"))
    }

    @Test
    fun aConciseRewriteMustComeInUnderTheLimitAndKeepEveryLink() {
        val prompt = concisePrompt(this.abstract, 120)
        assertTrue("MUST be less than 120 characters" in prompt)
        assertTrue("MUST preserve every link exactly as it appears in the original text" in prompt)
        assertTrue(prompt.endsWith(this.abstract))
        // no number, no limit, but the links still matter
        val unlimited = concisePrompt(this.abstract, null)
        assertTrue("characters long" !in unlimited)
        assertTrue("MUST preserve every link" in unlimited)
    }

    @Test
    fun aCallToActionKeepsEveryLinkToo() {
        val prompt = callToActionPrompt(this.abstract)
        assertTrue("call to action" in prompt)
        assertTrue("MUST preserve every link exactly as it appears in the original text" in prompt)
        assertTrue(prompt.endsWith(this.abstract))
    }

    @Test
    fun offersTheStrictestLimitsTheTextDoesntFitAlreadyOneChoicePerLength() {
        val text = "x".repeat(2000)
        val limits = listOf(
            CharacterLimit("LinkedIn", 3000),
            CharacterLimit("X", 280),
            CharacterLimit("Threads", 500),
            CharacterLimit("Bluesky", 300),
            CharacterLimit("Pinterest", 500),
            CharacterLimit("Instagram", 2200),
            CharacterLimit("GMB", 1500),
        )
        assertEquals(
            listOf(CharacterLimit("X", 280), CharacterLimit("Bluesky", 300), CharacterLimit("Threads, Pinterest", 500)),
            limitChoices(text, limits),
        )
        // text that fits them all has nothing to fit
        assertEquals(emptyList(), limitChoices("short", limits))
        assertEquals(listOf(CharacterLimit("X", 280)), limitChoices("x".repeat(290), limits))
    }

    @Test
    fun halvesOnlyTextLongEnoughToHalve() {
        assertEquals(50, halfOf("x".repeat(100)))
        assertNull(halfOf("too short to halve"))
    }

    @Test
    fun anAnswerThatsTooLongOrLostALinkIsSentBackWithWhatsWrong() {
        val good = "Boot 4: https://spring.io/blog/boot-4 https://docs.spring.io/boot"
        assertNull(rewriteProblems(this.abstract, good, 100))
        assertNull(rewriteProblems(this.abstract, good, null))

        val long = rewriteProblems(this.abstract, good, 20)!!
        assertTrue("${good.length} characters long" in long && "less than 20" in long)

        val lost = rewriteProblems(this.abstract, "Boot 4 is out", 100)!!
        assertTrue("https://spring.io/blog/boot-4" in lost && "https://docs.spring.io/boot" in lost)

        val retry = retryPrompt("the request", "the answer", lost)
        assertTrue(retry.contains(lost) && retry.contains("the answer") && retry.endsWith("the request"))
    }
}
