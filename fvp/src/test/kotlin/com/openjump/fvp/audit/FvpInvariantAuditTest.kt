package com.openjump.fvp.audit

import com.openjump.fvp.FvpConditionInput
import com.openjump.fvp.FvpConditionPoint
import com.openjump.fvp.FvpInputError
import com.openjump.fvp.FvpWarning
import com.openjump.fvp.GRAVITY
import com.openjump.fvp.fit
import com.openjump.fvp.jumpPoint
import com.openjump.fvp.sensitivityEnvelope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Formal invariant property-based tests and executable counterexamples for the `:fvp` module.
 *
 * Strictly separates:
 * - Part 1: Verified mathematical invariants (property-based generative tests, deterministic seeds).
 * - Part 2: Machine-verified counterexamples proving discovered defects in unmodified production code.
 */
class FvpInvariantAuditTest {

    // =========================================================================
    // PART 1: VERIFIED PROPERTY-BASED INVARIANTS (REGRESSION GUARDS)
    // =========================================================================

    @Test
    fun prop_jumpPoint_algebraicAndDimensionalIdentities() {
        val rng = Random(0xF79_0001L)
        repeat(1_000) {
            val massKg = rng.nextDouble(25.0, 220.0)
            val heightM = rng.nextDouble(0.02, 1.15)
            val pushOffM = rng.nextDouble(0.06, 0.78)

            val p = jumpPoint(massKg = massKg, heightM = heightM, pushOffM = pushOffM)

            // Inv FVP-01: Power identity P = F * V
            assertEquals(p.forceN * p.velocityMps, p.powerW, 1e-9 * maxOf(1.0, p.powerW))
            // Inv FVP-02: Strict positivity and weight floor F > m*g
            assertTrue("Force must exceed body weight m*g", p.forceN > massKg * GRAVITY)
            assertTrue("Mean velocity must be positive", p.velocityMps > 0.0)
            assertTrue("Mean power must be positive", p.powerW > 0.0)
            // Inv FVP-03: Velocity is strictly independent of mass; Force scales linearly with mass
            val p2 = jumpPoint(massKg = massKg * 1.75, heightM = heightM, pushOffM = pushOffM)
            assertEquals(p.velocityMps, p2.velocityMps, 1e-12)
            assertEquals(p.forceN * 1.75, p2.forceN, 1e-9 * p2.forceN)
            assertEquals(p.powerW * 1.75, p2.powerW, 1e-9 * p2.powerW)
            // Inv FVP-04: Takeoff velocity identity V_mean = sqrt(g * h / 2)
            assertEquals(sqrt(GRAVITY * heightM / 2.0), p.velocityMps, 1e-12)
        }
    }

    @Test
    fun prop_jumpPoint_monotonicityInHeightAndPushOff() {
        val rng = Random(0xF79_0002L)
        repeat(500) {
            val massKg = rng.nextDouble(40.0, 140.0)
            val h1 = rng.nextDouble(0.05, 0.55)
            val h2 = h1 + rng.nextDouble(0.01, 0.50)
            val hpo1 = rng.nextDouble(0.10, 0.40)
            val hpo2 = hpo1 + rng.nextDouble(0.02, 0.35)

            val pLowH = jumpPoint(massKg, h1, hpo1)
            val pHighH = jumpPoint(massKg, h2, hpo1)
            assertTrue(pHighH.forceN > pLowH.forceN)
            assertTrue(pHighH.velocityMps > pLowH.velocityMps)
            assertTrue(pHighH.powerW > pLowH.powerW)

            // Larger push-off distance at same jump height requires less mean force, same mean velocity
            val pLongHpo = jumpPoint(massKg, h1, hpo2)
            assertTrue(pLongHpo.forceN < pLowH.forceN)
            assertEquals(pLowH.velocityMps, pLongHpo.velocityMps, 1e-12)
            assertTrue(pLongHpo.powerW < pLowH.powerW)
        }
    }

    @Test
    fun prop_fit_exactRecoveryOnLinearNoiseFreeData() {
        val rng = Random(0xF79_0003L)
        repeat(500) {
            val bodyMassKg = rng.nextDouble(50.0, 120.0)
            val trueF0 = rng.nextDouble(1800.0, 4500.0)
            val trueV0 = rng.nextDouble(1.8, 4.2)
            val trueSfv = trueF0 / trueV0
            val count = rng.nextInt(3, 8)
            val vStart = trueV0 * rng.nextDouble(0.20, 0.35)
            val vEnd = trueV0 * rng.nextDouble(0.65, 0.85)

            val points = (0 until count).map { i ->
                val frac = i.toDouble() / (count - 1).toDouble()
                val v = vStart + (vEnd - vStart) * frac
                val f = trueF0 - trueSfv * v
                FvpConditionPoint(
                    conditionId = "c$i",
                    totalMassKg = bodyMassKg + i * 15.0,
                    heightM = (2.0 * v * v / GRAVITY).coerceIn(0.05, 1.1),
                    pushOffM = 0.38,
                    forceN = f,
                    velocityMps = v,
                    powerW = f * v,
                )
            }

            val profile = fit(points = points, bodyMassKg = bodyMassKg)
            assertEquals(trueF0, profile.f0N, 1e-7 * trueF0)
            assertEquals(-trueSfv, profile.slopeFv, 1e-7 * trueSfv)
            assertEquals(trueSfv, profile.sfvNsPerM, 1e-7 * trueSfv)
            assertEquals(-profile.slopeFv, profile.sfvNsPerM, 0.0)
            assertEquals(trueV0, profile.v0Mps, 1e-7 * trueV0)
            assertEquals(trueF0 * trueV0 / 4.0, profile.pmaxW, 1e-7 * (trueF0 * trueV0 / 4.0))
            assertEquals(1.0, profile.r2, 1e-9)
            assertEquals(profile.f0N / bodyMassKg, profile.f0RelNPerKg, 1e-9 * profile.f0RelNPerKg)
            assertEquals(profile.pmaxW / bodyMassKg, profile.pmaxRelWPerKg, 1e-9 * profile.pmaxRelWPerKg)
            assertFalse(FvpWarning.NON_PHYSICAL in profile.warnings)
        }
    }

    @Test
    fun prop_fit_rejectsNonFiniteInputs() {
        val valid = listOf(
            FvpConditionPoint("c0", 75.0, 0.35, 0.38, 1400.0, 1.31, 1834.0),
            FvpConditionPoint("c1", 115.0, 0.20, 0.38, 1750.0, 0.99, 1732.5),
        )
        var threw = false
        try {
            fit(valid, bodyMassKg = Double.NaN)
        } catch (_: FvpInputError) {
            threw = true
        }
        assertTrue("fit must reject NaN bodyMassKg", threw)
    }

    @Test
    fun prop_sensitivityEnvelope_containsNominalAndExpandsWithLowerFps() {
        val rng = Random(0xF79_0004L)
        repeat(100) {
            val massKg = rng.nextDouble(55.0, 100.0)
            val pushOffM = rng.nextDouble(0.28, 0.48)
            val loads = listOf(0.0, 20.0, 40.0, 60.0)
            val baseHeight = rng.nextDouble(0.32, 0.48)
            val heights = loads.mapIndexed { idx, _ -> (baseHeight - idx * 0.065).coerceAtLeast(0.08) }
            val conditions = loads.zip(heights).mapIndexed { i, (load, h) ->
                FvpConditionInput("c$i", massKg + load, h, pushOffM)
            }
            val flightTimesS = heights.map { h -> sqrt(8.0 * h / GRAVITY) }
            val env240 = sensitivityEnvelope(
                conditions = conditions,
                flightTimesS = flightTimesS,
                fpsPerCondition = List(conditions.size) { 240.0 },
                bodyMassKg = massKg,
            )
            val env60 = sensitivityEnvelope(
                conditions = conditions,
                flightTimesS = flightTimesS,
                fpsPerCondition = List(conditions.size) { 60.0 },
                bodyMassKg = massKg,
            )
            assertNotNull(env240)
            assertNotNull(env60)
            assertTrue(env240!!.f0MinN <= env240.f0NominalN && env240.f0NominalN <= env240.f0MaxN)
            assertTrue(env60!!.f0MinN <= env60.f0NominalN && env60.f0NominalN <= env60.f0MaxN)
            val span240 = env240.f0MaxN - env240.f0MinN
            val span60 = env60.f0MaxN - env60.f0MinN
            assertTrue("60 fps uncertainty span ($span60) must be >= 240 fps span ($span240)", span60 + 1e-6 >= span240)
        }
    }

    // =========================================================================
    // PART 2: EXECUTABLE COUNTEREXAMPLES (BUGS IN UNMODIFIED PRODUCTION CODE)
    // =========================================================================

    /**
     * AUDIT-04 (P0 — FIXED): `FvpCalculator.fit()` never leaks `+Infinity` into `f0N`, `v0Mps`,
     * `pmaxW`, or `pmaxRelWPerKg`:
     * - When `pmaxW` overflows while `f0N` and `sfv` are finite, `fit()` emits `NON_PHYSICAL` and
     *   sets `v0Mps`/`pmaxW`/`pmaxRelWPerKg` to `NaN` (never `+Infinity`).
     * - When `f0N` itself overflows to `+Infinity`, `fit()` rejects with `FvpInputError`.
     */
    @Test
    fun regression_AUDIT04_fitNeverLeaksPositiveInfinity() {
        val pmaxOverflowPoints = listOf(
            FvpConditionPoint("c0", 80.0, 0.35, 0.38, forceN = 1e300, velocityMps = 1.0, powerW = 1e300),
            FvpConditionPoint("c1", 100.0, 0.30, 0.38, forceN = 1e300 - 1e285, velocityMps = 2.0, powerW = 2e300),
            FvpConditionPoint("c2", 120.0, 0.25, 0.38, forceN = 1e300 - 2e285, velocityMps = 3.0, powerW = 3e300),
            FvpConditionPoint("c3", 140.0, 0.20, 0.38, forceN = 1e300 - 3e285, velocityMps = 4.0, powerW = 4e300),
        )
        val profile = fit(pmaxOverflowPoints, bodyMassKg = 80.0)
        assertTrue("pmaxW overflow must trigger NON_PHYSICAL", FvpWarning.NON_PHYSICAL in profile.warnings)
        assertTrue("v0Mps must be NaN when pmaxW overflows", profile.v0Mps.isNaN())
        assertTrue("pmaxW must be NaN when pmaxW overflows", profile.pmaxW.isNaN())
        assertTrue("pmaxRelWPerKg must be NaN when pmaxW overflows", profile.pmaxRelWPerKg.isNaN())
        assertTrue("f0N must remain finite", profile.f0N.isFinite())

        val f0OverflowPoints = listOf(
            FvpConditionPoint("c0", 80.0, 0.35, 0.38, forceN = 0.8e308, velocityMps = 6.0, powerW = 1e308),
            FvpConditionPoint("c1", 100.0, 0.30, 0.38, forceN = 0.6e308, velocityMps = 7.0, powerW = 1e308),
        )
        var threw = false
        try {
            fit(f0OverflowPoints, bodyMassKg = 80.0)
        } catch (_: FvpInputError) {
            threw = true
        }
        assertTrue("Overflowing f0N must be rejected with FvpInputError", threw)
    }

    /**
     * AUDIT-04b (P1 — FIXED): `FvpCalculator.fit()` rejects zero/negative force, velocity, or power.
     */
    @Test
    fun regression_AUDIT04b_fitRejectsNonPositiveForceVelocityOrPower() {
        val inconsistentPoints = listOf(
            FvpConditionPoint("c0", 80.0, 0.40, 0.38, forceN = 0.0, velocityMps = 1.5, powerW = 9999.0),
            FvpConditionPoint("c1", 100.0, 0.30, 0.38, forceN = 1000.0, velocityMps = 1.0, powerW = -500.0),
        )
        var threw = false
        try {
            fit(inconsistentPoints, bodyMassKg = 80.0)
        } catch (_: FvpInputError) {
            threw = true
        }
        assertTrue("fit() must reject zero/negative force, velocity, or power", threw)
    }
}
