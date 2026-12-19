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

package org.apache.pdfbox.glyphlayout.awt;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.TextAttribute;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.pdfbox.io.IOUtils;
import java.util.stream.Collectors;

import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/**
 * Loads the PDType0Font and awt.Font for GlyphLayoutProcessorAwt
 * <p>
 * Use an object of this class only in one thread.
 *
 * @author Volker Kunert
 */
public class GlyphLayoutFontLoaderAwt
{

    /**
     * Mapping from PDFBox font to AWT font
     */
    protected final Map<PDType0Font, Font> awtFontMap = new ConcurrentHashMap<>();

    /**
     * Loads the AWT font needed for layout
     *
     * @param pdDocument document
     * @param inputStream of the font
     * @return pdType0Font PDFBox font
     * @throws IOException if font can not be loaded
     * @throws FontFormatException if the font is bad
     */
    public PDType0Font loadFont(PDDocument pdDocument, InputStream inputStream)
            throws IOException, FontFormatException
    {
        return loadFont(pdDocument, inputStream, true, null);
    }

    /**
     * Loads the AWT font needed for layout
     *
     * @param pdDocument document
     * @param inputStream of the font
     * @param embedSubset True if the font will be subset before embedding. Set this to false when
     * creating a font for AcroForm.
     * @return pdType0Font PDFBox font
     * @throws IOException if font can not be loaded
     * @throws FontFormatException if the font is bad
     */
    public PDType0Font loadFont(PDDocument pdDocument, InputStream inputStream, boolean embedSubset)
            throws IOException, FontFormatException
    {
        return loadFont(pdDocument, inputStream, embedSubset, null);
    }

    /**
     * Loads the AWT font needed for layout
     *
     * @param pdDocument document
     * @param inputStream of the font
     * @param fontOptions options for font
     * @return pdType0Font PDFBox font
     * @throws IOException if font can not be loaded
     * @throws FontFormatException if the font is bad
     */
    public PDType0Font loadFont(PDDocument pdDocument, InputStream inputStream, FontOptions fontOptions)
            throws IOException, FontFormatException
    {
        return loadFont(pdDocument, inputStream, true, fontOptions);
    }

    /**
     * Load the PDType0Font
     * can be overridden by subclasses
     */
    protected PDType0Font loadPDType0Font(PDDocument pdDocument, byte[] fontBytes,
                                          boolean embedSubset)
            throws IOException {
        return PDType0Font.load(pdDocument, new RandomAccessReadBuffer(fontBytes), embedSubset, false);
    }

    /**
     * Loads the PDType0Font and the AWT font needed for layout
     *
     * @param pdDocument document
     * @param inputStream of the font
     * @param embedSubset True if the font will be subset before embedding. Set this to false when
     * creating a font for AcroForm.
     * @param fontOptions Options for font
     * @return pdType0Font PDFBox font
     * @throws IOException if font can not be loaded
     * @throws FontFormatException if the font is bad
     */
    public PDType0Font loadFont(PDDocument pdDocument, InputStream inputStream, boolean embedSubset, FontOptions fontOptions)
            throws IOException, FontFormatException
    {
        Objects.requireNonNull(inputStream, "InputStream must not be null");

        // Copy font stream into memory to read it twice for creation of PDType0Font and AWT Font
        byte[] fontBytes = IOUtils.toByteArray(inputStream);
        PDType0Font pdType0Font = loadPDType0Font(pdDocument, fontBytes, embedSubset);
        loadAwtFont(pdType0Font, fontBytes, fontOptions);
        return pdType0Font;
    }

    /**
     * Loads the AWT font needed for layout
     *
     * @param pdType0Font PDFBox font
     * @param fontBytes of the font file
     * @param fontOptions Options for font
     * @throws IOException if font can not be loaded
     * @throws FontFormatException if the font is bad
     */
    protected void loadAwtFont(PDType0Font pdType0Font, byte[] fontBytes, FontOptions fontOptions)
            throws FontFormatException, IOException
    {
        if (fontOptions == null)
        {
            fontOptions = new FontOptions();
        }
        if (!awtFontMap.containsKey(pdType0Font))
        {
            try (ByteArrayInputStream bais = new ByteArrayInputStream(fontBytes)) {
                String key = fontKey(fontBytes);
                Font derivedAwtFont = getOrCreateAwtFont(bais, key, fontOptions);
                awtFontMap.put(pdType0Font, derivedAwtFont);
            }
        }
    }

    /**
     * Create a key for the font
     * @param fontBytes bytes of font
     * @return key for cache
     *
     * Created with Copilot
     */
    protected static String fontKey(byte[] fontBytes)
    {
        byte[] digest = null;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(fontBytes);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException(e);
        }
        StringBuilder key = new StringBuilder(digest.length * 2);

        for (byte b : digest)
        {
            key.append(String.format("%02x", b & 0xff));
        }
        return key.toString();
    }

    /**
     * Get AWT font from cache or create a new font object, and put this into the cache
     * @param inputStream input stream of the font
     * @param key key for cache
     * @param fontOptions options for the font, like ligature or kerning
     * @return AWT font
     * @throws IOException if an i/o error occurs
     * @throws FontFormatException if the font format is wrong
     */
    protected Font getOrCreateAwtFont(InputStream inputStream, String key, FontOptions fontOptions)
            throws IOException, FontFormatException
    {
        AwtFontCache awtFontCache = AwtFontCache.getInstance();
        boolean fontHasAttributes = !fontOptions.getTextAttributes().isEmpty();
        String keyWithAttributes = fontHasAttributes ?
                key + "-" + fontOptions.getAttributeString() :
                key;

        synchronized (awtFontCache)
        {
            // first lookup with attributes
            Font awtFont = awtFontCache.get(keyWithAttributes);
            if (awtFont == null) {
                // second lookup without attributes, if there are any attributes
                if (fontHasAttributes) {
                    awtFont = awtFontCache.get(key);
                }
                if (awtFont == null)
                {
                    awtFont = Font.createFont(Font.TRUETYPE_FONT, inputStream);
                    awtFontCache.put(key, awtFont);
                }
                if (fontHasAttributes) {
                    // if there are attributes, we derive the font and put the derived font also into the cache
                    awtFont = awtFont.deriveFont(fontOptions.getTextAttributes());
                    awtFontCache.put(keyWithAttributes, awtFont);
                }
            }
            return awtFont;
        }
    }

    /**
     * Determines if glyph layout is supported for this font
     *
     * @param font PDFBox font
     * @return true if glyph layout is supported for this font and this font is a PDType0Font
     */
    public boolean supportsFont(PDFont font)
    {
        return font instanceof PDType0Font && awtFontMap.containsKey((PDType0Font)font);
    }

    /**
     * Gets the corresponding AWT-font for the given PDFBox-font
     *
     * @param font PDFBox font
     * @return AWT font if available
     */
    public Font getOrCreateAwtFont(PDType0Font font)
    {
        return awtFontMap.get(font);
    }

    /**
     * Specify Options for an AWT font
     */
    public static class FontOptions
    {
        private final Map<TextAttribute, Object> textAttributes = new HashMap<>();

        public Map<TextAttribute, Object> getTextAttributes()
        {
            // always return an unmodifiableMap, so that internal state can not be changed
            // by changing the returned map
            return Collections.unmodifiableMap(textAttributes);
        }

        public FontOptions setKerningOn()
        {
            textAttributes.put(TextAttribute.KERNING, TextAttribute.KERNING_ON);
            return this;
        }

        public FontOptions setLigaturesOn()
        {
            textAttributes.put(TextAttribute.LIGATURES, TextAttribute.LIGATURES_ON);
            return this;
        }

        /**
         * Returns a string for attributes, usable as key
         *
         * @return string for attributes
         * Created with GitHub Copilot
         */
        public String getAttributeString()
        {
            return textAttributes.entrySet().stream()
                    .sorted(Comparator.comparing(entry -> entry.getKey().toString()))
                    .map(entry -> entry.getKey() + "=" + entry.getValue())
                    .collect(Collectors.joining("-", "-", "-"));
        }
    }
}
