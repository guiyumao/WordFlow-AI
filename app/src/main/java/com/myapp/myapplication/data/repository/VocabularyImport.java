package com.myapp.myapplication.data.repository;

import com.google.gson.Gson;
import com.myapp.myapplication.data.repository.VocabularyRepository.ImportSense;
import com.myapp.myapplication.data.repository.VocabularyRepository.ImportWord;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parser for user supplied word lists.
 *
 * <p>Two modes exist on purpose:</p>
 * <ul>
 *   <li>{@link #readTolerant(InputStream)} never throws on a bad row — it collects the row
 *       number and reason so the import preview can show exactly what will be skipped.</li>
 *   <li>{@link #read(InputStream)} keeps the historical strict contract: one bad row aborts the
 *       whole file. It is now implemented on top of the tolerant parser so both share one
 *       grammar.</li>
 * </ul>
 *
 * <p>Supported grammars: JSON array of objects, CSV with a {@code word,pos,meaning_zh} header,
 * and tab separated {@code word<TAB>pos<TAB>meaning} text. A bare one-word-per-line file is
 * rejected with an explicit message instead of inventing empty senses.</p>
 */
final class VocabularyImport {
    private static final int MAX_BYTES = 8 * 1024 * 1024;
    private static final int MAX_ROWS = 20000;
    private static final List<String> LEVELS = Arrays.asList("A1", "A2", "B1", "B2", "C1", "C2");

    private VocabularyImport() {
    }

    /** Outcome of a parse attempt, including everything that was rejected. */
    static class ParseResult {
        final List<ImportWord> words = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        int rawRows;
        int duplicateRows;
        int invalidRows;
        int missingSenseRows;

        int validRows() {
            return words.size();
        }
    }

    static List<ImportWord> read(InputStream input) throws IOException {
        ParseResult result = readTolerant(input);
        if (!result.errors.isEmpty()) {
            throw new IllegalArgumentException(result.errors.get(0));
        }
        if (result.words.isEmpty()) {
            throw new IllegalArgumentException("文件里没有可导入的词条");
        }
        return result.words;
    }

    static ParseResult readTolerant(InputStream input) throws IOException {
        String text = readText(input);
        ParseResult result = new ParseResult();
        if (text.startsWith("[")) {
            readJson(text, result);
        } else {
            String[] rows = text.split("\\R");
            String firstLine = rows.length == 0 ? "" : rows[0];
            if (firstLine.contains("\t") && !firstLine.contains(",")) {
                readTsv(rows, result);
            } else {
                readCsv(rows, result);
            }
        }
        if (result.rawRows > MAX_ROWS) {
            throw new IllegalArgumentException("每份文件最多 " + MAX_ROWS + " 条记录");
        }
        return result;
    }

    private static String readText(InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (bytes.size() + read > MAX_BYTES) {
                throw new IllegalArgumentException("词库文件最大为 8 MB");
            }
            bytes.write(buffer, 0, read);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8)
                .replaceFirst("^\uFEFF", "").trim();
    }

    // ------------------------------------------------------------------ JSON

    private static void readJson(String text, ParseResult result) {
        ImportWord[] parsed;
        try {
            parsed = new Gson().fromJson(text, ImportWord[].class);
        } catch (RuntimeException error) {
            throw new IllegalArgumentException("JSON 格式无法解析，请检查括号与字段名");
        }
        if (parsed == null) {
            return;
        }
        result.rawRows = parsed.length;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < parsed.length; i++) {
            accept(parsed[i], i + 2, seen, result);
        }
    }

    // ------------------------------------------------------------------ CSV

    private static void readCsv(String[] rows, ParseResult result) {
        if (rows.length == 0 || rows[0].trim().isEmpty()) {
            return;
        }
        List<String> header = columns(rows[0]);
        int wordIndex = header.indexOf("word");
        int posIndex = header.indexOf("pos");
        int zhIndex = header.indexOf("meaning_zh");
        if (wordIndex < 0 || posIndex < 0 || zhIndex < 0) {
            throw new IllegalArgumentException(
                    "CSV 需要 word、pos、meaning_zh 三列表头，或改用制表符分隔的 TXT");
        }
        final int enIndex = header.indexOf("meaning_en");
        final int cefrIndex = header.indexOf("cefr");
        final int wordColumn = wordIndex;
        final int posColumn = posIndex;
        final int zhColumn = zhIndex;

        Set<String> seen = new HashSet<>();
        for (int i = 1; i < rows.length; i++) {
            String row = rows[i];
            if (row.trim().isEmpty()) {
                continue;
            }
            result.rawRows++;
            List<String> fields;
            try {
                fields = columns(row);
            } catch (IllegalArgumentException error) {
                reject(result, i + 1, error.getMessage());
                continue;
            }
            if (fields.size() != header.size()) {
                reject(result, i + 1, "列数为 " + fields.size() + "，表头为 "
                        + header.size() + " 列");
                continue;
            }
            ImportSense sense = new ImportSense();
            sense.pos = fields.get(posColumn);
            sense.meaningZh = fields.get(zhColumn);
            sense.meaningEn = enIndex < 0 ? null : fields.get(enIndex);
            ImportWord word = new ImportWord();
            word.word = fields.get(wordColumn);
            word.cefr = cefrIndex < 0 ? null : fields.get(cefrIndex);
            word.senses = Collections.singletonList(sense);
            accept(word, i + 1, seen, result);
        }
    }

    // ------------------------------------------------------------------ TSV / TXT

    private static void readTsv(String[] rows, ParseResult result) {
        Set<String> seen = new HashSet<>();
        int start = 0;
        if (!rows[0].isEmpty() && rows[0].toLowerCase(Locale.ROOT).contains("word")) {
            start = 1;
        }
        for (int i = start; i < rows.length; i++) {
            String row = rows[i];
            if (row.trim().isEmpty()) {
                continue;
            }
            result.rawRows++;
            String[] fields = row.split("\t", -1);
            if (fields.length < 3) {
                reject(result, i + 1, "TXT 需要「单词<TAB>词性<TAB>中文释义」三列");
                continue;
            }
            ImportSense sense = new ImportSense();
            sense.pos = fields[1];
            sense.meaningZh = fields[2];
            ImportWord word = new ImportWord();
            word.word = fields[0];
            word.cefr = fields.length > 3 ? fields[3] : null;
            word.senses = Collections.singletonList(sense);
            accept(word, i + 1, seen, result);
        }
    }

    // ------------------------------------------------------------------ shared

    /** Validates one row, de-duplicates on the normalised spelling, and records rejections. */
    private static void accept(ImportWord word, int rowNumber, Set<String> seen,
                               ParseResult result) {
        if (word == null || word.word == null || word.word.trim().isEmpty()) {
            reject(result, rowNumber, "缺少英文单词");
            return;
        }
        if (word.senses == null || word.senses.isEmpty()) {
            result.missingSenseRows++;
            reject(result, rowNumber, "缺少释义，已跳过（不会写入空义项）");
            return;
        }
        try {
            validate(word, rowNumber);
        } catch (IllegalArgumentException error) {
            reject(result, rowNumber, error.getMessage());
            return;
        }
        if (!seen.add(word.word)) {
            result.duplicateRows++;
            return;
        }
        result.words.add(word);
    }

    private static void reject(ParseResult result, int rowNumber, String message) {
        result.invalidRows++;
        if (result.errors.size() < 50) {
            String detail = message == null ? "格式错误" : message;
            // Validate messages already start with "第 N 条"; avoid stacking two numbers.
            if (detail.startsWith("第 ")) {
                result.errors.add(detail);
            } else {
                result.errors.add("第 " + rowNumber + " 行：" + detail);
            }
        }
    }

    private static List<String> columns(String row) {
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < row.length(); i++) {
            char character = row.charAt(i);
            if (character == '"') {
                if (quoted && i + 1 < row.length() && row.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else {
                    quoted = !quoted;
                }
            } else if (character == ',' && !quoted) {
                fields.add(field.toString().trim());
                field.setLength(0);
            } else {
                field.append(character);
            }
        }
        if (quoted) {
            throw new IllegalArgumentException("CSV 引号未闭合，释义须位于同一行");
        }
        fields.add(field.toString().trim());
        return fields;
    }

    private static void validate(ImportWord word, int index) {
        if (word.word == null
                || !word.word.trim().matches("[a-zA-Z][a-zA-Z' -]{0,78}")) {
            throw new IllegalArgumentException("第 " + index + " 条不是有效的英文单词");
        }
        word.word = word.word.trim().toLowerCase(Locale.ROOT);
        word.cefr = word.cefr == null ? "" : word.cefr.trim().toUpperCase(Locale.ROOT);
        if (!word.cefr.isEmpty() && !LEVELS.contains(word.cefr)) {
            throw new IllegalArgumentException("第 " + index + " 条的 CEFR 等级须为 A1–C2");
        }
        for (ImportSense sense : word.senses) {
            if (sense == null || sense.pos == null || sense.pos.trim().isEmpty()
                    || sense.meaningZh == null || sense.meaningZh.trim().isEmpty()) {
                throw new IllegalArgumentException("第 " + index + " 条缺少词性或中文释义");
            }
            sense.pos = sense.pos.trim();
            sense.meaningZh = sense.meaningZh.trim();
        }
    }
}
