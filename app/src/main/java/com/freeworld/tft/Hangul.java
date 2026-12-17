package com.freeworld.tft;

/** 초성 검색 도우미 (예: "ㅈㅅ" → 잭스, 직스) */
final class Hangul {
    private static final String CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ";

    static String cho(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= 0xAC00 && ch <= 0xD7A3) b.append(CHO.charAt((ch - 0xAC00) / 588));
            else if (ch != ' ') b.append(ch);
        }
        return b.toString();
    }

    static boolean isCho(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 0x3131 || ch > 0x314E) return false;
        }
        return true;
    }
}
