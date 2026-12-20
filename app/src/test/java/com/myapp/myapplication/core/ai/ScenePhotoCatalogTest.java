package com.myapp.myapplication.core.ai;

import com.google.gson.Gson;
import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import static org.junit.Assert.*;

public class ScenePhotoCatalogTest {
    private static Path source(String path) {
        var p=Path.of("src/main",path);
        return Files.exists(p) ? p : Path.of("app/src/main",path);
    }

    @Test public void allSupplementalLessonsPassTheOfflineExerciseContract() throws Exception {
        var data=Files.readString(source("res/raw/learn_phrases.json"));
        var lessons=new Gson().fromJson(data,MemoryLesson[].class);
        var phrases=new HashSet<String>();
        for(var lesson:lessons){
            assertTrue(lesson.phrase,phrases.add(lesson.phrase));
            assertTrue(lesson.phrase,lesson.validFor(lesson.target));
            assertNotEquals(lesson.phrase,lesson.firstZh,lesson.secondZh);
        }
        assertFalse(phrases.isEmpty());
    }

    @Test public void packagedPicturesHaveCreditsAndExactSceneLinks() throws Exception {
        var gson=new Gson();
        var map=new HashMap<String,MemoryLesson>();
        for(String file:new String[]{"memory_lessons","learn_phrases","scene_photo_lessons","scene_cloud_lessons"}){
            var lessons=gson.fromJson(Files.readString(source("res/raw/"+file+".json")),MemoryLesson[].class);
            for(var lesson:lessons)if (lesson.validFor(lesson.target)) map.putIfAbsent(lesson.phrase,lesson);
        }
        var input=Files.readString(source("assets/"+ScenePhotoCatalog.MANIFEST));
        var rows=gson.fromJson(input,ScenePhotoCatalog.Photo[].class);
        var catalog=new ScenePhotoCatalog(new java.io.StringReader(input));
        assertEquals(93, rows.length);
        var keys=new HashSet<String>();
        for(var photo:rows){
            assertTrue(keys.add(photo.phrase()+"/"+photo.stage()));
            assertNotNull(photo.phrase(),map.get(photo.phrase()));
            assertEquals(photo,catalog.find(map.get(photo.phrase()),photo.stage().equals("second")));
            byte[] bytes=Files.readAllBytes(source("assets/"+ScenePhotoCatalog.DIRECTORY+photo.file()));
            assertTrue(bytes.length>2000 && bytes.length<2500000);
            assertEquals(0xff,bytes[0]&0xff);
            assertEquals(0xd8,bytes[1]&0xff);
        }
        try(var entries=Files.list(source("assets/"+ScenePhotoCatalog.DIRECTORY))){
            assertEquals(rows.length,entries.filter(file -> file.toString().endsWith(".jpg")).count());
        }
        var distinctFiles=new HashSet<String>();
        var newHeadwords=new HashSet<String>();
        for (var photo:rows) {
            assertTrue(photo.file(), distinctFiles.add(photo.file()));
            if (photo.file().startsWith("p8_")) newHeadwords.add(map.get(photo.phrase()).target);
        }
        assertEquals(10, newHeadwords.size());
        assertEquals(80, java.util.Arrays.stream(rows).map(p -> map.get(p.phrase()).target).distinct().count());

        var departure=map.get("depart from");
        assertEquals("p10_train_platform_six.jpg",catalog.find(departure,false).file());
        assertEquals("p10_terminal_two.jpg",catalog.find(departure,true).file());
        var grinder=map.get("grind coffee beans");
        assertEquals("p10_cafe_grinder_alt.jpg",catalog.find(grinder,false).file());
        assertEquals("p10_hand_grinder.jpg",catalog.find(grinder,true).file());
        var ticket=map.get("purchase a ticket");
        assertEquals("p10_train_ticket_machine.jpg",catalog.find(ticket,false).file());
        assertNull(catalog.find(ticket,true)); // A station machine doesn't illustrate exhibition admission.
        var generation=map.get("generate electricity");
        assertEquals("p8_solar_close.jpg",catalog.find(generation,false).file());
        assertEquals("p8_hydro_turbines.jpg",catalog.find(generation,true).file());
        assertEquals("p8_exit_arrow.jpg",catalog.find(map.get("indicate the direction"),false).file());
        assertEquals("p8_compass_rose.jpg",catalog.find(map.get("indicate the direction"),true).file());
        assertNull(catalog.find(map.get("link the two"),true)); // Linking database tables is not a physical bridge.
        generation.first="Wind turbines can generate electricity.";
        assertNull(catalog.find(generation,false)); // A different source of power must not inherit the roof photo.
        assertNotNull(catalog.find(generation,true));
        var telescope=map.get("the telescope");
        assertTrue(telescope.hasLicensedText());
        assertEquals("hubble_orbit.jpg",catalog.find(telescope,false).file());
        assertNull(catalog.find(telescope,true)); // The second scenario is about a different telescope.
        var digital=map.get("digital camera");
        assertTrue(digital.hasLicensedText());
        assertEquals("compact_digital_camera.jpg",catalog.find(digital,false).file());
        assertNull(catalog.find(digital,true)); // Do not show a standalone camera for a built-in phone camera.
        var access=map.get("provide access to");
        assertEquals("library_public_computers.jpg",catalog.find(access,false).file());
        assertEquals("park_footbridge.jpg",catalog.find(access,true).file());
        assertEquals("radio_recording_studio.jpg",catalog.find(map.get("record a message"),false).file());
        var air=map.get("strong wind");
        var coil=map.get("wind the usb cable");
        assertTrue(air.validFor("wind"));
        assertTrue(coil.validFor("wind"));
        assertEquals("wind_windsock.jpg",catalog.find(air,false).file());
        assertEquals("wind_coil_usb.jpg",catalog.find(coil,false).file());
        assertNull(catalog.find(air,true));
        assertNull(catalog.find(coil,true));
        assertNull(catalog.find(map.get("raise capital"),false));
        assertNotNull(catalog.find(map.get("capital city"),false));
        var apple=map.get("slice an apple");
        assertNotEquals(catalog.find(apple,false).file(),catalog.find(apple,true).file());
        apple.source="ai";
        assertNull(catalog.find(apple,false));
        apple.source="supplement";
        apple.first="A different exercise.";
        assertNull(catalog.find(apple,false));
        assertNotNull(catalog.find(apple,true));
        assertNull(catalog.find(map.get("walk the dog"),false)); // Existing dog artwork remains in the original renderer.
    }
}
