package com.newtube.mobile.ui.playback;

import java.util.HashMap;
import java.util.Map;

/**
 * Offline Devanagari-to-Hinglish (Romanized Hindi) transliterator.
 * Leaves Bengali, English, and other scripts completely untouched.
 */
public final class HinglishTransliterator {
    private static final Map<Character, String> VOWELS = new HashMap<>();
    private static final Map<Character, String> MATRAS = new HashMap<>();
    private static final Map<Character, String> CONSONANTS = new HashMap<>();

    static {
        VOWELS.put('\u0905', "a");   // अ
        VOWELS.put('\u0906', "aa");  // आ
        VOWELS.put('\u0907', "i");   // इ
        VOWELS.put('\u0908', "ee");  // ई
        VOWELS.put('\u0909', "u");   // उ
        VOWELS.put('\u090A', "oo");  // ऊ
        VOWELS.put('\u090B', "ri");  // ऋ
        VOWELS.put('\u090F', "e");   // ए
        VOWELS.put('\u0910', "ai");  // ऐ
        VOWELS.put('\u0913', "o");   // ओ
        VOWELS.put('\u0914', "au");  // औ
        VOWELS.put('\u0911', "o");   // ऑ
        VOWELS.put('\u090D', "e");   // ऍ

        MATRAS.put('\u093E', "a");   // ा
        MATRAS.put('\u093F', "i");   // ि
        MATRAS.put('\u0940', "ee");  // ी
        MATRAS.put('\u0941', "u");   // ु
        MATRAS.put('\u0942', "oo");  // ू
        MATRAS.put('\u0943', "ri");  // ृ
        MATRAS.put('\u0947', "e");   // े
        MATRAS.put('\u0948', "ai");  // ै
        MATRAS.put('\u094B', "o");   // ो
        MATRAS.put('\u094C', "au");  // ौ
        MATRAS.put('\u0949', "o");   // ॉ
        MATRAS.put('\u0945', "e");   // ऍ

        CONSONANTS.put('\u0915', "k");   // क
        CONSONANTS.put('\u0916', "kh");  // ख
        CONSONANTS.put('\u0917', "g");   // ग
        CONSONANTS.put('\u0918', "gh");  // घ
        CONSONANTS.put('\u0919', "ng");  // ङ
        CONSONANTS.put('\u091A', "ch");  // च
        CONSONANTS.put('\u091B', "chh"); // छ
        CONSONANTS.put('\u091C', "j");   // ज
        CONSONANTS.put('\u091D', "jh");  // झ
        CONSONANTS.put('\u091E', "ny");  // ञ
        CONSONANTS.put('\u091F', "t");   // ट
        CONSONANTS.put('\u0920', "th");  // ठ
        CONSONANTS.put('\u0921', "d");   // ड
        CONSONANTS.put('\u0922', "dh");  // ढ
        CONSONANTS.put('\u0923', "n");   // ण
        CONSONANTS.put('\u0924', "t");   // त
        CONSONANTS.put('\u0925', "th");  // थ
        CONSONANTS.put('\u0926', "d");   // द
        CONSONANTS.put('\u0927', "dh");  // ध
        CONSONANTS.put('\u0928', "n");   // न
        CONSONANTS.put('\u0929', "n");   // ऩ
        CONSONANTS.put('\u092A', "p");   // प
        CONSONANTS.put('\u092B', "ph");  // फ
        CONSONANTS.put('\u092C', "b");   // ब
        CONSONANTS.put('\u092D', "bh");  // भ
        CONSONANTS.put('\u092E', "m");   // म
        CONSONANTS.put('\u092F', "y");   // य
        CONSONANTS.put('\u0930', "r");   // र
        CONSONANTS.put('\u0931', "r");   // ऱ
        CONSONANTS.put('\u0932', "l");   // ल
        CONSONANTS.put('\u0933', "l");   // ळ
        CONSONANTS.put('\u0935', "v");   // व
        CONSONANTS.put('\u0936', "sh");  // श
        CONSONANTS.put('\u0937', "sh");  // ष
        CONSONANTS.put('\u0938', "s");   // स
        CONSONANTS.put('\u0939', "h");   // ह
        // Nukta consonants
        CONSONANTS.put('\u0958', "q");   // क़
        CONSONANTS.put('\u0959', "kh");  // ख़
        CONSONANTS.put('\u095A', "gh");  // ग़
        CONSONANTS.put('\u095B', "z");   // ज़
        CONSONANTS.put('\u095C', "d");   // ड़
        CONSONANTS.put('\u095D', "dh");  // ढ़
        CONSONANTS.put('\u095E', "f");   // फ़
        CONSONANTS.put('\u095F', "y");   // य़
    }

    private HinglishTransliterator() {}

    public static boolean hasDevanagari(String text) {
        if (text == null || text.isEmpty()) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u0900' && c <= '\u097F') return true;
        }
        return false;
    }

    public static String toHinglish(String text) {
        if (!hasDevanagari(text)) return text;
        StringBuilder out = new StringBuilder(text.length());
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c >= '\u0966' && c <= '\u096F') { // ०-९
                out.append((char) ('0' + (c - '\u0966')));
                continue;
            }
            if (c == '\u0964' || c == '\u0965') { // । ॥
                out.append('.');
                continue;
            }
            if (VOWELS.containsKey(c)) {
                out.append(VOWELS.get(c));
                continue;
            }
            if (c == '\u0902' || c == '\u0901') { // ं ँ
                char next = (i + 1 < n) ? text.charAt(i + 1) : 0;
                out.append((next == '\u092A' || next == '\u092B' || next == '\u092C'
                        || next == '\u092D' || next == '\u092E') ? 'm' : 'n');
                continue;
            }
            if (c == '\u0903') { // ः
                out.append('h');
                continue;
            }
            if (CONSONANTS.containsKey(c)) {
                // Special case: ज्ञ (ज + ् + ञ) -> "gy" in Hindi
                if (c == '\u091C' && i + 2 < n && text.charAt(i + 1) == '\u094D'
                        && text.charAt(i + 2) == '\u091E') {
                    i += 2;
                    out.append("gy");
                } else {
                    String base = CONSONANTS.get(c);
                    if (i + 1 < n && text.charAt(i + 1) == '\u093C') {
                        i++;
                        if (c == '\u091C') base = "z";
                        else if (c == '\u092B') base = "f";
                        else if (c == '\u0915') base = "q";
                        else if (c == '\u0916') base = "kh";
                        else if (c == '\u0917') base = "gh";
                    }
                    out.append(base);
                }
                char next = (i + 1 < n) ? text.charAt(i + 1) : 0;
                if (next == '\u094D') { // Virama: suppress inherent 'a'
                    i++;
                } else if (MATRAS.containsKey(next)) {
                    out.append(MATRAS.get(next));
                    i++;
                } else {
                    boolean endOfWord = (i + 1 >= n) || !isDevanagariLetter(text.charAt(i + 1));
                    if (!endOfWord && !shouldDropSchwa(text, i)) {
                        out.append('a');
                    }
                }
                continue;
            }
            if (MATRAS.containsKey(c)) {
                out.append(MATRAS.get(c));
                continue;
            }
            if (c != '\u094D' && c != '\u093C') {
                out.append(c);
            }
        }
        if (out.length() > 0 && Character.isLowerCase(out.charAt(0))) {
            out.setCharAt(0, Character.toUpperCase(out.charAt(0)));
        }
        return out.toString();
    }

    /** Heuristic: drop mid-word schwa in <letter> C [a] C <matra> (e.g. aapka, chalta). */
    private static boolean shouldDropSchwa(String t, int i) {
        int n = t.length();
        if (i == 0 || !isDevanagariLetter(t.charAt(i - 1))) return false;
        if (i + 2 >= n) return false;
        return CONSONANTS.containsKey(t.charAt(i + 1))
                && MATRAS.containsKey(t.charAt(i + 2));
    }

    private static boolean isDevanagariLetter(char c) {
        return (c >= '\u0904' && c <= '\u0939')
                || (c >= '\u0958' && c <= '\u0961')
                || (c >= '\u093E' && c <= '\u094D')
                || c == '\u0902' || c == '\u0901' || c == '\u0903';
    }
}
