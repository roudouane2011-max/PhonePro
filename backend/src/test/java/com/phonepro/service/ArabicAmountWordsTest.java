package com.phonepro.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArabicAmountWordsTest {

    @Test
    void basicAmounts() {
        assertEquals("صفر", ArabicAmountWords.toWords(0));
        assertEquals("خمسة", ArabicAmountWords.toWords(5));
        assertEquals("خمسة وأربعون", ArabicAmountWords.toWords(45));
        assertEquals("مائة", ArabicAmountWords.toWords(100));
        assertEquals("مائة وخمسة عشر", ArabicAmountWords.toWords(115));
        assertEquals("مائتان وواحد وعشرون", ArabicAmountWords.toWords(221));
    }

    @Test
    void thousandsAndMillions() {
        assertEquals("ألف", ArabicAmountWords.toWords(1000));
        assertEquals("ألفان", ArabicAmountWords.toWords(2000));
        assertEquals("ثلاثة آلاف", ArabicAmountWords.toWords(3000));
        assertEquals("عشرة آلاف", ArabicAmountWords.toWords(10000));
        assertEquals("خمسة وأربعون ألف", ArabicAmountWords.toWords(45000));
        assertEquals("مائة ألف", ArabicAmountWords.toWords(100000));
        assertEquals("مليون ومائتان وخمسون ألف", ArabicAmountWords.toWords(1250000));
        assertEquals("مليونان ومائة وخمسة ألف وثلاثمائة", ArabicAmountWords.toWords(2105300));
    }

    @Test
    void dinarsTextWording() {
        assertEquals("خمسة وأربعون ألف دينار جزائري", ArabicAmountWords.dinarsText(45000, 0));
        assertEquals("دينار جزائري واحد", ArabicAmountWords.dinarsText(1, 0));
        assertEquals("ديناران جزائريان", ArabicAmountWords.dinarsText(2, 0));
        assertEquals("ألف دينار جزائري وخمسون سنتيم", ArabicAmountWords.dinarsText(1000, 50));
    }
}
