package com.myapp.myapplication.data.remote.dto;

import static org.junit.Assert.*;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.util.UUID;

public class ScenePracticeDtosTest {
    @Test public void roomRoundTripRetainsImmutableUuidAndExactApiFields() {
        Gson gson = new Gson();
        var event = ScenePracticeDtos.Completion.create("  DOG  ", "  WALK   THE DOG！ ", false, true, 1785581000123L);
        var wire = gson.toJson(event);
        var document = JsonParser.parseString(wire).getAsJsonObject();
        assertEquals("dog|walk the dog", document.get("scene_key").getAsString());
        assertEquals("dog", document.get("target").getAsString());
        assertEquals("walk the dog", document.get("phrase").getAsString());
        assertFalse(document.get("first_independent").getAsBoolean());
        assertTrue(document.get("second_independent").getAsBoolean());
        assertEquals(1785581000123L, document.get("completed_at").getAsLong());
        assertEquals(UUID.fromString(event.id).toString(), event.id);
        assertEquals(7, document.size());
        assertEquals(wire, gson.toJson(gson.fromJson(wire, ScenePracticeDtos.Completion.class)));
        assertNotEquals(event.id, ScenePracticeDtos.Completion.create(
                "dog", "walk the dog", false, true, 1785581000123L).id);
    }

    @Test public void decodesWebAndAndroidHistoryAndPreservesSeparateOutcomes() {
        var history = new Gson().fromJson("{\"total\":23,\"items\":["
                + "{\"id\":\"x1\",\"platform\":\"web\",\"first_independent\":true,\"second_independent\":false},"
                + "{\"id\":\"x2\",\"platform\":\"android\",\"first_independent\":true,\"second_independent\":true}]}", 
                ScenePracticeDtos.History.class);
        assertEquals(23, history.total);
        assertEquals("web", history.items.get(0).platform);
        assertEquals(1, history.items.get(0).independentCount());
        assertEquals("android", history.items.get(1).platform);
        assertEquals(2, history.items.get(1).independentCount());
    }

    @Test public void canonicalizationAgreesWithWebAndBoundsUnicodeByCodePoint() {
        var event = ScenePracticeDtos.Completion.create("\u00a0I’VE!?\u00a0", "  I’VE\t\n DONE IT。", true, false, 2L);
        assertEquals("i've|i've done it", event.sceneKey);
        String longPhrase = "\ud801\udc00".repeat(170);
        var bounded = ScenePracticeDtos.Completion.create("safe", longPhrase, true, true, 2L);
        assertEquals(160, bounded.phrase.codePointCount(0, bounded.phrase.length()));
        assertEquals(128, bounded.sceneKey.codePointCount(0, bounded.sceneKey.length()));
        assertNull(ScenePracticeDtos.Completion.create(".", "", false, false, 2L));
    }
}
