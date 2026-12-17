package com.mathmaster.engine

import java.math.BigInteger

/**
 * Basic-maths drill generator.
 *
 * Every item is generated together with its answer computed *by the engine*, so a
 * question can never disagree with its key: the arithmetic is exact (BigInteger /
 * rational), and the worked steps are produced from the same values.
 */
object Exercises {

    enum class Category(val key: String) {
        ARITHMETIC("حساب"),
        FRACTIONS("كسور ونسب"),
        POWERS("أسس وجذور"),
        ALGEBRA("جبر"),
        CALCULUS("تفاضل وتكامل"),
        NUMBERTHEORY("نظرية الأعداد")
    }

    data class Item(
        val category: Category,
        val prompt: String,
        val answer: String,
        val steps: List<String>,
        val difficulty: Int,
        val seed: Long
    )

    /** Small deterministic PRNG so a seed reproduces the same exercise. */
    private class Rng(seed: Long) {
        private var state = if (seed == 0L) 0x9E3779B97F4A7C15uL.toLong() else seed
        fun next(): Long {
            state = state * 6364136223846793005L + 1442695040888963407L
            return state ushr 11
        }
        fun intIn(lo: Int, hi: Int): Int = lo + (next() % ((hi - lo + 1).toLong())).toInt()
        fun big(bits: Int): BigInteger {
            var v = BigInteger.ZERO
            var remaining = bits
            while (remaining > 0) {
                v = v.shiftLeft(31).add(BigInteger.valueOf((next() and 0x7FFFFFFF)))
                remaining -= 31
            }
            return v.max(BigInteger.ONE)
        }
    }

    private fun gcd(a: BigInteger, b: BigInteger): BigInteger = a.gcd(b)

    private fun reduce(num: BigInteger, den: BigInteger): Pair<BigInteger, BigInteger> {
        var n = num
        var d = den
        if (d.signum() < 0) {
            n = n.negate()
            d = d.negate()
        }
        val g = gcd(n.abs(), d).max(BigInteger.ONE)
        return Pair(n.divide(g), d.divide(g))
    }

    private fun rationalText(num: BigInteger, den: BigInteger): String {
        val (n, d) = reduce(num, den)
        return if (d == BigInteger.ONE) n.toString() else "$n/$d"
    }

    fun generate(category: Category, difficulty: Int, seed: Long): Item {
        val level = difficulty.coerceIn(1, 4)
        val rng = Rng(seed)
        return when (category) {
            Category.ARITHMETIC -> {
                val bits = 10 + level * 12
                val a = rng.big(bits)
                val b = rng.big(bits)
                val answer = a.multiply(b)
                Item(
                    category,
                    "احسب: ${a} × ${b}",
                    answer.toString(),
                    listOf(
                        "الضرب الطويل بعددين من ${a.bitLength()} و${b.bitLength()} بت",
                        "النتيجة = ${answer}",
                        "تحقق: ${answer} ÷ ${a} = ${answer.divide(a)}"
                    ),
                    level, seed
                )
            }
            Category.FRACTIONS -> {
                val d1 = BigInteger.valueOf(rng.intIn(2, 9).toLong() * level)
                val d2 = BigInteger.valueOf(rng.intIn(2, 9).toLong() * level)
                val n1 = BigInteger.valueOf(rng.intIn(1, d1.toInt() - 1).toLong())
                val n2 = BigInteger.valueOf(rng.intIn(1, d2.toInt() - 1).toLong())
                val num = n1.multiply(d2).add(n2.multiply(d1))
                val den = d1.multiply(d2)
                val (rn, rd) = reduce(num, den)
                Item(
                    category,
                    "اجمع الكسرين واختصر: $n1/$d1 + $n2/$d2",
                    rationalText(rn, rd),
                    listOf(
                        "توحيد المقام: ${n1.multiply(d2)}/$den + ${n2.multiply(d1)}/$den",
                        "الجمع: $num/$den",
                        "القسمة على gcd($num, $den) = ${gcd(num.abs(), den)} ⇒ $rn/$rd"
                    ),
                    level, seed
                )
            }
            Category.POWERS -> {
                val base = BigInteger.valueOf(rng.intIn(2, 4 + level).toLong())
                val exponent = rng.intIn(2, 2 + level)
                val power = base.pow(exponent)
                var noise = BigInteger.valueOf(7)
                if (base.mod(noise).signum() == 0) noise = BigInteger.valueOf(11)
                val target = power.multiply(noise)
                Item(
                    category,
                    "أوجد أصغر عدد صحيح k بحيث $target = $base^k × m (m غير قابل للقسمة على $base) ثم اذكر k",
                    exponent.toString(),
                    listOf(
                        "$base^$exponent = $power",
                        "$target = $power × $noise",
                        "لأن $noise لا يقبل القسمة على $base فالأس k = $exponent"
                    ),
                    level, seed
                )
            }
            Category.ALGEBRA -> {
                val a = BigInteger.valueOf(rng.intIn(2, 9).toLong())
                val x = BigInteger.valueOf(rng.intIn(-9, 9).toLong())
                val b = BigInteger.valueOf(rng.intIn(-20, 20).toLong())
                val c = a.multiply(x).add(b)
                Item(
                    category,
                    "حل المعادلة: ${a}x ${if (b.signum() < 0) "− ${b.abs()}" else "+ $b"} = $c",
                    x.toString(),
                    listOf(
                        "اطرح الطرف الحر: ${a}x = ${c.subtract(b)}",
                        "اقسم على $a: x = ${c.subtract(b)} ÷ $a = $x",
                        "التحقق: ${a}×$x ${if (b.signum() < 0) "− ${b.abs()}" else "+ $b"} = $c"
                    ),
                    level, seed
                )
            }
            Category.CALCULUS -> {
                val a = rng.intIn(1, 3)
                val b = rng.intIn(-5, 5)
                val x0 = rng.intIn(-3, 3)
                val f = { x: BigInteger -> BigInteger.valueOf(a.toLong()).multiply(x.multiply(x)).add(BigInteger.valueOf(b.toLong()).multiply(x)) }
                val slope = BigInteger.valueOf(2L * a).multiply(BigInteger.valueOf(x0.toLong())).add(BigInteger.valueOf(b.toLong()))
                Item(
                    category,
                    "إذا كانت f(x) = ${a}x² ${if (b < 0) "− ${-b}x" else "+ ${b}x"}, فما f′($x0)؟",
                    slope.toString(),
                    listOf(
                        "f′(x) = ${2 * a}x ${if (b < 0) "− ${-b}" else "+ $b"}",
                        "f′($x0) = ${2 * a}×($x0) ${if (b < 0) "− ${-b}" else "+ $b"} = $slope",
                        "ملاحظة: f($x0) = ${f(BigInteger.valueOf(x0.toLong()))} (قيمة الدالة، وليست المطلوب)"
                    ),
                    level, seed
                )
            }
            Category.NUMBERTHEORY -> {
                val a = BigInteger.valueOf(rng.intIn(12, 40 + level * 30).toLong())
                val b = BigInteger.valueOf(rng.intIn(12, 40 + level * 30).toLong())
                val g = gcd(a, b)
                Item(
                    category,
                    "أوجد gcd($a, $b)",
                    g.toString(),
                    listOf(
                        "خوارزمية إقليدس: gcd($a, $b)",
                        "gcd($b, ${a.mod(b)}) …",
                        "النتيجة: gcd = $g"
                    ),
                    level, seed
                )
            }
        }
    }

    /**
     * Compares a typed answer with the engine's key. Accepts `p/q`, integers,
     * decimals, and `a, b` pairs for two-root answers; tolerance only applies to
     * decimal input, never to exact integers or fractions.
     */
    fun check(key: String, typed: String): Boolean {
        val clean = typed.trim().replace(" ", "")
        if (clean.isEmpty()) return false
        val keyClean = key.trim().replace(" ", "")
        if (clean == keyClean) return true
        val keyPair = keyClean.split(",")
        val typedPair = clean.split(",")
        if (keyPair.size == 2 && typedPair.size == 2) {
            return check(keyPair[0], typedPair[0]) && check(keyPair[1], typedPair[1])
        }
        val keyFraction = keyClean.toRational()
        val typedFraction = clean.toRational()
        if (keyFraction != null && typedFraction != null) {
            return keyFraction.first.multiply(typedFraction.second) == typedFraction.first.multiply(keyFraction.second)
        }
        val keyValue = keyFraction?.let { it.first.toDouble() / it.second.toDouble() } ?: keyClean.toDoubleOrNull()
        val typedValue = typedFraction?.let { it.first.toDouble() / it.second.toDouble() } ?: clean.toDoubleOrNull()
        if (keyValue != null && typedValue != null && keyValue.isFinite() && typedValue.isFinite()) {
            return kotlin.math.abs(keyValue - typedValue) <= 1e-9 * kotlin.math.max(1.0, kotlin.math.abs(keyValue))
        }
        return false
    }

    private fun String.toRational(): Pair<BigInteger, BigInteger>? {
        val parts = split("/")
        return when (parts.size) {
            1 -> parts[0].toBigIntegerOrNull()?.let { Pair(it, BigInteger.ONE) }
            2 -> {
                val n = parts[0].toBigIntegerOrNull()
                val d = parts[1].toBigIntegerOrNull()
                if (n == null || d == null || d.signum() == 0) null else Pair(n, d)
            }
            else -> null
        }
    }
}
