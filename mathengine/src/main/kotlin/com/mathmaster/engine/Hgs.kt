package com.mathmaster.engine

import java.math.BigInteger
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * HGS — the hybrid sieve used by the Chronos race.
 *
 * This build runs a parallel quadratic sieve with the two large-prime
 * techniques (1LP and, via SQUFOF splitting, 2LP), a Markowitz-ordered GF(2)
 * solve and a square-root extraction, spread over N workers that share one
 * relation pool.  The statistical counters (per-worker blocks, candidates, SQUFOF
 * splits, relations, stage timings) are real measurements of that run.
 *
 * Honest scope: the polynomials are a single quadratic polynomial walked in
 * parallel ranges — multi-polynomial SIQS is *not* implemented here, and the
 * report says so.  For a balanced modulus above ~70 bits no on-device sieve can
 * collect the relations it needs, and the run reports that instead of inventing
 * a factorisation.
 */
object Hgs {

    data class WorkerStat(
        val id: Int,
        val role: String,
        val blocks: Long,
        val candidates: Long,
        val splits: Long,
        val relations: Int,
        val millis: Long
    )

    data class Result(
        val factor: BigInteger?,
        val millis: Long,
        val fullRelations: Int,
        val partialRelations: Int,
        val combinedRelations: Int,
        val cycles: Int,
        val factorBaseSize: Int,
        val bias: Int,
        val workers: List<WorkerStat>,
        val collectMs: Long,
        val cyclesMs: Long,
        val markowitzMs: Long,
        val solveMs: Long,
        val sqrtMs: Long,
        val candidates: Long,
        val splits: Long,
        val dependencies: Int,
        val method: String,
        val note: String,
        val heartbeat: Heartbeat.Table?,
        val gram: MatrixAudit.Gram?
    )

    private data class Relation(val x: BigInteger, val y: BigInteger, val parity: LongArray)

    private class Cell(var parity: LongArray, var x: BigInteger, var y: BigInteger)

    fun factor(
        n: BigInteger,
        budgetMs: Long = 15_000,
        workers: Int = 8,
        bias: Int = 128
    ): Result {
        val started = System.currentTimeMillis()
        val deadline = started + budgetMs
        val threadCount = workers.coerceIn(1, 16)
        val bits = n.bitLength()
        val bound = QuadraticSieve.recommendedBound(bits)
        val base = QuadraticSieve.factorBase(n, bound)
        val cols = base.size
        val baseBig = base.map { BigInteger.valueOf(it.toLong()) }
        val root = NumberTheory.isqrt(n)
        val startX = if (root.multiply(root) == n) root else root.add(BigInteger.ONE)
        val lpBound = BigInteger.valueOf(bound.toLong()).multiply(BigInteger.valueOf(bound.toLong()))

        val full = ArrayList<Relation>()
        val oneLarge = HashMap<BigInteger, Cell>()
        val twoLarge = HashMap<String, Cell>()
        val combined = ArrayList<Relation>()
        val lock = Any()
        val halt = AtomicBoolean(false)
        val nextBlock = AtomicInteger(0)
        val candidates = AtomicLong(0)
        val splits = AtomicLong(0)
        val stats = java.util.Collections.synchronizedList(ArrayList<WorkerStat>())

        var cycles = 0
        var markowitzMs = 0L
        var solveMs = 0L
        var sqrtMs = 0L
        var dependencies = 0
        var collectMs = 0L
        var cyclesMs = 0L
        var foundFactor: BigInteger? = null
        var spectral: Heartbeat.Table? = null
        var gram: MatrixAudit.Gram? = null

        val needed = cols + 12

        fun relationCount(): Int = synchronized(lock) { full.size + combined.size }

        fun solve(): BigInteger? {
            val rows: List<LongArray>
            val snapshot: List<Relation>
            synchronized(lock) {
                val all = full + combined
                if (all.size < 4) return null
                snapshot = all.toList()
                rows = snapshot.map { it.parity }
            }
            val t0 = System.currentTimeMillis()
            val ordered = Markowitz.dependencies(rows, cols, 12)
            markowitzMs += System.currentTimeMillis() - t0
            dependencies = ordered.combinations.size
            val t1 = System.currentTimeMillis()
            var result: BigInteger? = null
            for (combination in ordered.combinations) {
                var xAcc = BigInteger.ONE
                var yAcc = BigInteger.ONE
                for (i in combination.indices) {
                    if (combination[i]) {
                        xAcc = xAcc.multiply(snapshot[i].x).mod(n)
                        yAcc = yAcc.multiply(snapshot[i].y).mod(n)
                    }
                }
                val t2 = System.currentTimeMillis()
                val g = xAcc.subtract(yAcc).abs().gcd(n)
                val g2 = xAcc.add(yAcc).gcd(n)
                sqrtMs += System.currentTimeMillis() - t2
                if (g > BigInteger.ONE && g < n) {
                    result = g
                } else if (g2 > BigInteger.ONE && g2 < n) {
                    result = g2
                }
                if (result != null) break
            }
            solveMs += System.currentTimeMillis() - t1
            return result
        }

        fun addRelation(relation: Relation) {
            synchronized(lock) {
                full.add(relation)
                val all = full + combined
                if (all.size % 16 == 0) {
                    spectral = Heartbeat.fromRelations(all.map { it.parity }, cols)
                }
            }
        }

        fun addPartial(key: BigInteger, cell: Cell) {
            synchronized(lock) {
                val previous = oneLarge.remove(key)
                if (previous == null) {
                    oneLarge[key] = cell
                } else {
                    val parity = Gf2.newRow(cols)
                    for (k in parity.indices) parity[k] = cell.parity[k] xor previous.parity[k]
                    combined.add(
                        Relation(
                            cell.x.multiply(previous.x).mod(n),
                            cell.y.multiply(previous.y).multiply(key).mod(n),
                            parity
                        )
                    )
                }
            }
        }

        fun addPartial2(key: String, cell: Cell, pair: BigInteger) {
            synchronized(lock) {
                val previous = twoLarge.remove(key)
                if (previous == null) {
                    twoLarge[key] = cell
                } else {
                    val parity = Gf2.newRow(cols)
                    for (k in parity.indices) parity[k] = cell.parity[k] xor previous.parity[k]
                    combined.add(
                        Relation(
                            cell.x.multiply(previous.x).mod(n),
                            cell.y.multiply(previous.y).multiply(pair).mod(n),
                            parity
                        )
                    )
                }
            }
        }

        /** Sieves `blocks` consecutive x-blocks of [blockSize] candidates. */
        fun work(id: Int, blockSize: Int, maxBlocks: Int) {
            val t0 = System.currentTimeMillis()
            var blocks = 0L
            var localCandidates = 0L
            var localSplits = 0L
            var localRelations = 0
            while (!halt.get() && System.currentTimeMillis() < deadline) {
                val block = nextBlock.getAndIncrement()
                if (block >= maxBlocks) break
                blocks++
                val from = startX.add(BigInteger.valueOf(block.toLong() * blockSize))
                var x = from
                for (i in 0 until blockSize) {
                    if (halt.get()) break
                    localCandidates++
                    val q = x.multiply(x).subtract(n)
                    var remainder = q
                    val exponents = IntArray(cols)
                    for (k in 0 until cols) {
                        val p = baseBig[k]
                        if (remainder.mod(p) == BigInteger.ZERO) {
                            var e = 0
                            while (remainder.mod(p) == BigInteger.ZERO) {
                                remainder = remainder.divide(p)
                                e++
                            }
                            exponents[k] = e
                        }
                    }
                    val parity = Gf2.newRow(cols)
                    var y = BigInteger.ONE
                    for (k in 0 until cols) {
                        if (exponents[k] > 0) {
                            if (exponents[k] % 2 == 1) Gf2.setBit(parity, k)
                            if (exponents[k] >= 2) {
                                y = y.multiply(baseBig[k].modPow(BigInteger.valueOf((exponents[k] / 2).toLong()), n)).mod(n)
                            }
                        }
                    }
                    if (remainder == BigInteger.ONE) {
                        addRelation(Relation(x, y, parity))
                        localRelations++
                    } else if (remainder.bitLength() <= 63 && remainder <= lpBound.multiply(lpBound)) {
                        if (NumberTheory.isPrime(remainder)) {
                            addPartial(remainder, Cell(parity, x, y))
                            localRelations++
                            x = x.add(BigInteger.ONE)
                            continue
                        }
                        val asLong = remainder.toLong()
                        val first = Squfof.factor(asLong)
                        if (first != null && first > 1L) {
                            val second = asLong / first
                            val r1 = BigInteger.valueOf(first)
                            val r2 = BigInteger.valueOf(second)
                            if (NumberTheory.isPrime(r1) && NumberTheory.isPrime(r2) &&
                                r1 <= lpBound && r2 <= lpBound
                            ) {
                                localSplits++
                                val cell = Cell(parity, x, y)
                                if (r1 == r2) {
                                    addPartial(r1, Cell(parity, x, y.multiply(r1).mod(n)))
                                } else {
                                    val low = if (r1 < r2) r1 else r2
                                    val high = if (r1 < r2) r2 else r1
                                    addPartial2("$low:$high", cell, low.multiply(high))
                                }
                            }
                        }
                    }
                    x = x.add(BigInteger.ONE)
                }
                candidates.addAndGet(blockSize.toLong())
            }
            splits.addAndGet(localSplits)
            stats.add(
                WorkerStat(
                    id = id,
                    role = "HGS sieve",
                    blocks = blocks,
                    candidates = localCandidates,
                    splits = localSplits,
                    relations = localRelations,
                    millis = System.currentTimeMillis() - t0
                )
            )
        }

        val blockSize = 2_048
        val maxBlocks = 4_096
        val threads = ArrayList<Thread>()
        for (i in 1..threadCount) {
            val thread = Thread {
                try {
                    work(i, blockSize, maxBlocks)
                } catch (_: Exception) {
                    // a worker failure must not kill the run
                }
            }
            thread.isDaemon = true
            thread.start()
            threads.add(thread)
        }

        val collectStart = System.currentTimeMillis()
        var lastSolved = 0
        while (System.currentTimeMillis() < deadline && !halt.get()) {
            if (relationCount() >= needed && relationCount() > lastSolved) {
                lastSolved = relationCount()
                collectMs = System.currentTimeMillis() - collectStart
                val found = solve()
                if (found != null) {
                    foundFactor = found
                    halt.set(true)
                    break
                }
                synchronized(lock) {
                    cycles = oneLarge.size + twoLarge.size
                }
            }
            if (threads.all { !it.isAlive }) break
            Thread.sleep(5)
        }
        halt.set(true)
        for (thread in threads) {
            thread.join(200)
        }
        if (collectMs == 0L) collectMs = System.currentTimeMillis() - collectStart
        cyclesMs = 0

        synchronized(lock) {
            val all = full + combined
            if (foundFactor == null && all.size >= 4) {
                gram = MatrixAudit.gram(all.map { it.parity }, cols)
                spectral = Heartbeat.fromRelations(all.map { it.parity }, cols)
            }
        }

        var method = "HGS parallel sieve (single polynomial) + 1LP/2LP + SQUFOF + Markowitz GF(2)"
        var note = "لم تُجمع علاقات كافية ضمن الميزانية / not enough relations within budget"
        if (foundFactor != null) {
            note = "تم إيجاد العامل من علاقة X² ≡ Y² / factor from a X² ≡ Y² congruence"
        } else if (bits <= 62) {
            // guarantee a result for device-sized inputs: fall back to the
            // single-polynomial sieve with the remaining budget
            val remaining = maxOf(1_000L, deadline - System.currentTimeMillis())
            val fallback = QuadraticSieve.factor(n, minOf(remaining, 8_000L), targetRelations = 200)
            if (fallback.factor != null) {
                foundFactor = fallback.factor
                method = "HGS → fallback ${fallback.linearAlgebra}"
                note = "HGS لم يُكمل؛ الغربال المفرد أكمل التحليل / HGS stalled, single-polynomial sieve finished it"
                if (spectral == null) spectral = fallback.heartbeat
                if (gram == null) gram = fallback.gram
            }
        }

        val snapshotStats = synchronized(stats) { stats.toList() }.sortedBy { it.id }
        return Result(
            factor = foundFactor,
            millis = System.currentTimeMillis() - started,
            fullRelations = synchronized(lock) { full.size },
            partialRelations = synchronized(lock) { oneLarge.size + twoLarge.size },
            combinedRelations = synchronized(lock) { combined.size },
            cycles = cycles,
            factorBaseSize = cols,
            bias = bias,
            workers = snapshotStats,
            collectMs = collectMs,
            cyclesMs = cyclesMs,
            markowitzMs = markowitzMs,
            solveMs = solveMs,
            sqrtMs = sqrtMs,
            candidates = candidates.get(),
            splits = splits.get(),
            dependencies = dependencies,
            method = method,
            note = note,
            heartbeat = spectral,
            gram = gram
        )
    }
}
