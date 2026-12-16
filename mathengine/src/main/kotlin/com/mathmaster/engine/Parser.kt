package com.mathmaster.engine

/** Parses infix mathematical expressions into [Expr], plus equations and systems. */
object Parser {

    fun parse(raw: String): Expr {
        val s = normalize(raw)
        if (s.isBlank()) throw MathException("التعبير فارغ / empty expression")
        val t = Tokenizer(s).tokenize()
        val p = RecursiveParser(t)
        val e = p.parseExpr()
        p.expectEnd()
        return Simplify.simplify(e)
    }

    /** Parsed equation lhs = rhs, moved to lhs - rhs = 0 form on demand. */
    fun parseEquation(raw: String): Equation {
        val s = normalize(raw).replace("==", "=")
        val parts = splitTopLevel(s, '=')
        if (parts.isEmpty()) throw MathException("معادلة غير صالحة")
        if (parts.size == 1) return Equation(parse(parts[0]), Expr.ZERO)
        if (parts.size > 2) throw MathException("معادلة تحتوي على أكثر من علامة يساوي")
        return Equation(parse(parts[0]), parse(parts[1]))
    }

    /** Parses "expr" or "f(x) = expr" style function definitions. */
    fun parseFunction(raw: String): Expr {
        val s = normalize(raw)
        val idx = s.indexOf('=')
        if (idx > 0 && !s.substring(0, idx).contains(">") && !s.substring(0, idx).contains("<")) {
            val left = s.substring(0, idx).trim()
            val right = s.substring(idx + 1)
            // y = f(x)  or  f(x) = ...  -> use right side
            if (left.matches(Regex("(y|f\\s*\\(\\s*x\\s*\\))"))) return parse(right)
        }
        return parse(s)
    }

    fun countVars(e: Expr): List<String> = e.freeVars().sorted()

    fun splitTopLevel(s: String, sep: Char): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        var barOpen = false
        var cur = StringBuilder()
        for (c in s) {
            when (c) {
                '(', '[', '{' -> { depth++; cur.append(c) }
                ')', ']', '}' -> { depth--; cur.append(c) }
                '|' -> { if (depth == 0) barOpen = !barOpen; cur.append(c) }
                sep -> if (depth == 0 && !barOpen) { out.add(cur.toString()); cur = StringBuilder() } else cur.append(c)
                else -> cur.append(c)
            }
        }
        out.add(cur.toString())
        return out.map { it.trim() }.filter { it.isNotEmpty() || out.size > 1 }
    }

    /** Normalises unicode maths input into plain ASCII operators. */
    fun normalize(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw) {
            val code = ch.code
            when {
                code in 0x0660..0x0669 -> sb.append(code - 0x0660)      // Arabic-Indic digits
                code in 0x06F0..0x06F9 -> sb.append(code - 0x06F0)      // Persian digits
                else -> sb.append(ch)
            }
        }
        return sb.toString()
            .replace("×", "*").replace("·", "*").replace("⋅", "*")
            .replace("÷", "/").replace("−", "-").replace("–", "-").replace("—", "-")
            .replace("π", "pi").replace("√", "sqrt").replace("∞", "inf")
            .replace("²", "^2").replace("³", "^3").replace("⁴", "^4")
            .replace("[", "(").replace("]", ")").replace("{", "(").replace("}", ")")
            .replace(",", ",")
    }
}

data class Equation(val lhs: Expr, val rhs: Expr) {
    /** f(x) = lhs - rhs */
    val zeroForm: Expr get() = Simplify.simplify(lhs.minus(rhs))
    override fun toString(): String = "${lhs.toText()} = ${rhs.toText()}"
    fun toLatex(): String = "${lhs.toLatex()} = ${rhs.toLatex()}"
}

private enum class TT { NUM, IDENT, OP, LPAREN, RPAREN, COMMA, BAR, END }

private data class Token(val type: TT, val text: String)

private class Tokenizer(private val s: String) {
    private var i = 0

    fun tokenize(): List<Token> {
        val out = mutableListOf<Token>()
        while (i < s.length) {
            val c = s[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || (c == '.' && i + 1 < s.length && s[i + 1].isDigit()) -> out.add(number())
                c.isLetter() || c == '_' -> out.add(ident())
                c == '(' -> { out.add(Token(TT.LPAREN, "(")); i++ }
                c == ')' -> { out.add(Token(TT.RPAREN, ")")); i++ }
                c == ',' -> { out.add(Token(TT.COMMA, ",")); i++ }
                c == '|' -> { out.add(Token(TT.BAR, "|")); i++ }
                c in "+-*/^!%" -> { out.add(Token(TT.OP, c.toString())); i++ }
                c == ':' -> { out.add(Token(TT.OP, "/")); i++ }
                c == '\'' -> { // prime notation  f'(x)
                    out.add(Token(TT.OP, "'")); i++
                }
                else -> throw MathException("رمز غير معروف: '$c'")
            }
        }
        out.add(Token(TT.END, ""))
        return out
    }

    private fun number(): Token {
        val start = i
        while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            val save = i
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (i < s.length && s[i].isDigit()) {
                while (i < s.length && s[i].isDigit()) i++
            } else i = save
        }
        return Token(TT.NUM, s.substring(start, i))
    }

    private fun ident(): Token {
        val start = i
        while (i < s.length && (s[i].isLetter() || s[i] == '_')) i++
        val letters = s.substring(start, i)
        if (!Functions.names.contains(letters.lowercase())) {
            while (i < s.length && s[i].isDigit()) i++
        }
        return Token(TT.IDENT, s.substring(start, i))
    }
}

private class RecursiveParser(private val tokens: List<Token>) {
    private var pos = 0
    private var barDepth = 0

    private fun peek(): Token = tokens[pos]
    private fun next(): Token = tokens[pos++]

    private fun isOp(c: Char) = peek().type == TT.OP && peek().text == c.toString()

    fun expectEnd() {
        if (peek().type != TT.END) throw MathException("رمز زائد في نهاية التعبير: '${peek().text}'")
    }

    fun parseExpr(): Expr {
        var left = parseTerm()
        while (peek().type == TT.OP && (peek().text == "+" || peek().text == "-")) {
            val op = next().text
            val right = parseTerm()
            left = if (op == "+") left.plus(right) else left.minus(right)
        }
        return left
    }

    private fun startsAtom(t: Token): Boolean =
        t.type == TT.NUM || t.type == TT.IDENT || t.type == TT.LPAREN ||
            (t.type == TT.BAR && barDepth == 0)

    private fun parseTerm(): Expr {
        var left = parseUnary()
        while (true) {
            if (peek().type == TT.OP && (peek().text == "*" || peek().text == "/")) {
                val op = next().text
                val right = parseUnary()
                left = if (op == "*") left.times(right) else left.div(right)
            } else if (startsAtom(peek())) {
                // implicit multiplication: 2x, 3sin(x), 2(x+1), 4|x|
                val right = parseUnary()
                left = left.times(right)
            } else break
        }
        return left
    }

    private fun parseUnary(): Expr {
        if (isOp('-')) { next(); return neg(parseUnary()) }
        if (isOp('+')) { next(); return parseUnary() }
        return parsePower()
    }

    private fun parsePower(): Expr {
        val base = parsePostfix()
        if (isOp('^')) {
            next()
            val exp = parseUnary()   // right associative, allows 2^-x
            return base.pow(exp)
        }
        return base
    }

    private fun parsePostfix(): Expr {
        var a = parseAtom()
        while (true) {
            if (isOp('!')) { next(); a = fn("fact", a) }
            else if (isOp('%')) { next(); a = a.div(Expr.n(100)) }
            else break
        }
        return a
    }

    private fun parseAtom(): Expr {
        val t = peek()
        return when (t.type) {
            TT.NUM -> { next(); Expr.Num(t.text.toDouble()) }
            TT.IDENT -> {
                next()
                val name = t.text
                val lower = name.lowercase()
                if (peek().type == TT.LPAREN && (lower in Functions.names || lower.startsWith("log"))) {
                    next()
                    val args = mutableListOf<Expr>()
                    if (peek().type != TT.RPAREN) {
                        args.add(parseExpr())
                        while (peek().type == TT.COMMA) { next(); args.add(parseExpr()) }
                    }
                    if (peek().type != TT.RPAREN) throw MathException("قوس إغلاق مفقود بعد $name")
                    next()
                    buildFn(lower, args)
                } else {
                    when (lower) {
                        "pi" -> Expr.v("pi")
                        "inf" -> Expr.v("inf")
                        else -> if (name.length > 1 && Functions.names.contains(lower)) {
                            // function without parenthesis, e.g. sin2x -> sin(2x)
                            buildFn(lower, listOf(parseUnary()))
                        } else Expr.Sym(name)
                    }
                }
            }
            TT.LPAREN -> {
                next()
                val e = parseExpr()
                if (peek().type != TT.RPAREN) throw MathException("قوس إغلاق مفقود ')'")
                next()
                e
            }
            TT.BAR -> {
                next()
                barDepth++
                val e = parseExpr()
                barDepth--
                if (peek().type != TT.BAR) throw MathException("قيمة مطلقة غير مغلقة '|'")
                next()
                fn("abs", e)
            }
            TT.OP -> {
                if (t.text == "'") throw MathException("الرمز ' غير مدعوم في التعبير")
                throw MathException("عامل غير متوقع: '${t.text}'")
            }
            else -> throw MathException("تعبير غير مكتمل")
        }
    }

    private fun buildFn(name: String, args: List<Expr>): Expr {
        val expected = Functions.arity[name]
        if (expected != null && args.size != expected && !(name == "log" && args.size == 2)) {
            if (!(name == "min" || name == "max" || name == "logb")) {
                if (args.size != expected) throw MathException("الدالة $name تتطلب $expected وسيط")
            }
        }
        return when {
            name == "log" && args.size == 2 -> fn("logb", args[0], args[1])
            name == "sqrt" -> Expr.Pow(args[0], Expr.Num(0.5)).let { tryHalf(it, args[0]) }
            else -> fn(name, *args.toTypedArray())
        }
    }

    private fun tryHalf(p: Expr, a: Expr): Expr =
        if (a is Expr.Num && a.value >= 0) Expr.Num(Math.sqrt(a.value)) else p
}

object Functions {
    val arity: Map<String, Int> = mapOf(
        "sin" to 1, "cos" to 1, "tan" to 1, "cot" to 1, "sec" to 1, "csc" to 1,
        "asin" to 1, "acos" to 1, "atan" to 1, "arcsin" to 1, "arccos" to 1, "arctan" to 1,
        "sinh" to 1, "cosh" to 1, "tanh" to 1, "asinh" to 1, "acosh" to 1, "atanh" to 1,
        "ln" to 1, "log" to 1, "log2" to 1, "log10" to 1, "exp" to 1, "sqrt" to 1, "cbrt" to 1,
        "abs" to 1, "sign" to 1, "floor" to 1, "ceil" to 1, "round" to 1, "fact" to 1,
        "gamma" to 1, "erf" to 1, "min" to 2, "max" to 2, "mod" to 2, "gcd" to 2, "atan2" to 2,
        "logb" to 2
    )

    val names: Set<String> = arity.keys
}
