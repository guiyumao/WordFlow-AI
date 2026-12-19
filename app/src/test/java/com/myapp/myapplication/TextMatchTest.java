package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.myapp.myapplication.core.speech.TextMatch;

import org.junit.Test;

import java.util.Arrays;

/**
 * Guards the shadowing comparison. These tests deliberately encode the limits of the algorithm:
 * coverage measures word overlap, not pronunciation quality, so a perfect score proves nothing
 * about the learner's accent and a bad score may be the recogniser's fault.
 */
public class TextMatchTest {

    @Test
    public void identicalSentenceIsExact() {
        TextMatch.Result result = TextMatch.compare("I would like a cup of tea", "I would like a cup of tea");
        assertTrue(result.exact);
        assertEquals(1.0, result.coverage, 0.0001);
        assertEquals(100, result.percent());
        assertTrue(result.missed.isEmpty());
        assertTrue(result.extra.isEmpty());
    }

    @Test
    public void caseAndPunctuationAreIgnored() {
        TextMatch.Result result = TextMatch.compare(
                "Hello, world!", "hello world");
        assertTrue(result.exact);
        assertEquals(100, result.percent());
    }

    @Test
    public void curlyApostropheDoesNotSplitTheWord() {
        // "don't" and "dont" must compare equal, otherwise every contraction looks misspoken.
        TextMatch.Result result = TextMatch.compare("I don\u2019t know", "i dont know");
        assertTrue(result.exact);
        assertEquals(100, result.percent());
    }

    @Test
    public void missingWordIsReportedWithoutCascading() {
        TextMatch.Result result = TextMatch.compare(
                "the quick brown fox jumps", "the quick fox jumps");
        assertFalse(result.exact);
        assertEquals(Arrays.asList("brown"), result.missed);
        assertTrue(result.extra.isEmpty());
        assertEquals(0.8, result.coverage, 0.0001);
        assertEquals(80, result.percent());
    }

    @Test
    public void insertedWordCountsAsExtraAndKeepsCoverage() {
        TextMatch.Result result = TextMatch.compare(
                "she reads books", "she really reads books");
        assertEquals(Arrays.asList("really"), result.extra);
        assertTrue(result.missed.isEmpty());
        assertEquals(100, result.percent());
    }

    @Test
    public void emptyHeardMeansNothingWasRecognised() {
        // Silence must not be scored as "0% pronunciation" — it is simply no input.
        TextMatch.Result result = TextMatch.compare("practice makes perfect", "   ");
        assertEquals(0, result.percent());
        assertFalse(result.exact);
        assertEquals(3, result.missed.size());
    }

    @Test
    public void emptyTargetIsNotAScoreOfZero() {
        // With no target there is nothing to align against, so the result must stay neutral
        // instead of blaming the learner for words they were never asked to say.
        TextMatch.Result result = TextMatch.compare("", "anything at all");
        assertEquals(0.0, result.coverage, 0.0001);
        assertFalse(result.exact);
        assertTrue(result.missed.isEmpty());
        assertTrue(result.extra.isEmpty());
        assertEquals("anything at all", result.normalizedHeard);
    }

    @Test
    public void completelyDifferentSentenceHasZeroCoverage() {
        TextMatch.Result result = TextMatch.compare("good morning", "see you later");
        assertEquals(0, result.percent());
        assertFalse(result.missed.isEmpty());
        assertFalse(result.extra.isEmpty());
    }

    @Test
    public void normalizeCollapsesWhitespaceAndHyphens() {
        assertEquals("state of the art", TextMatch.normalize("  State-of   the\tart  "));
        assertEquals("", TextMatch.normalize(null));
    }

    @Test
    public void tokensIgnoreEmptyFragments() {
        assertEquals(Arrays.asList("a", "b", "c"), TextMatch.tokens(" a , b ,, c "));
        assertTrue(TextMatch.tokens("   ").isEmpty());
    }

    @Test
    public void repeatedWordsAreMatchedOnceEach() {
        TextMatch.Result result = TextMatch.compare("very very good", "very good");
        assertEquals(2.0 / 3.0, result.coverage, 0.0001);
        assertEquals(Arrays.asList("very"), result.missed);
    }
}
