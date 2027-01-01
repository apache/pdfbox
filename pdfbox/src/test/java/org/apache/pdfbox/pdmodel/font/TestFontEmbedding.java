/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.pdfbox.pdmodel.font;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.fontbox.ttf.CmapLookup;

import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream.AppendMode;
import org.apache.pdfbox.rendering.TestPDFToImage;
import org.apache.pdfbox.text.PDFTextStripper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import org.mockito.Mockito;
import static org.mockito.BDDMockito.given;

/**
 * Tests font embedding.
 *
 * @author John Hewson
 * @author Tilman Hausherr
 */
@Execution(ExecutionMode.CONCURRENT)
class TestFontEmbedding
{
    private static final File OUT_DIR = new File("target/test-output");
    private static final File IN_DIR = new File("src/test/resources/org/apache/pdfbox/ttf");
 

    @BeforeAll
    static void setUp()
    {
        OUT_DIR.mkdirs();
    }

    /**
     * Embed a TTF as CIDFontType2.
     * 
     * @throws IOException
     */
    @Test
    void testCIDFontType2() throws IOException
    {
        validateCIDFontType2(false);
    }

    /**
     * Embed a TTF as CIDFontType2 with subsetting.
     * 
     * @throws IOException
     */
    @Test
    void testCIDFontType2Subset() throws IOException
    {
        validateCIDFontType2(true);
    }

    /**
     * Embed a monospace TTF as vertical CIDFontType2 with subsetting.
     *
     * @throws IOException
     */
    @Test
    void testCIDFontType2VerticalSubsetMonospace() throws IOException
    {
        String text = "「ABC」";
        String expectedExtractedtext = "「\nA\nB\nC\n」";
        File pdf = new File(OUT_DIR, "CIDFontType2VM.pdf");

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            File ipafont = new File("target/fonts/ipag00303", "ipag.ttf");
            PDType0Font vfont = PDType0Font.loadVertical(document, ipafont);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.setFont(vfont, 20);
                contentStream.newLineAtOffset(50, 700);
                contentStream.showText(text);
                contentStream.endText();
            }
            // Check the font substitution
            byte[] encode = vfont.encode(text);
            int cid = ((encode[0] & 0xFF) << 8) + (encode[1] & 0xFF);
            assertEquals(7392, cid); // it's 441 without substitution
            // Check the dictionaries
            COSDictionary fontDict = vfont.getCOSObject();
            assertEquals(COSName.IDENTITY_V, fontDict.getDictionaryObject(COSName.ENCODING));

            document.save(pdf);

            // Vertical metrics are fixed during subsetting, so do this after calling save()
            COSDictionary descFontDict = vfont.getDescendantFont().getCOSObject();
            COSArray dw2 = (COSArray) descFontDict.getDictionaryObject(COSName.DW2);
            assertNull(dw2); // This font uses default values for DW2
            COSArray w2 = (COSArray) descFontDict.getDictionaryObject(COSName.W2);
            assertEquals(0, w2.size()); // Monospaced font has no entries
        }

        // Check text extraction
        String extracted = getUnicodeText(pdf);        
        assertEquals(expectedExtractedtext, extracted.replaceAll("\r", "").trim());
    }

    /**
     * Embed a proportional TTF as vertical CIDFontType2 with subsetting.
     *
     * @throws IOException
     */
    @Test
    void testCIDFontType2VerticalSubsetProportional() throws IOException
    {
        String text = "「ABC」";
        String expectedExtractedtext = "「\nA\nB\nC\n」";
        File pdf = new File(OUT_DIR, "CIDFontType2VP.pdf");

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            File ipafont = new File("target/fonts/ipagp00303", "ipagp.ttf");
            PDType0Font vfont = PDType0Font.loadVertical(document, ipafont);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.setFont(vfont, 20);
                contentStream.newLineAtOffset(50, 700);
                contentStream.showText(text);
                contentStream.endText();
            }
            // Check the font substitution
            byte[] encode = vfont.encode(text);
            int cid = ((encode[0] & 0xFF) << 8) + (encode[1] & 0xFF);
            assertEquals(12607, cid); // it's 12461 without substitution
            // Check the dictionaries
            COSDictionary fontDict = vfont.getCOSObject();
            assertEquals(COSName.IDENTITY_V, fontDict.getDictionaryObject(COSName.ENCODING));

            document.save(pdf);

            // Vertical metrics are fixed during subsetting, so do this after calling save()
            COSDictionary descFontDict = vfont.getDescendantFont().getCOSObject();
            COSArray dw2 = (COSArray) descFontDict.getDictionaryObject(COSName.DW2);
            assertNull(dw2); // This font uses default values for DW2
            // c [ w1_1y v_1x v_1y ... w1_ny v_nx v_ny ]
            COSArray w2 = (COSArray) descFontDict.getDictionaryObject(COSName.W2);
            assertEquals(2, w2.size());
            assertEquals(12607, w2.getInt(0)); // Start CID
            COSArray metrics = (COSArray) w2.getObject(1);
            int i = 0;
            for (int n : new int[] {-570, 500, 450, -570, 500, 880})
            {
                assertEquals(n, metrics.getInt(i++));
            }
        }

        // Check text extraction
        String extracted = getUnicodeText(pdf);
        assertEquals(expectedExtractedtext, extracted.replaceAll("\r", "").trim());
    }

    @Test
    void testBengali() throws IOException
    {
        String BANGLA_TEXT_1 = "আমি কোন পথে ক্ষীরের লক্ষ্মী ষন্ড পুতুল রুপো গঙ্গা ঋষি";
        String BANGLA_TEXT_2 = "দ্রুত গাঢ় শেয়াল অলস কুকুর জুড়ে জাম্প ধুর্ত  হঠাৎ ভাঙেনি মৌলিক ঐশি দৈ";
        String BANGLA_TEXT_3 = "ঋষি কল্লোল ব্যাস নির্ভয় ";

        String expectedExtractedtext = BANGLA_TEXT_1 + "\n" + BANGLA_TEXT_2 + "\n" + BANGLA_TEXT_3;
        File pdf = new File(OUT_DIR, "Bengali.pdf");

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDFont font = PDType0Font.load(document, 
                    this.getClass().getResourceAsStream("/org/apache/pdfbox/ttf/Lohit-Bengali.ttf"));

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.newLineAtOffset(10, 750);
                contentStream.setFont(font, 18);
                contentStream.showText(BANGLA_TEXT_1);
                contentStream.newLineAtOffset(0, -30);
                contentStream.setFont(font, 18); // to use gsub cache (PDFBOX-6220)
                contentStream.showText(BANGLA_TEXT_2);
                contentStream.newLineAtOffset(0, -30);
                contentStream.setFont(font, 18); // to use gsub cache (PDFBOX-6220)
                contentStream.showText(BANGLA_TEXT_3);
                contentStream.endText();
            }

            document.save(pdf);
        }

        // compare rendering (with file created before PDFBOX-6220)
        if (!TestPDFToImage.doTestFile(pdf, IN_DIR.getAbsolutePath(), OUT_DIR.getAbsolutePath()))
        {
            // don't fail, rendering is different on different systems, result must be viewed manually
            System.err.println("Rendering of " + pdf + " failed or is not identical to expected rendering in " + IN_DIR + " directory");
        }

        // Check text extraction
        String extracted = getUnicodeText(pdf);
        //assertEquals(expectedExtractedtext, extracted.replaceAll("\r", "").trim());
    }

    @Test
    void testDevanagari() throws IOException
    {
        String DEVANAGARI_TEXT_0 = "प्रदेश ग्रामीण व्यवसायिक, लक्ष्मिपति, लक्षित, मक्खि उपलब्धि, प्रसिद्धि";
        String DEVANAGARI_TEXT_1 = "क्षत्रिय ज्ञानी का शृंगार";
        String DEVANAGARI_TEXT_2 = "खुर्रम खर्चें ट्रक उद्गम लक्ष्मिपति ग्रह शृंगार हृदय लाड़ु विट्ठल टट्टू बुद्धू ढर्रा भ़ुर्ता कम्प्युटर";
        String DEVANAGARI_TEXT_3 = "लक्ष्मिपति रविवार को कम्प्यूटर पर कविता साँईं का नाम लेकर पढ़ता है";

        String expectedExtractedtext = DEVANAGARI_TEXT_0 + "\n" + DEVANAGARI_TEXT_1 + "\n" + 
                DEVANAGARI_TEXT_2 + "\n" + DEVANAGARI_TEXT_3;
        File pdf = new File(OUT_DIR, "Devanagari.pdf");

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDFont font = PDType0Font.load(document, 
                    this.getClass().getResourceAsStream("/org/apache/pdfbox/ttf/Lohit-Devanagari.ttf"));

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.setFont(font, 18);
                contentStream.newLineAtOffset(10, 750);
                contentStream.showText(DEVANAGARI_TEXT_0);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(DEVANAGARI_TEXT_1);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(DEVANAGARI_TEXT_2);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(DEVANAGARI_TEXT_3);
                contentStream.endText();
            }

            document.save(pdf);
        }

        // compare rendering
        if (!TestPDFToImage.doTestFile(pdf, IN_DIR.getAbsolutePath(), OUT_DIR.getAbsolutePath()))
        {
            // don't fail, rendering is different on different systems, result must be viewed manually
            System.err.println("Rendering of " + pdf + " failed or is not identical to expected rendering in " + IN_DIR + " directory");
        }

        // Check text extraction
        String extracted = getUnicodeText(pdf);
        //assertEquals(expectedExtractedtext, extracted.replaceAll("\r", "").trim());
    }

    /**
     * PDFBOX-6085: test with the Noto font, this one has a zero width GID between other GIDs and
     * failed in the past. This "fails before the fix" only with the version 2.004,
     * size 204336 bytes.
     *
     * @throws IOException
     */
    @Test
    void testDevanagari2() throws IOException
    {
        File pdf = new File(OUT_DIR, "Devanagari2.pdf");
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            int[] codepoints = new int[]
            {
                2305, 2306, 2309, 2310, 2311, 2312, 2313, 2315, 2319, 2324, 2325, 2326, 2327, 2328, 2329, 2330, 2331, 2332,
                2333, 2335, 2336, 2337, 2339, 2340, 2341, 2342, 2343, 2344, 2346, 2348, 2349, 2350, 2351, 2352, 2354, 2355,
                2357, 2358, 2359, 2360, 2361, 2364, 2366, 2367, 2368, 2369, 2370, 2375, 2376, 2379, 2380, 2381, 2396, 2404,
                2406, 2407, 2408, 2409, 2410, 2411, 2414, 8204,
            };
            try (PDPageContentStream cs = new PDPageContentStream(doc, page))
            {
                InputStream is = TestFontEmbedding.class.getResourceAsStream("/org/apache/pdfbox/ttf/NotoSansDevanagari-Regular.ttf");
                PDType0Font font = PDType0Font.load(doc, is);

                // check that we're using the correct font version. The newer font has a different glyph ordering.
                byte[] encoded = font.encode("A\u200c");
                int val1 = ((encoded[0] & 0xff) << 8) | (encoded[1] & 0xff);
                int val2 = ((encoded[2] & 0xff) << 8) | (encoded[3] & 0xff);
                assertEquals(960, val1);
                assertEquals(132, val2);

                String s = new String(codepoints, 0, codepoints.length);
                cs.beginText();
                cs.newLineAtOffset(20, 800);
                cs.setFont(font, 18);
                cs.showText(s);
                cs.endText();
            }
            doc.save(pdf);
        }

        // compare rendering
        if (!TestPDFToImage.doTestFile(pdf, IN_DIR.getAbsolutePath(), OUT_DIR.getAbsolutePath()))
        {
            // don't fail, rendering is different on different systems, result must be viewed manually
            System.err.println("Rendering of " + pdf + " failed or is not identical to expected rendering in " + IN_DIR + " directory");
        }
    }

    @Test
    void testGujarati() throws IOException
    {
        String GUJARATI_TEXT_0 = "દરેક વ્યક્તિને શિક્ષણનો અધિકાર છે";
        String GUJARATI_TEXT_1 = "શિક્ષિત માણસ વિવિધ પ્રકારના કાર્ય પરિલક્ષિત કરી શકે";
        String GUJARATI_TEXT_2 = "ટ્રક ગૃહ પ્રસિદ્ધિ શ્રમિક અગ્નિ ઠક્કર ઉત્પલ કર્યે";
        String GUJARATI_TEXT_3 = "જ્ઞાની બુદ્ધિમાન ક્રમ ગ્રામ કુર્સી ટ્રુ";

        String expectedExtractedtext = GUJARATI_TEXT_0 + "\n" + GUJARATI_TEXT_1 + "\n" + GUJARATI_TEXT_2 + "\n" + GUJARATI_TEXT_3;
        File pdf = new File(OUT_DIR, "Gujarati.pdf");

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDFont font = PDType0Font.load(document, 
                    this.getClass().getResourceAsStream("/org/apache/pdfbox/ttf/Lohit-Gujarati.ttf"));

            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.setFont(font, 25);
                contentStream.newLineAtOffset(10, 750);
                contentStream.showText(GUJARATI_TEXT_0);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(GUJARATI_TEXT_1);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(GUJARATI_TEXT_2);
                contentStream.newLineAtOffset(0, -30);
                contentStream.showText(GUJARATI_TEXT_3);
                contentStream.endText();
            }

            document.save(pdf);
        }

        // compare rendering
        if (!TestPDFToImage.doTestFile(pdf, IN_DIR.getAbsolutePath(), OUT_DIR.getAbsolutePath()))
        {
            // don't fail, rendering is different on different systems, result must be viewed manually
            System.err.println("Rendering of " + pdf + " failed or is not identical to expected rendering in " + IN_DIR + " directory");
        }

        // Check text extraction
        String extracted = getUnicodeText(pdf);
        //assertEquals(expectedExtractedtext, extracted.replaceAll("\r", "").trim());
    }

    /**
     * Test that a font that is being embedded has the widths of its /W entry, before the document
     * is saved and after that, and that the saved subset has the widths of the used glyphs.
     *
     * @throws IOException
     */
    @Test
    void testWidthsOfEmbeddedFont() throws IOException
    {
        String text = "Unicode \u0440\u0443\u0441\u0441\u043A\u0438\u0439 Ti\u1EBFng Vi\u1EC7t";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType0Font fullFont = PDType0Font.load(document, getLiberationSans(), false);
            PDType0Font subsetFont = PDType0Font.load(document, getLiberationSans(), true);
            // these read the /W entry, which has all glyphs as long as there is no subset
            PDType0Font expected = new PDType0Font(fullFont.getCOSObject(), null);
            assertSameWidths(expected, fullFont);
            assertSameWidths(expected, subsetFont);
            assertSameWidths(expected, new PDType0Font(subsetFont.getCOSObject(), null));

            try (PDPageContentStream stream = new PDPageContentStream(document, page))
            {
                stream.beginText();
                stream.setFont(subsetFont, 12);
                stream.newLineAtOffset(50, 600);
                stream.showText(text);
                stream.endText();
            }
            document.save(baos);
            // the font program has been closed and /W has the glyphs of the subset only
            assertSameWidths(expected, subsetFont);

            try (PDDocument savedDocument = Loader.loadPDF(baos.toByteArray()))
            {
                PDResources resources = savedDocument.getPage(0).getResources();
                PDFont savedFont = resources.getFont(resources.getFontNames().iterator().next());
                byte[] codes = subsetFont.encode(text);
                for (int i = 0; i < codes.length; i += 2)
                {
                    int code = (codes[i] & 0xFF) << 8 | codes[i + 1] & 0xFF;
                    assertTrue(savedFont.hasExplicitWidth(code));
                    assertEquals(expected.getWidth(code), savedFont.getWidth(code));
                }
            }
        }
    }

    private InputStream getLiberationSans()
    {
        return PDFont.class.getResourceAsStream(
                "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
    }

    private void assertSameWidths(PDType0Font expected, PDType0Font actual) throws IOException
    {
        // Identity-H: code = CID = GID; LiberationSans has less glyphs than that
        for (int code = 0; code < 3000; code++)
        {
            assertEquals(expected.getWidth(code), actual.getWidth(code), "code " + code);
            assertEquals(expected.hasExplicitWidth(code), actual.hasExplicitWidth(code),
                    "code " + code);
        }
        assertEquals(expected.getAverageFontWidth(), actual.getAverageFontWidth(), 0.01f);
    }

    /**
     * Test corner case of PDFBOX-4302.
     *
     * @throws java.io.IOException
     */
    @Test
    void testMaxEntries() throws IOException
    {
        File file;
        String text;
        text = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん" +
                "アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン" +
                "１２３４５６７８";

        // The test must have MAX_ENTRIES_PER_OPERATOR unique characters
        Set<Character> set = new HashSet<>(ToUnicodeWriter.MAX_ENTRIES_PER_OPERATOR);
        for (int i = 0; i < text.length(); ++i)
        {
            set.add(text.charAt(i));
        }
        assertEquals(ToUnicodeWriter.MAX_ENTRIES_PER_OPERATOR, set.size());

        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A0);
            document.addPage(page);
            File ipafont = new File("target/fonts/ipag00303", "ipag.ttf");
            PDType0Font font = PDType0Font.load(document, ipafont);
            try (PDPageContentStream contentStream = new PDPageContentStream(document, page))
            {
                contentStream.beginText();
                contentStream.setFont(font, 20);
                contentStream.newLineAtOffset(50, 3000);
                contentStream.showText(text);
                contentStream.endText();
            }
            file = new File(OUT_DIR, "PDFBOX-4302-test.pdf");
            document.save(file);
        }

        // check that the extracted text matches what we wrote
        String extracted = getUnicodeText(file);
        assertEquals(text, extracted.trim());
    }

    /**
     * When several code points map to one glyph, the ToUnicode CMap must reflect the code point
     * actually used, not the lowest one sharing the glyph. Finds such an ambiguous glyph in the
     * test font and verifies that each code point sharing it round-trips as itself.
     *
     * @throws IOException
     */
    @Test
    void testToUnicodePrefersUsedCodePoint() throws IOException
    {
        // Find a glyph reachable from two distinct printable code points, preferring a CJK
        // radical/ideograph pair (e.g. 食 U+98DF and its radical look-alike ⻝ U+2EDD). lowCp is
        // what the old reverse mapping always picked; highCp used to be mis-extracted as lowCp.
        int lowCp = -1;
        int highCp = -1;
        try (InputStream is = getNotoCjk();
             TrueTypeFont ttf = new TTFParser().parse(new RandomAccessReadBuffer(is)))
        {
            CmapLookup cmap = ttf.getUnicodeCmapLookup();
            int numGlyphs = ttf.getMaximumProfile().getNumGlyphs();
            boolean cjkPair = false;
            for (int gid = 1; gid <= numGlyphs && !cjkPair; gid++)
            {
                List<Integer> codes = cmap.getCharCodes(gid); // sorted ascending
                if (codes == null || codes.size() < 2)
                {
                    continue;
                }
                int lo = -1;
                int hi = -1;
                for (int cp : codes)
                {
                    if (cp <= 0xFFFF && !Character.isWhitespace(cp) && !Character.isISOControl(cp))
                    {
                        if (lo == -1)
                        {
                            lo = cp;
                        }
                        else
                        {
                            hi = cp;
                            break;
                        }
                    }
                }
                // lo >= 0x2E80 == CJK Radicals Supplement and above: a CJK demonstration
                if (hi != -1 && (lowCp == -1 || lo >= 0x2E80))
                {
                    lowCp = lo;
                    highCp = hi;
                    cjkPair = lo >= 0x2E80;
                }
            }
        }
        assertNotEquals(-1, highCp, "test font has no glyph shared between two printable code points");

        // Each code point must round-trip as itself. Without the fix, highCp was extracted as lowCp.
        assertEquals(new String(Character.toChars(highCp)), renderAndExtract(1, highCp).trim());
        assertEquals(new String(Character.toChars(lowCp)), renderAndExtract(2, lowCp).trim());
    }

    /**
     * Explicit case: a CJK Unified Ideograph and its radical look-alike that share one glyph. The
     * ideograph must extract as itself (not the radical), and an intentionally typed radical must
     * be preserved.
     *
     * @throws IOException
     */
    @Test
    void testToUnicodeCjkAndRadicalLookAlike() throws IOException
    {
        final int ideograph = 0x98DF; // 食 CJK Unified Ideograph
        final int radical = 0x2EDD;   // ⻝ CJK RADICAL EAT ONE, shares the glyph

        // precondition: both code points map to the same glyph and the radical is the lower one,
        // i.e. the entry the old reverse mapping wrongly picked for both
        try (InputStream is = getNotoCjk();
             TrueTypeFont ttf = new TTFParser().parse(new RandomAccessReadBuffer(is)))
        {
            CmapLookup cmap = ttf.getUnicodeCmapLookup();
            int gid = cmap.getGlyphId(ideograph);
            assertTrue(gid > 0 && gid == cmap.getGlyphId(radical),
                    "test font must map both code points to the same glyph");
            assertEquals(radical, (int) cmap.getCharCodes(gid).get(0));
        }

        assertEquals(new String(Character.toChars(ideograph)), renderAndExtract(3, ideograph).trim());
        assertEquals(new String(Character.toChars(radical)), renderAndExtract(4, radical).trim());
    }

    private static InputStream getNotoCjk() throws IOException
    {
        return new FileInputStream("target/fonts/NotoSansCJKkr-VF.ttf");
    }

    // num parameter needed because two tests produce the same files
    private String renderAndExtract(int num, int codePoint) throws IOException
    {
        File file = new File(OUT_DIR, "ToUnicode-" + num + "-U+" + Integer.toHexString(codePoint) + ".pdf");
        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType0Font font = PDType0Font.load(document, getNotoCjk());
            try (PDPageContentStream stream = new PDPageContentStream(document, page))
            {
                stream.beginText();
                stream.setFont(font, 20);
                stream.newLineAtOffset(50, 700);
                stream.showText(new String(Character.toChars(codePoint)));
                stream.endText();
            }
            document.save(file);
        }
        return getUnicodeText(file);
    }

    private void validateCIDFontType2(boolean useSubset) throws IOException
    {
        String text;
        File file;
        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            InputStream input = PDFont.class.getResourceAsStream(
                    "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
            PDType0Font font = PDType0Font.load(document, input, useSubset);
            try (PDPageContentStream stream = new PDPageContentStream(document, page))
            {
                stream.beginText();
                stream.setFont(font, 12);
                text = "Unicode русский язык Tiếng Việt";
                stream.newLineAtOffset(50, 600);
                stream.showText(text);
                stream.endText();
            }
            file = new File(OUT_DIR, "CIDFontType2" + (useSubset ? "-useSubset" : "") + ".pdf");
            document.save(file);
        }

        // check that the extracted text matches what we wrote
        String extracted = getUnicodeText(file);
        assertEquals(text, extracted.trim());
    }

    private String getUnicodeText(File file) throws IOException
    {
        try (PDDocument document = Loader.loadPDF(file))
        {
            PDFTextStripper stripper = new PDFTextStripper();
            return stripper.getText(document);
        }
    }

    /**
     * Test that an embedded and subsetted font can be reused.
     * 
     * @throws IOException 
     */
    @Test
    void testReuseEmbeddedSubsettedFont() throws IOException
    {
        String text1 = "The quick brown fox";
        String text2 = "xof nworb kciuq ehT";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage();
            document.addPage(page);
            InputStream input = PDFont.class.getResourceAsStream(
                    "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
            PDType0Font font = PDType0Font.load(document, input);
            try (PDPageContentStream stream = new PDPageContentStream(document, page))
            {
                stream.beginText();
                stream.setFont(font, 20);
                stream.newLineAtOffset(50, 600);
                stream.showText(text1);
                stream.endText();
            }
            document.save(baos);
        }
        // Append, while reusing the font subset
        try (PDDocument document = Loader.loadPDF(baos.toByteArray()))
        {
            PDPage page = document.getPage(0);
            PDFont font = page.getResources().getFont(COSName.getPDFName("F1"));
            try (PDPageContentStream stream = new PDPageContentStream(document, page, AppendMode.APPEND, true))
            {
                stream.beginText();
                stream.setFont(font, 20);
                stream.newLineAtOffset(250, 600);
                stream.showText(text2);
                stream.endText();
            }
            baos.reset();
            document.save(baos);
        }
        // Test that both texts are there
        try (PDDocument document = Loader.loadPDF(baos.toByteArray()))
        {
            PDFTextStripper stripper = new PDFTextStripper();
            String extractedText = stripper.getText(document);
            assertEquals(text1 + " " + text2, extractedText.trim());
        }
    }

    private class TrueTypeEmbedderTester extends TrueTypeEmbedder
    {

        /**
         * Common functionality for testing the TrueTypeFontEmbedder
         *
         */
        TrueTypeEmbedderTester(PDDocument document, COSDictionary dict, TrueTypeFont ttf, boolean embedSubset)
                throws IOException
        {
            super(document, dict, ttf, embedSubset);
        }

        @Override
        protected void buildSubset(InputStream ttfSubset, String tag, Map<Integer, Integer> gidToCid)
                throws IOException
        {
            // no-op.  Need to define method to extend abstract class, but
            // this method is not currently needed for testing
        }
    }

    /**
     * Test that we validate embedding permissions properly for all legal permissions combinations
     *
     * @throws IOException
     */
    @Test
    void testIsEmbeddingPermittedMultipleVersions() throws IOException
    {
        try (PDDocument doc = new PDDocument())
        {
            // SETUP
            COSDictionary cosDictionary = new COSDictionary();
            InputStream input = PDFont.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
            TrueTypeFont ttf = new TTFParser().parseEmbedded(input);
            TrueTypeEmbedderTester tester = new TrueTypeEmbedderTester(doc, cosDictionary, ttf, true);
            TrueTypeFont mockTtf = Mockito.mock(TrueTypeFont.class);
            OS2WindowsMetricsTable mockOS2 = Mockito.mock(OS2WindowsMetricsTable.class);
            given(mockTtf.getOS2Windows()).willReturn(mockOS2);
            Boolean embeddingIsPermitted;

            // TEST 1: 0000 -- Installable embedding versions 0-3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x0000);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 0001, since bit 0 is permanently reserved, and its use is deprecated
            // TEST 2: 0010 -- Restricted License embedding versions 0-3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x0002);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertFalse(embeddingIsPermitted);

            // no test for 0011
            // TEST 3: 0100 -- Preview & Print embedding versions 0-3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x0004);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 0101
            // TEST 4: 0110 -- Restricted License embedding AND Preview & Print embedding versions 0-2
            //              -- illegal permissions combination for versions 3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x0006);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 0111
            // TEST 5: 1000 -- Editable embedding versions 0-3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x0008);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 1001
            // TEST 6: 1010 -- Restricted License embedding AND Editable embedding versions 0-2
            //              -- illegal permissions combination for versions 3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x000A);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 1011
            // TEST 7: 1100 -- Editable embedding AND Preview & Print embedding versions 0-2
            //              -- illegal permissions combination for versions 3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x000C);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 1101
            // TEST 8: 1110 Editable embedding AND Preview & Print embedding AND Restricted License embedding versions 0-2
            //              -- illegal permissions combination for versions 3+
            given(mockTtf.getOS2Windows().getFsType()).willReturn((short) 0x000E);
            embeddingIsPermitted = tester.isEmbeddingPermitted(mockTtf);

            // VERIFY
            assertTrue(embeddingIsPermitted);

            // no test for 1111
        }
    }

    /**
     * PDFBOX-5812: Atka Mackerel in Japanese kanji. (surrogate pair)
     */
    @Test
    void testSurrogatePairCharacter() throws IOException
    {
        final String message = "𩸽\uD867\uDE3D";
        File pdf = new File(OUT_DIR, "PDFBOX-5812.pdf");

        ByteArrayOutputStream baos;
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            File ipafont = new File("target/fonts/ipag00303", "ipag.ttf");
            PDFont font = PDType0Font.load(doc, ipafont);
            try (PDPageContentStream contents = new PDPageContentStream(doc, page))
            {
                contents.beginText();
                contents.setFont(font, 64);
                contents.newLineAtOffset(100, 700);
                contents.showText(message);
                contents.endText();
            }

            baos = new ByteArrayOutputStream();
            doc.save(baos);
            doc.save(pdf);
        }
        try (PDDocument doc = Loader.loadPDF(baos.toByteArray()))
        {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(doc).trim();
            assertEquals(message, text);
        }
        
        // compare rendering
        if (!TestPDFToImage.doTestFile(pdf, IN_DIR.getAbsolutePath(), OUT_DIR.getAbsolutePath()))
        {
            // don't fail, rendering is different on different systems, result must be viewed manually
            System.err.println("Rendering of " + pdf + " failed or is not identical to expected rendering in " + IN_DIR + " directory");
        }
    }
    
    @Test
    void testSurrogatePairCharacterExceptionIsBmpCodePoint() throws IOException
    {
        final String message = "あ";

        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDFont font = PDType0Font.load(doc,
                    this.getClass().getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"));

            try (PDPageContentStream contents = new PDPageContentStream(doc, page))
            {
                contents.beginText();
                contents.setFont(font, 64);
                contents.newLineAtOffset(100, 700);
                Exception ex = assertThrows(IllegalStateException.class, () -> contents.showText(message));
                assertEquals("could not find the glyphId for the character: あ, codePoint: 12354 (0x3042)", ex.getMessage());
                contents.endText();
            }
        }
    }

    @Test
    void testSurrogatePairCharacterExceptionIsValidCodePoint() throws IOException
    {
        final String message = "𩸽";
        try (PDDocument doc = new PDDocument())
        {
            PDPage page = new PDPage();
            doc.addPage(page);
            PDFont font = PDType0Font.load(doc,
                    this.getClass().getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf"));

            try (PDPageContentStream contents = new PDPageContentStream(doc, page))
            {
                contents.beginText();
                contents.setFont(font, 64);
                contents.newLineAtOffset(100, 700);
                IllegalStateException ex =
                        assertThrows(IllegalStateException.class, () -> contents.showText(message));
                assertEquals("could not find the glyphId for the character: 𩸽, codePoint: 171581 (0x29E3D)" ,ex.getMessage());
                contents.endText();
            }
        }
    }

    /**
     * PDFBOX-5230: Zero-width characters should be invisible.
     *
     * @throws IOException
     */
    @Test
    void testEmbeddedFontWithZeroWidthChars() throws IOException
    {
        String text = "AAA\u200CBBB";
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (PDDocument document = new PDDocument())
        {
            PDPage page = new PDPage();
            document.addPage(page);
            InputStream input = PDFont.class.getResourceAsStream(
                    "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf");
            PDType0Font font = PDType0Font.load(document, input);
            try (PDPageContentStream stream = new PDPageContentStream(document, page))
            {
                stream.beginText();
                stream.setFont(font, 20);
                stream.newLineAtOffset(50, 600);
                stream.showText(text);
                stream.endText();
            }
            document.save(baos);
        }
        try (PDDocument document = Loader.loadPDF(baos.toByteArray()))
        {
            // verify that the text still contains zero-width characters
            PDFTextStripper stripper = new PDFTextStripper();
            String extractedText = stripper.getText(document).trim();
            assertEquals(text, extractedText);
            assertEquals(7, extractedText.length());
            assertEquals('\u200C', extractedText.charAt(3));

            // verify that the zero-width characters are invisible
            PDPage page = document.getPage(0);
            PDResources resources = page.getResources();
            Iterable< COSName > fontNames = resources.getFontNames();
            COSName fontName = fontNames.iterator().next();
            PDType0Font font = (PDType0Font) resources.getFont(fontName);
            byte[] encoded = font.encode('\u200C');
            int code = ((encoded[0] & 0xFF) << 8) | (encoded[1] & 0xFF);
            assertEquals(0, font.getWidth(code));
            assertEquals(0, font.getWidthFromFont(code));
            assertTrue(font.getPath(code).getBounds2D().isEmpty());
            assertFalse(font.isDamaged());
        }
    }
}
