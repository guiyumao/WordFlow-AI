package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;

import com.myapp.myapplication.core.utils.Phonetics;

import org.junit.Test;

public class PhoneticsTest {

    @Test
    public void addsMissingSlashes() {
        assertEquals("/əˈdres/", Phonetics.wrap("əˈdres"));
        assertEquals("/əˈdres/", Phonetics.wrap("  əˈdres  "));
    }

    @Test
    public void keepsSingleLayerWhenSeedAlreadyHasSlashes() {
        assertEquals("/əˈdres/", Phonetics.wrap("/əˈdres/"));
        assertEquals("/əˈdres/", Phonetics.wrap("//əˈdres//"));
        assertEquals("/əˈdres/", Phonetics.wrap("/əˈdres"));
        assertEquals("/əˈdres/", Phonetics.wrap("əˈdres/"));
    }

    @Test
    public void blankOrSlashOnlyBecomesEmpty() {
        assertEquals("", Phonetics.wrap(null));
        assertEquals("", Phonetics.wrap(""));
        assertEquals("", Phonetics.wrap("   "));
        assertEquals("", Phonetics.wrap("/"));
        assertEquals("", Phonetics.wrap("//"));
        assertEquals("", Phonetics.wrap("/  /"));
    }
}