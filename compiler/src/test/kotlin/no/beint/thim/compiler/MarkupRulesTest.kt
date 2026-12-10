package no.beint.thim.compiler

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MarkupRulesTest {
    @Test
    fun `style attributes may only set custom properties`() {
        assertEquals(listOf("THIM-INLINE-STYLE"), codes("""<p style="color: red">x</p>"""))
        assertEquals(listOf("THIM-INLINE-STYLE"), codes("""<p style="--hue: 20; color: red">x</p>"""))
        assertEquals(listOf("THIM-INLINE-STYLE"), codes("""<p style="">x</p>"""))
        assertEquals(emptyList(), codes("""<p style="--hue: 20; --size: 2rem;">x</p>"""))
    }

    @Test
    fun `style elements are rejected`() {
        assertEquals(listOf("THIM-STYLE-ELEMENT"), codes("<style>p { color: red }</style>"))
    }

    @Test
    fun `email templates may carry styles but no script`() {
        assertEquals(emptyList(), codes("""<style>p { color: red }</style><p style="color: red">x</p>""", "email/receipt"))
        assertEquals(listOf("THIM-INLINE-SCRIPT"), codes("<script>go()</script>", "email/receipt"))
        assertEquals(listOf("THIM-INLINE-STYLE"), codes("""<p style="color: red">x</p>""", "emails/receipt"))
    }

    @Test
    fun `inline handlers are rejected`() {
        assertEquals(listOf("THIM-INLINE-HANDLER"), codes("""<button type="button" onclick="go()">x</button>"""))
        assertEquals(listOf("THIM-INLINE-HANDLER"), codes("""<form hx-on::after-request="this.reset()"></form>"""))
        assertEquals(listOf("THIM-INLINE-HANDLER"), codes("""<form hx-on:htmx:after:swap="go()"></form>"""))
        assertEquals(listOf("THIM-INLINE-HANDLER"), codes("""<a href="javascript:void(0)">x</a>"""))
        assertEquals(emptyList(), codes("""<a href="/one" data-on="x" hx-get="/next">x</a>"""))
    }

    @Test
    fun `inline script bodies are rejected and data blocks are allowed`() {
        assertEquals(listOf("THIM-INLINE-SCRIPT"), codes("<script>go()</script>"))
        assertEquals(listOf("THIM-INLINE-SCRIPT"), codes("""<script type="module">go()</script>"""))
        assertEquals(listOf("THIM-INLINE-SCRIPT"), codes("""<script th:text="${'$'}{code}"></script>"""))
        assertEquals(emptyList(), codes("""<script src="/app.js"></script><script type="module" th:src="@{/app.js}"></script>"""))
        assertEquals(emptyList(), codes("""<script type="application/json" id="data">{"a": 1}</script>"""))
        assertEquals(emptyList(), codes("""<script type="application/ld+json">{"a": 1}</script>"""))
    }

    @Test
    fun `problems carry the source location`() {
        val rules = MarkupRules()
        rules.check("page", TemplateParser("page", "<div>\n  <p style=\"color: red\">x</p>\n</div>").parse())
        assertTrue(rules.problems.single().startsWith("page.html:2:"), rules.problems.toString())
    }

    private fun codes(source: String, template: String = "page"): List<String> {
        val rules = MarkupRules()
        rules.check(template, TemplateParser(template, source).parse())
        return rules.problems.map { it.split(' ')[1] }
    }
}
