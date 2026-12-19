package com.myapp.myapplication.ui.home;

import java.util.List;
import java.util.Locale;

/** Stable links to real bundled scenes; the original MemoryActivity owns practice and history. */
final class StudySceneCatalog {
    record Scene(String label, String phrase, String description, String photo, String credit, String license, String sourceUrl) {}

    static final List<Scene> SCENES = List.of(
            new Scene("日常招待", "a cup of coffee", "用自然的英文招待客人", "coffee_served.jpg", "Douglas Paul Perkins", "CC BY 3.0", "https://commons.wikimedia.org/wiki/File:Coffee_and_saucer.jpg"),
            new Scene("找药房", "a nearby pharmacy", "练习询问附近的药房", "pharmacy_shopfront.jpg", "Claireneon", "CC BY-SA 4.0", "https://commons.wikimedia.org/wiki/File:Uk_chemist_shop_front.jpg"),
            new Scene("图书馆自习", "library reading room", "在图书馆寻找阅览席", "library_reading_tables.jpg", "Shixart1985", "CC BY 2.0", "https://commons.wikimedia.org/wiki/File:Library_interior_with_wooden_tables_and_chairs_in_a_reading_space.jpg"),
            new Scene("渡船出行", "take the ferry", "用英语说明渡船行程", "lamma_passenger_ferry.jpg", "LN9267", "CC BY-SA 4.0", "https://commons.wikimedia.org/wiki/File:Wing_Yip_Chuen_Kee_Ferry_Aberdeen_to_Lamma_Island%28Sok_Kwu_Wan%29_20-04-2015.jpg"),
            new Scene("机场风向", "strong wind", "用风向袋分辨 wind 的义项", "wind_windsock.jpg", "Kreuzschnabel / Wikimedia Commons", "CC BY-SA 3.0", "https://commons.wikimedia.org/wiki/File:Flugplatz-Windsack.jpg"),
            new Scene("修自行车", "repair my bicycle", "在修车店提出请求", "repair_bicycle_man.jpg", "Stougard", "CC BY-SA 3.0", "https://commons.wikimedia.org/wiki/File:A_man_repairs_a_bike.jpg")
    );

    static List<Scene> search(String query) {
        String normalized = (query == null ? "" : query).trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (normalized.isEmpty()) return SCENES;
        return SCENES.stream().filter(scene ->
                (scene.label + " " + scene.phrase + " " + scene.description).toLowerCase(Locale.ROOT)
                        .contains(normalized)).collect(java.util.stream.Collectors.toList());
    }

    private StudySceneCatalog() {}
}
