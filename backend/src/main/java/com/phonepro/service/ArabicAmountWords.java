package com.phonepro.service;

/**
 * Arabic wording (tafqeet) for DZD amounts, in the simplified receipt style
 * used on Algerian commercial documents. Handles 0 .. 999,999,999.
 */
public final class ArabicAmountWords {

    private ArabicAmountWords() {
    }

    private static final String[] ONES = {
            "", "واحد", "اثنان", "ثلاثة", "أربعة", "خمسة", "ستة", "سبعة", "ثمانية", "تسعة"};
    private static final String[] TEENS = {
            "عشرة", "أحد عشر", "اثنا عشر", "ثلاثة عشر", "أربعة عشر",
            "خمسة عشر", "ستة عشر", "سبعة عشر", "ثمانية عشر", "تسعة عشر"};
    private static final String[] TENS = {
            "", "", "عشرون", "ثلاثون", "أربعون", "خمسون", "ستون", "سبعون", "ثمانون", "تسعون"};
    private static final String[] HUNDREDS = {
            "", "مائة", "مائتان", "ثلاثمائة", "أربعمائة", "خمسمائة", "ستمائة", "سبعمائة", "ثمانمائة", "تسعمائة"};

    static String threeDigits(int n) {
        StringBuilder sb = new StringBuilder();
        int h = n / 100;
        int rest = n % 100;
        if (h > 0) {
            sb.append(HUNDREDS[h]);
        }
        if (rest > 0) {
            if (sb.length() > 0) sb.append(" و");
            if (rest < 10) {
                sb.append(ONES[rest]);
            } else if (rest < 20) {
                sb.append(TEENS[rest - 10]);
            } else {
                int u = rest % 10;
                int t = rest / 10;
                if (u > 0) sb.append(ONES[u]).append(" و");
                sb.append(TENS[t]);
            }
        }
        return sb.toString();
    }

    private static String groupWords(int value, String one, String two, String few, String many) {
        if (value == 1) return one;
        if (value == 2) return two;
        if (value <= 10) return threeDigits(value) + " " + few;
        return threeDigits(value) + " " + many;
    }

    public static String toWords(long n) {
        if (n == 0) return "صفر";
        StringBuilder sb = new StringBuilder();
        int millions = (int) (n / 1_000_000);
        int thousands = (int) ((n % 1_000_000) / 1000);
        int rest = (int) (n % 1000);
        if (millions > 0) {
            sb.append(groupWords(millions, "مليون", "مليونان", "ملايين", "مليون"));
        }
        if (thousands > 0) {
            if (sb.length() > 0) sb.append(" و");
            sb.append(groupWords(thousands, "ألف", "ألفان", "آلاف", "ألف"));
        }
        if (rest > 0) {
            if (sb.length() > 0) sb.append(" و");
            sb.append(threeDigits(rest));
        }
        return sb.toString();
    }

    /** Full price wording, e.g. dinarsText(45000, 0) -> "خمسة وأربعون ألف دينار جزائري". */
    public static String dinarsText(long dinars, long centimes) {
        String base;
        if (dinars == 1) {
            base = "دينار جزائري واحد";
        } else if (dinars == 2) {
            base = "ديناران جزائريان";
        } else {
            base = toWords(dinars) + " دينار جزائري";
        }
        if (centimes > 0) {
            base += " و" + toWords(centimes) + " سنتيم";
        }
        return base;
    }
}
