package com.myapp.myapplication.core.learn;

import org.junit.Test;
import static org.junit.Assert.*;

public class DrillRoundTest {
    @Test public void correctionDoesNotCountTwice(){
        var round=new DrillRound();
        assertTrue(round.check("campus"," Campus "));
        round.advance();
        assertFalse(round.check("academic","acdemic"));
        assertFalse(round.check("academic","acad"));
        assertTrue(round.check("academic","academic"));
        assertEquals(1,round.misses.size());
        assertEquals(1,round.firstPass);
        assertEquals(1,round.best);
        assertEquals(0,round.streak);
        round.advance();
        assertFalse(round.correcting);
    }
    @Test(expected=IllegalStateException.class) public void cannotSkipCorrection(){
        var round=new DrillRound();
        round.check("survey","");
        round.advance();
    }
    @Test public void mismatchPosition(){
        assertEquals(2,DrillRound.mismatch("academic","ACdemic"));
        assertEquals(3,DrillRound.mismatch("campus","cam"));
        assertEquals(3,DrillRound.mismatch("cat","cats"));
    }
}
