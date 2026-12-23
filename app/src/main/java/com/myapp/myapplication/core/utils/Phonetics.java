package com.myapp.myapplication.core.utils;

/**
 * 音标展示工具：词库种子里的音标自带首尾 "/"（如 "/əˈdres/"），
 * 朗读页若再包一层会显示成 "//əˈdres//"。统一在这里收口，保证只包一层。
 */
public final class Phonetics {

    private Phonetics() {
    }

    /** 返回带单层斜杠的音标；空值或只有斜杠时返回空串。 */
    public static String wrap(String phonetic) {
        if (phonetic == null) return "";
        String body = phonetic.trim();
        while (body.startsWith("/")) body = body.substring(1).trim();
        while (body.endsWith("/")) body = body.substring(0, body.length() - 1).trim();
        return body.isEmpty() ? "" : "/" + body + "/";
    }
}