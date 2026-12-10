package no.beint.thim.compiler

/**
 * Rules every template must meet, with no setting to relax them. Styling belongs in
 * stylesheets and behaviour in script files, so pages can be served under a strict
 * Content-Security-Policy and a design token cannot be bypassed from markup. Templates
 * under email/ are email documents: mail clients ignore stylesheets, so they may carry
 * style attributes and <style> elements, but never script.
 */
internal class MarkupRules {
    val problems = mutableListOf<String>()

    fun check(templateName: String, nodes: List<Node>) {
        val email = templateName.startsWith(EMAIL_PREFIX)
        nodes.asSequence().flatMap(Node::elements).forEach { check(it, email) }
    }

    private fun check(element: ElementNode, email: Boolean) {
        element.attributes.forEach { (name, value) ->
            val plain = name.removePrefix("th:")
            val location = element.attributeLocations[name] ?: element.location
            when {
                handlerAttribute.matches(plain) || plain.startsWith("hx-on:") || plain.startsWith("hx-on-") ->
                    report("THIM-INLINE-HANDLER", location, "$name holds inline script; attach the listener from a script file")
                plain in urlAttributes && value?.trimStart()?.startsWith("javascript:", ignoreCase = true) == true ->
                    report("THIM-INLINE-HANDLER", location, "$name holds a javascript: URL; attach the listener from a script file")
                plain == "style" && !email && !onlyCustomProperties(value) ->
                    report(
                        "THIM-INLINE-STYLE",
                        location,
                        "a style attribute may only set custom properties (style=\"--name: value\"); move declarations to a stylesheet",
                    )
            }
        }
        when (element.name) {
            "style" -> if (!email) {
                report("THIM-STYLE-ELEMENT", element.location, "<style> belongs in a stylesheet linked with th:href=\"@{...}\"")
            }
            "script" -> if (inlineScript(element)) {
                report(
                    "THIM-INLINE-SCRIPT",
                    element.location,
                    "inline <script> belongs in a script file linked with th:src=\"@{...}\"; pass values in data-* attributes or a type=\"application/json\" block",
                )
            }
        }
    }

    private fun onlyCustomProperties(value: String?): Boolean {
        val declarations = value.orEmpty().split(';').map(String::trim).filter(String::isNotEmpty)
        return declarations.isNotEmpty() && declarations.all(customPropertyDeclaration::containsMatchIn)
    }

    private fun inlineScript(element: ElementNode): Boolean {
        val attributes = element.attributes
        if ("src" in attributes || "th:src" in attributes) return false
        val type = attributes["type"]?.trim()?.lowercase().orEmpty()
        if (type !in scriptTypes) return false
        return "th:text" in attributes || "th:utext" in attributes ||
            element.children.any { it is RawNode && it.value.isNotBlank() }
    }

    private fun report(code: String, location: SourceLocation, message: String) {
        problems += "$location $code $message"
    }

    private companion object {
        const val EMAIL_PREFIX = "email/"
        val handlerAttribute = Regex("on[a-z]+")
        val customPropertyDeclaration = Regex("^--[A-Za-z0-9_-]+\\s*:")
        val urlAttributes = setOf("href", "action", "formaction", "src")
        val scriptTypes = setOf("", "module", "text/javascript", "application/javascript")
    }
}
