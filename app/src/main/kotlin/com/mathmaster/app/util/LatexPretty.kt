package com.mathmaster.app.util

/**
 * Converts the LaTeX produced by the math engine into readable Unicode text.
 * This is a small renderer for the subset of LaTeX the engine emits — it is
 * not a general LaTeX parser.
 */
object LatexPretty {

    private val symbols = listOf(
        "\\\\pm" to "±", "\\\\mp" to "∓", "\\\\cdot" to "·", "\\\\times" to "×", "\\\\div" to "÷",
        "\\\\infty" to "∞", "\\\\to" to "→", "\\\\rightarrow" to "→", "\\\\Rightarrow" to "⇒",
        "\\\\approx" to "≈", "\\\\neq" to "≠", "\\\\ne" to "≠", "\\\\le" to "≤", "\\\\leq" to "≤",
        "\\\\ge" to "≥", "\\\\geq" to "≥", "\\\\in" to "∈", "\\\\notin" to "∉", "\\\\subset" to "⊂",
        "\\\\cup" to "∪", "\\\\cap" to "∩", "\\\\forall" to "∀", "\\\\exists" to "∃",
        "\\\\pi" to "π", "\\\\alpha" to "α", "\\\\beta" to "β", "\\\\gamma" to "γ", "\\\\delta" to "δ",
        "\\\\epsilon" to "ε", "\\\\theta" to "θ", "\\\\lambda" to "λ", "\\\\mu" to "μ", "\\\\nu" to "ν",
        "\\\\xi" to "ξ", "\\\\rho" to "ρ", "\\\\sigma" to "σ", "\\\\tau" to "τ", "\\\\phi" to "φ",
        "\\\\varphi" to "φ", "\\\\chi" to "χ", "\\\\psi" to "ψ", "\\\\omega" to "ω",
        "\\\\Delta" to "Δ", "\\\\Sigma" to "Σ", "\\\\Omega" to "Ω", "\\\\Gamma" to "Γ", "\\\\Theta" to "Θ",
        "\\\\partial" to "∂", "\\\\nabla" to "∇", "\\\\int" to "∫", "\\\\iint" to "∬", "\\\\oint" to "∮",
        "\\\\sum" to "∑", "\\\\prod" to "∏", "\\\\lim" to "lim", "\\\\sqrt" to "√",
        "\\\\quad" to "   ", "\\\\qquad" to "     ", "\\\\," to " ", "\\\\;" to " ", "\\\\:" to " ",
        "\\\\!" to "", "\\\\\\\\" to " ; ", "\\\\left" to "", "\\\\right" to "", "\\\\!" to "",
        "\\\\mid" to "|", "\\\\lVert" to "‖", "\\\\rVert" to "‖", "\\\\|" to "‖", "\\\\% " to "%",
        "\\\\circ" to "°", "\\\\deg" to "°", "\\\\ldots" to "…", "\\\\dots" to "…", "\\\\cdots" to "⋯",
        "\\\\sim" to "~", "\\\\equiv" to "≡", "\\\\propto" to "∝", "\\\\hat" to "", "\\\\bar" to "",
        "\\\\overline" to "", "\\\\vec" to "", "\\\\mathcal{L}" to "ℒ", "\\\\mathcal" to "",
        "\\\\ell" to "ℓ", "\\\\prime" to "′", "\\\\angle" to "∠", "\\\\perp" to "⊥", "\\\\parallel" to "∥"
    )

    private fun findClosing(s: String, open: Int): Int {
        var depth = 0
        var i = open
        while (i < s.length) {
            when (s[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private fun replaceCommandWithArgs(input: String, command: String, render: (String, String?) -> String): String {
        var s = input
        var guard = 0
        while (guard++ < 200) {
            val idx = s.indexOf(command + "{")
            if (idx < 0) break
            var opt: String? = null
            var braceStart = idx + command.length
            if (braceStart < s.length && s[braceStart] == '[') {
                val optEnd = s.indexOf(']', braceStart)
                if (optEnd > 0) {
                    opt = s.substring(braceStart + 1, optEnd)
                    braceStart = optEnd + 1
                }
            }
            if (braceStart >= s.length || s[braceStart] != '{') { s = s.removeRange(idx, idx + command.length); continue }
            val end = findClosing(s, braceStart)
            if (end < 0) break
            val first = s.substring(braceStart + 1, end)
            var nextIdx = end + 1
            var second = ""
            if (command == "\\frac" || command == "\\binom") {
                if (nextIdx < s.length && s[nextIdx] == '{') {
                    val end2 = findClosing(s, nextIdx)
                    if (end2 > 0) {
                        second = s.substring(nextIdx + 1, end2)
                        nextIdx = end2 + 1
                    }
                }
            }
            s = s.substring(0, idx) + render(first, second) + s.substring(nextIdx)
        }
        return s
    }

    private val superscripts = mapOf(
        '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
        '-' to '⁻', '+' to '⁺', 'n' to 'ⁿ', '(' to '⁽', ')' to '⁾', 'i' to 'ⁱ'
    )

    private fun superscript(text: String): String {
        val clean = text.replace(" ", "")
        if (clean.all { superscripts.containsKey(it) }) return clean.map { superscripts[it] }.joinToString("")
        return "^(${text.trim()})"
    }

    private fun handleScripts(input: String): String {
        var s = input
        var guard = 0
        while (guard++ < 500) {
            val idxPow = s.indexOf("^{")
            val idxSub = s.indexOf("_{")
            val idx = when {
                idxPow < 0 -> idxSub
                idxSub < 0 -> idxPow
                else -> minOf(idxPow, idxSub)
            }
            if (idx < 0) break
            val end = findClosing(s, idx + 1)
            if (end < 0) break
            val content = s.substring(idx + 2, end)
            val rendered = if (s[idx] == '^') superscript(pretty(content))
            else "_" + (if (content.length > 2) "($content)" else content)
            s = s.substring(0, idx) + rendered + s.substring(end + 1)
        }
        // single character exponents: x^2
        s = Regex("\\^([0-9n])\\b").replace(s) { superscript(it.groupValues[1]) }
        return s
    }

    fun pretty(latex: String): String {
        if (latex.isBlank()) return ""
        var s = latex

        // matrices
        s = s.replace("\\begin{pmatrix}", "[ ")
            .replace("\\end{pmatrix}", " ]")
            .replace("\\begin{bmatrix}", "[ ")
            .replace("\\end{bmatrix}", " ]")
            .replace("\\begin{vmatrix}", "| ")
            .replace("\\end{vmatrix}", " |")
            .replace("\\begin{cases}", "{ ")
            .replace("\\end{cases}", " }")
            .replace("\\\\", " ; ")
            .replace("&", "  ")
        s = s.replace("\\text{", "\\mathrm{")

        s = replaceCommandWithArgs(s, "\\frac") { a, b -> fraction(a, b) }
        s = replaceCommandWithArgs(s, "\\binom") { a, b -> "C(${pretty(a)}, ${pretty(b)})" }
        s = replaceCommandWithArgs(s, "\\sqrt") { a, opt ->
            if (opt != null) "(${pretty(a)})^(1/${pretty(opt)})" else "√(${pretty(a).let { if (it.length > 1) it else it }})"
        }
        s = replaceCommandWithArgs(s, "\\mathrm") { a, _ -> pretty(a) }
        s = replaceCommandWithArgs(s, "\\operatorname") { a, _ -> pretty(a) }
        s = replaceCommandWithArgs(s, "\\overline") { a, _ -> pretty(a) + "\u0305" }
        s = replaceCommandWithArgs(s, "\\vec") { a, _ -> pretty(a) }

        for ((from, to) in symbols) s = s.replace(from, to)

        s = handleScripts(s)

        s = s.replace("\\{", "{").replace("\\}", "}")
        s = s.replace("{", "").replace("}", "")
        s = s.replace("~", " ")
        // collapse repeated spaces
        s = s.replace(Regex("[ \\t]{2,}"), "  ")
        return s.trim()
    }

    private fun fraction(a: String, b: String): String {
        val num = pretty(a)
        val den = pretty(b)
        val numFmt = if (needsParens(num)) "($num)" else num
        val denFmt = if (needsParens(den)) "($den)" else den
        return "$numFmt/$denFmt"
    }

    private fun needsParens(s: String): Boolean {
        if (s.length <= 1) return false
        var depth = 0
        for (c in s) {
            when (c) {
                '(' -> depth++
                ')' -> depth---
            }
            if (depth == 0 && (c == '+' || c == '-' || c == ' ')) return true
        }
        return false
    }
}
