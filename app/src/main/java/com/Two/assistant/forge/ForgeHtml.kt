package com.Two.assistant.forge

object ForgeHtml {
    fun stripFences(raw: String): String {
        var text = raw.trim()
        if (text.startsWith("```html")) {
            text = text.removePrefix("```html").trim()
        } else if (text.startsWith("```")) {
            text = text.removePrefix("```").trim()
        }
        if (text.endsWith("```")) {
            text = text.removeSuffix("```").trim()
        }
        return text
    }

    fun looksLikeHtml(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("<!doctype html") || (lower.contains("<html") && lower.contains("<body"))
    }

    fun repairTruncated(html: String): String {
        var repaired = html
        if (!repaired.contains("</body>", ignoreCase = true)) {
            repaired += "\n</body>"
        }
        if (!repaired.contains("</html>", ignoreCase = true)) {
            repaired += "\n</html>"
        }
        return repaired
    }

    /**
     * Safety net script: fades in any content stuck at opacity 0 inside the viewport after 1.4s
     */
    fun withSafetyNet(html: String): String {
        val script = """
        <script>
        window.addEventListener('DOMContentLoaded', function() {
            setTimeout(function() {
                document.querySelectorAll('*').forEach(function(el) {
                    var style = window.getComputedStyle(el);
                    if (style.opacity === '0' && !el.hasAttribute('aria-hidden') && el.tagName !== 'CANVAS') {
                        el.style.opacity = '1';
                        el.style.transition = 'opacity 0.6s ease';
                    }
                });
            }, 1400);
        });
        </script>
        """.trimIndent()

        return if (html.contains("</head>", ignoreCase = true)) {
            html.replace("</head>", "$script\n</head>")
        } else {
            "$script\n$html"
        }
    }
}
