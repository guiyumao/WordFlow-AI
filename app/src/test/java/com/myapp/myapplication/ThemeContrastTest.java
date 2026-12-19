package com.myapp.myapplication;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline WCAG 2.1 contrast guard for the eight themes.
 *
 * <p>Parses {@code src/main/res/values/theme_palettes.xml} directly so the assertion runs
 * against the same values the app ships, and fails if a token pair drops below its target.
 * Body-size text must reach 4.5:1; gradient end-stops used as decorative fills behind
 * labels must reach 3:1 (WCAG large-text / non-text threshold).</p>
 */
public class ThemeContrastTest {

    private static final String[] THEMES = {"tech", "light", "forest", "sakura", "mono", "ink", "paper", "dream"};
    private static final double BODY = 4.5;
    private static final double DECOR = 3.0;

    private static final String[][] BODY_PAIRS = {
            {"text_primary", "bg"},
            {"text_primary", "card"},
            {"text_secondary", "bg"},
            {"text_secondary", "card"},
            {"text_hint", "bg"},
            {"text_hint", "card"},
            {"accent", "card"},
            {"accent", "bg"},
            {"success", "card"},
            {"warning", "card"},
            {"error", "card"},
            {"on_primary", "primary"}
    };

    @Test
    public void everyThemeMeetsWcagTargets() throws IOException {
        Map<String, Integer> colors = loadPalette();
        assertEquals("palette token count", 176, colors.size());

        List<String> failures = new ArrayList<>();
        double worst = Double.MAX_VALUE;
        String worstPair = "";
        int checked = 0;

        for (String theme : THEMES) {
            for (String[] pair : BODY_PAIRS) {
                checked++;
                Integer fg = colors.get(key(theme, pair[0]));
                Integer bg = colors.get(key(theme, pair[1]));
                assertTrue("missing token " + key(theme, pair[0]), fg != null);
                assertTrue("missing token " + key(theme, pair[1]), bg != null);
                double ratio = contrast(fg, bg);
                if (ratio < worst) {
                    worst = ratio;
                    worstPair = theme + "." + pair[0] + " on " + pair[1];
                }
                if (ratio < BODY) {
                    failures.add(String.format("%s/%s on %s = %.2f (< %.1f)", theme, pair[0], pair[1], ratio, BODY));
                }
            }
            // Gradient end stop is a decorative fill; labels are guaranteed by wfPrimary.
            double endRatio = contrast(colors.get(key(theme, "on_primary")), colors.get(key(theme, "primary_end")));
            checked++;
            if (endRatio < DECOR) {
                failures.add(String.format("%s/on_primary on primary_end = %.2f (< %.1f)", theme, endRatio, DECOR));
            }
        }

        System.out.println("[ThemeContrastTest] pairs=" + checked + " worst=" + worstPair
                + " ratio=" + String.format("%.2f", worst));
        assertTrue("WCAG contrast failures:\n" + String.join("\n", failures), failures.isEmpty());
    }

    private static String key(String theme, String role) {
        return "t_" + theme + "_" + role;
    }

    private static Map<String, Integer> loadPalette() throws IOException {
        File file = resolve();
        Map<String, Integer> colors = new LinkedHashMap<>();
        Matcher matcher = Pattern.compile("<color name=\"([^\"]+)\">#([0-9A-Fa-f]{6,8})</color>")
                .matcher(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        while (matcher.find()) {
            String hex = matcher.group(2);
            if (hex.length() == 8) {
                hex = hex.substring(2);
            }
            colors.put(matcher.group(1), Integer.parseInt(hex, 16));
        }
        return colors;
    }

    private static File resolve() {
        String[] candidates = {
                "src/main/res/values/theme_palettes.xml",
                "app/src/main/res/values/theme_palettes.xml",
                "../app/src/main/res/values/theme_palettes.xml"
        };
        for (String candidate : candidates) {
            File file = new File(candidate);
            if (file.isFile()) return file;
        }
        throw new IllegalStateException("theme_palettes.xml not found from " + new File(".").getAbsolutePath());
    }

    private static double contrast(int rgbA, int rgbB) {
        double la = luminance(rgbA);
        double lb = luminance(rgbB);
        double hi = Math.max(la, lb);
        double lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    private static double luminance(int rgb) {
        double r = linear(((rgb >> 16) & 0xFF) / 255.0);
        double g = linear(((rgb >> 8) & 0xFF) / 255.0);
        double b = linear((rgb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linear(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
