package com.royalepilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreSafetyTest {
    @Test fun modelInstallerHashesFileContentsDeterministically() {
        val file = java.io.File.createTempFile("royale-model-hash", ".bin")
        try {
            file.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                ModelAssetInstaller.sha256(file)
            )
        } finally {
            file.delete()
        }
    }

    private fun stats(r: Int, g: Int, b: Int, contrast: Int = 10) =
        GameScreenAnalyzer.RegionStats(r, g, b, 100, 0f, 20, contrast, 0f, 100)

    private fun slots(value: Int) = List(4) { stats(value, value, value) }

    @Test fun arenaTapGateRequiresSupportedLayoutAndVisibleArena() {
        assertFalse(SafeActionGate.allowsArenaTap(.5f, .5f, 400, 800, false, true))
        assertFalse(SafeActionGate.allowsArenaTap(.5f, .5f, 400, 800, true, false))
        assertFalse(SafeActionGate.allowsArenaTap(.5f, .5f, 800, 400, true, true))
        assertFalse(SafeActionGate.allowsArenaTap(.02f, .5f, 400, 800, true, true))
        assertFalse(SafeActionGate.allowsArenaTap(.5f, .90f, 400, 800, true, true))
        assertFalse(SafeActionGate.allowsArenaTap(Float.NaN, .5f, 400, 800, true, true))
        assertTrue(SafeActionGate.allowsArenaTap(.5f, .5f, 400, 800, true, true))
    }

    @Test fun tacticalPlannerNeverPlaysWithoutValidatedStrategy() {
        val cards = listOf(
            TacticalPlanner.HandCard("Knight", 3, .99f, true),
            TacticalPlanner.HandCard("Archers", 3, .99f, true),
            TacticalPlanner.HandCard("Fireball", 4, .99f, true),
            TacticalPlanner.HandCard("Giant", 5, .99f, true)
        )
        val threats = listOf(TacticalPlanner.Threat("unit", .5f, .5f, .99f, true))
        val decision = TacticalPlanner.decide(
            TacticalPlanner.Observation(cards, 10, .99f, threats, true, true)
        )
        assertEquals(TacticalPlanner.Action.WAIT, decision.action)
        assertNull(decision.cardName)
        assertNull(decision.x)
        assertNull(decision.y)
    }

    @Test fun tapCoordinatesRejectInvalidDimensionsAndNonFiniteValues() {
        assertFalse(NormalizedTapValidator.isValid(.5f, .5f, 0, 100))
        assertFalse(NormalizedTapValidator.isValid(.5f, .5f, 100, -1))
        assertFalse(NormalizedTapValidator.isValid(Float.NaN, .5f, 100, 100))
        assertFalse(NormalizedTapValidator.isValid(.5f, Float.POSITIVE_INFINITY, 100, 100))
        assertFalse(NormalizedTapValidator.isValid(1.01f, .5f, 100, 100))
        assertTrue(NormalizedTapValidator.isValid(0f, 1f, 100, 100))
    }

    @Test fun cardChangeRequiresThreeConsecutiveFrames() {
        val detector = CardSlotChangeDetector()
        detector.update(slots(100), 1)
        val changed = slots(140)
        assertTrue(detector.update(changed, 2).messages[0].contains("1/3"))
        assertTrue(detector.update(changed, 3).messages[0].contains("2/3"))
        assertTrue(detector.update(changed, 4).messages[0].contains("подтверждено"))
    }

    @Test fun transientChangeDoesNotConfirm() {
        val detector = CardSlotChangeDetector()
        detector.update(slots(100), 1)
        detector.update(slots(140), 2)
        val result = detector.update(slots(100), 3)
        assertTrue(result.messages[0].contains("без заметных изменений"))
    }

    @Test fun recognitionFreshnessRejectsMissingFutureAndExpiredFrames() {
        assertFalse(RecognitionFreshnessGate.isFresh(10_000L, 0L))
        assertFalse(RecognitionFreshnessGate.isFresh(10_000L, 10_001L))
        assertFalse(RecognitionFreshnessGate.isFresh(10_000L, 8_499L))
        assertTrue(RecognitionFreshnessGate.isFresh(10_000L, 8_500L))
        assertTrue(RecognitionFreshnessGate.isFresh(10_000L, 9_999L))
        assertFalse(RecognitionFreshnessGate.isFresh(10_000L, 9_000L, 0L))
        assertFalse(RecognitionFreshnessGate.isFresh(-1L, 1L))
    }

    @Test fun captureGateLimitsProcessingRateAndAllowsReset() {
        val gate = CaptureFrameGate(125L)
        assertTrue(gate.shouldProcess(1_000L))
        assertFalse(gate.shouldProcess(1_124L))
        assertTrue(gate.shouldProcess(1_125L))
        gate.reset()
        assertTrue(gate.shouldProcess(1_126L))
    }

    @Test fun portraitCalibrationRejectsLandscapeAndInvalidSizes() {
        assertTrue(ScreenLayoutValidator.supportsCurrentCalibration(688, 1536))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(1536, 688))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(0, 1536))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(1000, 1000))
        assertTrue(ScreenLayoutValidator.supportsCurrentCalibration(440, 1000))
        assertTrue(ScreenLayoutValidator.supportsCurrentCalibration(564, 1000))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(500, 1000))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(800, 1000))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(439, 1000))
        assertFalse(ScreenLayoutValidator.supportsCurrentCalibration(581, 1000))
    }

    @Test fun detectorResetRequiresNewBaseline() {
        val detector = CardSlotChangeDetector()
        detector.update(slots(100), 1)
        detector.reset()
        assertTrue(detector.update(slots(150), 2).messages.all { it == "сбор образца" })
    }

    @Test fun cardMatcherRejectsMissingTemplates() {
        val query = CardVisualFingerprint.Fingerprint(0L, IntArray(12))
        assertNull(CardVisualFingerprint.match(query, emptyList()))
    }

    @Test fun cardMatcherAcceptsOnlyStrongUnambiguousMatch() {
        val histogram = IntArray(12).also { it[1] = 1000 }
        val query = CardVisualFingerprint.Fingerprint(0x123456789abcdef0L, histogram)
        val exact = CardVisualFingerprint.Template("Knight", query)
        val other = CardVisualFingerprint.Template(
            "Archers",
            CardVisualFingerprint.Fingerprint(0L, IntArray(12))
        )
        assertTrue(CardVisualFingerprint.match(query, listOf(exact, other))?.cardName == "Knight")
        assertNull(CardVisualFingerprint.match(query, listOf(exact, exact.copy(cardName = "Duplicate"))))
    }

    @Test fun cardMatcherUsesSpatialAndGradientStructure() {
        val global = IntArray(12).also { it[2] = 1000 }
        val spatial = IntArray(16 * 8)
        val gradient = IntArray(16 * 8)
        for (cell in 0 until 16) {
            spatial[cell * 8 + (cell % 6)] = 1000
            gradient[cell * 8 + ((cell * 3) % 8)] = 1000
        }
        val query = CardVisualFingerprint.Fingerprint(0L, global, spatial, gradient)
        val exact = CardVisualFingerprint.Template("Knight", query)
        val shiftedSpatial = IntArray(spatial.size)
        val shiftedGradient = IntArray(gradient.size)
        for (cell in 0 until 16) {
            shiftedSpatial[cell * 8 + ((cell + 2) % 8)] = 1000
            shiftedGradient[cell * 8 + ((cell * 3 + 3) % 8)] = 1000
        }
        val distractor = CardVisualFingerprint.Template(
            "Archers",
            CardVisualFingerprint.Fingerprint(0L, global, shiftedSpatial, shiftedGradient)
        )
        assertTrue(CardVisualFingerprint.match(query, listOf(distractor, exact))?.cardName == "Knight")
        assertNull(CardVisualFingerprint.match(query, listOf(exact, exact.copy(cardName = "Duplicate"))))
    }

    @Test fun cardMatcherRejectsWeakVisualMatch() {
        val query = CardVisualFingerprint.Fingerprint(0L, IntArray(12))
        val unrelated = CardVisualFingerprint.Template(
            "Unrelated",
            CardVisualFingerprint.Fingerprint(-1L, IntArray(12) { 1000 })
        )
        assertNull(CardVisualFingerprint.match(query, listOf(unrelated)))
    }

    @Test fun elixirCtcDecoderAcceptsHighConfidenceSingleDigit() {
        val steps = Array(8) { FloatArray(11).also { it[0] = 0.95f } }
        steps[3] = FloatArray(11).also { it[8] = 0.97f }
        val result = ElixirDigitReader.decodeSteps(steps)
        assertEquals(7, result?.value)
        assertEquals(0.97f, result?.confidence ?: 0f, 0.0001f)
    }

    @Test fun elixirCtcDecoderRejectsBlankLowConfidenceAndInvalidValues() {
        val blank = Array(8) { FloatArray(11).also { it[0] = 0.99f } }
        assertNull(ElixirDigitReader.decodeSteps(blank))
        val low = Array(8) { FloatArray(11).also { it[0] = 0.95f } }
        low[2] = FloatArray(11).also { it[4] = 0.65f }
        assertNull(ElixirDigitReader.decodeSteps(low))
        val invalid = Array(8) { FloatArray(11).also { it[0] = 0.95f } }
        invalid[0][2] = Float.NaN
        assertNull(ElixirDigitReader.decodeSteps(invalid))
        val outOfRange = Array(8) { FloatArray(11).also { it[0] = 0.95f } }
        outOfRange[2] = FloatArray(11).also { it[5] = 1.5f }
        assertNull(ElixirDigitReader.decodeSteps(outOfRange))
    }

    @Test fun elixirCtcDecoderRejectsValuesAboveTen() {
        val steps = Array(8) { FloatArray(11).also { it[0] = 0.95f } }
        steps[1] = FloatArray(11).also { it[2] = 0.96f }
        steps[2] = FloatArray(11).also { it[0] = 0.97f }
        steps[3] = FloatArray(11).also { it[2] = 0.96f }
        assertNull(ElixirDigitReader.decodeSteps(steps))
    }

    @Test fun elixirCtcDecoderRejectsMalformedMultiDigitReadings() {
        val leadingZero = Array(8) { FloatArray(11).also { it[0] = 0.99f } }
        leadingZero[0] = FloatArray(11).also { it[1] = 0.99f }
        leadingZero[2] = FloatArray(11).also { it[1] = 0.99f }
        assertNull(ElixirDigitReader.decodeSteps(leadingZero))

        val tooManyDigits = Array(8) { FloatArray(11).also { it[0] = 0.99f } }
        tooManyDigits[0] = FloatArray(11).also { it[2] = 0.99f }
        tooManyDigits[2] = FloatArray(11).also { it[2] = 0.99f }
        tooManyDigits[4] = FloatArray(11).also { it[2] = 0.99f }
        assertNull(ElixirDigitReader.decodeSteps(tooManyDigits))
    }

    @Test fun cardMatchRequiresStrongSimilarityAndMargin() {
        assertTrue(CardEmbeddingAnalyzer.isConfidentMatch(0.80f, 0.20f))
        assertFalse(CardEmbeddingAnalyzer.isConfidentMatch(0.30f, 0.20f))
        assertFalse(CardEmbeddingAnalyzer.isConfidentMatch(0.80f, 0.02f))
        assertFalse(CardEmbeddingAnalyzer.isConfidentMatch(Float.NaN, 0.20f))
    }

    @Test fun cosineSimilarityNormalizesReferenceVectors() {
        val unit = floatArrayOf(1f, 0f, 0f)
        val sameDirectionDifferentMagnitude = floatArrayOf(5f, 0f, 0f)
        assertEquals(1f, CardEmbeddingAnalyzer.cosine(unit, sameDirectionDifferentMagnitude), 0.0001f)
    }

    @Test fun cosineSimilarityRejectsNonFiniteAndEmptyVectors() {
        assertEquals(-1f, CardEmbeddingAnalyzer.cosine(floatArrayOf(Float.NaN), floatArrayOf(1f)))
        assertEquals(-1f, CardEmbeddingAnalyzer.cosine(floatArrayOf(1f), floatArrayOf(Float.POSITIVE_INFINITY)))
        assertEquals(-1f, CardEmbeddingAnalyzer.cosine(floatArrayOf(0f), floatArrayOf(1f)))
        assertEquals(-1f, CardEmbeddingAnalyzer.cosine(floatArrayOf(1f), floatArrayOf(1f, 0f)))
    }

    @Test fun cardRecognitionNeedsTwoConsecutiveConfidentResults() {
        val filter = CardPredictionStabilityFilter()
        val first = CardEmbeddingAnalyzer.Prediction(0, "Knight", "Knight", .92f, .20f, true)
        val second = CardEmbeddingAnalyzer.Prediction(1, null, null, .91f, .18f, true)
        val initial = filter.update(listOf(first, second,
            CardEmbeddingAnalyzer.Prediction(2, "Archers", "Archers", .93f, .22f, true),
            CardEmbeddingAnalyzer.Prediction(3, "Fireball", "Fireball", .90f, .19f, true)))
        assertFalse(initial[0].confirmed)
        assertFalse(initial[1].confirmed)

        val stable = filter.update(listOf(first, second,
            CardEmbeddingAnalyzer.Prediction(2, "Archers", "Archers", .93f, .22f, true),
            CardEmbeddingAnalyzer.Prediction(3, "Fireball", "Fireball", .90f, .19f, true)))
        assertTrue(stable[0].confirmed)
        assertEquals("Knight", stable[0].name)
        assertTrue(stable[1].confirmed)
        assertNull(stable[1].name)
    }

    @Test fun cardRecognitionStreakResetsWhenPredictionChangesOrBecomesUncertain() {
        val filter = CardPredictionStabilityFilter()
        val knight = CardEmbeddingAnalyzer.Prediction(0, "Knight", "Knight", .92f, .20f, true)
        val archers = CardEmbeddingAnalyzer.Prediction(0, "Archers", "Archers", .93f, .22f, true)
        fun frame(slotZero: CardEmbeddingAnalyzer.Prediction) = listOf(
            slotZero,
            CardEmbeddingAnalyzer.Prediction(1, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(2, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(3, null, null, -1f, 0f, false)
        )
        filter.update(frame(knight))
        val changed = filter.update(frame(archers))
        assertFalse(changed[0].confirmed)
        val uncertain = filter.update(frame(
            CardEmbeddingAnalyzer.Prediction(0, null, "Archers", .61f, .03f, false)
        ))
        assertFalse(uncertain[0].confirmed)
        assertFalse(filter.update(frame(archers))[0].confirmed)
        assertTrue(filter.update(frame(archers))[0].confirmed)
    }

    @Test fun cardRecognitionFilterResetClearsAllStreaks() {
        val filter = CardPredictionStabilityFilter()
        val cards = (0..3).map { slot ->
            CardEmbeddingAnalyzer.Prediction(slot, "Card$slot", "Card$slot", .95f, .20f, true)
        }
        filter.update(cards)
        filter.reset()
        assertFalse(filter.update(cards).any { it.confirmed })
    }


    @Test fun elixirReadingNeedsTwoConsecutiveMatchingResults() {
        val filter = ElixirReadingStabilityFilter()
        assertNull(filter.update(ElixirDigitReader.Reading(5, .95f)))
        val stable = filter.update(ElixirDigitReader.Reading(5, .92f))
        assertEquals(5, stable?.value)
        assertNull(filter.update(ElixirDigitReader.Reading(6, .96f)))
        assertNull(filter.update(ElixirDigitReader.Reading(5, .96f)))
        assertEquals(5, filter.update(ElixirDigitReader.Reading(5, .96f))?.value)
    }

    @Test fun elixirReadingFilterRejectsInvalidAndResetsAfterMissingRead() {
        val filter = ElixirReadingStabilityFilter()
        filter.update(ElixirDigitReader.Reading(4, .94f))
        assertNull(filter.update(null))
        assertNull(filter.update(ElixirDigitReader.Reading(4, .94f)))
        assertNull(filter.update(ElixirDigitReader.Reading(11, .99f)))
        assertNull(filter.update(ElixirDigitReader.Reading(4, Float.NaN)))
        assertNull(filter.update(ElixirDigitReader.Reading(4, .94f)))
    }


    @Test fun elixirCtcDecoderAcceptsTenOnlyWithSeparatedDigits() {
        val steps = Array(8) { FloatArray(11).also { it[0] = 0.99f } }
        steps[1] = FloatArray(11).also { it[2] = 0.98f } // digit 1
        steps[3] = FloatArray(11).also { it[1] = 0.98f } // digit 0 after blank
        val reading = ElixirDigitReader.decodeSteps(steps)
        assertEquals(10, reading?.value)
    }

    @Test fun elixirCtcDecoderCollapsesRepeatedAdjacentDigitWithoutBlank() {
        val steps = Array(8) { FloatArray(11).also { it[0] = 0.99f } }
        steps[1] = FloatArray(11).also { it[4] = 0.98f } // digit 3
        steps[2] = FloatArray(11).also { it[4] = 0.97f } // repeated timestep, same CTC token
        val reading = ElixirDigitReader.decodeSteps(steps)
        assertEquals(3, reading?.value)
    }


    @Test fun cardStabilityFilterRejectsInconsistentConfirmedPrediction() {
        val filter = CardPredictionStabilityFilter()
        val inconsistent = CardEmbeddingAnalyzer.Prediction(
            0, null, "Knight", .99f, .30f, true
        )
        fun frame() = listOf(
            inconsistent,
            CardEmbeddingAnalyzer.Prediction(1, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(2, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(3, null, null, -1f, 0f, false)
        )
        assertFalse(filter.update(frame())[0].confirmed)
        assertFalse(filter.update(frame())[0].confirmed)
        assertFalse(filter.update(frame())[0].confirmed)
    }


    @Test fun cardAndElixirStabilityRequireFreshConsecutiveObservations() {
        val cardFilter = CardPredictionStabilityFilter()
        val card = CardEmbeddingAnalyzer.Prediction(0, "Knight", "Knight", .95f, .20f, true)
        fun cards() = listOf(
            card,
            CardEmbeddingAnalyzer.Prediction(1, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(2, null, null, -1f, 0f, false),
            CardEmbeddingAnalyzer.Prediction(3, null, null, -1f, 0f, false)
        )
        assertFalse(cardFilter.update(cards(), 1_000_000_000L)[0].confirmed)
        assertFalse(cardFilter.update(cards(), 2_600_000_001L)[0].confirmed)
        assertTrue(cardFilter.update(cards(), 2_700_000_000L)[0].confirmed)

        val elixirFilter = ElixirReadingStabilityFilter()
        assertNull(elixirFilter.update(ElixirDigitReader.Reading(6, .95f), 1_000_000_000L))
        assertNull(elixirFilter.update(ElixirDigitReader.Reading(6, .95f), 2_600_000_001L))
        assertEquals(6, elixirFilter.update(ElixirDigitReader.Reading(6, .95f), 2_700_000_000L)?.value)
    }

}
