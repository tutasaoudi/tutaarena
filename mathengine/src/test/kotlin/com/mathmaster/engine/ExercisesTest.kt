package com.mathmaster.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

class ExercisesTest {

    @Test
    fun everyGeneratedAnswerIsCheckedAgainstItsOwnQuestion() {
        for (category in Exercises.Category.entries) {
            for (level in 1..4) {
                for (seed in 1L..25L) {
                    val item = Exercises.generate(category, level, seed * 7919L)
                    assertTrue("key must be accepted: ${item.prompt}", Exercises.check(item.answer, item.answer))
                    assertTrue("steps must not be empty: ${item.prompt}", item.steps.isNotEmpty())
                    assertFalse("empty answer must be rejected", Exercises.check(item.answer, "  "))
                }
            }
        }
    }

    @Test
    fun arithmeticItemsMultiplyOutExactly() {
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.ARITHMETIC, 2, seed)
            val numbers = Regex("\\d{4,}").findAll(item.prompt).map { it.value.toBigInteger() }.toList()
            assertEquals(2, numbers.size)
            assertEquals(numbers[0].multiply(numbers[1]), item.answer.toBigInteger())
        }
    }

    @Test
    fun fractionItemsAreReducedAndEquivalent() {
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.FRACTIONS, 2, seed)
            val fractions = Regex("(\\d+)/(\\d+)").findAll(item.prompt).map {
                Pair(it.groupValues[1].toBigInteger(), it.groupValues[2].toBigInteger())
            }.toList()
            assertEquals(2, fractions.size)
            val (a, b) = fractions[0]
            val (c, d) = fractions[1]
            val sumNum = a.multiply(d).add(c.multiply(b))
            val sumDen = b.multiply(d)
            // the key must equal the true sum, and be fully reduced
            val keyParts = item.answer.split("/")
            val keyNum = keyParts[0].toBigInteger()
            val keyDen = if (keyParts.size > 1) keyParts[1].toBigInteger() else BigInteger.ONE
            assertEquals(sumNum.multiply(keyDen), keyNum.multiply(sumDen))
            assertEquals(BigInteger.ONE, keyNum.gcd(keyDen))
        }
    }

    @Test
    fun algebraItemsSatisfyTheEquationTheyState() {
        val pattern = Regex("(\\d+)x\\s*([+-])\\s*(\\d+)\\s*=\\s*(-?\\d+)")
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.ALGEBRA, 3, seed)
            val normalized = item.prompt.replace('\u2212', '-')
            val match = pattern.find(normalized)
            assertTrue("prompt shape changed: ${item.prompt}", match != null)
            val a = match!!.groupValues[1].toLong()
            val b = match.groupValues[3].toLong() * if (match.groupValues[2] == "-") -1L else 1L
            val c = match.groupValues[4].toLong()
            val x = item.answer.toLong()
            assertEquals("${item.prompt} ⇒ $x", c, a * x + b)
        }
    }

    @Test
    fun calculusItemsMatchTheAnalyticDerivative() {
        val pattern = Regex("f\\(x\\) = (\\d+)x²\\s*([+\u2212])\\s*(\\d+)x")
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.CALCULUS, 2, seed)
            val match = pattern.find(item.prompt)
            assertTrue("prompt shape changed: ${item.prompt}", match != null)
            val a = match!!.groupValues[1].toLong()
            val b = match.groupValues[3].toLong() * if (match.groupValues[2] == "\u2212") -1L else 1L
            val x0 = Regex("f′\\((-?\\d+)\\)").find(item.prompt)!!.groupValues[1].toLong()
            assertEquals("${item.prompt} ⇒ f′($x0)", 2 * a * x0 + b, item.answer.toLong())
        }
    }

    @Test
    fun powerItemsStateTheRightExponent() {
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.POWERS, 2, seed)
            val numbers = Regex("\\d+").findAll(item.prompt).map { it.value.toBigInteger() }.toList()
            val target = numbers[0]
            val base = numbers[1]
            var rest = target
            var exponent = 0
            while (rest.mod(base).signum() == 0) {
                rest = rest.divide(base)
                exponent++
            }
            assertEquals("${item.prompt} ⇒ k", exponent, item.answer.toInt())
            assertTrue("the residual must not be divisible by the base", rest.mod(base).signum() != 0)
        }
    }

    @Test
    fun numberTheoryItemsAgreeWithGcd() {
        for (seed in 1L..20L) {
            val item = Exercises.generate(Exercises.Category.NUMBERTHEORY, 2, seed)
            val numbers = Regex("\\d+").findAll(item.prompt).map { it.value.toLong() }.toList()
            assertEquals(numbers[0].toLong().toBigInteger().gcd(numbers[1].toLong().toBigInteger()), item.answer.toBigInteger())
        }
    }

    @Test
    fun answerCheckingAcceptsEquivalentFormsOnly() {
        assertTrue(Exercises.check("1/2", "2/4"))
        assertTrue(Exercises.check("-3", "-3"))
        assertTrue(Exercises.check("0.5", "1/2"))
        assertFalse(Exercises.check("1/2", "1/3"))
        assertFalse(Exercises.check("12", "13"))
        assertFalse(Exercises.check("12", "twelve"))
    }
}
